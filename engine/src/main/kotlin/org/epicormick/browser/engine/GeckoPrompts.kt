/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BeforeUnloadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PopupPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.RepostConfirmPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.SharePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt

/**
 * The page's prompts for one tab, turned into [PagePrompt]s and shown one at a time (in order) through [current].
 * Prompts not handled here (saving logins and cards, client certificates, identity providers) keep the engine's
 * default: they are declined, and Android's autofill service still fills forms.
 */
internal class GeckoPrompts : PromptDelegate {
    private val queue = ArrayList<PagePrompt>()
    private val _current = MutableStateFlow<PagePrompt?>(null)
    val current: StateFlow<PagePrompt?> = _current.asStateFlow()

    // Dialogs (alert, confirm, prompt) since the page changed, and whether the user stopped them.
    private var dialogs = 0
    private var blocked = false

    /** The tab moved to another page: its dialogs may show again. */
    fun pageChanged() {
        dialogs = 0
        blocked = false
    }

    /** The tab is closing: answers everything still waiting. */
    fun dismissAll() {
        for (prompt in queue.toList()) prompt.dismiss()
    }

    /**
     * Shows a prompt made by [make], which gets the function that answers the engine (and takes the prompt off the
     * screen). The engine may withdraw it first.
     */
    private fun <P : BasePrompt> ask(gecko: P, make: (respond: (PromptResponse) -> Unit) -> PagePrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        var page: PagePrompt? = null
        var done = false
        fun finish(response: PromptResponse?) {
            if (done) return
            done = true
            page?.let { queue.remove(it) }
            _current.value = queue.firstOrNull()
            if (response != null) result.complete(response)
        }
        page = make { finish(it) }
        gecko.setDelegate(object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: BasePrompt) = finish(null)
        })
        queue += page
        _current.value = queue.first()
        return result
    }

    /** For the page's own dialogs: counts them, and drops them once the user said so. */
    private fun dialog(gecko: BasePrompt, make: (canBlock: Boolean, respond: (PromptResponse, Boolean) -> Unit) -> PagePrompt):
        GeckoResult<PromptResponse> {
        if (blocked) return GeckoResult.fromValue(gecko.dismiss())
        dialogs++
        val canBlock = dialogs > 1
        return ask(gecko) { respond -> make(canBlock) { response, block -> if (block) blocked = true; respond(response) } }
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt): GeckoResult<PromptResponse> =
        dialog(prompt) { canBlock, respond ->
            PagePrompt.Alert(
                prompt.title.orEmpty(), prompt.message.orEmpty(), canBlock,
                ok = { block -> respond(prompt.dismiss(), block) },
                dismiss = { respond(prompt.dismiss(), false) },
            )
        }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt): GeckoResult<PromptResponse> =
        dialog(prompt) { canBlock, respond ->
            PagePrompt.Confirm(
                prompt.title.orEmpty(), prompt.message.orEmpty(), canBlock,
                answer = { ok, block ->
                    respond(prompt.confirm(if (ok) ButtonPrompt.Type.POSITIVE else ButtonPrompt.Type.NEGATIVE), block)
                },
                dismiss = { respond(prompt.dismiss(), false) },
            )
        }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt): GeckoResult<PromptResponse> =
        dialog(prompt) { canBlock, respond ->
            PagePrompt.Text(
                prompt.title.orEmpty(), prompt.message.orEmpty(), prompt.defaultValue.orEmpty(), canBlock,
                answer = { text, block -> respond(prompt.confirm(text), block) },
                dismiss = { respond(prompt.dismiss(), false) },
            )
        }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt): GeckoResult<PromptResponse> = ask(prompt) { respond ->
        val options = prompt.authOptions
        val flags = options.flags
        val passwordOnly = flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        PagePrompt.Auth(
            title = prompt.title.orEmpty(),
            message = prompt.message.orEmpty(),
            host = hostOf(options.uri.orEmpty()),
            passwordOnly = passwordOnly,
            username = options.username.orEmpty(),
            failed = flags and AuthPrompt.AuthOptions.Flags.PREVIOUS_FAILED != 0,
            crossOrigin = flags and AuthPrompt.AuthOptions.Flags.CROSS_ORIGIN_SUB_RESOURCE != 0,
            proxy = flags and AuthPrompt.AuthOptions.Flags.PROXY != 0,
            answer = { user, password ->
                respond(if (passwordOnly) prompt.confirm(password) else prompt.confirm(user, password))
            },
            dismiss = { respond(prompt.dismiss()) },
        )
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse> = ask(prompt) { respond ->
        fun items(choices: Array<ChoicePrompt.Choice>?): List<PagePrompt.Choice.Item> = choices.orEmpty().map {
            PagePrompt.Choice.Item(it.id, it.label.orEmpty(), !it.disabled, it.selected, it.separator, items(it.items))
        }
        PagePrompt.Choice(
            title = prompt.title.orEmpty(),
            multiple = prompt.type == ChoicePrompt.Type.MULTIPLE,
            items = items(prompt.choices),
            answer = { ids ->
                respond(if (prompt.type == ChoicePrompt.Type.MULTIPLE) prompt.confirm(ids.toTypedArray()) else prompt.confirm(ids.first()))
            },
            dismiss = { respond(prompt.dismiss()) },
        )
    }

    override fun onColorPrompt(session: GeckoSession, prompt: ColorPrompt): GeckoResult<PromptResponse> = ask(prompt) { respond ->
        PagePrompt.Color(
            prompt.title.orEmpty(), prompt.defaultValue ?: "#000000", prompt.predefinedValues.orEmpty().toList(),
            answer = { respond(prompt.confirm(it)) },
            dismiss = { respond(prompt.dismiss()) },
        )
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt): GeckoResult<PromptResponse> {
        val kind = when (prompt.type) {
            DateTimePrompt.Type.DATE -> PagePrompt.DateTime.Kind.DATE
            DateTimePrompt.Type.MONTH -> PagePrompt.DateTime.Kind.MONTH
            DateTimePrompt.Type.WEEK -> PagePrompt.DateTime.Kind.WEEK
            DateTimePrompt.Type.TIME -> PagePrompt.DateTime.Kind.TIME
            DateTimePrompt.Type.DATETIME_LOCAL -> PagePrompt.DateTime.Kind.DATE_TIME
            else -> return GeckoResult.fromValue(prompt.dismiss())
        }
        return ask(prompt) { respond ->
            PagePrompt.DateTime(
                prompt.title.orEmpty(), kind, prompt.defaultValue.orEmpty(), prompt.minValue.orEmpty(), prompt.maxValue.orEmpty(),
                answer = { respond(prompt.confirm(it)) },
                dismiss = { respond(prompt.dismiss()) },
            )
        }
    }

    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse> {
        // Folder upload is not offered: the system picker gives a folder Gecko cannot read file by file.
        if (prompt.type == FilePrompt.Type.FOLDER) return GeckoResult.fromValue(prompt.dismiss())
        return ask(prompt) { respond ->
            PagePrompt.Files(
                prompt.title.orEmpty(), prompt.mimeTypes.orEmpty().filter { it.isNotBlank() }, prompt.type == FilePrompt.Type.MULTIPLE,
                answer = { context, uris -> respond(prompt.confirm(context, uris.toTypedArray())) },
                dismiss = { respond(prompt.dismiss()) },
            )
        }
    }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: BeforeUnloadPrompt): GeckoResult<PromptResponse> =
        ask(prompt) { respond ->
            PagePrompt.LeavePage(
                answer = { leave -> respond(prompt.confirm(if (leave) AllowOrDeny.ALLOW else AllowOrDeny.DENY)) },
                dismiss = { respond(prompt.confirm(AllowOrDeny.DENY)) },
            )
        }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: RepostConfirmPrompt): GeckoResult<PromptResponse> =
        ask(prompt) { respond ->
            PagePrompt.Resend(
                answer = { resend -> respond(prompt.confirm(if (resend) AllowOrDeny.ALLOW else AllowOrDeny.DENY)) },
                dismiss = { respond(prompt.confirm(AllowOrDeny.DENY)) },
            )
        }

    override fun onPopupPrompt(session: GeckoSession, prompt: PopupPrompt): GeckoResult<PromptResponse> = ask(prompt) { respond ->
        PagePrompt.Popup(
            prompt.targetUri.orEmpty(),
            answer = { allow -> respond(prompt.confirm(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY)) },
            dismiss = { respond(prompt.confirm(AllowOrDeny.DENY)) },
        )
    }

    override fun onSharePrompt(session: GeckoSession, prompt: SharePrompt): GeckoResult<PromptResponse> = ask(prompt) { respond ->
        PagePrompt.Share(
            prompt.title.orEmpty(), prompt.text.orEmpty(), prompt.uri.orEmpty(),
            answer = { shared -> respond(prompt.confirm(if (shared) SharePrompt.Result.SUCCESS else SharePrompt.Result.FAILURE)) },
            dismiss = { respond(prompt.confirm(SharePrompt.Result.ABORT)) },
        )
    }

    private fun hostOf(uri: String): String = runCatching { android.net.Uri.parse(uri).host }.getOrNull() ?: uri
}
