package dev.kevin.jrpglauncher

import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.media.tv.TvInputManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class Weather(val line: String, val sun: String)
/** accent = the session's KEY_MEDIA_ACCENT_COLOR if sent; art = the metadata's artwork bitmap if sent. */
data class NowPlaying(val title: String, val artist: String, val app: String, val color: Int, val posMs: Long, val durMs: Long,
                      val pkg: String, val accent: Int?, val art: android.graphics.Bitmap?)
/** kind: "Wi-Fi", "Ethernet" or "Network". online = has validated internet. bars 0..4 for Wi-Fi, else -1. */
data class Net(val kind: String, val connected: Boolean, val online: Boolean, val bars: Int)
/** An HDMI port (or the CEC device plugged into it). */
data class TvIn(val id: String, val label: String)
data class Quest(val start: Long, val allDay: Boolean, val title: String)

/** Live info for the side windows. Every call is defensive: a missing permission just hides that piece. */
class Info(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    companion object {
        // Used only if no location is configured and the IP lookup fails.
        const val DEFAULT_LAT = 32.72
        const val DEFAULT_LON = -117.16
        const val DEFAULT_PLACE = "San Diego"
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000; conn.readTimeout = 15000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "jrpg-launcher")
        try {
            if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }

    // ---------------- Location ----------------
    /** Configured place (configure.ps1), else a cached IP-based guess, else the default. */
    private fun location(): Triple<Double, Double, String> {
        val lat = prefs.getString("lat", null)?.toDoubleOrNull()
        val lon = prefs.getString("lon", null)?.toDoubleOrNull()
        if (lat != null && lon != null) return Triple(lat, lon, prefs.getString("place", null) ?: "Home")
        val age = System.currentTimeMillis() - prefs.getLong("auto_time", 0L)
        if (age < 24 * 3600_000L) {
            val a = prefs.getString("auto_lat", null)?.toDoubleOrNull()
            val o = prefs.getString("auto_lon", null)?.toDoubleOrNull()
            if (a != null && o != null) return Triple(a, o, prefs.getString("auto_place", "Home")!!)
        }
        return try {
            val j = JSONObject(get("https://ipapi.co/json/"))
            val a = j.getDouble("latitude"); val o = j.getDouble("longitude")
            val city = j.optString("city").ifEmpty { "Home" }
            prefs.edit().putString("auto_lat", a.toString()).putString("auto_lon", o.toString())
                .putString("auto_place", city).putLong("auto_time", System.currentTimeMillis()).apply()
            Triple(a, o, city)
        } catch (e: Exception) { Triple(DEFAULT_LAT, DEFAULT_LON, DEFAULT_PLACE) }
    }

    // ---------------- Weather (Open-Meteo, free, no key) ----------------
    @Volatile var weather: Weather? = null
    @Volatile var weatherFailed = false

    /** Returns true on success. */
    fun fetchWeather(): Boolean = try {
        val (lat, lon, place) = location()
        val j = JSONObject(get(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code&daily=sunrise,sunset" +
                "&temperature_unit=fahrenheit&timezone=auto&forecast_days=1"
        ))
        val cur = j.getJSONObject("current")
        val temp = Math.round(cur.getDouble("temperature_2m"))
        val desc = describe(cur.getInt("weather_code"))
        val daily = j.getJSONObject("daily")
        val rise = hm(daily.getJSONArray("sunrise").getString(0))
        val set = hm(daily.getJSONArray("sunset").getString(0))
        weather = Weather("$place · ${temp}°F · $desc", "Sunrise $rise · Sunset $set")
        weatherFailed = false
        true
    } catch (e: Exception) { weatherFailed = true; false }

    private fun hm(iso: String): String = try {
        val d = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).parse(iso)!!
        SimpleDateFormat("h:mm a", Locale.US).format(d)
    } catch (e: Exception) { "--" }

    private fun describe(code: Int) = when (code) {
        0 -> "Clear"
        1, 2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67, in 80..82 -> "Rain"
        in 71..77, 85, 86 -> "Snow"
        in 95..99 -> "Storm"
        else -> "—"
    }

    // ---------------- Calendar (any iCal / .ics link, e.g. Google Calendar's secret address) ----------------
    @Volatile var quests: List<Quest>? = null
    @Volatile var questStatus = ""

    fun calendarLinked() = !prefs.getString("ical", null).isNullOrBlank()

    /** Returns true on success (or when nothing is linked). */
    fun fetchCalendar(): Boolean {
        val url = prefs.getString("ical", null)?.trim()
        if (url.isNullOrEmpty()) { quests = null; questStatus = "Calendar not linked yet"; return true }
        if (quests == null) questStatus = "Loading calendar…"
        return try {
            val fixed = if (url.startsWith("webcal://")) "https://" + url.removePrefix("webcal://") else url
            val now = System.currentTimeMillis()
            quests = Ics.upcoming(get(fixed), now, now + 7 * 24 * 3600_000L).take(3)
            questStatus = "No quests this week"
            true
        } catch (e: Exception) {
            if (quests == null) questStatus = "Couldn't load calendar"
            false
        }
    }

    // ---------------- Network ----------------
    fun network(): Net = try {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val n = cm.activeNetwork
        val caps = n?.let { cm.getNetworkCapabilities(it) }
        if (caps == null) Net("Network", false, false, -1) else {
            val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Net("Ethernet", true, online, -1)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Net("Wi-Fi", true, online, wifiBars())
                else -> Net("Network", true, online, -1)
            }
        }
    } catch (e: Exception) { Net("Network", false, false, -1) }

    private fun wifiBars(): Int = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val info = wm.connectionInfo
        @Suppress("DEPRECATION")
        if (info == null || info.networkId == -1) -1 else WifiManager.calculateSignalLevel(info.rssi, 5)
    } catch (e: Exception) { -1 }

    // ---------------- Audio ----------------
    fun audioOutput(): String = try {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Android 13+: ask where media is actually routed. Older: best guess from connected outputs.
        val types = if (Build.VERSION.SDK_INT >= 33) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            am.getAudioDevicesForAttributes(attrs).map { it.type }.toSet()
        } else am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
        when {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP in types -> "Bluetooth"
            AudioDeviceInfo.TYPE_HDMI_EARC in types -> "Soundbar · eARC"
            AudioDeviceInfo.TYPE_HDMI_ARC in types -> "Soundbar · ARC"
            AudioDeviceInfo.TYPE_USB_DEVICE in types || AudioDeviceInfo.TYPE_USB_HEADSET in types -> "USB audio"
            else -> "TV Speakers"
        }
    } catch (e: Exception) { "TV Speakers" }

    fun volumePercent(): Int = try {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) 0 else am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    } catch (e: Exception) { 0 }

    // ---------------- TV inputs (HDMI ports only) ----------------
    fun inputs(): List<TvIn> = try {
        val tim = ctx.getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager
        val list = tim.tvInputList.filter { !it.isHidden(ctx) }
        val all = list.filter { it.isPassthroughInput && it.type == android.media.tv.TvInputInfo.TYPE_HDMI }
        fun name(i: android.media.tv.TvInputInfo) = (i.loadCustomLabel(ctx) ?: i.loadLabel(ctx)).toString()
        val byId = all.associateBy { it.id }
        val parents = all.mapNotNull { it.parentId }.toSet()
        // An HDMI port with a CEC device shows as "HDMI 1 · PlayStation 5" instead of two entries.
        all.filter { it.id !in parents }.map { i ->
            val p = i.parentId?.let { byId[it] }
            TvIn(i.id, if (p != null) "${name(p)} · ${name(i)}" else name(i))
        }
    } catch (e: Exception) { emptyList() }

    // ---------------- Play history (Android usage stats; access granted by install.ps1) ----------------
    /** Total foreground time and last use for one app, counted however it was opened. */
    data class Usage(val totalMs: Long, val lastUsed: Long)

    @Volatile var usage: Map<String, Usage> = emptyMap()
    @Volatile var usageAllowed = false

    /** Reads the last year of usage. Safe to call off the main thread. */
    fun fetchUsage() {
        try {
            val ops = ctx.getSystemService(android.app.AppOpsManager::class.java)
            @Suppress("DEPRECATION")
            usageAllowed = ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), ctx.packageName) == android.app.AppOpsManager.MODE_ALLOWED
            if (!usageAllowed) return
            val usm = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            usage = usm.queryAndAggregateUsageStats(now - 365L * 24 * 3600_000L, now)
                .mapValues { (_, s) -> Usage(s.totalTimeInForeground, s.lastTimeUsed) }
        } catch (e: Exception) { usageAllowed = false }
    }

    // ---------------- Now playing (needs notification-listener access, granted by install.ps1) ----------------
    fun nowPlaying(): NowPlaying? = try {
        // MediaListener keeps the live session list (and records history in the background);
        // ask the system directly only if that service isn't connected.
        val sessions = MediaListener.sessions ?: (ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
            .getActiveSessions(ComponentName(ctx, MediaListener::class.java))
        val c = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (c == null) null else {
            val md = c.metadata
            val st = c.playbackState!!
            val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown"
            val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
            val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val elapsed = SystemClock.elapsedRealtime() - st.lastPositionUpdateTime
            val pos = (st.position + (elapsed * st.playbackSpeed).toLong()).coerceAtLeast(0)
            val label = try {
                val ai = ctx.packageManager.getApplicationInfo(c.packageName, 0)
                ctx.packageManager.getApplicationLabel(ai).toString()
            } catch (e: Exception) { c.packageName }
            val art = md?.let { m ->
                listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                    .firstNotNullOfOrNull { m.getBitmap(it) }
            }
            NowPlaying(title, artist, label, Colors.forApp(c.packageName), pos, dur, c.packageName, WatchLog.accent(md), art)
        }
    } catch (e: Exception) { null }
}

