package dev.kevin.jrpglauncher

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import org.json.JSONObject

/** The last thing an app played and where it was left off. */
data class Watched(
    val title: String,      // episode / video / song title
    val series: String,     // show, channel or artist ("" if unknown)
    val season: Int?,
    val episode: Int?,
    val posMs: Long,
    val durMs: Long,
    val at: Long,           // wall-clock time it was last seen
)

/**
 * Remembers what each app last played, read from its media session (title, show, position, length).
 * Google TV's own "Continue watching" list is closed to third-party apps, so this is built up while
 * you watch: MediaListener records every session change, plus a snapshot every 30 s during playback.
 */
object WatchLog {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("watch", Context.MODE_PRIVATE)

    private val SE = Regex("""(?i)\bS(?:eason)?\s*(\d{1,2})\s*[,:·|\-]?\s*E(?:p(?:isode)?\.?)?\s*(\d{1,4})\b""")
    private val SEASON = Regex("""(?i)\bSeason\s*(\d{1,2})\b""")
    private val EPISODE = Regex("""(?i)\b(?:Episode|Ep\.?)\s*(\d{1,4})\b""")

    fun get(ctx: Context, pkg: String): Watched? = try {
        prefs(ctx).getString(pkg, null)?.let { s ->
            val j = JSONObject(s)
            Watched(j.getString("title"), j.optString("series"),
                j.optInt("season", -1).takeIf { it >= 0 }, j.optInt("episode", -1).takeIf { it >= 0 },
                j.optLong("pos"), j.optLong("dur"), j.optLong("at"))
        }
    } catch (e: Exception) { null }

    private fun save(ctx: Context, pkg: String, w: Watched) {
        val j = JSONObject().put("title", w.title).put("series", w.series)
            .put("pos", w.posMs).put("dur", w.durMs).put("at", w.at)
        w.season?.let { j.put("season", it) }
        w.episode?.let { j.put("episode", it) }
        prefs(ctx).edit().putString(pkg, j.toString()).apply()
    }

    /** Saves the controller's current item, if it has a title. */
    fun record(ctx: Context, c: MediaController) {
        try {
            val pkg = c.packageName ?: return
            if (pkg == ctx.packageName || pkg == "com.android.bluetooth") return
            val md = c.metadata ?: return
            fun s(key: String) = md.getString(key)?.trim()?.takeIf { it.isNotEmpty() }
            val rawTitle = s(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: s(MediaMetadata.METADATA_KEY_TITLE) ?: return
            val others = listOfNotNull(
                s(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), s(MediaMetadata.METADATA_KEY_ALBUM),
                s(MediaMetadata.METADATA_KEY_ARTIST), s(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                s(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION),
            )
            val all = listOf(rawTitle) + others
            var season: Int? = null; var episode: Int? = null
            for (t in all) {
                SE.find(t)?.let { m -> if (season == null) season = m.groupValues[1].toInt(); if (episode == null) episode = m.groupValues[2].toInt() }
            }
            if (season == null) all.firstNotNullOfOrNull { SEASON.find(it) }?.let { season = it.groupValues[1].toInt() }
            if (episode == null) all.firstNotNullOfOrNull { EPISODE.find(it) }?.let { episode = it.groupValues[1].toInt() }
            // "S2 E5 - The Title" -> "The Title"
            val title = rawTitle.replace(SE, "").replace(EPISODE, "").trim(' ', '-', '·', ':', '|', ',').ifEmpty { rawTitle }
            val series = others.firstOrNull { it != rawTitle && SE.replace(it, "").isNotBlank() }
                ?.let { SE.replace(it, "").trim(' ', '-', '·', ':', '|', ',') }.orEmpty()

            val st = c.playbackState
            var pos = when {
                st == null -> 0L
                st.state == PlaybackState.STATE_PLAYING ->
                    st.position + ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
                else -> st.position
            }.coerceAtLeast(0L)
            val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
            if (dur > 0) pos = pos.coerceAtMost(dur)
            // A stopped session often reports 0: keep the last known spot for the same item.
            val prev = get(ctx, pkg)
            if (pos == 0L && prev != null && prev.title == title) pos = prev.posMs
            save(ctx, pkg, Watched(title, series, season, episode, pos, if (dur > 0) dur else prev?.takeIf { it.title == title }?.durMs ?: 0L,
                System.currentTimeMillis()))
        } catch (e: Exception) { }
    }
}
