/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.content.Context
import android.net.Uri

/**
 * Something the page asks the user: a dialog (alert, confirm, prompt), a picker (list, date, colour, files), a
 * sign-in, or a confirmation. Answer it exactly once, with one of its own methods or [dismiss]; later answers are
 * ignored. The page may also withdraw it (it navigated away): [BrowserTab.prompt] then moves on without an answer.
 */
sealed class PagePrompt(
    /** Set by the page, often empty. */
    val title: String,
    private val dismissal: () -> Unit,
) {
    /** Cancel, Back or a tap outside. */
    fun dismiss() = dismissal()

    /** `alert()`. [canBlock]: the page has already shown a dialog, so offer to stop it showing more. */
    class Alert internal constructor(
        title: String,
        val message: String,
        val canBlock: Boolean,
        private val ok: (block: Boolean) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        fun ok(block: Boolean = false) = ok.invoke(block)
    }

    /** `confirm()`: OK or Cancel. */
    class Confirm internal constructor(
        title: String,
        val message: String,
        val canBlock: Boolean,
        private val answer: (ok: Boolean, block: Boolean) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        fun answer(ok: Boolean, block: Boolean = false) = answer.invoke(ok, block)
    }

    /** `prompt()`: a line of text. */
    class Text internal constructor(
        title: String,
        val message: String,
        val default: String,
        val canBlock: Boolean,
        private val answer: (text: String, block: Boolean) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        fun answer(text: String, block: Boolean = false) = answer.invoke(text, block)
    }

    /** HTTP sign-in (a server or a proxy asks for a user name and password). */
    class Auth internal constructor(
        title: String,
        val message: String,
        /** The site or proxy asking. */
        val host: String,
        val passwordOnly: Boolean,
        val username: String,
        /** The last attempt was refused. */
        val failed: Boolean,
        /** A part of the page from another site asks: it could be a phishing attempt. */
        val crossOrigin: Boolean,
        val proxy: Boolean,
        private val answer: (username: String, password: String) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        fun answer(username: String, password: String) = answer.invoke(username, password)
    }

    /** A `<select>` list (or a menu the page built). */
    class Choice internal constructor(
        title: String,
        val multiple: Boolean,
        val items: List<Item>,
        private val answer: (ids: List<String>) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        /** An option; a group has [children] and cannot be picked itself. */
        class Item(
            val id: String,
            val label: String,
            val enabled: Boolean,
            val selected: Boolean,
            val separator: Boolean,
            val children: List<Item>,
        )

        /** One option for a single list, all those wanted for a multiple one. */
        fun answer(ids: List<String>) = answer.invoke(ids)
    }

    /** `<input type=color>`. Colours are `#rrggbb`. */
    class Color internal constructor(
        title: String,
        val value: String,
        val suggested: List<String>,
        private val answer: (String) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        fun answer(color: String) = answer.invoke(color)
    }

    /**
     * Date and time inputs. Values use the HTML formats: date `2026-12-09`, month `2026-12`, week `2026-W50`,
     * time `14:30` (seconds optional), date and time `2026-12-09T14:30`. Empty means no value.
     */
    class DateTime internal constructor(
        title: String,
        val kind: Kind,
        val value: String,
        val min: String,
        val max: String,
        private val answer: (String) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        enum class Kind { DATE, MONTH, WEEK, TIME, DATE_TIME }

        /** The new value; empty clears the field. */
        fun answer(value: String) = answer.invoke(value)
    }

    /** `<input type=file>`. [types] holds MIME types (such as `image/png`, or all images) and extensions (`.pdf`); empty means any file. */
    class Files internal constructor(
        title: String,
        val types: List<String>,
        val multiple: Boolean,
        private val answer: (Context, List<Uri>) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        fun answer(context: Context, files: List<Uri>) = if (files.isEmpty()) dismiss() else answer.invoke(context, files)
    }

    /** The page asks to confirm leaving it (something typed may be lost). */
    class LeavePage internal constructor(private val answer: (leave: Boolean) -> Unit, dismiss: () -> Unit) :
        PagePrompt("", dismiss) {
        fun answer(leave: Boolean) = answer.invoke(leave)
    }

    /** Reloading or going back to a page that was the answer to a form: send the form again? */
    class Resend internal constructor(private val answer: (resend: Boolean) -> Unit, dismiss: () -> Unit) :
        PagePrompt("", dismiss) {
        fun answer(resend: Boolean) = answer.invoke(resend)
    }

    /** The page tried to open a window without being asked to (a pop-up); it was held back. */
    class Popup internal constructor(
        /** Where it would go; may be empty. */
        val target: String,
        private val answer: (allow: Boolean) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt("", dismiss) {
        fun answer(allow: Boolean) = answer.invoke(allow)
    }

    /** `navigator.share()`: the page offers something to share with other apps. */
    class Share internal constructor(
        title: String,
        val text: String,
        val url: String,
        private val answer: (shared: Boolean) -> Unit,
        dismiss: () -> Unit,
    ) : PagePrompt(title, dismiss) {
        /** [shared]: the share sheet was shown; false if it could not be. */
        fun answer(shared: Boolean) = answer.invoke(shared)
    }
}
