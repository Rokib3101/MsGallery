package com.msgallery.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * "Magic Colour": makes a photographed page look like a clean scan.
 *
 * 1. Estimate the lighting / paper colour across the picture (a coarse, text-free background map).
 * 2. Divide every pixel by that map, so shadows and colour casts disappear and paper becomes white.
 * 3. Push the levels with a gentle S-curve so ink gets darker and colours stay vivid.
 * 4. Sharpen a little so thin text stays crisp.
 */
/** The two "clean scan" looks: full Magic Colour, or the gentler Clean Shadow. */
enum class ScanFilter(val label: String) { MAGIC("Magic Colour"), SHADOW("Clean Shadow") }

object MagicColor {

    private const val GRID = 96            // cells along the longer side of the background map
    private const val BLACK = 0.20f        // anything darker than 20 % of the paper tone becomes black
    private const val WHITE = 0.92f        // anything brighter than 92 % becomes pure white
    private const val SATURATION = 1.25f
    private const val SHARPEN = 0.35f
    private const val MIN_BACKGROUND = 30f // avoids dividing by ~0 on dark photos

    private class Field(
        val cell: Int,
        val w: Int,
        val h: Int,
        val r: FloatArray,
        val g: FloatArray,
        val b: FloatArray,
    )

    /**
     * Returns a new bitmap with the filter fully applied. [src] is not modified.
     * [ScanFilter.SHADOW] only evens out the lighting (soft shadows, page-edge shade) and turns light
     * tinted areas neutral; it keeps the page's own look, with no contrast boost or sharpening.
     */
    fun apply(src: Bitmap, filter: ScanFilter = ScanFilter.MAGIC): Bitmap {
        val shadow = filter == ScanFilter.SHADOW
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val field = estimateBackground(pixels, w, h, if (shadow) 128 else GRID)
        if (shadow) {
            brightestNeighbour(field, 1) // follows narrow shaded bands, so they get lit up too
            boxBlur(field, 1)
            boxBlur(field, 1)
        } else {
            maxFilter(field, 4)
            boxBlur(field, 2)
            boxBlur(field, 2)
        }

        flatten(pixels, w, h, field, shadow)
        if (!shadow) sharpen(pixels, w, h)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /** Draws [over] on top of [base] with the given opacity (0..1). */
    fun blend(base: Bitmap, over: Bitmap, alpha: Float): Bitmap {
        val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(base, 0f, 0f, null)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt() }
        canvas.drawBitmap(over, 0f, 0f, paint)
        return out
    }

    // --- Background estimation ---------------------------------------------------------------

    private fun estimateBackground(px: IntArray, w: Int, h: Int, grid: Int): Field {
        val cell = max(1, ceil(max(w, h) / grid.toDouble()).toInt())
        val cw = (w + cell - 1) / cell
        val ch = (h + cell - 1) / cell
        val sr = FloatArray(cw * ch)
        val sg = FloatArray(cw * ch)
        val sb = FloatArray(cw * ch)
        val cnt = IntArray(cw * ch)
        for (y in 0 until h) {
            val rowBase = (y / cell) * cw
            val o = y * w
            for (x in 0 until w) {
                val p = px[o + x]
                val i = rowBase + x / cell
                sr[i] += ((p shr 16) and 0xFF).toFloat()
                sg[i] += ((p shr 8) and 0xFF).toFloat()
                sb[i] += (p and 0xFF).toFloat()
                cnt[i]++
            }
        }
        for (i in cnt.indices) {
            val n = max(1, cnt[i]).toFloat()
            sr[i] /= n; sg[i] /= n; sb[i] /= n
        }
        return Field(cell, cw, ch, sr, sg, sb)
    }

    /** Grey-scale dilation: replaces each cell by the brightest neighbour, which removes dark text. */
    private fun maxFilter(f: Field, radius: Int) {
        for (arr in arrayOf(f.r, f.g, f.b)) {
            val tmp = FloatArray(arr.size)
            for (y in 0 until f.h) for (x in 0 until f.w) {
                var m = 0f
                for (k in max(0, x - radius)..min(f.w - 1, x + radius)) m = max(m, arr[y * f.w + k])
                tmp[y * f.w + x] = m
            }
            for (y in 0 until f.h) for (x in 0 until f.w) {
                var m = 0f
                for (k in max(0, y - radius)..min(f.h - 1, y + radius)) m = max(m, tmp[k * f.w + x])
                arr[y * f.w + x] = m
            }
        }
    }

    /** Replaces each cell by the colour of the brightest cell around it (all three channels from one cell). */
    private fun brightestNeighbour(f: Field, radius: Int) {
        val outR = FloatArray(f.r.size)
        val outG = FloatArray(f.g.size)
        val outB = FloatArray(f.b.size)
        for (y in 0 until f.h) for (x in 0 until f.w) {
            var best = y * f.w + x
            var bestLuma = -1f
            for (yy in max(0, y - radius)..min(f.h - 1, y + radius)) {
                for (xx in max(0, x - radius)..min(f.w - 1, x + radius)) {
                    val i = yy * f.w + xx
                    val l = 0.299f * f.r[i] + 0.587f * f.g[i] + 0.114f * f.b[i]
                    if (l > bestLuma) { bestLuma = l; best = i }
                }
            }
            val o = y * f.w + x
            outR[o] = f.r[best]; outG[o] = f.g[best]; outB[o] = f.b[best]
        }
        System.arraycopy(outR, 0, f.r, 0, outR.size)
        System.arraycopy(outG, 0, f.g, 0, outG.size)
        System.arraycopy(outB, 0, f.b, 0, outB.size)
    }

