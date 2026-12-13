package dev.kevin.jrpglauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Turn on to dump every media session to Logcat (tag JRPG) whenever it changes. */
const val DEBUG = false

/** The last thing an app played, as its media session described it. */
data class Watched(
    val title: String,      // DISPLAY_TITLE ?: TITLE
    val subtitle: String,   // DISPLAY_SUBTITLE ?: ARTIST ?: ALBUM ("" if none, or if it just repeats the title)
    val posMs: Long,
    val durMs: Long,        // 0 = unknown (e.g. live streams)
    val at: Long,           // wall-clock time it was last updated
    val accent: Int?,       // androidx.car.app.mediaextensions.KEY_MEDIA_ACCENT_COLOR
)

/**
 * Remembers what each app last played. Google TV's Continue Watching isn't readable by third-party
 * apps, so MediaListener feeds every media-session change in here, even while the launcher is hidden.
 */
object WatchLog {
    private const val ACCENT_KEY = "androidx.car.app.mediaextensions.KEY_MEDIA_ACCENT_COLOR"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("watch", Context.MODE_PRIVATE)
    private val io = Executors.newSingleThreadExecutor()
    /** Last title we saved artwork for, per package (so artwork is only saved once per item). */
    private val artFor = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun get(ctx: Context, pkg: String): Watched? = try {
        prefs(ctx).getString(pkg, null)?.let { s ->
            val j = JSONObject(s)
            Watched(j.getString("title"), j.optString("subtitle", j.optString("series")),
                j.optLong("pos"), j.optLong("dur"), j.optLong("at"),
                if (j.has("accent")) j.getInt("accent") else null)
        }
    } catch (e: Exception) { null }

    private fun save(ctx: Context, pkg: String, w: Watched) {
        val j = JSONObject().put("title", w.title).put("subtitle", w.subtitle)
            .put("pos", w.posMs).put("dur", w.durMs).put("at", w.at)
        w.accent?.let { j.put("accent", it) }
        prefs(ctx).edit().putString(pkg, j.toString()).apply()
    }

    /** Every app's last played item. */
    fun all(ctx: Context): List<Pair<String, Watched>> =
        prefs(ctx).all.keys.mapNotNull { pkg -> get(ctx, pkg)?.let { pkg to it } }

    fun artFile(ctx: Context, pkg: String) = File(File(ctx.filesDir, "art"), "$pkg.png")

    /** Accent color from live metadata, if the app sends one. */
    fun accent(md: MediaMetadata?): Int? =
        if (md != null && md.containsKey(ACCENT_KEY)) md.getLong(ACCENT_KEY).toInt() else null

