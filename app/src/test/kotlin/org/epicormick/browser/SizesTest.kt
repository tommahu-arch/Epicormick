/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class SizesTest {
    @Test fun `sizes`() {
        assertEquals("0 B", formatSize(0))
        assertEquals("999 B", formatSize(999))
        assertEquals("1.0 KB", formatSize(1000))
        assertEquals("1.5 KB", formatSize(1500))
        assertEquals("3.2 MB", formatSize(3_200_000))
        assertEquals("150 MB", formatSize(150_000_000))
        assertEquals("1.1 GB", formatSize(1_100_000_000))
    }

    @Test fun `folder names`() {
        assertEquals("Downloads", folderLabel(null))
        assertEquals("Downloads", folderLabel(""))
        assertEquals("Internal storage / Download/Books", folderLabel("primary:Download/Books"))
        assertEquals("Internal storage", folderLabel("primary:"))
        assertEquals("1A2B-3C4D / Files", folderLabel("1A2B-3C4D:Files"))
    }
}
