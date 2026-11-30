/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.util.Locale

/** "512 B", "1.5 KB", "3.2 MB", "1.1 GB" (powers of 1000, as storage settings show them). */
fun formatSize(bytes: Long): String {
    if (bytes < 1000) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var i = -1
    while (value >= 1000 && i < units.lastIndex) {
        value /= 1000
        i++
    }
    return String.format(Locale.ROOT, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[i])
}

/** Where downloads go, for the settings page: "Downloads" or e.g. "Internal storage / Download/Books". */
fun folderLabel(treeDocumentId: String?): String {
    if (treeDocumentId.isNullOrEmpty()) return "Downloads"
    val volume = treeDocumentId.substringBefore(':').let { if (it == "primary") "Internal storage" else it }
    val path = treeDocumentId.substringAfter(':', "")
    return if (path.isEmpty()) volume else "$volume / $path"
}
