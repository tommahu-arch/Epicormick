/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** A pCloud access: the API host of the account's region and an OAuth token (pCloud's tokens do not expire). */
data class PCloudAccess(val host: String, val token: String) {
    fun serialize() = "$host\n$token"

    companion object {
        /** The two API hosts (United States, Europe). The token is never sent anywhere else. */
        val HOSTS = setOf("api.pcloud.com", "eapi.pcloud.com")

        fun parse(text: String): PCloudAccess? {
            val (host, token) = text.split('\n').takeIf { it.size == 2 } ?: return null
            return PCloudAccess(host, token).takeIf { it.valid() }
        }
    }

    fun valid() = host in HOSTS && token.isNotEmpty() && token.all { it.isLetterOrDigit() || it in "-_.~" }
}

/**
 * pCloud's OAuth sign-in, implicit grant: the token comes back in the fragment of [REDIRECT], which the app
 * catches before it is loaded. No client secret is involved.
 */
object PCloudAuth {
    /** Public, like every OAuth client id. */
    const val CLIENT_ID = "jcHHObQBX8p"

    /** Never loaded: the app stops the load and reads the address. Must be listed in the pCloud app's settings. */
    const val REDIRECT = "https://localhost/epicormick-pcloud"

    fun authorizeUrl(state: String): String =
        "https://my.pcloud.com/oauth2/authorize?client_id=$CLIENT_ID&response_type=token" +
            "&redirect_uri=" + URLEncoder.encode(REDIRECT, "UTF-8") + "&state=" + URLEncoder.encode(state, "UTF-8")

    /** Whether [uri] is the redirect, whatever it carries. */
    fun isRedirect(uri: String): Boolean = uri == REDIRECT || uri.startsWith("$REDIRECT#") || uri.startsWith("$REDIRECT?")

    sealed interface Answer {
        class Granted(val access: PCloudAccess) : Answer
        class Refused(val reason: String) : Answer
    }

    /** What the redirect [uri] says, checked against the [state] sent. */
    fun answer(uri: String, state: String): Answer {
        val fields = (runCatching { URI(uri).rawFragment }.getOrNull() ?: uri.substringAfter('#', ""))
            .split('&').filter { '=' in it }
            .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=')) }
        val query = runCatching { URI(uri).rawQuery }.getOrNull().orEmpty()
        if (fields.isEmpty() && "error" in query) return Answer.Refused("pCloud did not give access")
        if (fields["state"] != state) return Answer.Refused("The pCloud answer did not match the request")
        fields["error"]?.let { return Answer.Refused("pCloud did not give access ($it)") }
        val access = PCloudAccess(fields["hostname"].orEmpty(), fields["access_token"].orEmpty())
        return if (access.valid()) Answer.Granted(access) else Answer.Refused("Unexpected answer from pCloud")
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault("")
}

/**
 * The `Epicormick` folder of a pCloud account, through pCloud's HTTP JSON API. Files keep their revisions on
 * pCloud's side when overwritten. What was listed is remembered until a change: make a new provider for each sync.
 */
class PCloudProvider(private val http: Http, private val access: () -> PCloudAccess) : SyncProvider {
    private class Entry(val id: Long, val name: String, val folder: Boolean)

    private val listed = HashMap<Long, List<Entry>>()
    private val account by lazy { access().also { if (!it.valid()) throw IOException("Sign in to pCloud again: turn sync off and on") } }

    override fun list(folder: String): List<String> {
        val entry = find(folder)?.takeIf { it.folder } ?: return emptyList()
        return children(entry.id).filter { !it.folder }.map { it.name }
    }

    override fun read(path: String): ByteArray? {
        val entry = find(path)?.takeIf { !it.folder } ?: return null
        val link = call("getfilelink", "fileid=${entry.id}")
        val host = (link["hosts"] as? List<*>)?.firstOrNull() as? String
        val file = link["path"] as? String
        // The link is signed and needs no token: it goes to pCloud's content servers only.
        if (host == null || file == null || !isContentHost(host) || !file.startsWith("/")) throw unexpected()
        val answer = http.send("GET", "https://$host$file", emptyMap(), null)
        if (answer.code !in 200..299) throw IOException("pCloud answered with error ${answer.code}")
        return answer.body
    }

