package dev.kevin.jrpglauncher

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService

/**
 * Android only lets apps with an enabled notification listener read media sessions. The system keeps
 * this service running, so it also watches every app's session and records what was played and
 * where it was left off (WatchLog), even while the launcher is in the background.
 */
class MediaListener : NotificationListenerService() {
    companion object {
        /** Live media sessions while this service is connected (null when it isn't). Read by Info.nowPlaying(). */
        @Volatile var sessions: List<MediaController>? = null
    }

    private val h = Handler(Looper.getMainLooper())
    private var msm: MediaSessionManager? = null
    private val tracked = HashMap<MediaController, MediaController.Callback>()

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> track(list.orEmpty()) }

    /** Saves the position of anything playing every 30 s, in case the app is closed without pausing. */
    private val snapshot = object : Runnable {
        override fun run() {
            for (c in tracked.keys) if (c.playbackState?.state == PlaybackState.STATE_PLAYING) {
                WatchLog.record(this@MediaListener, c)
                countListening(c)
            }
            h.postDelayed(this, 30_000L)
        }
    }

    private val musicApp = HashMap<String, Boolean>()

    /** Adds 30 s to the playing artist, for music apps only. */
    private fun countListening(c: MediaController) {
        val pkg = c.packageName ?: return
        val music = musicApp.getOrPut(pkg) {
            val cat = try { packageManager.getApplicationInfo(pkg, 0).category } catch (e: Exception) { -1 }
            className(cat, pkg) == "Music"
        }
        if (!music) return
        val md = c.metadata ?: return
        val artist = (md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST))
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return
        Listening.add(this, pkg, artist, 30_000L)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val m = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm = m
            val me = ComponentName(this, MediaListener::class.java)
            m.addOnActiveSessionsChangedListener(sessionsChanged, me, h)
            track(m.getActiveSessions(me))
        } catch (e: Exception) { }
        h.removeCallbacks(snapshot)
        h.postDelayed(snapshot, 30_000L)
    }

    override fun onListenerDisconnected() {
        try { msm?.removeOnActiveSessionsChangedListener(sessionsChanged) } catch (e: Exception) { }
        sessions = null
        h.removeCallbacks(snapshot)
        for ((c, cb) in tracked) c.unregisterCallback(cb)
        tracked.clear()
        super.onListenerDisconnected()
    }

    private fun track(list: List<MediaController>) {
        sessions = list
        val tokens = list.map { it.sessionToken }.toSet()
        tracked.keys.filter { it.sessionToken !in tokens }.forEach { c -> tracked.remove(c)?.let { c.unregisterCallback(it) } }
        for (c in list) {
            if (tracked.keys.any { it.sessionToken == c.sessionToken }) continue
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = WatchLog.record(this@MediaListener, c)
                override fun onPlaybackStateChanged(state: PlaybackState?) = WatchLog.record(this@MediaListener, c)
            }
            c.registerCallback(cb, h)
            tracked[c] = cb
            WatchLog.record(this, c)
        }
    }
}