/** Minimal iCalendar reader: one-off events plus simple DAILY/WEEKLY/MONTHLY/YEARLY repeats. */
object Ics {
    private class Raw(val props: Map<String, Pair<String, String>>, val exdates: List<Long>)

    fun upcoming(text: String, now: Long, to: Long): List<Quest> {
        val lines = mutableListOf<String>()
        for (l in text.split("\r\n", "\n")) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && lines.isNotEmpty()) lines[lines.size - 1] += l.substring(1)
            else lines.add(l)
        }
        val raws = mutableListOf<Raw>()
        var props: MutableMap<String, Pair<String, String>>? = null
        var ex = mutableListOf<Long>()
        for (l in lines) {
            when {
                l == "BEGIN:VEVENT" -> { props = mutableMapOf(); ex = mutableListOf() }
                l == "END:VEVENT" -> { props?.let { raws.add(Raw(it, ex)) }; props = null }
                props != null -> {
                    val c = l.indexOf(':'); if (c < 0) continue
                    val head = l.substring(0, c); val v = l.substring(c + 1)
                    val name = head.substringBefore(';').uppercase()
                    val params = head.substringAfter(';', "")
                    if (name == "EXDATE") v.split(',').forEach { d -> date(params, d)?.let { ex.add(it.first) } }
                    else if (name !in props!!) props!![name] = params to v
                }
            }
        }
        // Moved/edited single instances of a repeating event replace the original time.
        val overridden = raws.mapNotNull { r ->
            val uid = r.props["UID"]?.second ?: return@mapNotNull null
            val rid = r.props["RECURRENCE-ID"] ?: return@mapNotNull null
            date(rid.first, rid.second)?.let { uid to it.first }
        }.toSet()

        val dayStart = Calendar.getInstance().apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val out = mutableListOf<Quest>()
        for (r in raws) {
            if (r.props["STATUS"]?.second.equals("CANCELLED", true)) continue
            val ds = r.props["DTSTART"] ?: continue
            val (start, allDay) = date(ds.first, ds.second) ?: continue
            val title = unescape(r.props["SUMMARY"]?.second ?: "(untitled)")
            val uid = r.props["UID"]?.second
            fun keep(t: Long) = if (allDay) t in dayStart until to else t in (now - 30 * 60_000L) until to
            val rule = r.props["RRULE"]?.second
            val times = if (rule == null || r.props.containsKey("RECURRENCE-ID")) listOf(start)
                else expand(rule, start, tzOf(ds.first), to)
            for (t in times) {
                if (!keep(t) || t in r.exdates) continue
                if (rule != null && uid != null && (uid to t) in overridden) continue
                out.add(Quest(t, allDay, title))
            }
        }
        return out.sortedBy { it.start }
    }

    private fun unescape(s: String) = s.replace("\\n", " ").replace("\\N", " ")
        .replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private fun tzOf(params: String): TimeZone {
        val id = params.split(';').firstOrNull { it.startsWith("TZID=", true) }?.substringAfter('=')?.trim('"')
        return if (id != null && id in TimeZone.getAvailableIDs()) TimeZone.getTimeZone(id) else TimeZone.getDefault()
    }

    /** (millis, allDay) */
    private fun date(params: String, v: String): Pair<Long, Boolean>? = try {
        val s = v.trim()
        if (params.contains("VALUE=DATE", true) && !params.contains("VALUE=DATE-TIME", true) || s.length == 8) {
            val f = SimpleDateFormat("yyyyMMdd", Locale.US); f.timeZone = TimeZone.getDefault()
            f.parse(s.take(8))!!.time to true
        } else {
            val f = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
            f.timeZone = if (s.endsWith("Z")) TimeZone.getTimeZone("UTC") else tzOf(params)
            f.parse(s.removeSuffix("Z").take(15))!!.time to false
        }
    } catch (e: Exception) { null }

    private val DAYS = mapOf("SU" to Calendar.SUNDAY, "MO" to Calendar.MONDAY, "TU" to Calendar.TUESDAY,
        "WE" to Calendar.WEDNESDAY, "TH" to Calendar.THURSDAY, "FR" to Calendar.FRIDAY, "SA" to Calendar.SATURDAY)

    private fun expand(rule: String, start: Long, tz: TimeZone, to: Long): List<Long> {
        val p = rule.split(';').associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "") }
        val freq = p["FREQ"] ?: return listOf(start)
        val interval = p["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = p["COUNT"]?.toIntOrNull()
        val until = p["UNTIL"]?.let { date(if (it.length == 8) "VALUE=DATE" else "", it)?.first } ?: Long.MAX_VALUE
        val byDay = p["BYDAY"]?.split(',')?.mapNotNull { DAYS[it.takeLast(2)] }?.toSet().orEmpty()
        val out = mutableListOf<Long>()
        val cal = Calendar.getInstance(tz).apply { timeInMillis = start }
        var n = 0
        var guard = 0
        if (freq == "WEEKLY" && byDay.isNotEmpty()) {
            val week0 = Calendar.getInstance(tz).apply {
                timeInMillis = start; firstDayOfWeek = Calendar.MONDAY
                set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            }.timeInMillis
            while (guard++ < 40000) {
                val t = cal.timeInMillis
                if (t > to || t > until || (count != null && n >= count)) break
                // +12h so a daylight-saving hour never drops a week.
                val weeks = ((t - week0 + 12 * 3600_000L) / (7 * 24 * 3600_000L)).toInt()
                if (cal.get(Calendar.DAY_OF_WEEK) in byDay && weeks % interval == 0) { out.add(t); n++ }
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
        } else {
            val field = when (freq) {
                "DAILY" -> Calendar.DAY_OF_MONTH; "WEEKLY" -> Calendar.WEEK_OF_YEAR
                "MONTHLY" -> Calendar.MONTH; "YEARLY" -> Calendar.YEAR; else -> return listOf(start)
            }
            while (guard++ < 40000) {
                val t = cal.timeInMillis
                if (t > to || t > until || (count != null && n >= count)) break
                out.add(t); n++
                cal.add(field, interval)
            }
        }
        return out
    }
}
