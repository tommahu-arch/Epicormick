/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.epicormick.browser.engine.ErrorPage
import org.epicormick.browser.engine.LoadError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorPageTest {
    @Test
    fun saysWhatFailedAndOffersTheAddressAgain() {
        val page = ErrorPage.html(LoadError.Offline, "https://example.org/a")
        assertTrue("No internet connection" in page)
        assertTrue("<title>example.org</title>" in page)
        assertTrue("href=\"https://example.org/a\"" in page)
    }

    @Test
    fun theReviewLinkIsOnlyThereWhenGiven() {
        val page = ErrorPage.html(LoadError.Certificate, "https://router.lan/", "https://epicormick.invalid/review?1")
        assertTrue("href=\"https://epicormick.invalid/review?1\"" in page)
        assertFalse("Review certificate" in ErrorPage.html(LoadError.Certificate, "https://router.lan/"))
    }

    @Test
    fun theAddressCannotAddMarkup() {
        val page = ErrorPage.html(LoadError.UnknownHost, "https://x.test/\"><script>alert(1)</script>")
        assertFalse("<script>" in page)
    }

    @Test
    fun onlyWebAddressesGetARetryLink() {
        assertFalse("href=" in ErrorPage.html(LoadError.BadAddress, "javascript:alert(1)"))
    }
}
