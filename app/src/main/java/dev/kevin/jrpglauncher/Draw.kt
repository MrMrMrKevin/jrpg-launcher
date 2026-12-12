package dev.kevin.jrpglauncher

import android.content.Context
import android.graphics.*
import android.graphics.Typeface

/** Shared drawing helpers: JRPG windows, pixel hand cursor, bars, dotted background. */
class Draw(ctx: Context) {
    val pixel: Typeface = ctx.resources.getFont(R.font.press_start)
    val dot: Typeface = ctx.resources.getFont(R.font.dotgothic)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pix = Paint().apply { isAntiAlias = false }

    private val bgPaint: Paint = Paint().apply {
        val bmp = Bitmap.createBitmap(6, 6, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Colors.BG)
        bmp.setPixel(3, 3, Colors.DOT)
        shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    fun background(c: Canvas, w: Float, h: Float) = c.drawRect(0f, 0f, w, h, bgPaint)

    fun window(c: Canvas, l: Float, t: Float, r: Float, b: Float, th: Colors.WinTheme, border: Int = Colors.BORDER) {
        fill.shader = null
        fill.color = Colors.OUTLINE
        c.drawRoundRect(l - 3, t - 3, r + 3, b + 3, 13f, 13f, fill)
        fill.shader = LinearGradient(0f, t, 0f, b, th.top, th.bottom, Shader.TileMode.CLAMP)
        c.drawRoundRect(l, t, r, b, 10f, 10f, fill)
        fill.shader = null
        stroke.color = th.inner; stroke.strokeWidth = 2f
        c.drawRoundRect(l + 4f, t + 4f, r - 4f, b - 4f, 7f, 7f, stroke)
        stroke.color = border; stroke.strokeWidth = 3f
        c.drawRoundRect(l + 1.5f, t + 1.5f, r - 1.5f, b - 1.5f, 9f, 9f, stroke)
    }

    fun rect(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float = 0f) {
        fill.shader = null; fill.color = color
        if (radius > 0) c.drawRoundRect(l, t, r, b, radius, radius, fill) else c.drawRect(l, t, r, b, fill)
    }

    fun line(c: Canvas, x1: Float, y: Float, x2: Float, color: Int) = rect(c, x1, y, x2, y + 2f, color)

    /** Text helper. align: 0 left, 1 center, 2 right. Returns drawn width. */
    fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, pixelFont: Boolean = false,
            align: Int = 0, shadow: Int? = null, maxW: Float = 0f): Float {
        text.typeface = if (pixelFont) pixel else dot
        text.textSize = size
        var str = slashZeros(s)
        if (maxW > 0 && text.measureText(str) > maxW) {
            while (str.length > 1 && text.measureText("$str…") > maxW) str = str.dropLast(1)
            str = "$str…"
        }
        val w = text.measureText(str)
        val x0 = when (align) { 1 -> x - w / 2; 2 -> x - w; else -> x }
        if (shadow != null) { text.color = shadow; c.drawText(str, x0 + size * 0.09f, y + size * 0.09f, text) }
        text.color = color
        c.drawText(str, x0, y, text)
        return w
    }

    fun measure(s: String, size: Float, pixelFont: Boolean): Float {
        text.typeface = if (pixelFont) pixel else dot
        text.textSize = size
        return text.measureText(slashZeros(s))
    }

    /** Every 0 is drawn as a slashed zero (both fonts have the Ø glyph). */
    private fun slashZeros(s: String) = if ('0' in s) s.replace('0', 'Ø') else s

    /** Chunky progress/level bar. frac 0..1. */
    fun bar(c: Canvas, l: Float, t: Float, r: Float, frac: Float, color: Int, border: Int = Colors.BORDER) {
        val b = t + 12f
        rect(c, l, t, r, b, border, 3f)
        rect(c, l + 2, t + 2, r - 2, b - 2, Colors.OUTLINE, 2f)
        val f = frac.coerceIn(0f, 1f)
        if (f > 0) rect(c, l + 2, t + 2, l + 2 + (r - l - 4) * f, b - 2, color, 1f)
    }

