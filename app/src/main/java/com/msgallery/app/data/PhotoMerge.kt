package com.msgallery.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class MergeLayout(val label: String) {
    HORIZONTAL("Horizontal"), VERTICAL("Vertical"), GRID("Grid")
}

/**
 * Joins photos edge to edge. Every row is scaled so all its photos share one height and the row
 * fills the full width, so there is never a border, gap or cropped edge, whatever the photo sizes.
 */
object PhotoMerge {
    private const val MAX_SIDE = 4096.0
    private const val MAX_PIXELS = 12_000_000.0

    fun merge(context: Context, uris: List<Uri>, layout: MergeLayout, columns: Int): Bitmap? {
        if (uris.size < 2) return null
        val sizes = uris.map { BitmapOps.size(context, it) ?: return null }
        val aspect = sizes.map { it.first.toDouble() / it.second }

        val perRow = when (layout) {
            MergeLayout.HORIZONTAL -> uris.size
            MergeLayout.VERTICAL -> 1
            MergeLayout.GRID -> columns.coerceIn(2, uris.size)
        }
        val rows = uris.indices.toList().chunked(perRow)
        val rowAspect = rows.map { r -> r.sumOf { aspect[it] } }

        // Widest layout that doesn't enlarge any photo beyond its real size.
        var width = Double.MAX_VALUE
        rows.forEachIndexed { ri, row ->
            for (i in row) width = min(width, sizes[i].first * rowAspect[ri] / aspect[i])
        }
        var rowHeights = rows.indices.map { width / rowAspect[it] }
        var total = rowHeights.sum()
        val f = minOf(1.0, MAX_SIDE / max(width, total), sqrt(MAX_PIXELS / (width * total)))
        width *= f
        rowHeights = rowHeights.map { it * f }
        total *= f

        val outW = width.roundToInt().coerceAtLeast(1)
        val outH = total.roundToInt().coerceAtLeast(1)
        val out = try {
            Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            return null
        }
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        var yCum = 0.0
        rows.forEachIndexed { ri, row ->
            val top = yCum.roundToInt()
            yCum += rowHeights[ri]
            val bottom = if (ri == rows.lastIndex) outH else yCum.roundToInt()
            var xCum = 0.0
            row.forEachIndexed { ci, i ->
                val left = xCum.roundToInt()
                xCum += aspect[i] / rowAspect[ri] * outW
                val right = if (ci == row.lastIndex) outW else xCum.roundToInt()
                val dest = Rect(left, top, right, bottom)
                // Ask for up to twice the needed size so the downscale stays sharp.
                val bmp = BitmapOps.decode(context, uris[i], max(dest.width(), dest.height()) * 2)
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, dest, paint)
                    bmp.recycle()
                }
            }
        }
        return out
    }
}
