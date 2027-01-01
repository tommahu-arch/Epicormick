/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenTypeTest {
    @Test fun apkNameWinsOverTheServersType() {
        assertEquals("application/vnd.android.package-archive", openType("app.APK", "application/octet-stream"))
        assertEquals("application/pdf", openType("a.pdf", "application/pdf"))
        assertEquals("*/*", openType("a", ""))
    }
}
