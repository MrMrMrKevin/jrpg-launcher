package dev.kevin.jrpglauncher

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Mode { BOOT, HOME, MOVE, APP_MENU, QUICK }

/** Draws every screen on a 1280x720 design canvas, scaled to the real screen. */
class LauncherView(ctx: Context, private val repo: AppRepo, private val info: Info) : View(ctx) {
    private val d = Draw(ctx)

    var mode = Mode.BOOT
    var sel = 0
    var menuSel = 0
    var nowPlaying: NowPlaying? = null
    var wifiBars = -1
    var audio = "TV Speakers"
    var toast: String? = null
    var toastUntil = 0L

    val appMenu = listOf("Move", "Hide", "Cancel")
    val quickItems = listOf("Window color", "Show hidden apps", "TV settings", "Close")

    private val timeFmt = SimpleDateFormat("h:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("EEE · MMM d", Locale.US)
    private val tips = listOf(
        "Hold OK on an app to move or hide it.",
        "Press BACK for quick settings.",
        "Change window colors in quick settings.",
        "The screensaver starts after the TV is idle.",
    )

    init { isFocusable = false }

    fun showToast(s: String) { toast = s; toastUntil = SystemClock.uptimeMillis() + 2500 }

    private val bob: Boolean get() = (SystemClock.uptimeMillis() / 400) % 2 == 0L
    private val theme get() = Colors.THEMES[repo.theme % Colors.THEMES.size]

    override fun onDraw(c: Canvas) {
        val s = minOf(width / 1280f, height / 720f)
        c.save()
        c.translate((width - 1280 * s) / 2, (height - 720 * s) / 2)
        c.scale(s, s)
        d.background(c, 1280f, 720f)
        if (mode == Mode.BOOT) drawBoot(c) else {
            drawHome(c)
            if (mode == Mode.APP_MENU) drawAppMenu(c)
            if (mode == Mode.QUICK) drawQuick(c)
            val t = toast
            if (t != null) {
                if (SystemClock.uptimeMillis() < toastUntil) drawToast(c, t) else toast = null
            }
        }
        c.restore()
    }

    // ---------------- Boot title card ----------------
    private fun drawBoot(c: Canvas) {
        d.txt(c, "LIVING ROOM", 640f, 330f, 56f, Colors.WHITE, true, 1, theme.top)
        d.txt(c, "— Kevin's TV —", 640f, 390f, 24f, Colors.DIM1, false, 1)
        if ((SystemClock.uptimeMillis() / 600) % 2 == 0L)
            d.txt(c, "PRESS OK", 640f, 490f, 18f, Colors.YELLOW, true, 1)
        d.txt(c, "Loading save data…", 640f, 680f, 16f, Colors.DIM3, false, 1)
    }

    // ---------------- Home ----------------
    private fun drawHome(c: Canvas) {
        val th = theme
        val apps = repo.apps

        // Header
        d.window(c, 36f, 32f, 576f, 80f, th)
        d.txt(c, if (mode == Mode.MOVE) "MOVING" else "APPS", 56f, 63f, 13f,
            if (mode == Mode.MOVE) Colors.YELLOW else Colors.WHITE, true)
        if (apps.isNotEmpty()) d.txt(c, "${sel + 1} / ${apps.size}", 556f, 63f, 13f, Colors.YELLOW, true, 2)

        // Wheel
        d.window(c, 36f, 96f, 576f, 648f, th)
        drawWheel(c, apps)

        // Right column
        val L = 600f; val R = 1244f
        drawClock(c, L, R, th)
        drawStatus(c, L, R, th, apps.getOrNull(sel))
        drawSystem(c, L, R, th)
        drawQuest(c, L, R, th)

        // Help bar
        d.window(c, 36f, 664f, 1244f, 704f, th)
        val help = when (mode) {
            Mode.MOVE -> "▲▼ Move app      OK / BACK Done"
            else -> "▲▼ Choose      OK Open      Hold OK Move / Hide      BACK Quick settings"
        }
        d.txt(c, help, 640f, 691f, 17f, Colors.WHITE, false, 1)
    }

    private fun drawWheel(c: Canvas, apps: List<AppEntry>) {
        if (apps.isEmpty()) {
            d.txt(c, "No apps found", 306f, 380f, 20f, Colors.DIM1, true, 1); return
        }
        val sizes = mapOf(-3 to 16f, -2 to 20f, -1 to 24f, 0 to 34f, 1 to 24f, 2 to 20f, 3 to 16f)
        val colors = mapOf(1 to Colors.DIM1, 2 to Colors.DIM2, 3 to Colors.DIM3)
        val gaps = 14f
        // Vertical layout around center
        val heights = (-3..3).map { (sizes[it]!! + if (it == 0) 28f else 0f) }
        val total = heights.sum() + gaps * 6
        var y = 372f - total / 2
        val wrap = apps.size > 7
        for ((k, off) in (-3..3).withIndex()) {
            val h = heights[k]
            val idx = if (wrap) ((sel + off) % apps.size + apps.size) % apps.size else sel + off
            if (idx in apps.indices && (wrap || true)) {
                val a = apps[idx]
                val size = sizes[off]!!
                val label = a.label.uppercase()
                if (off == 0) {
                    val tint = if (mode == Mode.MOVE) Colors.YELLOW else a.color
                    d.rect(c, 56f, y, 556f, y + h, Colors.withAlpha(tint, 32), 6f)
                    var fs = size
                    while (fs > 14f && d.measure(label, fs, true) > 400f) fs -= 2f
                    val w = d.txt(c, label, 94f, y + h / 2 + fs / 2, fs, a.color, true, 0, Colors.OUTLINE)
                    val handX = 94f + w + 14f + if (bob) 0f else 6f
                    d.hand(c, handX, y + h / 2 - 14f, 2f, flip = true)
                } else {
                    d.txt(c, label, 94f, y + h / 2 + size / 2, size, colors[kotlin.math.abs(off)]!!, true, maxW = 440f)
                }
            }
            y += h + gaps
        }
    }

    private fun drawClock(c: Canvas, L: Float, R: Float, th: Colors.WinTheme) {
        d.window(c, L, 32f, R, 166f, th)
        val w = info.weather
        d.txt(c, w?.line ?: "${Info.PLACE} · weather loading…", L + 20, 62f, 18f, Colors.DIM1, maxW = 400f)
        d.txt(c, w?.sun ?: "", L + 20, 88f, 16f, Colors.DIM1)
        val now = Date()
        d.txt(c, timeFmt.format(now), R - 20, 66f, 28f, Colors.YELLOW, true, 2)
        d.txt(c, dateFmt.format(now), R - 20, 92f, 16f, Colors.WHITE, false, 2)
        d.line(c, L + 16, 104f, R - 16, th.inner)
        val np = nowPlaying
        if (np != null) {
            d.txt(c, "♪ Now playing", L + 20, 128f, 15f, Colors.YELLOW)
            d.txt(c, if (np.artist.isNotEmpty()) "${np.title} — ${np.artist}" else np.title,
                L + 140, 128f, 15f, Colors.WHITE, maxW = R - L - 260)
            d.txt(c, np.app, R - 20, 128f, 15f, Colors.DIM1, false, 2, maxW = 110f)
            d.txt(c, mmss(np.posMs), L + 20, 152f, 10f, Colors.DIM1, true)
            d.txt(c, if (np.durMs > 0) mmss(np.durMs) else "--:--", R - 20, 152f, 10f, Colors.DIM1, true, 2)
            val frac = if (np.durMs > 0) np.posMs.toFloat() / np.durMs else 0f
            d.bar(c, L + 80, 141f, R - 80, frac, np.color)
        } else {
            d.txt(c, "♪ All is quiet…", L + 20, 128f, 15f, Colors.DIM2)
            d.txt(c, "No music playing", R - 20, 128f, 15f, Colors.DIM3, false, 2)
            d.txt(c, "-:--", L + 20, 152f, 10f, Colors.DIM3, true)
            d.txt(c, "-:--", R - 20, 152f, 10f, Colors.DIM3, true, 2)
            d.bar(c, L + 80, 141f, R - 80, 0f, Colors.DIM3, Colors.DIM3)
        }
    }

    private fun drawStatus(c: Canvas, L: Float, R: Float, th: Colors.WinTheme, a: AppEntry?) {
        val border = a?.color ?: Colors.BORDER
        d.window(c, L, 180f, R, 330f, th, border)
        d.txt(c, "STATUS", L + 20, 204f, 11f, Colors.DIM2, true)
        if (a == null) return
        d.portrait(c, L + 20, 216f, 56f, a.color)
        d.txt(c, a.label, L + 92, 240f, 24f, a.color, maxW = R - L - 120)
        val n = repo.opens(a.pkg)
        d.txt(c, if (n == 0) "Not opened from here yet" else "Opened $n time${if (n == 1) "" else "s"}",
            L + 92, 264f, 15f, Colors.DIM1)
        val last = repo.lastOpened(a.pkg)
        d.txt(c, if (last == 0L) "Last opened: —" else "Last opened ${ago(last)}", L + 92, 286f, 15f, Colors.DIM1)
        d.line(c, L + 16, 298f, R - 16, th.inner)
        d.txt(c, "▸ OK to open", L + 20, 320f, 15f, Colors.YELLOW)
    }

    private fun drawSystem(c: Canvas, L: Float, R: Float, th: Colors.WinTheme) {
        d.window(c, L, 344f, R, 446f, th)
        d.txt(c, "SYSTEM", L + 20, 368f, 11f, Colors.DIM2, true)
        d.txt(c, "Wi-Fi", L + 20, 398f, 16f, Colors.WHITE)
        val wifiText = when (wifiBars) { -1 -> "Wired / off"; 4 -> "Strong"; 3 -> "Good"; 2 -> "Fair"; else -> "Weak" }
        val wifiColor = when (wifiBars) { 4, 3 -> Colors.GREEN; 2 -> Colors.AMBER; -1 -> Colors.DIM3; else -> Colors.RED }
        d.bar(c, L + 120, 386f, R - 150, if (wifiBars < 0) 0f else (wifiBars + 1) / 5f, wifiColor)
        d.txt(c, wifiText, R - 20, 398f, 16f, Colors.WHITE, false, 2)
        d.txt(c, "Audio", L + 20, 430f, 16f, Colors.WHITE)
        val speakers = audio == "TV Speakers"
        d.bar(c, L + 120, 418f, R - 150, if (speakers) info.volumePercent() / 100f else 1f, Colors.BLUE)
        d.txt(c, audio, R - 20, 430f, 16f, Colors.WHITE, false, 2, maxW = 130f)
    }

    private fun drawQuest(c: Canvas, L: Float, R: Float, th: Colors.WinTheme) {
        d.window(c, L, 460f, R, 648f, th)
        d.txt(c, "QUEST LOG", L + 20, 484f, 11f, Colors.DIM2, true)
        d.txt(c, "▸ Calendar not linked yet", L + 20, 514f, 16f, Colors.DIM1)
        val tip = tips[((System.currentTimeMillis() / 60000) % tips.size).toInt()]
        d.line(c, L + 16, 590f, R - 16, th.inner)
        d.txt(c, "TIP", L + 20, 620f, 10f, Colors.YELLOW, true)
        d.txt(c, tip, L + 64, 622f, 16f, Colors.WHITE, maxW = R - L - 90)
    }

    // ---------------- Overlays ----------------
    private fun dim(c: Canvas) = d.rect(c, 0f, 0f, 1280f, 720f, Colors.withAlpha(Colors.BG, 150))

    private fun drawAppMenu(c: Canvas) {
        val a = repo.apps.getOrNull(sel) ?: return
        dim(c)
        val l = 440f; val r = 840f; val t = 250f
        d.window(c, l, t, r, t + 56, theme)
        d.txt(c, a.label.uppercase(), l + 20, t + 36, 14f, a.color, true, maxW = 360f)
        d.window(c, l, t + 70, r, t + 70 + 40 + appMenu.size * 44f, theme)
        drawOptions(c, appMenu, l, t + 90, r) { null }
    }

    private fun drawQuick(c: Canvas) {
        dim(c)
        val l = 360f; val r = 920f; val t = 190f
        d.window(c, l, t, r, t + 50, theme)
        d.txt(c, "QUICK SETTINGS", l + 20, t + 33, 13f, Colors.WHITE, true)
        d.window(c, l, t + 64, r, t + 64 + 40 + quickItems.size * 44f, theme)
        drawOptions(c, quickItems, l, t + 84, r) { i ->
            when (i) {
                0 -> "◂ ${theme.name} ▸"
                1 -> "${repo.hidden().size} hidden"
                else -> null
            }
        }
        val bt = t + 64 + 40 + quickItems.size * 44f + 14
        d.window(c, l, bt, r, bt + 40, theme)
        d.txt(c, "▲▼ Choose     ◂▸ Change     OK Select     BACK Close", 640f, bt + 27, 16f, Colors.WHITE, false, 1)
    }

    private fun drawOptions(c: Canvas, items: List<String>, l: Float, top: Float, r: Float, value: (Int) -> String?) {
        for ((i, it) in items.withIndex()) {
            val y = top + i * 44f
            if (i == menuSel) {
                d.rect(c, l + 14, y, r - 14, y + 40, Colors.withAlpha(Colors.YELLOW, 30), 6f)
            }
            val w = d.txt(c, it, l + 30, y + 28, 22f, if (i == menuSel) Colors.YELLOW else Colors.WHITE)
            if (i == menuSel) d.hand(c, l + 40 + w + if (bob) 0f else 6f, y + 8, 1.6f, flip = true)
            value(i)?.let { v -> d.txt(c, v, r - 30, y + 28, 20f, Colors.DIM1, false, 2) }
        }
    }

    private fun drawToast(c: Canvas, s: String) {
        val w = d.measure(s, 18f, false) + 60
        d.window(c, 640 - w / 2, 590f, 640 + w / 2, 636f, theme)
        d.txt(c, s, 640f, 620f, 18f, Colors.WHITE, false, 1)
    }

    // ---------------- utils ----------------
    private fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private fun ago(t: Long): String {
        val m = (System.currentTimeMillis() - t) / 60000
        return when {
            m < 1 -> "just now"
            m < 60 -> "$m min ago"
            m < 60 * 24 -> "${m / 60} hr${if (m / 60 == 1L) "" else "s"} ago"
            else -> "${m / 1440} day${if (m / 1440 == 1L) "" else "s"} ago"
        }
    }
}
