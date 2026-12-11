/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.net.http.X509TrustManagerExtensions
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.epicormick.browser.engine.certificatePem

/** A site's certificate chain, site certificate first. [verified]: Android completed it up to a root it trusts. */
class CertificateChain(val certificates: List<X509Certificate>, val verified: Boolean) {
    /** The whole chain as one PEM file, site certificate first. */
    val pem: String get() = certificates.joinToString("") { certificatePem(it.encoded) }
}

/**
 * GeckoView gives the app only the site's own certificate. For the chain, this opens a TLS connection to
 * [host]:[port] and stops after the handshake: nothing is sent to the site. Android's trust store then completes
 * the chain the server presented up to its root; if Android does not trust it, the chain is the one the server
 * sent. Null if the site could not be reached. Runs off the main thread.
 */
suspend fun fetchCertificateChain(host: String, port: Int): CertificateChain? = withContext(Dispatchers.IO) {
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    factory.init(null as KeyStore?)
    val system = factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull() ?: return@withContext null
    var served: List<X509Certificate>? = null
    var completed: List<X509Certificate>? = null
    // Records what the server presents, has Android check it, and refuses the connection either way once known.
    // Lint warns about custom trust managers because they often accept everything; this one accepts nothing.
    @android.annotation.SuppressLint("CustomX509TrustManager")
    val recorder = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException()

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            served = chain.toList()
            completed = try {
                X509TrustManagerExtensions(system).checkServerTrusted(arrayOf(*chain), authType, host)
            } catch (_: CertificateException) {
                null
            }
            throw CertificateException("chain recorded")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
    }
    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(recorder), null) }
    try {
        (context.socketFactory.createSocket() as SSLSocket).use { socket ->
            socket.soTimeout = TIMEOUT_MS
            socket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            // Name the site (SNI), so a server hosting several sites shows this one's certificate.
            try {
                socket.sslParameters = socket.sslParameters.apply { serverNames = listOf(SNIHostName(host)) }
            } catch (_: IllegalArgumentException) {
                // An IP address: no name to send.
            }
            try {
                socket.startHandshake()
            } catch (_: SSLException) {
                // Expected: the recorder stops every handshake.
            }
        }
    } catch (_: java.io.IOException) {
        return@withContext null
    }
    completed?.let { CertificateChain(it, verified = true) } ?: served?.let { CertificateChain(it, verified = false) }
}

private const val TIMEOUT_MS = 10_000

/** A file name for a site's certificate: "example.org.pem", or "example.org-chain.pem" for the chain. */
fun certificateFileName(host: String, chain: Boolean): String {
    val name = sanitizeFileName(host).ifEmpty { "certificate" }
    return if (chain) "$name-chain.pem" else "$name.pem"
}