    /** 20x14 pixel hand pointing left (finger tip at x=0), scaled. flip=true points right. */
    fun hand(c: Canvas, x: Float, y: Float, scale: Float, flip: Boolean = false) {
        // White glove pixels (x, y, w, h) on a 20x14 grid
        val white = arrayOf(
            intArrayOf(0, 4, 10, 4), intArrayOf(10, 2, 2, 2), intArrayOf(12, 4, 6, 2),
            intArrayOf(10, 4, 2, 2), intArrayOf(6, 6, 14, 4), intArrayOf(8, 10, 10, 2), intArrayOf(10, 4, 8, 6)
        )
        val dark = arrayOf(
            intArrayOf(0, 4, 10, 1), intArrayOf(0, 5, 1, 2), intArrayOf(0, 7, 6, 1),
            intArrayOf(12, 2, 1, 2), intArrayOf(18, 6, 1, 4), intArrayOf(8, 12, 10, 1)
        )
        fun px(r: IntArray, color: Int) {
            pix.color = color
            val rx = if (flip) 20 - r[0] - r[2] else r[0]
            c.drawRect(x + rx * scale, y + r[1] * scale, x + (rx + r[2]) * scale, y + (r[1] + r[3]) * scale, pix)
        }
        white.forEach { px(it, Colors.WHITE) }
        dark.forEach { px(it, Colors.OUTLINE) }
    }

    /** App icon in a portrait frame, drawn with hard pixels (no smoothing). */
    fun pixelIcon(c: Canvas, bmp: Bitmap, l: Float, t: Float, size: Float) {
        rect(c, l - 2, t - 2, l + size + 2, t + size + 2, Colors.BORDER, 4f)
        rect(c, l, t, l + size, t + size, Colors.OUTLINE, 3f)
        pix.isFilterBitmap = false
        c.drawBitmap(bmp, null, RectF(l, t, l + size, t + size), pix)
    }

    /** Pre-pixelated bitmap scaled up with no smoothing, optionally in a white thumbnail frame. */
    fun pixelArt(c: Canvas, bmp: Bitmap, l: Float, t: Float, w: Float, h: Float, frame: Boolean = true) {
        if (frame) rect(c, l - 3, t - 3, l + w + 3, t + h + 3, Colors.BORDER, 4f)
        pix.isFilterBitmap = false
        c.drawBitmap(bmp, null, RectF(l, t, l + w, t + h), pix)
    }

    /** Rectangle outline. */
    fun box(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, w: Float = 3f) {
        rect(c, l, t, r, t + w, color); rect(c, l, b - w, r, b, color)
        rect(c, l, t, l + w, b, color); rect(c, r - w, t, r, b, color)
    }

    /**
     * 100x60-style pixel-art thumbnail placeholder (20x12 grid) tinted with [color]: night sky,
     * moon, hills and a play triangle. Stands in for Watch Next thumbnails until a later version.
     */
    fun placeholder(c: Canvas, l: Float, t: Float, w: Float, h: Float, color: Int) {
        rect(c, l - 3, t - 3, l + w + 3, t + h + 3, Colors.BORDER, 4f)
        rect(c, l, t, l + w, t + h, Colors.OUTLINE)
        val ux = w / 20f; val uy = h / 12f
        fun p(x: Int, y: Int, pw: Int, ph: Int, col: Int) =
            rect(c, l + x * ux, t + y * uy, l + (x + pw) * ux, t + (y + ph) * uy, col)
        val sky1 = Colors.mix(color, Colors.OUTLINE, 0.82f)
        val sky2 = Colors.mix(color, Colors.OUTLINE, 0.65f)
        p(0, 0, 20, 4, sky1); p(0, 4, 20, 4, sky2)
        p(3, 1, 1, 1, Colors.DIM1); p(8, 2, 1, 1, Colors.DIM2); p(12, 1, 1, 1, Colors.DIM1)
        p(15, 1, 3, 3, Colors.mix(Colors.YELLOW, color, 0.25f)); p(17, 1, 1, 1, sky1)
        val hills = intArrayOf(5, 5, 4, 4, 5, 6, 6, 5, 4, 3, 3, 4, 5, 5, 6, 6, 5, 4, 4, 5)
        val hill = Colors.mix(color, Colors.OUTLINE, 0.45f)
        for (x in 0 until 20) p(x, 12 - hills[x], 1, hills[x], hill)
        p(0, 10, 20, 2, color)
        // play triangle
        p(9, 3, 1, 5, Colors.WHITE); p(10, 4, 1, 3, Colors.WHITE); p(11, 5, 1, 1, Colors.WHITE)
    }
}
