/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/** Follows the media sessions of the tabs. */
internal class GeckoMedia : MediaSession.Delegate, MediaControls {
    private class Tab(val private: Boolean, val url: () -> String, val pageTitle: () -> String) {
        var media: MediaSession? = null
        var title = ""
        var artist = ""
    }

    private val tabs = HashMap<GeckoSession, Tab>()
    private val tracker = MediaTracker<GeckoSession>()
    private val _playback = MutableStateFlow<MediaPlayback?>(null)
    override val playback: StateFlow<MediaPlayback?> = _playback.asStateFlow()

    fun attach(session: GeckoSession, private: Boolean, url: () -> String, pageTitle: () -> String) {
        tabs[session] = Tab(private, url, pageTitle)
        session.mediaSessionDelegate = this
    }

    /** The tab is gone (closed, or its content process died). */
    fun detach(session: GeckoSession) {
        tabs.remove(session)
        tracker.removed(session)
        publish()
    }

    fun ended(session: GeckoSession) {
        tabs[session]?.media = null
        tracker.removed(session)
        publish()
    }

    override fun play() {
        media()?.play()
    }

    override fun pause() {
        media()?.pause()
    }

    override fun stop() {
        media()?.stop()
    }

    private fun media() = tracker.current?.let { tabs[it]?.media }

    override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
        tabs[session]?.media = mediaSession
        tracker.activated(session)
        publish()
    }

    override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
        session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
        ended(session)
    }

    override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
        val tab = tabs[session] ?: return
        tab.title = meta.title.orEmpty()
        tab.artist = meta.artist.orEmpty()
        publish()
    }

    override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
        tabs[session]?.media = mediaSession
        // Its process must not be the first to go while it plays out of sight.
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
        tracker.played(session)
        publish()
    }

    override fun onPause(session: GeckoSession, mediaSession: MediaSession) = halted(session)

    override fun onStop(session: GeckoSession, mediaSession: MediaSession) = halted(session)

    private fun halted(session: GeckoSession) {
        session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
        tracker.paused(session)
        publish()
    }

    private fun publish() {
        val session = tracker.current
        val tab = session?.let { tabs[it] }
        _playback.value = if (session == null || tab == null) {
            null
        } else {
            MediaPlayback(
                playing = tracker.isPlaying(session),
                title = tab.title.ifEmpty { tab.pageTitle() },
                artist = tab.artist,
                pageUrl = tab.url(),
                private = tab.private,
            )
        }
    }
}
