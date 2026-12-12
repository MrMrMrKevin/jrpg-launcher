package dev.kevin.jrpglauncher

import android.content.ComponentName
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

data class Weather(val line: String, val sun: String)
data class NowPlaying(val title: String, val artist: String, val app: String, val color: Int, val posMs: Long, val durMs: Long)

/** Live info for the side windows. Every call is defensive: a missing permission just hides that piece. */
class Info(private val ctx: Context) {

    // ---- Weather (Open-Meteo, free, no key). Edit LAT/LON/PLACE for your home. ----
    companion object {
        const val LAT = 32.72
        const val LON = -117.16
        const val PLACE = "San Diego"
    }

    @Volatile var weather: Weather? = null

    fun fetchWeather() {
        try {
            val url = URL(
                "https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON" +
                    "&current=temperature_2m,weather_code&daily=sunrise,sunset" +
                    "&temperature_unit=fahrenheit&timezone=auto&forecast_days=1"
            )
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 8000; conn.readTimeout = 8000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val j = JSONObject(body)
            val cur = j.getJSONObject("current")
            val temp = Math.round(cur.getDouble("temperature_2m"))
            val desc = describe(cur.getInt("weather_code"))
            val daily = j.getJSONObject("daily")
            val rise = hm(daily.getJSONArray("sunrise").getString(0))
            val set = hm(daily.getJSONArray("sunset").getString(0))
            weather = Weather("$PLACE · ${temp}°F · $desc", "Sunrise $rise · Sunset $set")
        } catch (e: Exception) { /* keep last value */ }
    }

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

    // ---- Wi-Fi: returns 0..4 bars, or -1 if not on Wi-Fi ----
    fun wifiBars(): Int = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val info = wm.connectionInfo
        @Suppress("DEPRECATION")
        if (info == null || info.networkId == -1) -1 else WifiManager.calculateSignalLevel(info.rssi, 5)
    } catch (e: Exception) { -1 }

    // ---- Audio output (best guess from connected outputs) ----
    fun audioOutput(): String = try {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val types = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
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

    // ---- Now playing (needs notification-listener access, granted by install.ps1) ----
    fun nowPlaying(): NowPlaying? = try {
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val sessions = msm.getActiveSessions(ComponentName(ctx, MediaListener::class.java))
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
            NowPlaying(title, artist, label, Colors.forApp(c.packageName), pos, dur)
        }
    } catch (e: Exception) { null }
}
