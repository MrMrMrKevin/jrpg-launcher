package dev.kevin.jrpglauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class Mode { BOOT, HOME, MOVE, APP_MENU, RENAME }

/** Draws every screen on a 1280x720 design canvas, scaled to the real screen. */
class LauncherView(ctx: Context, private val repo: AppRepo, private val info: Info) : View(ctx) {
    private val d = Draw(ctx)

    companion object {
        const val VISIBLE = 6       // rows shown at once
        const val ROW_H = 72f
        const val LIST_TOP = 140f
    }

    private val overlays = setOf(Mode.APP_MENU)
    var mode = Mode.BOOT
        set(v) {
            if (v in overlays && field != v) overlayStart = SystemClock.uptimeMillis()
            if (field == Mode.BOOT && v != Mode.BOOT) playIntro()
            field = v
        }

    // ---------------- Pages and selection (remembered per page) ----------------
    var tab = Tab.FAV
        private set
    private val sels = IntArray(Tab.values().size)
    private val tops = IntArray(Tab.values().size)

    var sel: Int
        get() = sels[tab.ordinal]
        set(v) { sels[tab.ordinal] = v; clampSel() }

    var menuSel = 0
    /** Title screen: 0 = CONTINUE, 1 = NEW GAME. */
    var titleSel = 0
    var continueTarget: ContinueTarget? = null
    var menuItems: List<MenuAct> = emptyList()
    var menuRow: Row? = null
    val name = NameEntry()

    var nowPlaying: NowPlaying? = null
    var net = Net("Network", false, false, -1)
    var audio = "TV Speakers"
    var inputs: List<TvIn> = emptyList()
    var toast: String? = null
    var toastUntil = 0L

    fun rows(t: Tab = tab): List<Row> = when (t) {
        Tab.FAV -> repo.favApps().map { Row.App(it, true) }
        Tab.APPS -> {
            val fav = repo.favApps()
            val f = fav.map { it.pkg }.toSet()
            fav.map { Row.App(it, true) } + repo.apps.filter { it.pkg !in f }.map { Row.App(it, false) }
        }
        Tab.INPUTS -> inputs.map { Row.Input(it, repo.customName(it.id) ?: it.label) }
        Tab.SYSTEM -> repo.sysOrder().map { Row.Sys(it, repo.customName("sys:${it.name}") ?: it.label) }
    }

    fun current(): Row? = rows().getOrNull(sel)

    /** Keeps the selection inside the list and scrolls one row at a time to keep it visible. */
    fun clampSel(n: Int = rows().size) {
        val i = tab.ordinal
        sels[i] = if (n == 0) 0 else sels[i].coerceIn(0, n - 1)
        if (sels[i] < tops[i]) tops[i] = sels[i]
        if (sels[i] >= tops[i] + VISIBLE) tops[i] = sels[i] - VISIBLE + 1
        tops[i] = tops[i].coerceIn(0, maxOf(0, n - VISIBLE))
    }

    fun switchTab(dir: Int) {
        val n = Tab.values().size
        tab = Tab.values()[((tab.ordinal + dir) % n + n) % n]
        clampSel()
    }

    fun goTo(t: Tab, row: Int) { tab = t; sels[t.ordinal] = row; clampSel() }

