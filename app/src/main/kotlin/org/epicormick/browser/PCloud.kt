/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.security.SecureRandom
import java.util.Base64
import org.epicormick.browser.sync.PCloudAccess
import org.epicormick.browser.sync.PCloudAuth

/** pCloud as a sync place: signing in, and where the access is kept. */
object PCloud {
    /** The sync "folder" that stands for pCloud. */
    const val FOLDER = "pcloud:"
}

/**
 * pCloud's sign-in page, in a private tab of its own (nothing of it is kept). The redirect that carries the token
 * is stopped before it loads. [onDone] gets the access, or why there is none (null for both: cancelled).
 */
@Composable
fun PCloudSignIn(onDone: (access: PCloudAccess?, problem: String?) -> Unit) {
    val context = LocalContext.current
    val engine = (context.applicationContext as EpicormickApp).engine
    val state = remember { ByteArray(18).also(SecureRandom()::nextBytes).let(Base64.getUrlEncoder().withoutPadding()::encodeToString) }
    val tab = remember { engine.createTab(PCloudAuth.authorizeUrl(state), private = true) }
    val finished = remember { booleanArrayOf(false) }
    fun finish(access: PCloudAccess?, problem: String?) {
        if (finished[0]) return
        finished[0] = true
        onDone(access, problem)
    }
    DisposableEffect(tab) {
        tab.onLoadRequest = { uri ->
            if (PCloudAuth.isRedirect(uri)) {
                when (val answer = PCloudAuth.answer(uri, state)) {
                    is PCloudAuth.Answer.Granted -> finish(answer.access, null)
                    is PCloudAuth.Answer.Refused -> finish(null, answer.reason)
                }
                true
            } else {
                false
            }
        }
        onDispose {
            tab.onLoadRequest = null
            tab.close()
        }
    }

    Dialog(
        onDismissRequest = { finish(null, null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text("Sign in to pCloud", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { finish(null, null) }) { Text("Cancel") }
                }
                val view = remember { tab.createView(context) }
                DisposableEffect(view) { onDispose { tab.releaseView(view) } }
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