    /** Saves the controller's current item, if it has a title. */
    fun record(ctx: Context, c: MediaController) {
        try {
            val pkg = c.packageName ?: return
            if (pkg == ctx.packageName || pkg == "com.android.bluetooth") return
            if (DEBUG) MediaDebug.dump(c)
            val md = c.metadata ?: return
            fun s(key: String) = md.getText(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val title = s(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: s(MediaMetadata.METADATA_KEY_TITLE) ?: return
            val subtitle = listOfNotNull(s(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), s(MediaMetadata.METADATA_KEY_ARTIST),
                s(MediaMetadata.METADATA_KEY_ALBUM)).firstOrNull { it != title }.orEmpty()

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
            val prev = get(ctx, pkg)?.takeIf { it.title == title }
            if (pos == 0L && prev != null) pos = prev.posMs
            save(ctx, pkg, Watched(title, subtitle, pos, if (dur > 0) dur else prev?.durMs ?: 0L,
                System.currentTimeMillis(), accent(md) ?: prev?.accent))
            saveArt(ctx, pkg, title, md)
        } catch (e: Exception) { }
    }

    /** Artwork: the bitmap in the metadata, else downloaded from its URI; 200 px wide PNG in app storage. */
    private fun saveArt(ctx: Context, pkg: String, title: String, md: MediaMetadata) {
        if (artFor[pkg] == title) return
        val bmp = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            .firstNotNullOfOrNull { md.getBitmap(it) }
        val uri = listOf(MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .firstNotNullOfOrNull { md.getString(it)?.takeIf { u -> u.isNotBlank() } }
        if (bmp == null && uri == null) return
        artFor[pkg] = title
        // Copy now: the session may recycle its bitmap later.
        val copy = bmp?.let { scale(it) }
        val app = ctx.applicationContext
        io.execute {
            try {
                val out = copy ?: load(app, uri!!)?.let { scale(it) } ?: run { artFor.remove(pkg); return@execute }
                val f = artFile(app, pkg)
                f.parentFile?.mkdirs()
                val tmp = File(f.path + ".tmp")
                tmp.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                tmp.renameTo(f)
            } catch (e: Throwable) { artFor.remove(pkg) }
        }
    }

    private fun scale(b: Bitmap): Bitmap {
        val w = 200
        val h = maxOf(1, b.height * w / maxOf(1, b.width))
        return Bitmap.createScaledBitmap(b, w, h, true)
    }

    private fun load(ctx: Context, uri: String): Bitmap? = try {
        val u = Uri.parse(uri)
        when (u.scheme) {
            "http", "https" -> {
                val conn = URL(uri).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 10000
                try { conn.inputStream.use { BitmapFactory.decodeStream(it) } } finally { conn.disconnect() }
            }
            "content", "android.resource", "file" -> ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) }
            else -> null
        }
    } catch (e: Throwable) { null }

    private val SE = Regex("""(?i)\bS(?:eason)?\s*0*(\d{1,2})\s*[,:·|\-]?\s*E(?:p(?:isode)?\.?)?\s*0*(\d{1,4})\b""")
    private val EPISODE = Regex("""(?i)\b(?:Episode|Ep\.?)\s*0*(\d{1,4})\b""")

    /**
     * Finds "S1 E3", "S01E03", "Season 1 Episode 3" (or just "Episode 3") in the text.
     * Returns ("S1 · E3" or "E3", the text with that part removed), or null if there's none.
     */
    fun episodeTag(text: String): Pair<String, String>? {
        val m = SE.find(text)
        if (m != null) return "S${m.groupValues[1]} · E${m.groupValues[2]}" to clean(text.removeRange(m.range))
        val e = EPISODE.find(text) ?: return null
        return "E${e.groupValues[1]}" to clean(text.removeRange(e.range))
    }

    private fun clean(s: String) = s.trim(' ', '-', '·', ':', '|', ',').replace(Regex("\\s{2,}"), " ")
}

/** Debug helper (DEBUG flag): every metadata key/value and queue item, logged when it changes. */
object MediaDebug {
    private val last = HashMap<String, String>()
    private val LONG_KEYS = setOf(MediaMetadata.METADATA_KEY_DURATION, MediaMetadata.METADATA_KEY_YEAR,
        MediaMetadata.METADATA_KEY_TRACK_NUMBER, MediaMetadata.METADATA_KEY_NUM_TRACKS,
        MediaMetadata.METADATA_KEY_DISC_NUMBER, MediaMetadata.METADATA_KEY_BT_FOLDER_TYPE,
        "android.media.metadata.ADVERTISEMENT", "android.media.metadata.DOWNLOAD_STATUS")
    private val BITMAP_KEYS = setOf(MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_ALBUM_ART,
        MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    private val RATING_KEYS = setOf(MediaMetadata.METADATA_KEY_RATING, MediaMetadata.METADATA_KEY_USER_RATING)

    private fun bundle(b: Bundle?): String = if (b == null) "null" else try {
        b.keySet().joinToString(", ", "{", "}") { k ->
            @Suppress("DEPRECATION") val v = b.get(k)
            "$k=${if (v is Bundle) bundle(v) else v}"
        }
    } catch (e: Exception) { "{unreadable: $e}" }

    fun dump(c: MediaController) {
        try {
            val sb = StringBuilder()
            val md = c.metadata
            sb.append("session ${c.packageName} state=${c.playbackState?.state} pos=${c.playbackState?.position}\n")
            sb.append("  extras=${bundle(c.extras)}\n")
            if (md == null) sb.append("  metadata=null\n") else {
                sb.append("  metadata (${md.size()} keys):\n")
                for (k in md.keySet().sorted()) {
                    val v: Any? = when {
                        k in LONG_KEYS -> md.getLong(k)
                        k in BITMAP_KEYS -> md.getBitmap(k)?.let { "Bitmap ${it.width}x${it.height}" }
                        k in RATING_KEYS -> md.getRating(k)
                        else -> md.getText(k) ?: md.getLong(k)
                    }
                    sb.append("    $k = $v\n")
                }
                val d = md.description
                sb.append("  description: title=${d.title} subtitle=${d.subtitle} description=${d.description} " +
                    "mediaId=${d.mediaId} iconUri=${d.iconUri} extras=${bundle(d.extras)}\n")
            }
            val q = c.queue
            sb.append("  queueTitle=${c.queueTitle} queue=${q?.size ?: "null"} active=${c.playbackState?.activeQueueItemId}\n")
            q?.forEach { item ->
                val d = item.description
                sb.append("    [${item.queueId}] title=${d.title} subtitle=${d.subtitle} description=${d.description} " +
                    "mediaId=${d.mediaId} extras=${bundle(d.extras)}\n")
            }
            val dump = sb.toString()
            val key = c.sessionToken.toString()
            val sig = dump.substringAfter('\n')   // ignore position-only changes
            if (last[key] == sig) return
            last[key] = sig
            dump.trimEnd().lines().forEach { Log.i("JRPG", it) }
        } catch (e: Exception) { Log.w("JRPG", "couldn't dump ${c.packageName}: $e") }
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