    private val timeFmt = SimpleDateFormat("h:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("EEE · MMM d", Locale.US)
    private val questTime = SimpleDateFormat("h:mm a", Locale.US)
    private val questDay = SimpleDateFormat("EEE", Locale.US)
    private val tips = listOf(
        "Hold OK on an app to favorite, rename, move or hide it.",
        "◂▸ flips pages: FAV, APPS, INPUTS, SYSTEM.",
        "Press BACK to jump to your ★ favorites.",
        "Change window colors on the SYSTEM page.",
        "Put photos in Pictures/Screensaver for a photo screensaver.",
    )

    init { isFocusable = false }

    fun showToast(s: String) { toast = s; toastUntil = SystemClock.uptimeMillis() + 2500 }

    // ---------------- Final Fantasy-style window transitions ----------------
    private var introStart = 0L
    private var overlayStart = 0L
    private var animating = false

    /** Fade in from black and unfold every window, one after another. */
    fun playIntro() { introStart = SystemClock.uptimeMillis(); invalidate() }

    private fun progress(start: Long, delay: Long, dur: Long = 200L): Float {
        val p = ((SystemClock.uptimeMillis() - start - delay).toFloat() / dur).coerceIn(0f, 1f)
        if (p < 1f) animating = true
        return p
    }

    /**
     * Draws a window that opens like a JRPG menu: a thin line grows out from the middle, then
     * the window drops open. Returns true once fully open, so the caller can draw its contents.
     */
    private fun win(c: Canvas, l: Float, t: Float, r: Float, b: Float, th: Colors.WinTheme, p: Float,
                    border: Int = Colors.BORDER): Boolean {
        if (p >= 1f) { d.window(c, l, t, r, b, th, border); return true }
        if (p <= 0f) return false
        val wP = (p / 0.4f).coerceAtMost(1f)
        val hP = ((p - 0.4f) / 0.6f).coerceIn(0f, 1f)
        val ease = 1f - (1f - hP) * (1f - hP)
        val cx = (l + r) / 2; val cy = (t + b) / 2
        val hw = (r - l) / 2 * wP
        val hh = maxOf(6f, (b - t) / 2 * ease)
        d.window(c, cx - hw, cy - hh, cx + hw, cy + hh, th, border)
        return false
    }

    private fun introP(k: Int) = progress(introStart, 60L + k * 45L)
    private fun overlayP(k: Int) = progress(overlayStart, k * 60L, 160L)

    private val bob: Boolean get() = (SystemClock.uptimeMillis() / 400) % 2 == 0L
    private val theme get() = Colors.THEMES[repo.theme % Colors.THEMES.size]

    override fun onDraw(c: Canvas) {
        animating = false
        val s = minOf(width / 1280f, height / 720f)
        c.save()
        c.translate((width - 1280 * s) / 2, (height - 720 * s) / 2)
        c.scale(s, s)
        d.background(c, 1280f, 720f)
        when (mode) {
            Mode.BOOT -> drawBoot(c)
            Mode.RENAME -> drawRename(c)
            else -> {
                drawHome(c)
                if (mode == Mode.APP_MENU) drawAppMenu(c)
            }
        }
        if (mode != Mode.BOOT) {
            val t = toast
            if (t != null) {
                if (SystemClock.uptimeMillis() < toastUntil) drawToast(c, t) else toast = null
            }
            // Fade up from black
            val f = progress(introStart, 0L, 260L)
            if (f < 1f) d.rect(c, -2000f, -2000f, 3280f, 2720f, Colors.withAlpha(0xFF000000.toInt(), ((1f - f) * 255).toInt()))
        }
        c.restore()
        if (animating || mode == Mode.RENAME) postInvalidateOnAnimation()
    }

    // ---------------- Boot title card ----------------
    private fun drawBoot(c: Canvas) {
        d.txt(c, repo.bootTitle.uppercase(), 640f, 250f, 56f, Colors.WHITE, true, 1, theme.top, maxW = 1180f)
        d.txt(c, "— ${repo.bootSubtitle} —", 640f, 306f, 24f, Colors.DIM1, false, 1, maxW = 1100f)

        // Final Fantasy-style title menu
        val ct = continueTarget
        val l = 420f; val r = 860f; val t = 370f; val b = 560f
        d.window(c, l, t, r, b, theme)
        val by = if (bob) 0f else 5f
        val items = listOf("CONTINUE", "NEW GAME")
        val ys = floatArrayOf(t + 58f, t + 150f)
        for ((i, label) in items.withIndex()) {
            val on = titleSel == i
            val disabled = i == 0 && ct == null
            val col = when { disabled -> Colors.DIM3; on -> Colors.YELLOW; else -> Colors.WHITE }
            d.txt(c, label, l + 110f, ys[i], 24f, col, true, 0, Colors.OUTLINE)
            if (on) d.hand(c, l + 46f + by, ys[i] - 22f, 2f, flip = true)
        }
        // What CONTINUE will open
        if (ct != null) {
            d.rect(c, l + 110f, ys[0] + 16f, l + 124f, ys[0] + 30f, ct.color)
            d.txt(c, ct.name, l + 134f, ys[0] + 29f, 17f, Colors.DIM1, maxW = r - l - 160f)
            d.txt(c, listOf(ct.detail, ago(ct.at)).filter { it.isNotEmpty() }.joinToString(" · "),
                l + 110f, ys[0] + 53f, 15f, Colors.DIM2, maxW = r - l - 140f)
        } else d.txt(c, "No save data", l + 110f, ys[0] + 29f, 17f, Colors.DIM3)
        d.txt(c, "▲▼ Choose      OK Select", 640f, 640f, 17f, Colors.DIM2, false, 1)
    }

    // ---------------- Home ----------------
    private fun drawHome(c: Canvas) {
        val th = theme
        val rows = rows()
        clampSel(rows.size)
        val cur = rows.getOrNull(sel)

        if (win(c, 36f, 32f, 576f, 80f, th, introP(0))) drawTabs(c)
        if (win(c, 36f, 96f, 576f, 648f, th, introP(1))) drawList(c, rows)

        // Right column
        val L = 600f; val R = 1244f
        drawClock(c, L, R, th)
        drawStatus(c, L, R, th, cur)
        drawSystem(c, L, R, th)
        drawQuest(c, L, R, th)

        // Help bar
        if (win(c, 36f, 664f, 1244f, 704f, th, introP(7)))
            d.txt(c, helpText(cur), 640f, 691f, 17f, Colors.WHITE, false, 1, maxW = 1180f)
    }

    private fun helpText(cur: Row?): String = when {
        mode == Mode.MOVE -> if (tab == Tab.SYSTEM) "▲▼ Move item      OK / BACK Done" else "▲▼ Move app      OK / BACK Done"
        mode == Mode.APP_MENU -> "▲▼ Choose      OK Select      BACK Close"
        tab == Tab.INPUTS -> "◂▸ Page    ▲▼ Choose    OK Switch input    Hold OK Rename / Icon    BACK ★ Favorites"
        tab == Tab.SYSTEM -> "◂▸ Page    ▲▼ Choose    OK Select    Hold OK Rename / Move    BACK ★ Favorites"
        else -> "◂▸ Page    ▲▼ Choose    OK Open    Hold OK Options    BACK ★ Favorites"
    }

    /** ◂  ★ FAV  APPS  INPUTS  SYSTEM  ▸ */
    private fun drawTabs(c: Canvas) {
        d.txt(c, "◂", 50f, 64f, 20f, Colors.DIM1)
        d.txt(c, "▸", 562f, 64f, 20f, Colors.DIM1, false, 2)
        val tabs = Tab.values()
        var fs = 13f
        var widths = tabs.map { d.measure(it.label, fs, true) }
        val left = 78f; val right = 534f
        while (fs > 9f && widths.sum() + 4 * 12f > right - left) {
            fs -= 1f; widths = tabs.map { d.measure(it.label, fs, true) }
        }
        val gap = (right - left - widths.sum()) / (tabs.size - 1)
        var x = left
        for ((i, t) in tabs.withIndex()) {
            val on = t == tab
            d.txt(c, t.label, x, 63f, fs, if (on) Colors.YELLOW else Colors.DIM3, true)
            if (on) d.rect(c, x, 68f, x + widths[i], 70f, Colors.YELLOW)
            x += widths[i] + gap
        }
    }

    private fun emptyText(): String = when (tab) {
        Tab.FAV -> "No favorites yet. Hold OK on an app and pick ★ Favorite."
        Tab.APPS -> "No apps found"
        Tab.INPUTS -> "No TV inputs found"
        Tab.SYSTEM -> ""
    }

    private fun drawList(c: Canvas, rows: List<Row>) {
        val top = tops[tab.ordinal]
        val by = if (bob) 0f else 4f
        if (rows.isEmpty()) {
            d.txt(c, emptyText(), 306f, 372f, 18f, Colors.DIM1, false, 1, maxW = 500f)
            return
        }
        if (top > 0) d.txt(c, "▲", 306f, 128f - by, 18f, Colors.YELLOW, false, 1)
        val more = rows.size - (top + VISIBLE)
        if (more > 0) {
            val label = "$more MORE"
            val w = d.measure("▼ ", 18f, false) + d.measure(label, 12f, true)
            val x = 306f - w / 2
            val aw = d.txt(c, "▼ ", x, 616f + by, 18f, Colors.YELLOW)
            d.txt(c, label, x + aw, 615f + by, 12f, Colors.YELLOW, true)
        }
        for (k in 0 until VISIBLE) {
            val i = top + k
            val row = rows.getOrNull(i) ?: break
            drawRow(c, row, LIST_TOP + k * ROW_H, i == sel)
        }
    }

    private fun drawRow(c: Canvas, row: Row, y: Float, on: Boolean) {
        val cy = y + ROW_H / 2
        val moving = on && mode == Mode.MOVE
        val focused = on && mode != Mode.APP_MENU
        if (on) d.rect(c, 50f, y + 4, 562f, y + ROW_H - 4,
            Colors.withAlpha(if (moving) Colors.YELLOW else row.color, if (focused) 36 else 18), 6f)
        // Color square
        val sq = if (on) 20f else 16f
        d.rect(c, 60f, cy - sq / 2 - 2, 64f + sq, cy + sq / 2 + 2, Colors.OUTLINE)
        d.rect(c, 62f, cy - sq / 2, 62f + sq, cy + sq / 2, row.color)

        val value = rowValue(row)
        val valueW = if (value != null) d.measure(value, 19f, false) + 12f else 0f
        val fav = row is Row.App && row.fav
        val label = row.name.uppercase()
        val x = 98f
        val starRoom = if (fav) 30f else 0f
        if (on) {
            val handRoom = 56f
            val avail = 552f - valueW - x - starRoom - handRoom
            var fs = 28f
            while (fs > 16f && d.measure(label, fs, true) > avail) fs -= 2f
            val w = d.txt(c, label, x, cy + fs / 2, fs, row.color, true, 0, Colors.OUTLINE, maxW = avail)
            var hx = x + w + 10f
            if (fav) { d.txt(c, "★", hx, cy + 10f, 26f, Colors.YELLOW, false, 0, Colors.OUTLINE); hx += starRoom }
            if (focused) d.hand(c, hx + 4f + if (bob) 0f else 6f, cy - 14f, 2f)
        } else {
            val w = d.txt(c, label, x, cy + 11f, 22f, Colors.LIST, true, maxW = 552f - valueW - x - starRoom)
            if (fav) d.txt(c, "★", x + w + 10f, cy + 9f, 22f, Colors.YELLOW)
        }
        if (value != null) d.txt(c, value, 552f, cy + 7f, 19f, if (on) Colors.YELLOW else Colors.DIM1, false, 2)
    }

    /** Right-aligned value on SYSTEM rows. */
    private fun rowValue(row: Row): String? = if (row !is Row.Sys) null else when (row.item) {
        SysItem.COLOR -> theme.name
        SysItem.SAVER -> if (repo.saver == "photos") "Photos" else "Starfield"
        SysItem.HIDDEN -> "${repo.hidden().size} hidden"
        else -> null
    }

    private fun drawClock(c: Canvas, L: Float, R: Float, th: Colors.WinTheme) {
        if (!win(c, L, 32f, R, 166f, th, introP(2))) return
        val w = info.weather
        val wLine = w?.line ?: if (info.weatherFailed) "Weather unavailable · retrying…" else "Weather loading…"
        d.txt(c, wLine, L + 20, 62f, 18f, Colors.DIM1, maxW = 400f)
        d.txt(c, w?.sun ?: "", L + 20, 88f, 16f, Colors.DIM1)
        val now = Date()
        d.txt(c, timeFmt.format(now), R - 20, 66f, 28f, Colors.YELLOW, true, 2)
        d.txt(c, dateFmt.format(now), R - 20, 92f, 16f, Colors.WHITE, false, 2)
        d.line(c, L + 16, 104f, R - 16, th.inner)
        val np = nowPlaying
        if (np != null) {
            d.txt(c, "♪ Now playing", L + 20, 128f, 15f, Colors.YELLOW)
            var tx = L + 140
            nowPlayingArt(np)?.let { d.pixelArt(c, it, tx, 112f, 20f, 20f, frame = false); tx += 28f }
            d.txt(c, if (np.artist.isNotEmpty()) "${np.title} — ${np.artist}" else np.title,
                tx, 128f, 15f, Colors.WHITE, maxW = R - 140 - tx)
            d.txt(c, np.app, R - 20, 128f, 15f, Colors.DIM1, false, 2, maxW = 110f)
            d.txt(c, mmss(np.posMs), L + 20, 152f, 10f, Colors.DIM1, true)
            d.txt(c, if (np.durMs > 0) mmss(np.durMs) else "--:--", R - 20, 152f, 10f, Colors.DIM1, true, 2)
            val frac = if (np.durMs > 0) np.posMs.toFloat() / np.durMs else 0f
            d.bar(c, L + 80, 141f, R - 80, frac, np.accent ?: np.color)
        } else {
            d.txt(c, "♪ All is quiet…", L + 20, 128f, 15f, Colors.DIM2)
            d.txt(c, "No music playing", R - 20, 128f, 15f, Colors.DIM3, false, 2)
            d.txt(c, "-:--", L + 20, 152f, 10f, Colors.DIM3, true)
            d.txt(c, "-:--", R - 20, 152f, 10f, Colors.DIM3, true, 2)
            d.bar(c, L + 80, 141f, R - 80, 0f, Colors.DIM3, Colors.DIM3)
        }
    }

    // ---------------- Status window (y 180..330) ----------------
    private var photoCount = 0
    private var photoCountAt = 0L

    private fun photos(): Int {
        val now = SystemClock.uptimeMillis()
        if (now - photoCountAt > 5000 || photoCountAt == 0L) { photoCount = Photos.list().size; photoCountAt = now }
        return photoCount
    }

    private fun drawStatus(c: Canvas, L: Float, R: Float, th: Colors.WinTheme, row: Row?) {
        val border = row?.color ?: Colors.BORDER
        if (!win(c, L, 180f, R, 330f, th, introP(3), border)) return
        d.txt(c, "STATUS", L + 20, 204f, 11f, Colors.DIM2, true)
        if (row == null) {
            d.txt(c, emptyText().ifEmpty { "—" }, L + 20, 250f, 16f, Colors.DIM1, maxW = R - L - 40)
            return
        }
        // Icon (8-bit app icon, or a pixel icon for inputs / SYSTEM rows) and text beside it.
        val iconT = 218f; val iconS = 58f
        when (row) {
            is Row.App -> repo.pixelIcon(row.app.pkg)?.let { d.pixelIcon(c, it, L + 22, iconT, iconS) }
                ?: d.gridIcon(c, PixelIcons.PLAY, L + 22, iconT, iconS, row.color)
            is Row.Input -> d.gridIcon(c, repo.inputKind(row.input.id).icon, L + 22, iconT, iconS, row.color)
            is Row.Sys -> d.gridIcon(c, row.item.icon, L + 22, iconT, iconS, row.color)
        }
        val tx = L + 100; val tw = R - tx - 20
        var lines: List<String>? = null
        var bottom: String? = null
        var bottomColor = Colors.YELLOW
        when (row) {
            is Row.App -> {
                val a = row.app
                d.txt(c, a.label + if (row.fav) " ★" else "", tx, 240f, 24f, a.color, maxW = tw)
                // Header badges: ♛ MOST PLAYED  ★ FAVORITE (most played = most time, from usage stats)
                var hx = R - 20
                if (row.fav) hx -= d.txt(c, "★ FAVORITE", hx, 204f, 11f, Colors.YELLOW, true, 2) + 24f
                val play = info.usage[a.pkg]?.totalMs ?: 0L
                val best = repo.apps.maxByOrNull { info.usage[it.pkg]?.totalMs ?: 0L }
                if (best?.pkg == a.pkg && play >= 60_000L) d.txt(c, "♛ MOST PLAYED", hx, 204f, 11f, Colors.YELLOW, true, 2)
                // Recently played beside the thumbnail (music: top artists; the song is in the clock window).
                val music = className(a.category, a.pkg) == "Music"
                val w = WatchLog.get(context, a.pkg)
                if (music) drawArtists(c, tx, tx + tw, a) else drawLastPlayed(c, tx, tx + tw, a, w)
                if (!music && w != null) drawLeftOff(c, L, R, a, w) else {
                    val last = maxOf(info.usage[a.pkg]?.lastUsed ?: 0L, repo.lastOpened(a.pkg))
                    bottom = if (last > 0) "Last played ${ago(last)}" else "Not played yet"
                    bottomColor = Colors.DIM1
                }
                if (music) Listening.since(context, a.pkg).takeIf { it > 0 }?.let {
                    d.txt(c, "Counting since ${sinceFmt.format(Date(it))}", R - 20, 320f, 15f, Colors.DIM2, false, 2)
                }
            }
            is Row.Input -> {
                val inp = row.input
                d.txt(c, row.name, tx, 240f, 24f, row.color, maxW = tw)
                lines = listOf(
                    "${repo.inputKind(inp.id).label} · HDMI input",
                    if (row.name != inp.label) "Real name: ${inp.label}" else "Hold OK to rename or change the icon",
                )
                bottom = "▸ OK to switch to this input"
            }
            is Row.Sys -> {
                d.txt(c, row.name, tx, 240f, 24f, row.color, maxW = tw)
                val hidden = repo.hidden().size
                lines = when (row.item) {
                    SysItem.COLOR -> listOf("Now: ${theme.name}", "Changes the color of every window.")
                    SysItem.SAVER -> listOf(
                        if (repo.saver == "photos") "Now: Photos" else "Now: Starfield",
                        photos().let { if (it == 0) "No photos in Pictures/Screensaver" else "$it photo${if (it == 1) "" else "s"} in Pictures/Screensaver" })
                    SysItem.SAVER_NOW -> listOf("Preview the screensaver.", "Press any key to come back.")
                    SysItem.HIDDEN -> listOf("$hidden app${if (hidden == 1) "" else "s"} hidden.", "Brings every hidden app back.")
                    SysItem.SOUND -> listOf("Open the TV's sound settings.", "Speakers, soundbar, eARC.")
                    SysItem.NETWORK -> listOf("Open Wi-Fi and network settings.", "")
                    SysItem.SETTINGS -> listOf("Open the TV's settings.", "")
                }
                bottom = when (row.item) {
                    SysItem.COLOR, SysItem.SAVER -> "▸ OK to change"
                    SysItem.SAVER_NOW -> "▸ OK to start"
                    SysItem.HIDDEN -> "▸ OK to show them"
                    else -> "▸ OK to open"
                }
            }
        }
        lines?.let {
            d.txt(c, it[0], tx, 264f, 15f, Colors.DIM1, maxW = tw)
            d.txt(c, it[1], tx, 286f, 15f, Colors.DIM1, maxW = tw)
        }
        d.line(c, L + 16, 298f, R - 16, th.inner)
        bottom?.let { d.txt(c, it, L + 20, 320f, 15f, bottomColor, maxW = R - L - 260) }
    }

    private val sinceFmt = SimpleDateFormat("MMM d", Locale.US)

    /** Music apps: top 2 artists by listening time, each with a bar like Wi-Fi / Audio. */
    private fun drawArtists(c: Canvas, x0: Float, x1: Float, a: AppEntry) {
        val top = Listening.top(context, a.pkg, 2)
        if (top.isEmpty()) {
            d.txt(c, "Your top artists show up here", x0, 264f, 15f, Colors.DIM2, maxW = x1 - x0)
            d.txt(c, "once some music has played.", x0, 286f, 15f, Colors.DIM2, maxW = x1 - x0)
            return
        }
        val max = top.first().second.toFloat()
        for ((i, p) in top.withIndex()) {
            val y = 264f + i * 22f
            d.txt(c, "${i + 1}", x0, y, 11f, Colors.YELLOW, true)
            d.txt(c, p.first, x0 + 20, y, 15f, if (i == 0) Colors.WHITE else Colors.DIM1, maxW = 150f)
            d.bar(c, x0 + 180, y - 11f, x1 - 66, p.second / max, if (i == 0) a.color else Colors.DIM2)
            d.txt(c, playTime(p.second), x1, y, 15f, Colors.WHITE, false, 2)
        }
    }

    /**
     * "Last played" for a video app, beside the thumbnail: title (with S1 · E3 if the text has it),
     * then the subtitle or the manual series name. Only fields that exist are drawn.
     */
    private fun drawLastPlayed(c: Canvas, x0: Float, x1: Float, a: AppEntry, w: Watched?) {
        if (w == null) {
            d.txt(c, "Nothing played yet", x0, 264f, 16f, Colors.DIM2, maxW = x1 - x0)
            return
        }
        val tag = WatchLog.episodeTag(w.title) ?: WatchLog.episodeTag(w.subtitle)
        val title = WatchLog.episodeTag(w.title)?.second?.ifEmpty { null } ?: w.title
        var x = x0
        if (tag != null) x += d.txt(c, tag.first, x, 264f, 16f, Colors.YELLOW) + 10f
        d.txt(c, title, x, 264f, 16f, Colors.WHITE, maxW = x1 - x)
        val sub = (WatchLog.episodeTag(w.subtitle)?.second ?: w.subtitle).ifEmpty { repo.customName("series:${a.pkg}").orEmpty() }
        if (sub.isNotEmpty()) d.txt(c, sub, x0, 286f, 15f, Colors.DIM1, maxW = x1 - x0)
    }

    /** Bottom row: where it was left off (bar in the app color, or "Paused at" with no length) and how long ago. */
    private fun drawLeftOff(c: Canvas, L: Float, R: Float, a: AppEntry, w: Watched) {
        val agoW = d.txt(c, ago(w.at), R - 20, 320f, 15f, Colors.DIM2, false, 2) + 20f
        if (w.durMs > 0) {
            d.txt(c, "Left off", L + 20, 320f, 15f, Colors.WHITE)
            val timeX = R - 20 - agoW
            val tw = d.txt(c, "${hms(w.posMs)} / ${hms(w.durMs)}", timeX, 320f, 15f, Colors.WHITE, false, 2)
            d.bar(c, L + 96, 309f, timeX - tw - 14f, w.posMs.toFloat() / w.durMs, a.color)
        } else d.txt(c, "Paused at ${hms(w.posMs)}", L + 20, 320f, 15f, Colors.WHITE)
    }

    // ---------------- Pixelated artwork ----------------
    private class Pix(val key: String, val bmp: Bitmap)
    private val pixCache = HashMap<String, Pix>()

    /** Center-crops to w:h, shrinks to w x h with no filtering (chunky pixels), cached under [slot]. */
    private fun pixelated(slot: String, key: String, w: Int, h: Int, src: () -> Bitmap?): Bitmap? {
        pixCache[slot]?.let { if (it.key == key) return it.bmp }
        val b = try { src() } catch (e: Throwable) { null } ?: run { pixCache.remove(slot); return null }
        val scale = maxOf(w.toFloat() / b.width, h.toFloat() / b.height)
        val cw = (w / scale).toInt().coerceIn(1, b.width); val ch = (h / scale).toInt().coerceIn(1, b.height)
        val crop = Bitmap.createBitmap(b, (b.width - cw) / 2, (b.height - ch) / 2, cw, ch)
        val out = Bitmap.createScaledBitmap(crop, w, h, false)
        pixCache[slot] = Pix(key, out)
        return out
    }

    /** Now-playing artwork as a small pixelated square (live bitmap, else the saved one for that title). */
    private fun nowPlayingArt(np: NowPlaying): Bitmap? = pixelated("np", "${np.pkg}:${np.title}:${np.art != null}", 12, 12) {
        np.art ?: WatchLog.artFile(context, np.pkg).takeIf { it.exists() && WatchLog.get(context, np.pkg)?.title == np.title }
            ?.let { BitmapFactory.decodeFile(it.path) }
    }

    private fun drawSystem(c: Canvas, L: Float, R: Float, th: Colors.WinTheme) {
        if (!win(c, L, 344f, R, 446f, th, introP(4))) return
        d.txt(c, "SYSTEM", L + 20, 368f, 11f, Colors.DIM2, true)

        // Network: full bar when online, empty when there's no internet.
        val n = net
        d.txt(c, n.kind, L + 20, 398f, 16f, Colors.WHITE)
        val (netText, netColor) = when {
            !n.connected -> "Offline" to Colors.RED
            !n.online -> "No internet" to Colors.RED
            n.kind == "Wi-Fi" -> when (n.bars) { 4 -> "Strong"; 3 -> "Good"; 2 -> "Fair"; else -> "Weak" } to Colors.GREEN
            else -> "Connected" to Colors.GREEN
        }
        d.bar(c, L + 120, 386f, R - 150, if (n.online) 1f else 0f, netColor)
        d.txt(c, netText, R - 20, 398f, 16f, if (n.online) Colors.WHITE else Colors.RED, false, 2)

        // Audio: live media volume.
        d.txt(c, "Audio", L + 20, 430f, 16f, Colors.WHITE)
        d.bar(c, L + 120, 418f, R - 150, info.volumePercent() / 100f, Colors.BLUE)
        d.txt(c, audio, R - 20, 430f, 16f, Colors.WHITE, false, 2, maxW = 130f)
    }

    private fun drawQuest(c: Canvas, L: Float, R: Float, th: Colors.WinTheme) {
        if (!win(c, L, 460f, R, 648f, th, introP(5))) return
        d.txt(c, "QUEST LOG", L + 20, 484f, 11f, Colors.DIM2, true)
        val qs = info.quests
        if (qs.isNullOrEmpty()) {
            d.txt(c, "▸ ${info.questStatus.ifEmpty { "Loading calendar…" }}", L + 20, 514f, 16f, Colors.DIM1, maxW = R - L - 40)
        } else {
            for ((i, q) in qs.withIndex()) {
                val y = 514f + i * 24f
                d.txt(c, whenLabel(q), L + 20, y, 15f, Colors.YELLOW)
                d.txt(c, q.title, L + 150, y, 16f, Colors.WHITE, maxW = R - L - 170)
            }
        }
        val tip = tips[((System.currentTimeMillis() / 60000) % tips.size).toInt()]
        d.line(c, L + 16, 590f, R - 16, th.inner)
        d.txt(c, "TIP", L + 20, 620f, 10f, Colors.YELLOW, true)
        d.txt(c, tip, L + 64, 622f, 16f, Colors.WHITE, maxW = R - L - 84)
    }

    private fun whenLabel(q: Quest): String {
        val today = Calendar.getInstance()
        val day = Calendar.getInstance().apply { timeInMillis = q.start }
        val diff = day.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR) +
            (day.get(Calendar.YEAR) - today.get(Calendar.YEAR)) * 365
        val dayStr = when (diff) { 0 -> "Today"; 1 -> "Tmrw"; else -> questDay.format(Date(q.start)) }
        return if (q.allDay) "$dayStr · all day" else "$dayStr ${questTime.format(Date(q.start))}"
    }

