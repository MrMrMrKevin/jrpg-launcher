package dev.kevin.jrpglauncher

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Screensaver. Mode is chosen on the SYSTEM page: a photo slideshow from /sdcard/Pictures/Screensaver,
 * or the drifting pixel starfield (also used whenever there are no readable photos).
 */
class StarDream : DreamService() {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        setContentView(saverView(this))
    }
}

/** "Screensaver now" on the SYSTEM page: shows the screensaver until any key is pressed. */
class SaverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val v = saverView(this)
        @Suppress("DEPRECATION")
        v.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        setContentView(v)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) return super.onKeyDown(keyCode, event)
        finish()
        return true
    }
}

fun saverView(ctx: Context): View {
    val mode = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("saver", "photos")
    if (mode == "photos") {
        val files = Photos.list()
        if (files.isNotEmpty()) return PhotoView(ctx, files)
    }
    return StarView(ctx)
}

object Photos {
    @Suppress("DEPRECATION")
    fun dir() = File(Environment.getExternalStorageDirectory(), "Pictures/Screensaver")

    /** Every .jpg/.jpeg/.png in the folder; empty if it's missing or we lack read permission. */
    fun list(): List<File> = try {
        dir().listFiles()?.filter {
            it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png")
        }.orEmpty()
    } catch (e: Exception) { emptyList() }
}

// ---------------- Starfield ----------------

/** Drifting pixel starfield, moon, hills and a big pixel clock, on the 1280x720 design canvas. */
class StarScene(ctx: Context) {
    private val d = Draw(ctx)
    private val rnd = Random(7)
    private class Star(val x: Float, val y: Float, val size: Float, val speed: Float, val color: Int, val phase: Long)
    private val stars = List(140) {
        val layer = rnd.nextInt(3)
        Star(rnd.nextFloat() * 1280f, rnd.nextFloat() * 560f,
            floatArrayOf(2f, 3f, 4f)[layer], floatArrayOf(4f, 9f, 18f)[layer],
            intArrayOf(Colors.DIVIDER, Colors.DIM1, Colors.WHITE)[layer], rnd.nextLong(0, 2000))
    }
    private val timeFmt = SimpleDateFormat("h:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("EEEE · MMMM d", Locale.US)
    private val hills = intArrayOf(8, 8, 5, 5, 8, 3, 3, 8, 6, 8, 4, 4, 8, 6, 8, 5, 8, 8)

    fun draw(c: Canvas, width: Int, height: Int) {
        val s = minOf(width / 1280f, height / 720f)
        c.drawColor(Colors.BG)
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
    }
}

class StarView(ctx: Context) : View(ctx) {
    private val scene = StarScene(ctx)
    override fun onDraw(c: Canvas) {
        scene.draw(c, width, height)
        postInvalidateDelayed(100)
    }
}

// ---------------- Photo slideshow ----------------

/**
 * Shuffled photo slideshow: each photo fades in (1.5 s), stays 12 s with a slow Ken Burns pan/zoom,
 * then the next one fades in over it. Photos are center-cropped to fill the screen, decoded with
 * inSampleSize on a background thread. A small JRPG clock window sits in the bottom-right corner.
 */
class PhotoView(ctx: Context, private val files: List<File>) : View(ctx) {
    companion object {
        const val FADE = 1500L
        const val HOLD = 12000L
        const val LIFE = FADE + HOLD + FADE
    }

