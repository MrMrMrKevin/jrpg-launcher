package dev.kevin.jrpglauncher

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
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

    /** Internal ids like "spotify:album:4w5y…" or URLs. */
    private val INTERNAL_ID = Regex("""^([\w.-]+:){2,}\S*$|^https?://\S+$""")

    private val KNOWN = setOf(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
        MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        MediaMetadata.METADATA_KEY_MEDIA_ID, MediaMetadata.METADATA_KEY_MEDIA_URI)

    /** Text values in a Bundle (skips ids and URLs). */
    private fun bundleTexts(b: Bundle): List<String> = try {
        b.keySet().mapNotNull { k ->
            @Suppress("DEPRECATION")
            val v = b.get(k)
            if (v is CharSequence && !k.contains("id", true) && !k.contains("uri", true) && !k.contains("url", true))
                "${v}" else null
        }
    } catch (e: Exception) { emptyList() }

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
            // Apps put the show name / season / episode in different places: standard metadata keys,
            // the description, extra metadata keys, the session queue title or the current queue item.
            val desc = md.description
            val item = c.queue?.let { q -> q.firstOrNull { it.queueId == c.playbackState?.activeQueueItemId } }?.description
            val extras = listOfNotNull(c.extras, desc?.extras, item?.extras).flatMap { bundleTexts(it) }
            val metaExtras = md.keySet().filter { it !in KNOWN }.mapNotNull { k -> md.getText(k)?.toString() }
            val others = (listOfNotNull(
                s(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), s(MediaMetadata.METADATA_KEY_ALBUM),
                s(MediaMetadata.METADATA_KEY_ARTIST), s(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                s(MediaMetadata.METADATA_KEY_AUTHOR), s(MediaMetadata.METADATA_KEY_WRITER),
                s(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION),
                desc?.subtitle?.toString(), desc?.description?.toString(),
                c.queueTitle?.toString(), item?.title?.toString(), item?.subtitle?.toString(), item?.description?.toString(),
            ) + metaExtras + extras).map { it.trim() }.filter { it.isNotEmpty() && it.length < 200 && !INTERNAL_ID.matches(it) }.distinct()
            Log.i("JrpgWatch", "$pkg title=$rawTitle others=$others keys=${md.keySet().joinToString()} " +
                "track=${md.getLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER)} disc=${md.getLong(MediaMetadata.METADATA_KEY_DISC_NUMBER)}")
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

/**
 * Listening time per artist for music apps, counted by MediaListener in 30 s steps while music plays
 * (music apps don't share their history, so it builds up from the day this was installed).
 */
object Listening {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("listen", Context.MODE_PRIVATE)

    private fun load(ctx: Context, pkg: String): JSONObject = try {
        JSONObject(prefs(ctx).getString(pkg, null) ?: "{}")
    } catch (e: Exception) { JSONObject() }

    fun add(ctx: Context, pkg: String, artist: String, ms: Long) {
        val j = load(ctx, pkg)
        if (!j.has("since")) j.put("since", System.currentTimeMillis())
        val a = j.optJSONObject("artists") ?: JSONObject().also { j.put("artists", it) }
        a.put(artist, a.optLong(artist) + ms)
        // Keep the file small: drop the quietest artists past 300.
        if (a.length() > 300) {
            val keep = a.keys().asSequence().map { it to a.optLong(it) }.sortedByDescending { it.second }.take(250).toList()
            val b = JSONObject(); keep.forEach { (k, v) -> b.put(k, v) }; j.put("artists", b)
        }
        prefs(ctx).edit().putString(pkg, j.toString()).apply()
    }

    /** Top artists by listening time, most first. */
    fun top(ctx: Context, pkg: String, n: Int): List<Pair<String, Long>> {
        val a = load(ctx, pkg).optJSONObject("artists") ?: return emptyList()
        return a.keys().asSequence().map { it to a.optLong(it) }.sortedByDescending { it.second }.take(n).toList()
    }

    fun since(ctx: Context, pkg: String): Long = load(ctx, pkg).optLong("since")
}