    // ---------------- Hold-OK menu ----------------
    private fun dim(c: Canvas) = d.rect(c, 0f, 0f, 1280f, 720f,
        Colors.withAlpha(Colors.BG, (150 * progress(overlayStart, 0L, 120L)).toInt()))

    fun menuLabel(a: MenuAct): String = when (a) {
        MenuAct.FAV -> if ((menuRow as? Row.App)?.fav == true) "Unfavorite" else "★ Favorite"
        MenuAct.RENAME -> "Rename"
        MenuAct.SERIES -> "Set series name"
        MenuAct.ICON -> "Icon: ${(menuRow as? Row.Input)?.let { repo.inputKind(it.input.id).label } ?: ""}  (OK)"
        MenuAct.MOVE -> "Move"
        MenuAct.HIDE -> "Hide"
        MenuAct.CANCEL -> "Cancel"
    }

    private fun drawAppMenu(c: Canvas) {
        val row = menuRow ?: return
        dim(c)
        val items = menuItems.map { menuLabel(it) }
        val l = 440f; val r = 840f
        val h = 56 + 14 + 40 + items.size * 44f
        val t = ((720f - h) / 2).coerceAtLeast(40f)
        if (win(c, l, t, r, t + 56, theme, overlayP(0)))
            d.txt(c, row.name.uppercase(), l + 20, t + 36, 14f, row.color, true, maxW = 360f)
        if (win(c, l, t + 70, r, t + 70 + 40 + items.size * 44f, theme, overlayP(1)))
            drawOptions(c, items, l, t + 90, r)
    }

