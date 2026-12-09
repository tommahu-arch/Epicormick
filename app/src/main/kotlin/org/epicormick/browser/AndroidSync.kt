/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import org.epicormick.browser.sync.Snapshot
import org.epicormick.browser.permissions.SitePermissions
import org.epicormick.browser.useragent.SiteUserAgents
import org.epicormick.browser.sync.SyncProvider

/**
 * A folder picked with the system folder picker. The files go in its `Epicormick` folder, or straight in it if
 * that is its name (someone who copied the folder over may pick either).
 */
class LocalFolderProvider(context: Context, treeUri: String) : SyncProvider {
    private val resolver = context.applicationContext.contentResolver
    private val tree = Uri.parse(treeUri)

    private class Entry(val id: String, val name: String, val folder: Boolean)

    override fun list(folder: String): List<String> = guarded {
        val id = find(folder)?.takeIf { it.folder }?.id ?: return@guarded emptyList()
        children(id).filter { !it.folder }.map { it.name }
    }

    override fun read(path: String): ByteArray? = guarded {
        val entry = find(path)?.takeIf { !it.folder } ?: return@guarded null
        val stream = resolver.openInputStream(uri(entry.id)) ?: throw IOException("Cannot read $path")
        stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) throw IOException("$path is too large")
            }
            out.toByteArray()
        }
    }

    override fun write(path: String, content: ByteArray) = guarded {
        var parent = base(create = true)!!.id
        val names = path.split('/')
        for (name in names.dropLast(1)) {
            parent = children(parent).firstOrNull { it.folder && it.name == name }?.id
                ?: create(parent, Document.MIME_TYPE_DIR, name)
        }
        val file = children(parent).firstOrNull { !it.folder && it.name == names.last() }?.id
            ?: create(parent, "application/octet-stream", names.last())
        val stream = resolver.openOutputStream(uri(file), "wt") ?: throw IOException("Cannot write $path")
        stream.use { it.write(content) }
    }

    override fun delete(path: String) = guarded {
        find(path)?.let { DocumentsContract.deleteDocument(resolver, uri(it.id)) }
        Unit
    }

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun create(parent: String, mime: String, name: String): String {
        val made = DocumentsContract.createDocument(resolver, uri(parent), mime, name) ?: throw IOException("Cannot create $name")
        return DocumentsContract.getDocumentId(made)
    }

    private fun base(create: Boolean): Entry? {
        val picked = DocumentsContract.getTreeDocumentId(tree)
        val name = resolver.query(uri(picked), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: throw IOException("The folder is gone")
        if (name == ROOT) return Entry(picked, name, true)
        children(picked).firstOrNull { it.folder && it.name == ROOT }?.let { return it }
        return if (create) Entry(create(picked, Document.MIME_TYPE_DIR, ROOT), ROOT, true) else null
    }

    private fun find(path: String): Entry? {
        var entry = base(create = false) ?: return null
        for (name in path.split('/')) entry = children(entry.id).firstOrNull { it.name == name } ?: return null
        return entry
    }

    private fun children(id: String): List<Entry> {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)
            ?: throw IOException("Cannot list the folder")
        return cursor.use {
            buildList { while (it.moveToNext()) add(Entry(it.getString(0), it.getString(1), it.getString(2) == Document.MIME_TYPE_DIR)) }
        }
    }

    /** A document provider reports trouble in several ways; to sync they are all "out of reach". */
    private fun <T> guarded(block: () -> T): T =
        try {
            block()
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Cannot reach the folder", e)
        }

    private companion object {
        const val ROOT = "Epicormick"
        const val MAX_BYTES = 32 * 1024 * 1024
    }
}

/** Preferences and a file in app storage; the data key is encrypted with a key that stays in the Android Keystore. */
class AndroidSyncVault(context: Context) : SyncVault {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val stateFile = File(context.filesDir, "sync-state.txt")

    override var folder: String?
        get() = prefs.getString("folder", null)
        set(value) = prefs.edit().putString("folder", value).apply()

    override var deviceId: String?
        get() = prefs.getString("device", null)
        set(value) = prefs.edit().putString("device", value).apply()

    override var lastSync: Long
        get() = prefs.getLong("last", 0)
        set(value) = prefs.edit().putLong("last", value).apply()

    override var dataKey: ByteArray?
        get() = unseal(prefs.getString("key", null))
        set(value) = prefs.edit().putString("key", seal(value)).apply()

    /** The pCloud access ([org.epicormick.browser.sync.PCloudAccess.serialize]), sealed like the data key. */
    var pcloud: String?
        get() = unseal(prefs.getString("pcloud", null))?.toString(Charsets.UTF_8)
        set(value) = prefs.edit().putString("pcloud", seal(value?.toByteArray(Charsets.UTF_8))).apply()

    private fun unseal(stored: String?): ByteArray? = stored?.let {
        try {
            val bytes = Base64.getDecoder().decode(it)
            cipher(Cipher.DECRYPT_MODE, GCMParameterSpec(128, bytes, 0, NONCE)).doFinal(bytes, NONCE, bytes.size - NONCE)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun seal(value: ByteArray?): String? = value?.let {
        val cipher = cipher(Cipher.ENCRYPT_MODE, null)
        Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(it))
    }

    override var state: String?
        get() = try { if (stateFile.exists()) stateFile.readText() else null } catch (_: IOException) { null }
        set(value) {
            if (value == null) {
                stateFile.delete()
                return
            }
            val tmp = File(stateFile.path + ".tmp")
            try {
                tmp.writeText(value)
                if (!tmp.renameTo(stateFile)) tmp.delete()
            } catch (_: IOException) {
                tmp.delete()
            }
        }

    private fun cipher(mode: Int, spec: GCMParameterSpec?): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { if (spec == null) init(mode, wrappingKey()) else init(mode, wrappingKey(), spec) }

    private fun wrappingKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val ALIAS = "epicormick-sync"
        const val NONCE = 12
    }
}

/** The settings and the remembered user agents of this device. Nothing from private tabs is in either. */
class AppBackupSource(
    private val context: Context,
    private val settings: SettingsStore,
    private val siteAgents: SiteAgents,
    private val permissions: SitePermissionStore,
) : BackupSource {
    private val tablet get() = context.resources.configuration.smallestScreenWidthDp >= 600

    override fun current() = DeviceConfig(
        name = android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
            ?: android.os.Build.MODEL,
        tablet = tablet,
        // Site permissions ride in the settings (an older version ignores the key it does not know).
        settings = settings.export() + (PERMISSIONS_KEY to permissions.rules.value.serialize()),
        userAgents = siteAgents.rules.value.serialize(),
    )

    override fun restore(snapshot: Snapshot, tablet: Boolean, own: Boolean) {
        settings.restore(snapshot.settings, sameType = own || tablet == this.tablet, exact = own)
        SiteUserAgents.parse(snapshot.userAgents)?.let(siteAgents::replaceAll)
        // Like desktop sites: only from this device or one of the same type (phone or tablet).
        if (own || tablet == this.tablet) {
            snapshot.settings[PERMISSIONS_KEY]?.let(SitePermissions::parse)?.let(permissions::replaceAll)
        }
    }

    override val changes: Flow<*> get() = merge(settings.settings, siteAgents.rules, permissions.rules)

    companion object {
        const val PERMISSIONS_KEY = "sitePermissions"
    }
}
