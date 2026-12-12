package dev.kevin.jrpglauncher

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** Screensaver: drifting pixel starfield, moon, hills and a big pixel clock. */
class StarDream : DreamService() {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        setContentView(StarView(this))
    }
}

class StarView(ctx: Context) : View(ctx) {
    private val d = Draw(ctx)
    private val rnd = Random(7)
    private data class Star(val x: Float, val y: Float, val size: Float, val speed: Float, val color: Int, val phase: Long)
    private val stars = List(140) {
        val layer = rnd.nextInt(3)
        Star(rnd.nextFloat() * 1280f, rnd.nextFloat() * 560f,
            floatArrayOf(2f, 3f, 4f)[layer], floatArrayOf(4f, 9f, 18f)[layer],
            intArrayOf(Colors.DIVIDER, Colors.DIM1, Colors.WHITE)[layer], rnd.nextLong(0, 2000))
    }
    private val timeFmt = SimpleDateFormat("h:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("EEEE · MMMM d", Locale.US)
    private val hills = intArrayOf(8, 8, 5, 5, 8, 3, 3, 8, 6, 8, 4, 4, 8, 6, 8, 5, 8, 8)

    override fun onDraw(c: Canvas) {
        val s = minOf(width / 1280f, height / 720f)
        c.save()
        c.translate((width - 1280 * s) / 2, (height - 720 * s) / 2)
        c.scale(s, s)
        d.rect(c, 0f, 0f, 1280f, 720f, Colors.BG)
        val t = SystemClock.uptimeMillis()
        for (st in stars) {
            val x = ((st.x - st.speed * t / 1000f) % 1280f + 1280f) % 1280f
            val on = ((t + st.phase) / 1000) % 4 != 0L
            if (on) d.rect(c, x, st.y, x + st.size, st.y + st.size, st.color)
        }
        // moon
        val u = 6f; val mx = 1050f; val my = 110f
        d.rect(c, mx + 4 * u, my, mx + 8 * u, my + 12 * u, Colors.YELLOW)
        d.rect(c, mx + 2 * u, my + 2 * u, mx + 10 * u, my + 10 * u, Colors.YELLOW)
        d.rect(c, mx + 1 * u, my + 4 * u, mx + 11 * u, my + 8 * u, Colors.YELLOW)
        d.rect(c, mx + 6 * u, my + 1 * u, mx + 12 * u, my + 11 * u, Colors.BG)
        // hills
        val hw = 1280f / hills.size
        for ((i, hgt) in hills.withIndex()) d.rect(c, i * hw, 720f - hgt * 18f, (i + 1) * hw, 720f, Colors.THEMES[0].bottom)
        d.rect(c, 0f, 690f, 1280f, 720f, Colors.DOT)
        // clock
        val now = Date()
        d.txt(c, timeFmt.format(now), 640f, 360f, 96f, Colors.YELLOW, true, 1, Colors.THEMES[0].top)
        d.txt(c, dateFmt.format(now), 640f, 420f, 28f, Colors.DIM1, false, 1)
        c.restore()
        postInvalidateDelayed(100)
    }
}