    private fun drawOptions(c: Canvas, items: List<String>, l: Float, top: Float, r: Float) {
        for ((i, it) in items.withIndex()) {
            val y = top + i * 44f
            if (i == menuSel) d.rect(c, l + 14, y, r - 14, y + 40, Colors.withAlpha(Colors.YELLOW, 30), 6f)
            val w = d.txt(c, it, l + 30, y + 28, 22f, if (i == menuSel) Colors.YELLOW else Colors.WHITE, maxW = r - l - 120)
            if (i == menuSel) d.hand(c, l + 40 + w + if (bob) 0f else 6f, y + 8, 1.6f)
        }
    }

    // ---------------- Name entry ----------------
    private fun drawRename(c: Canvas) {
        val th = theme
        val ne = name
        val blink = (SystemClock.uptimeMillis() / 450) % 2 == 0L

        // Typed name with one slot per letter and a blinking cursor.
        d.window(c, 140f, 40f, 1140f, 170f, th)
        d.txt(c, "NAME ENTRY", 164f, 70f, 11f, Colors.DIM2, true)
        d.txt(c, ne.heading.ifEmpty { "Real name: ${ne.original}" }, 1116f, 70f, 16f, Colors.DIM1, false, 2, maxW = 560f)
        val fs = 36f
        val slot = d.measure("W", fs, true)
        val x0 = 640f - slot * NameEntry.MAX / 2
        for (i in 0 until NameEntry.MAX) d.rect(c, x0 + i * slot + 3, 146f, x0 + (i + 1) * slot - 3, 149f, th.inner)
        d.txt(c, ne.text.toString(), x0, 136f, fs, ne.color, true, 0, Colors.OUTLINE)
        if (blink && ne.text.length < NameEntry.MAX)
            d.txt(c, "_", x0 + ne.text.length * slot, 138f, fs, Colors.YELLOW, true)

        // Letter grid
        d.window(c, 140f, 190f, 700f, 640f, th)
        val cw = 64f; val ch = 52f
        val gx = 140f + (560f - NameEntry.COLS * cw) / 2; val gy = 222f
        for ((k, letter) in NameEntry.CHARS.withIndex()) {
            val r = k / NameEntry.COLS; val col = k % NameEntry.COLS
            val l = gx + col * cw; val t = gy + r * ch
            val on = ne.row == r && ne.col == col
            if (on) {
                d.rect(c, l + 4, t + 2, l + cw - 4, t + ch - 2, Colors.withAlpha(Colors.YELLOW, 40), 4f)
                d.box(c, l + 4, t + 2, l + cw - 4, t + ch - 2, Colors.YELLOW)
            }
            d.txt(c, letter.toString(), l + cw / 2, t + ch / 2 + 12f, 24f, if (on) Colors.YELLOW else Colors.WHITE, true, 1)
        }
        val by = gy + ne.letterRows * ch + 18f
        val bw = NameEntry.COLS * cw / NameEntry.BUTTONS.size
        for ((i, b) in NameEntry.BUTTONS.withIndex()) {
            val l = gx + i * bw + 4; val r = l + bw - 8
            val on = ne.row == ne.buttonRow && ne.col == i
            d.rect(c, l, by, r, by + 46, if (on) Colors.withAlpha(Colors.YELLOW, 40) else Colors.withAlpha(Colors.OUTLINE, 120), 6f)
            d.box(c, l, by, r, by + 46, if (on) Colors.YELLOW else th.inner, if (on) 3f else 2f)
            d.txt(c, b, (l + r) / 2, by + 31, 14f, if (on) Colors.YELLOW else Colors.WHITE, true, 1)
        }

        // Preview and controls
        d.window(c, 720f, 190f, 1140f, 640f, th)
        d.txt(c, "PREVIEW", 744f, 220f, 11f, Colors.DIM2, true)
        d.rect(c, 742f, 248f, 766f, 272f, Colors.OUTLINE)
        d.rect(c, 744f, 250f, 764f, 270f, ne.color)
        val shown = ne.text.toString().trim().ifEmpty { ne.original }.uppercase()
        var pf = 24f
        while (pf > 12f && d.measure(shown, pf, true) > 340f) pf -= 2f
        d.txt(c, shown, 780f, 260f + pf / 2, pf, ne.color, true, 0, Colors.OUTLINE, maxW = 340f)
        d.line(c, 736f, 300f, 1124f, th.inner)
        val help = listOf("OK" to "Type the letter", "BACK" to "Delete a letter", "DONE" to "Save the name",
            "MENU" to "Use the TV keyboard", "" to "An empty name restores", "" to "the real name.")
        for ((i, p) in help.withIndex()) {
            val y = 340f + i * 40f
            if (p.first.isNotEmpty()) d.txt(c, p.first, 744f, y, 12f, Colors.YELLOW, true)
            d.txt(c, p.second, 850f, y + 2, 19f, if (p.first.isEmpty()) Colors.DIM1 else Colors.WHITE)
        }
        d.txt(c, "${ne.text.length} / ${NameEntry.MAX}", 1116f, 620f, 12f, Colors.DIM2, true, 2)

        d.window(c, 36f, 664f, 1244f, 704f, th)
        d.txt(c, "▲▼◂▸ Choose    OK Type    BACK Delete    MENU / SEARCH Keyboard    DONE Save",
            640f, 691f, 17f, Colors.WHITE, false, 1, maxW = 1180f)
    }

    private fun drawToast(c: Canvas, s: String) {
        val w = d.measure(s, 18f, false) + 60
        d.window(c, 640 - w / 2, 590f, 640 + w / 2, 636f, theme)
        d.txt(c, s, 640f, 620f, 18f, Colors.WHITE, false, 1)
    }

    // ---------------- utils ----------------
    private fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private fun hms(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun playTime(ms: Long): String {
        val m = ms / 60000
        return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
    }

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
