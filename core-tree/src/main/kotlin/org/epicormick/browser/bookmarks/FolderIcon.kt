/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.bookmarks

/**
 * What a folder's icon key ([Item.Folder.icon]) refers to. The key is synced with the bookmarks; the picture is
 * not: an icon pack's icon shows on every device with that pack installed, an imported picture only on the
 * device it was imported on. Anything unknown or missing shows the plain folder icon.
 */
sealed class FolderIcon {
    abstract val key: String

    /** A drawable of an installed icon pack (an app), by its resource name. */
    data class Pack(val packageName: String, val drawable: String) : FolderIcon() {
        override val key: String get() = "pack:$packageName:$drawable"
    }

    /** A picture imported from a file, stored in app storage under [fileName] (its SHA-256, and png or svg). */
    data class Picture(val fileName: String) : FolderIcon() {
        override val key: String get() = "file:$fileName"
        val isSvg: Boolean get() = fileName.endsWith(".svg")
    }

    companion object {
        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
        private val DRAWABLE = Regex("[a-z][a-z0-9_]{0,199}")
        private val FILE = Regex("[0-9a-f]{64}\\.(png|svg)")

        /** The icon a key refers to, or null for none, an unknown kind or a malformed key. */
        fun parse(key: String?): FolderIcon? {
            if (key.isNullOrEmpty()) return null
            return when {
                key.startsWith("pack:") -> {
                    val rest = key.removePrefix("pack:")
                    val pkg = rest.substringBefore(':')
                    val drawable = rest.substringAfter(':', "")
                    if (PACKAGE.matches(pkg) && DRAWABLE.matches(drawable)) Pack(pkg, drawable) else null
                }
                key.startsWith("file:") -> key.removePrefix("file:").takeIf { FILE.matches(it) }?.let(::Picture)
                else -> null
            }
        }

        fun isValidDrawable(name: String) = DRAWABLE.matches(name)
        fun isValidPackage(name: String) = PACKAGE.matches(name)

        /** The stored file name of a picture with this content hash (hex) and kind. */
        fun pictureName(sha256Hex: String, svg: Boolean): String? =
            "$sha256Hex.${if (svg) "svg" else "png"}".takeIf { FILE.matches(it) }
    }
}
