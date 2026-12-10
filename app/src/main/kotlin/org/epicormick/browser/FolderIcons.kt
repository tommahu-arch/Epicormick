/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.epicormick.browser.bookmarks.FolderIcon
import org.xmlpull.v1.XmlPullParser

/** An installed icon pack: an app that offers icons for launchers. */
data class IconPack(val packageName: String, val label: String)

/**
 * Folder icons for the speed dial ribbon: pictures imported from files (kept in [dir]) and icons of installed
 * icon packs. Pictures are drawn once at [SIZE_PX] and cached; a missing pack or file gives null (the plain
 * folder icon is shown). Call from the main thread.
 */
class FolderIcons(private val context: Context, private val dir: File, private val scope: CoroutineScope) {
    private val loaded = mutableStateMapOf<String, ImageBitmap>()
    private val tried = HashSet<String>()

    /** The picture of [key], or null (none, not loaded yet, or not available here). Compose state: it updates. */
    fun iconFor(key: String?): ImageBitmap? {
        val icon = FolderIcon.parse(key) ?: return null
        loaded[icon.key]?.let { return it }
        if (tried.add(icon.key)) {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) { runCatching { draw(icon) }.getOrNull() }
                if (bitmap != null) loaded[icon.key] = bitmap.asImageBitmap()
            }
        }
        return null
    }

    /**
     * Copies a PNG or SVG picture the user picked into app storage. Returns its icon key, or an error message:
     * too big, or not a picture that can be drawn.
     */
    suspend fun import(uri: Uri): Result<String> =
        Pictures.import(context, uri, dir, MAX_IMPORT_BYTES).map { FolderIcon.Picture(it).key }

    /** Icon packs installed on this device, by name. */
    fun packs(): List<IconPack> {
        val pm = context.packageManager
        return PACK_ACTIONS.flatMap { action -> pm.queryIntentActivities(Intent(action), 0) }
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .map { IconPack(it.packageName, it.loadLabel(pm).toString()) }
            .sortedBy { it.label.lowercase() }
    }

    /**
     * The icons a pack offers, by drawable name: its icon picker list (drawable.xml) when it has one, else every
     * icon of its app list (appfilter.xml). Slow on big packs: call off the main thread.
     */
    fun iconsOf(packageName: String): List<String> {
        val res = try {
            context.packageManager.getResourcesForApplication(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            return emptyList()
        }
        for (list in listOf("drawable", "appfilter")) {
            val names = LinkedHashSet<String>()
            @Suppress("DiscouragedApi") // the only way to reach another app's resources by name
            val id = res.getIdentifier(list, "xml", packageName)
            val parser: XmlPullParser? = if (id != 0) {
                res.getXml(id)
            } else {
                try {
                    android.util.Xml.newPullParser().apply { setInput(res.assets.open("$list.xml"), null) }
                } catch (_: IOException) {
                    null
                }
            }
            if (parser != null) {
                try {
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") {
                            parser.getAttributeValue(null, "drawable")?.takeIf(FolderIcon::isValidDrawable)?.let(names::add)
                        }
                    }
                } catch (_: Exception) {
                    // A broken list: keep what was read.
                }
            }
            if (names.isNotEmpty()) return names.toList()
        }
        return emptyList()
    }

    /** A pack icon for the picker, drawn small and not cached. Call off the main thread. */
    fun preview(packageName: String, drawable: String): Bitmap? =
        runCatching { packIcon(packageName, drawable, PREVIEW_PX) }.getOrNull()

    private fun packIcon(packageName: String, drawable: String, px: Int): Bitmap? {
        val res = context.packageManager.getResourcesForApplication(packageName)
        @Suppress("DiscouragedApi")
        val id = res.getIdentifier(drawable, "drawable", packageName)
        return if (id == 0) null else ResourcesCompat.getDrawable(res, id, null)?.toBitmap(px, px)
    }

    private fun draw(icon: FolderIcon): Bitmap? = when (icon) {
        is FolderIcon.Pack -> packIcon(icon.packageName, icon.drawable, SIZE_PX)
        is FolderIcon.Picture -> Pictures.load(dir, icon, SIZE_PX)?.let { Pictures.fitSquare(it, SIZE_PX) }
    }

    companion object {
        /** Drawn size of every folder icon, in pixels: enough for 24 dp on any screen. */
        const val SIZE_PX = 96
        private const val PREVIEW_PX = 112
        private const val MAX_IMPORT_BYTES = 1024 * 1024
        private val PACK_ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME")
    }
}

/** The app's [FolderIcons], for the speed dial. */
val LocalFolderIcons = androidx.compose.runtime.staticCompositionLocalOf<FolderIcons?> { null }
