/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Access to the user's Google Drive through Google Play Services (the one thing they are used for here). The
 * permission asked is `drive.file`: only the files Epicormick itself creates.
 */
object GoogleDrive {
    /** The sync "folder" that stands for Google Drive. */
    const val FOLDER = "gdrive:"

    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"

    private fun authorize(context: Context) = Identity.getAuthorizationClient(context)
        .authorize(AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build())

    /**
     * From the settings page. [onGranted] if the access is already there; otherwise [onAsk] gets Google's screen
     * to show, whose answer goes to [granted].
     */
    fun connect(context: Context, onGranted: () -> Unit, onAsk: (PendingIntent) -> Unit, onProblem: (String) -> Unit) {
        authorize(context)
            .addOnSuccessListener { result ->
                val screen = result.pendingIntent
                when {
                    result.hasResolution() && screen != null -> onAsk(screen)
                    result.accessToken != null -> onGranted()
                    else -> onProblem("Google gave no access")
                }
            }
            .addOnFailureListener { onProblem(describe(it)) }
    }

    /** Whether the answer of Google's screen grants the access; if not, why. */
    fun granted(context: Context, data: Intent?): String? =
        try {
            val result: AuthorizationResult = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            if (result.accessToken != null) null else "Google gave no access"
        } catch (e: ApiException) {
            describe(e)
        }

    /** A token for one sync, without showing anything. Blocks: not for the main thread. */
    fun token(context: Context): String =
        try {
            val result = Tasks.await(authorize(context), 30, TimeUnit.SECONDS)
            result.accessToken?.takeIf { !result.hasResolution() }
                ?: throw IOException("Sign in to Google again: turn sync off and on")
        } catch (e: ExecutionException) {
            throw IOException(describe(e.cause ?: e), e)
        } catch (e: TimeoutException) {
            throw IOException("Google did not answer", e)
        } catch (e: InterruptedException) {
            throw IOException("Interrupted", e)
        }

    private fun describe(e: Throwable): String =
        if (e is ApiException) "Google sign-in failed (code ${e.statusCode})" else "Google sign-in failed: ${e.message}"
}
