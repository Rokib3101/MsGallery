package com.msgallery.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/**
 * Things laid on top of a picture: watermark text and other photos. Positions are the item's centre
 * as a fraction (0..1) of the picture, sizes are fractions too, so the preview and the saved file match.
 */
sealed interface Overlay {
    val id: Long
    val cx: Float
    val cy: Float
    val alpha: Float
    val rotation: Float // degrees clockwise, 0..359
}

data class TextOverlay(
    override val id: Long,
    val text: String,
    val color: Int,
    val background: Int,          // ARGB, 0 = transparent
    val sizeFrac: Float,          // text height as a fraction of the picture's shorter side
    override val cx: Float,
    override val cy: Float,
    override val alpha: Float = 1f,
    override val rotation: Float = 0f,
) : Overlay

data class ImageOverlay(
    override val id: Long,
    val bitmap: Bitmap,
    val wFrac: Float,             // width as a fraction of the picture's width
    val hFrac: Float,             // height as a fraction of the picture's height
    override val cx: Float,
    override val cy: Float,
    override val alpha: Float = 1f,
    override val rotation: Float = 0f,
    val keepRatio: Boolean = true,
) : Overlay

object Overlays {

    private class TextBox(val lines: List<String>, val size: Float, val lineH: Float, val pad: Float, val rect: RectF, val ascent: Float)

    private fun textPaint(o: TextOverlay, w: Float, h: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = max(4f, o.sizeFrac * min(w, h))
        textAlign = Paint.Align.CENTER
    }

    private fun layout(o: TextOverlay, w: Float, h: Float, paint: Paint): TextBox {
        val lines = o.text.split('\n')
        val fm = paint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val pad = paint.textSize * 0.3f
        val textW = lines.maxOf { paint.measureText(it) }
        val boxW = textW + pad * 2
        val boxH = lineH * lines.size + pad * 2
        val rect = RectF(o.cx * w - boxW / 2, o.cy * h - boxH / 2, o.cx * w + boxW / 2, o.cy * h + boxH / 2)
        return TextBox(lines, paint.textSize, lineH, pad, rect, fm.ascent)
    }

    /** The area an overlay covers on a picture of [w] x [h] pixels (used for drawing, saving and tapping). */
    fun bounds(o: Overlay, w: Float, h: Float): RectF = when (o) {
        is TextOverlay -> layout(o, w, h, textPaint(o, w, h)).rect
        is ImageOverlay -> {
            val bw = o.wFrac * w
            val bh = o.hFrac * h
            RectF(o.cx * w - bw / 2, o.cy * h - bh / 2, o.cx * w + bw / 2, o.cy * h + bh / 2)
        }
    }

    /** True when the point (x, y) on a [w] x [h] picture lies on the (possibly rotated) overlay. */
    fun hit(o: Overlay, w: Float, h: Float, x: Float, y: Float): Boolean {
        val r = bounds(o, w, h)
        val a = Math.toRadians(-o.rotation.toDouble())
        val dx = x - r.centerX()
        val dy = y - r.centerY()
        val lx = (dx * Math.cos(a) - dy * Math.sin(a)).toFloat() + r.centerX()
        val ly = (dx * Math.sin(a) + dy * Math.cos(a)).toFloat() + r.centerY()
        return r.contains(lx, ly)
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        (Color.alpha(color) * alpha.coerceIn(0f, 1f)).toInt().coerceIn(0, 255).let { a ->
            Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        }

    fun draw(canvas: Canvas, w: Float, h: Float, list: List<Overlay>) {
        for (o in list) {
            canvas.save()
            canvas.rotate(o.rotation, o.cx * w, o.cy * h)
            when (o) {
                is TextOverlay -> {
                    if (o.text.isBlank()) {
                        canvas.restore()
                        continue
                    }
                    val paint = textPaint(o, w, h)
                    val box = layout(o, w, h, paint)
                    if (o.background != 0) {
                        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(o.background, o.alpha) }
                        canvas.drawRoundRect(box.rect, box.pad * 0.8f, box.pad * 0.8f, bg)
                    } else {
                        paint.setShadowLayer(box.size * 0.06f, 0f, box.size * 0.03f, withAlpha(0x99000000.toInt(), o.alpha))
                    }
                    paint.color = withAlpha(o.color, o.alpha)
                    val cx = (box.rect.left + box.rect.right) / 2
                    box.lines.forEachIndexed { i, line ->
                        canvas.drawText(line, cx, box.rect.top + box.pad + i * box.lineH - box.ascent, paint)
                    }
                }
                is ImageOverlay -> {
                    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
                        alpha = (o.alpha.coerceIn(0f, 1f) * 255f).toInt()
                    }
                    canvas.drawBitmap(o.bitmap, null, bounds(o, w, h), paint)
                }
            }
            canvas.restore()
        }
    }

    /** Returns a copy of [src] with [list] drawn on it. */
    fun burn(src: Bitmap, list: List<Overlay>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        draw(Canvas(out), out.width.toFloat(), out.height.toFloat(), list)
        return out
    }
}
