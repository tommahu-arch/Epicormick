/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Asks the user to prove who they are (fingerprint, or the device PIN, pattern or password as a fallback)
 * before the private tabs are shown. Uses the platform prompt: no extra library.
 * Where the device has no screen lock or biometrics set up there is nothing to ask for, so access is allowed.
 */
class PrivateLock {
    private var cancel: CancellationSignal? = null

    /** True while the prompt is on screen. */
    var asking = false
        private set

    /** Calls [onUnlocked] on the main thread once the user is authenticated (or there is nothing to ask). */
    fun require(context: Context, onUnlocked: () -> Unit) {
        if (asking) return
        if (!canAuthenticate(context)) {
            onUnlocked()
            return
        }
        asking = true
        val signal = CancellationSignal().also { cancel = it }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                asking = false
                onUnlocked()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                asking = false // cancelled, locked out, no hardware...: the private tabs stay hidden
            }
        }
        val builder = BiometricPrompt.Builder(context)
            .setTitle("Unlock private tabs")
            .setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        builder.build().authenticate(signal, context.mainExecutor, callback)
    }

    /** Dismisses the prompt, e.g. when the app goes to the background. */
    fun cancel() {
        cancel?.cancel()
        cancel = null
        asking = false
    }

    private fun canAuthenticate(context: Context): Boolean {
        val manager = context.getSystemService(BiometricManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= 30) {
            manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            ) == BiometricManager.BIOMETRIC_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            manager.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        }
    }
}