    private fun boxBlur(f: Field, radius: Int) {
        for (arr in arrayOf(f.r, f.g, f.b)) {
            val tmp = FloatArray(arr.size)
            for (y in 0 until f.h) for (x in 0 until f.w) {
                var s = 0f
                var n = 0
                for (k in max(0, x - radius)..min(f.w - 1, x + radius)) { s += arr[y * f.w + k]; n++ }
                tmp[y * f.w + x] = s / n
            }
            for (y in 0 until f.h) for (x in 0 until f.w) {
                var s = 0f
                var n = 0
                for (k in max(0, y - radius)..min(f.h - 1, y + radius)) { s += tmp[k * f.w + x]; n++ }
                arr[y * f.w + x] = s / n
            }
        }
    }

    // --- Flatten + levels --------------------------------------------------------------------

    private fun flatten(px: IntArray, w: Int, h: Int, f: Field, shadow: Boolean) {
        val cell = f.cell.toFloat()
        // Horizontal sampling positions are the same for every row, so compute them once.
        val x0 = IntArray(w)
        val x1 = IntArray(w)
        val fx = FloatArray(w)
        for (x in 0 until w) {
            val gx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, (f.w - 1).toFloat())
            val i0 = gx.toInt()
            x0[x] = i0
            x1[x] = min(f.w - 1, i0 + 1)
            fx[x] = gx - i0
        }
        val black = if (shadow) 0f else BLACK
        val white = if (shadow) 0.93f else WHITE
        val range = white - black
        for (y in 0 until h) {
            val gy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, (f.h - 1).toFloat())
            val y0 = gy.toInt()
            val y1 = min(f.h - 1, y0 + 1)
            val fy = gy - y0
            val o = y * w
            for (x in 0 until w) {
                val p = px[o + x]
                val br = max(MIN_BACKGROUND, bilerp(f.r, f.w, x0[x], x1[x], fx[x], y0, y1, fy))
                val bg = max(MIN_BACKGROUND, bilerp(f.g, f.w, x0[x], x1[x], fx[x], y0, y1, fy))
                val bb = max(MIN_BACKGROUND, bilerp(f.b, f.w, x0[x], x1[x], fx[x], y0, y1, fy))
                var r = level((((p shr 16) and 0xFF) / br - black) / range, !shadow)
                var g = level((((p shr 8) and 0xFF) / bg - black) / range, !shadow)
                var b = level(((p and 0xFF) / bb - black) / range, !shadow)
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val sat = if (shadow) {
                    // Light areas (paper, shaded page edge) lose their tint; dark ink and strong colour stay.
                    val x = ((luma - 0.55f) / 0.35f).coerceIn(0f, 1f)
                    1f - x * x * (3f - 2f * x)
                } else SATURATION
                r = (luma + (r - luma) * sat).coerceIn(0f, 1f)
                g = (luma + (g - luma) * sat).coerceIn(0f, 1f)
                b = (luma + (b - luma) * sat).coerceIn(0f, 1f)
                px[o + x] = (p and (0xFF shl 24)) or
                    ((r * 255f + 0.5f).toInt() shl 16) or
                    ((g * 255f + 0.5f).toInt() shl 8) or
                    (b * 255f + 0.5f).toInt()
            }
        }
    }

    private fun bilerp(
        a: FloatArray, stride: Int,
        x0: Int, x1: Int, fx: Float, y0: Int, y1: Int, fy: Float,
    ): Float {
        val top = a[y0 * stride + x0] * (1f - fx) + a[y0 * stride + x1] * fx
        val bottom = a[y1 * stride + x0] * (1f - fx) + a[y1 * stride + x1] * fx
        return top * (1f - fy) + bottom * fy
    }

    /** Clamps to 0..1, optionally with a gentle S-curve for extra contrast. */
    private fun level(v: Float, smooth: Boolean): Float {
        val t = v.coerceIn(0f, 1f)
        return if (smooth) t * t * (3f - 2f * t) * 0.6f + t * 0.4f else t
    }

    // --- Sharpen -----------------------------------------------------------------------------

    /** 3x3 cross sharpen, done in place using three row buffers so no second full-size copy is needed. */
    private fun sharpen(px: IntArray, w: Int, h: Int) {
        if (w < 3 || h < 3) return
        var above = IntArray(w)
        var cur = IntArray(w)
        System.arraycopy(px, 0, cur, 0, w)
        System.arraycopy(px, 0, above, 0, w) // top edge: row -1 == row 0
        val below = IntArray(w)
        for (y in 0 until h) {
            val ny = min(h - 1, y + 1)
            System.arraycopy(px, ny * w, below, 0, w)
            val o = y * w
            for (x in 0 until w) {
                val xl = max(0, x - 1)
                val xr = min(w - 1, x + 1)
                val c = cur[x]
                val r = sharpChannel(16, c, cur[xl], cur[xr], above[x], below[x])
                val g = sharpChannel(8, c, cur[xl], cur[xr], above[x], below[x])
                val b = sharpChannel(0, c, cur[xl], cur[xr], above[x], below[x])
                px[o + x] = (c and (0xFF shl 24)) or (r shl 16) or (g shl 8) or b
            }
            // rotate: this row's original becomes "above"; the row below becomes current
            val t = above
            above = cur
            cur = t
            System.arraycopy(below, 0, cur, 0, w)
        }
    }

    private fun sharpChannel(shift: Int, c: Int, l: Int, r: Int, u: Int, d: Int): Int {
        val cc = (c shr shift) and 0xFF
        val sum = ((l shr shift) and 0xFF) + ((r shr shift) and 0xFF) +
            ((u shr shift) and 0xFF) + ((d shr shift) and 0xFF)
        val v = cc + SHARPEN * (4 * cc - sum)
        return (v + 0.5f).toInt().coerceIn(0, 255)
    }
}