    override fun write(path: String, content: ByteArray) {
        val names = path.split('/')
        var parent = root(create = true)!!
        for (name in names.dropLast(1)) {
            parent = children(parent).firstOrNull { it.folder && it.name == name }?.id ?: createFolder(parent, name)
        }
        // An existing file of that name is replaced (pCloud keeps the old one as a revision).
        call(
            "uploadfile", "folderid=$parent&filename=${encode(names.last())}&nopartial=1",
            "PUT", content,
        )
        listed.remove(parent)
    }

    override fun delete(path: String) {
        val entry = find(path) ?: return
        if (entry.folder) call("deletefolderrecursive", "folderid=${entry.id}") else call("deletefile", "fileid=${entry.id}")
        listed.clear()
    }

    private fun root(create: Boolean): Long? =
        children(TOP).firstOrNull { it.folder && it.name == ROOT }?.id ?: if (create) createFolder(TOP, ROOT) else null

    private fun find(path: String): Entry? {
        var entry = Entry(root(create = false) ?: return null, ROOT, true)
        for (name in path.split('/')) {
            if (!entry.folder) return null
            entry = children(entry.id).firstOrNull { it.name == name } ?: return null
        }
        return entry
    }

    private fun createFolder(parent: Long, name: String): Long {
        val answer = call("createfolderifnotexists", "folderid=$parent&name=${encode(name)}")
        val id = ((answer["metadata"] as? Map<*, *>)?.get("folderid") as? Double)?.toLong() ?: throw unexpected()
        listed.remove(parent)
        return id
    }

    private fun children(folder: Long): List<Entry> = listed.getOrPut(folder) {
        val answer = call("listfolder", "folderid=$folder")
        val contents = (answer["metadata"] as? Map<*, *>)?.get("contents") as? List<*> ?: throw unexpected()
        contents.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val name = map["name"] as? String ?: return@mapNotNull null
            val isFolder = map["isfolder"] == true
            val id = (map[if (isFolder) "folderid" else "fileid"] as? Double)?.toLong() ?: return@mapNotNull null
            Entry(id, name, isFolder)
        }
    }

    /** One API call; pCloud reports errors in the JSON (`result` not 0), usually with HTTP 200. */
    private fun call(method: String, params: String, verb: String = "GET", body: ByteArray? = null): Map<*, *> {
        val answer = http.send(
            verb, "https://${account.host}/$method?$params",
            mapOf("Authorization" to "Bearer ${account.token}"), body,
        )
        if (answer.code !in 200..299) throw IOException("pCloud answered with error ${answer.code}")
        val json = Json.parse(String(answer.body, Charsets.UTF_8)) as? Map<*, *> ?: throw unexpected()
        val result = (json["result"] as? Double)?.toInt() ?: throw unexpected()
        if (result == 0) return json
        throw IOException(
            when (result) {
                1000, 2000 -> "pCloud refused access ($result). Turn sync off and on to sign in again."
                2003 -> "pCloud refused access to the folder (2003)"
                2008 -> "The pCloud storage is full"
                in 4000..4999 -> "pCloud asks to wait a little ($result)"
                else -> "pCloud answered with error $result"
            },
        )
    }

    private fun unexpected() = IOException("Unexpected answer from pCloud")

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Download servers are pCloud's own, such as `c63.pcloud.com`. */
    private fun isContentHost(host: String) =
        host.endsWith(".pcloud.com") && host.dropLast(".pcloud.com".length).let { label ->
            label.isNotEmpty() && label.all { it.isLetterOrDigit() || it == '-' }
        }

    private companion object {
        const val TOP = 0L
        const val ROOT = "Epicormick"
    }
}