    private val d = Draw(ctx)
    private val stars by lazy { StarScene(ctx) }
    private val exec = Executors.newSingleThreadExecutor()
    private val rnd = Random(System.nanoTime())
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val timeFmt = SimpleDateFormat("h:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("EEE · MMM d", Locale.US)

    private class Slide(val bmp: Bitmap, val start: Long, val z0: Float, val z1: Float,
                        val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    private var cur: Slide? = null
    private var prev: Slide? = null
    @Volatile private var ready: Bitmap? = null
    @Volatile private var loading = false
    @Volatile private var failures = 0
    @Volatile private var giveUp = false   // no photo could be decoded: show the starfield
    private val queue = ArrayDeque<File>()
    private var lastFile: File? = null

    private fun nextFile(): File {
        if (queue.isEmpty()) {
            var order = files.shuffled(rnd)
            if (order.size > 1 && order.first() == lastFile) order = order.drop(1) + order.first()
            queue.addAll(order)
        }
        return queue.removeFirst().also { lastFile = it }
    }

    private fun requestNext() {
        if (loading || ready != null || giveUp) return
        loading = true
        val f = nextFile()
        val tw = maxOf(width, 1280); val th = maxOf(height, 720)
        exec.execute {
            val b = decode(f, tw, th)
            if (b == null) { failures++; if (failures >= files.size) giveUp = true }
            else { failures = 0; ready = b }
            loading = false
            postInvalidate()
        }
    }

    private fun decode(f: File, tw: Int, th: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        val rot = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
        var w = o.outWidth; var h = o.outHeight
        if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
        if (w <= 0 || h <= 0) null else {
            // Largest power-of-two shrink that still covers the screen.
            var sample = 1
            while (w / (sample * 2) >= tw && h / (sample * 2) >= th) sample *= 2
            val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            if (b == null || rot == 0) b else {
                val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
                if (r != b) b.recycle()
                r
            }
        }
    } catch (e: Throwable) { null }   // includes OutOfMemoryError

    private fun newSlide(b: Bitmap, t: Long): Slide {
        fun r() = rnd.nextFloat() * 2f - 1f
        val zoomIn = rnd.nextBoolean()
        val near = 1.04f; val far = 1.16f
        return Slide(b, t, if (zoomIn) near else far, if (zoomIn) far else near, r(), r(), r(), r())
    }

    private fun drawSlide(c: Canvas, s: Slide, t: Long, alpha: Int) {
        val p = ((t - s.start).toFloat() / LIFE).coerceIn(0f, 1f)
        val w = width.toFloat(); val h = height.toFloat()
        val bw = s.bmp.width.toFloat(); val bh = s.bmp.height.toFloat()
        val z = s.z0 + (s.z1 - s.z0) * p
        val sc = maxOf(w / bw, h / bh) * z
        val slackX = (bw * sc - w) / 2; val slackY = (bh * sc - h) / 2
        val px = s.x0 + (s.x1 - s.x0) * p; val py = s.y0 + (s.y1 - s.y0) * p
        m.setScale(sc, sc)
        m.postTranslate((w - bw * sc) / 2 + px * slackX, (h - bh * sc) / 2 + py * slackY)
        paint.alpha = alpha
        c.drawBitmap(s.bmp, m, paint)
    }

    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis()
        if (giveUp && cur == null) {
            stars.draw(c, width, height)
            postInvalidateDelayed(100)
            return
        }
        c.drawColor(Color.BLACK)
        requestNext()
        val c0 = cur
        if (c0 == null) {
            ready?.let { cur = newSlide(it, t); ready = null; requestNext() }
        } else if (t - c0.start >= FADE + HOLD) {
            // Time for the next photo (if it isn't decoded yet, the current one simply stays longer).
            ready?.let {
                prev?.bmp?.recycle()
                prev = c0
                cur = newSlide(it, t); ready = null
                requestNext()
            }
        }
        val now = cur
        prev?.let { p ->
            if (now == null || t - now.start >= FADE) { p.bmp.recycle(); prev = null } else drawSlide(c, p, t, 255)
        }
        now?.let { drawSlide(c, it, t, (((t - it.start).toFloat() / FADE).coerceIn(0f, 1f) * 255).toInt()) }
        drawClock(c)
        postInvalidateDelayed(33)
    }

    /** Small navy window, bottom-right. Shifts a few pixels each minute so it never burns into an OLED. */
    private fun drawClock(c: Canvas) {
        val s = minOf(width / 1280f, height / 720f)
        c.save()
        c.translate((width - 1280 * s) / 2, (height - 720 * s) / 2)
        c.scale(s, s)
        val k = ((System.currentTimeMillis() / 60000) % 8).toInt()
        val dx = -(k % 4) * 6f; val dy = -(k / 4) * 6f
        val l = 1010f + dx; val t = 614f + dy; val r = 1244f + dx; val b = 692f + dy
        d.window(c, l, t, r, b, Colors.THEMES[0])
        val now = Date()
        d.txt(c, timeFmt.format(now), (l + r) / 2, t + 38f, 22f, Colors.YELLOW, true, 1, Colors.OUTLINE)
        d.txt(c, dateFmt.format(now), (l + r) / 2, t + 64f, 17f, Colors.WHITE, false, 1)
        c.restore()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        exec.shutdownNow()
        cur?.bmp?.recycle(); prev?.bmp?.recycle(); ready?.recycle()
        cur = null; prev = null; ready = null
    }
}
