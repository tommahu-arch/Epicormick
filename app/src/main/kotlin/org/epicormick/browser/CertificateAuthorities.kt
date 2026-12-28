/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.ByteArrayInputStream
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertPathBuilder
import java.security.cert.CertStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.CollectionCertStoreParameters
import java.security.cert.PKIXBuilderParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CertSelector
import java.security.cert.X509Certificate
import java.util.Date
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** The CAs the user installed in Android: the ones GeckoView trusts when asked to. Reads a store: not for the main thread. */
fun installedAuthorities(): List<X509Certificate> = try {
    val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
    store.aliases().toList().filter { it.startsWith("user:") }.mapNotNull { store.getCertificate(it) as? X509Certificate }
} catch (_: GeneralSecurityException) {
    emptyList()
} catch (_: java.io.IOException) {
    emptyList()
}

fun sha256Of(certificate: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString(":") { "%02X".format(it.toInt() and 0xFF) }

fun isAuthority(certificate: X509Certificate): Boolean = certificate.basicConstraints >= 0

/** Signed with its own key: a root. */
fun isSelfSigned(certificate: X509Certificate): Boolean =
    certificate.subjectX500Principal == certificate.issuerX500Principal &&
        try {
            certificate.verify(certificate.publicKey)
            true
        } catch (_: GeneralSecurityException) {
            // Also what an algorithm Android lacks ends in (SHA-3 signatures, for one): ask Bouncy Castle.
            signedBy(certificate, certificate.publicKey)
        }

/** The signature check with Bouncy Castle, which knows more algorithms than Android. */
fun signedBy(certificate: X509Certificate, key: PublicKey): Boolean = try {
    Signature.getInstance(certificate.sigAlgOID, BouncyCastleProvider()).run {
        initVerify(key)
        update(certificate.tbsCertificate)
        verify(certificate.signature)
    }
} catch (_: GeneralSecurityException) {
    false
}

/** The common name of a distinguished name (RFC 2253), else the whole of it. */
fun commonName(distinguishedName: String): String =
    Regex("""(?:^|,)CN=((?:\\.|[^,])*)""").find(distinguishedName)?.groupValues?.get(1)?.replace(Regex("""\\(.)"""), "$1")
        ?: distinguishedName

val X509Certificate.subjectName: String get() = commonName(subjectX500Principal.name)
val X509Certificate.issuerName: String get() = commonName(issuerX500Principal.name)

/** The certificates in a PEM (one or several) or DER file; empty if it holds none. */
fun parseCertificates(bytes: ByteArray): List<X509Certificate> = try {
    CertificateFactory.getInstance("X.509").generateCertificates(ByteArrayInputStream(bytes)).filterIsInstance<X509Certificate>()
} catch (_: CertificateException) {
    emptyList()
}

/** Whether [certificate] names [host] in its subject alternative names (a DNS name, one wildcard label, or an IP). */
fun certificateNames(certificate: X509Certificate, host: String): Boolean {
    val wanted = host.removePrefix("[").removeSuffix("]").removeSuffix(".").lowercase()
    val isIp = ':' in wanted || wanted.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))
    val names = try {
        certificate.subjectAlternativeNames.orEmpty()
    } catch (_: CertificateException) {
        return false
    }
    return names.any { entry ->
        val type = entry[0] as Int
        val name = (entry[1] as? String)?.lowercase()?.removeSuffix(".") ?: return@any false
        when {
            isIp -> type == SAN_IP && name == wanted
            type != SAN_DNS -> false
            name.startsWith("*.") -> wanted.substringAfter('.', "") == name.drop(2)
            else -> name == wanted
        }
    }
}

private const val SAN_DNS = 2
private const val SAN_IP = 7

/** What a picked file is worth against the chain a site sent. */
sealed interface RootReview {
    /** [root] is a root CA, and the site's chain checks out against it. */
    data class Accepted(val root: X509Certificate) : RootReview

    data class Refused(val reason: String) : RootReview
}

/**
 * Whether installing a root from [picked] would make the chain [served] (site certificate first) trusted for
 * [host]. Only a root is accepted, and only with the intermediates the site sends itself: an intermediate
 * installed in Android would be trusted on its own, like a root.
 */
fun reviewRoot(served: List<X509Certificate>, picked: List<X509Certificate>, host: String, now: Date = Date()): RootReview {
    val site = served.firstOrNull() ?: return RootReview.Refused("The site sent no certificate.")
    if (picked.isEmpty()) return RootReview.Refused("That file holds no certificate (PEM or DER is expected).")
    if (now.before(site.notBefore) || now.after(site.notAfter)) {
        return RootReview.Refused("The site's own certificate is expired or not valid yet. Adding a CA cannot fix that.")
    }
    if (!certificateNames(site, host)) {
        return RootReview.Refused("The site's certificate is not made for $host. Adding a CA cannot fix that.")
    }
    val roots = picked.filter { isAuthority(it) && isSelfSigned(it) }
    if (roots.isEmpty()) {
        val intermediate = picked.firstOrNull(::isAuthority)
        return RootReview.Refused(
            if (intermediate != null) {
                "${intermediate.subjectName} is an intermediate CA, issued by ${intermediate.issuerName}. Only a root can " +
                    "be approved: the site has to send its intermediates itself."
            } else {
                "That is not a CA certificate."
            },
        )
    }
    for (root in roots) {
        if (leadsTo(site, served, root, now)) return RootReview.Accepted(root)
    }
    val extra = picked - roots.toSet()
    if (extra.isNotEmpty() && roots.any { leadsTo(site, served + extra, it, now) }) {
        return RootReview.Refused(
            "The chain is only complete with an intermediate from your file. The site has to send it itself: add it " +
                "to the server's certificate file.",
        )
    }
    return RootReview.Refused(
        "${roots.first().subjectName} did not sign this site's chain, or is expired. The chain ends with a " +
            "certificate issued by ${served.last().issuerName}.",
    )
}

private fun leadsTo(site: X509Certificate, others: List<X509Certificate>, root: X509Certificate, now: Date): Boolean = try {
    root.checkValidity(now)
    val parameters = PKIXBuilderParameters(setOf(TrustAnchor(root, null)), X509CertSelector().apply { certificate = site })
    parameters.isRevocationEnabled = false
    parameters.date = now
    parameters.addCertStore(CertStore.getInstance("Collection", CollectionCertStoreParameters(others)))
    CertPathBuilder.getInstance("PKIX").build(parameters)
    true
} catch (_: GeneralSecurityException) {
    false
}
