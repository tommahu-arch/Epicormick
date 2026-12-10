/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.bookmarks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderIconTest {
    private val hash = "ab".repeat(32)

    @Test fun `keys round trip`() {
        val pack = FolderIcon.Pack("com.example.icons", "ic_folder_work")
        assertEquals(pack, FolderIcon.parse(pack.key))
        val png = FolderIcon.Picture("$hash.png")
        assertEquals(png, FolderIcon.parse(png.key))
        assertTrue((FolderIcon.parse("file:$hash.svg") as FolderIcon.Picture).isSvg)
        assertEquals("$hash.svg", FolderIcon.pictureName(hash, svg = true))
    }

    @Test fun `none, unknown and malformed keys show the plain folder`() {
        for (bad in listOf(
            null, "", "star", "pack:", "pack:com.example.icons", "pack:noDots:icon", "pack:com.example:Bad-Name",
            "pack:com.example:../x", "file:$hash.jpg", "file:../../etc/passwd", "file:${hash.uppercase()}.png", "file:abc.png",
        )) {
            assertNull(bad, FolderIcon.parse(bad))
        }
        assertNull(FolderIcon.pictureName("xyz", svg = false))
    }
}
