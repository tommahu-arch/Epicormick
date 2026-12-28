/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The certificates in resources/certificates are throwaway test ones; their keys were not kept. */
class CertificateAuthoritiesTest {
    private fun load(name: String) =
        parseCertificates(javaClass.getResourceAsStream("/certificates/$name.pem")!!.readBytes()).single()

    private val root = load("root")
    private val intermediate = load("inter")
    private val site = load("site")
    private val other = load("other")
    private val served = listOf(site, intermediate)

    private fun refusal(review: RootReview) = (review as RootReview.Refused).reason

    @Test
    fun theRootOfTheChainIsAccepted() {
        assertEquals(RootReview.Accepted(root), reviewRoot(served, listOf(root), "router.lan"))
        assertEquals(RootReview.Accepted(root), reviewRoot(served, listOf(other, intermediate, root), "router.lan"))
    }

    @Test
    fun anIntermediateIsNeverAccepted() {
        assertTrue("intermediate CA" in refusal(reviewRoot(served, listOf(intermediate), "router.lan")))
    }

    @Test
    fun anotherRootAndASiteCertificateAreRefused() {
        assertTrue("did not sign" in refusal(reviewRoot(served, listOf(other), "router.lan")))
        assertEquals("That is not a CA certificate.", refusal(reviewRoot(served, listOf(site), "router.lan")))
    }

    @Test
    fun theSiteMustSendItsIntermediate() {
        assertTrue("has to send it" in refusal(reviewRoot(listOf(site), listOf(root, intermediate), "router.lan")))
    }

    @Test
    fun aWrongNameOrDateIsNotACaProblem() {
        assertTrue("not made for" in refusal(reviewRoot(served, listOf(root), "elsewhere.lan")))
        assertTrue("expired" in refusal(reviewRoot(served, listOf(root), "router.lan", Date(0))))
    }

    @Test
    fun namesCoverAddressesAndOneWildcardLabel() {
        assertTrue(certificateNames(site, "ROUTER.lan"))
        assertTrue(certificateNames(site, "10.0.0.1"))
        assertTrue(certificateNames(site, "nas.home.lan"))
        assertFalse(certificateNames(site, "a.nas.home.lan"))
        assertFalse(certificateNames(site, "home.lan"))
        assertFalse(certificateNames(site, "10.0.0.2"))
    }

    @Test
    fun rootsAreToldFromIntermediates() {
        assertTrue(isSelfSigned(root))
        assertFalse(isSelfSigned(intermediate))
        assertEquals("Test root CA", intermediate.issuerName)
        assertEquals("A, B", commonName("O=x,CN=A\\, B,C=FR"))
    }

    @Test
    fun aRootSignedWithSha3IsARoot() {
        val sha3 = load("sha3root")
        assertTrue(isSelfSigned(sha3))
        // Android has no SHA-3 signatures, so this is the check it relies on there.
        assertTrue(signedBy(sha3, sha3.publicKey))
        assertFalse(signedBy(sha3, other.publicKey))
        assertTrue(signedBy(root, root.publicKey))
    }

    @Test
    fun otherFilesHoldNoCertificate() {
        assertTrue(parseCertificates("hello".toByteArray()).isEmpty())
    }
}
