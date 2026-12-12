package dev.kevin.jrpglauncher

import android.graphics.Color

object Colors {
    val WHITE = Color.parseColor("#FFFFFF")
    val BORDER = Color.parseColor("#D8DBE8")
    val OUTLINE = Color.parseColor("#0A0F33")
    val YELLOW = Color.parseColor("#FFE28A")
    val LIST = Color.parseColor("#C3CBFF")
    val DIM1 = Color.parseColor("#A9B2E6")
    val DIM2 = Color.parseColor("#7F8BC8")
    val DIM3 = Color.parseColor("#5F6AA8")
    val DIVIDER = Color.parseColor("#34449E")
    val BG = Color.parseColor("#010208")
    val DOT = Color.parseColor("#0E1433")
    val GREEN = Color.parseColor("#7BE08A")
    val BLUE = Color.parseColor("#6FB6FF")
    val AMBER = Color.parseColor("#FFD24A")
    val RED = Color.parseColor("#FF5A5F")

    /** Window themes: top gradient, bottom gradient, inner line. */
    data class WinTheme(val name: String, val top: Int, val bottom: Int, val inner: Int)

    val THEMES = listOf(
        WinTheme("Navy", Color.parseColor("#18257A"), Color.parseColor("#070C38"), Color.parseColor("#34449E")),
        WinTheme("Crimson", Color.parseColor("#7A1820"), Color.parseColor("#38070C"), Color.parseColor("#9E3444")),
        WinTheme("Forest", Color.parseColor("#185A2A"), Color.parseColor("#07381A"), Color.parseColor("#349E54")),
        WinTheme("Black", Color.parseColor("#2A2A2A"), Color.parseColor("#0A0A0A"), Color.parseColor("#555555")),
    )

    private val APP_COLORS = mapOf(
        "netflix" to "#FF5A5F",
        "youtube" to "#FF4E45",
        "spotify" to "#1ED760",
        "amazon" to "#00A8E1",
        "plex" to "#E5A00D",
        "jellyfin" to "#AA5CC3",
        "hulu" to "#1CE783",
        "disney" to "#3B8BFF",
        "hbo" to "#7B5CFF",
        "max" to "#7B5CFF",
        "twitch" to "#9146FF",
        "crunchyroll" to "#F47521",
        "peacock" to "#FFC72C",
        "paramount" to "#1F7BFF",
        "apple" to "#E8E8E8",
        "kodi" to "#17B2E7",
        "vending" to "#34A853",
        "settings" to "#E8E8E8",
    )

    fun forApp(pkg: String): Int {
        val p = pkg.lowercase()
        for ((k, v) in APP_COLORS) if (p.contains(k)) return Color.parseColor(v)
        return YELLOW
    }

    /** Linear mix: t=0 gives a, t=1 gives b. */
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
        return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
    }

    fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
}
