/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The audio or video that the media controls speak for. */
data class MediaPlayback(
    val playing: Boolean,
    /** What the page says is playing, else the page's title. */
    val title: String,
    val artist: String,
    val pageUrl: String,
    /** From a private tab: nothing about it may be shown outside the app. */
    val private: Boolean,
)

/** The media of the tabs, as one player. */
interface MediaControls {
    /** null when no page has media. */
    val playback: StateFlow<MediaPlayback?>
    fun play() {}
    fun pause() {}
    fun stop() {}
}

object NoMedia : MediaControls {
    override val playback: StateFlow<MediaPlayback?> = MutableStateFlow(null)
}

/** Which of the tabs with media the controls are for: the one that started playing last, while it plays. */
class MediaTracker<K> {
    private class Entry(var playing: Boolean = false)

    private val entries = LinkedHashMap<K, Entry>()

    val current: K?
        get() = entries.entries.lastOrNull { it.value.playing }?.key ?: entries.keys.lastOrNull()

    fun isPlaying(key: K): Boolean = entries[key]?.playing == true

    fun activated(key: K) {
        entries.getOrPut(key) { Entry() }
    }

    fun played(key: K) {
        entries.remove(key)
        entries[key] = Entry(playing = true)
    }

    fun paused(key: K) {
        entries[key]?.playing = false
    }

    fun removed(key: K) {
        entries.remove(key)
    }
}
