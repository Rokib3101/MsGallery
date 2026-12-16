package com.msgallery.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.min

/** A finger-drawn line. Points are normalised (0..1) so they survive resizing of the preview. */
data class DrawStroke(
    val points: List<Offset>,
    val color: Int,
    val widthFraction: Float, // fraction of the image's shorter side
)

/** Colour adjustments, expressed as one 4x5 colour matrix shared by the preview and the saved file. */
data class FilterState(
    val brightness: Float = 0f,  // -1..1
    val contrast: Float = 1f,    // 0.5..1.5
    val saturation: Float = 1f,  // 0..2
    val grayscale: Boolean = false,
) {
    val isIdentity: Boolean
        get() = !grayscale && brightness == 0f && contrast == 1f && saturation == 1f

    fun matrix(): FloatArray {
        val m = ColorMatrix()
        m.postConcat(ColorMatrix().apply { setSaturation(if (grayscale) 0f else saturation) })
        val t = (1f - contrast) * 127.5f + brightness * 255f
        m.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, t,
                    0f, contrast, 0f, 0f, t,
                    0f, 0f, contrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
        )
        return m.array
    }
}

object BitmapOps {

    /** Width and height of [uri] as it will be shown (EXIF rotation applied), without decoding the pixels. */
    fun size(context: Context, uri: Uri): Pair<Int, Int>? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val swap = orientation in intArrayOf(
            ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE, ExifInterface.ORIENTATION_ROTATE_270,
        )
        return if (swap) bounds.outHeight to bounds.outWidth else bounds.outWidth to bounds.outHeight
    }

    /** Decodes [uri] down to at most [maxDim] pixels on its longest side, honouring EXIF rotation. */
    fun decode(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2

        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null

        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return applyOrientation(bitmap, orientation)
    }

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> { m.setRotate(180f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
            else -> return src
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    fun rotate(src: Bitmap, degrees: Float): Bitmap {
        val m = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    fun flip(src: Bitmap, horizontal: Boolean): Bitmap {
        val m = Matrix().apply { if (horizontal) postScale(-1f, 1f) else postScale(1f, -1f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /** Crops to a rectangle given in normalised (0..1) coordinates. */
    fun crop(src: Bitmap, left: Float, top: Float, right: Float, bottom: Float): Bitmap {
        val x = (left * src.width).toInt().coerceIn(0, src.width - 1)
        val y = (top * src.height).toInt().coerceIn(0, src.height - 1)
        val w = ((right - left) * src.width).toInt().coerceIn(1, src.width - x)
        val h = ((bottom - top) * src.height).toInt().coerceIn(1, src.height - y)
        return Bitmap.createBitmap(src, x, y, w, h)
    }

    /**
     * Cuts out the four-cornered area [quad] (normalised; order top-left, top-right, bottom-right,
     * bottom-left) and stretches it to a straight rectangle, correcting perspective.
     */
    fun perspectiveCrop(src: Bitmap, quad: List<Offset>): Bitmap {
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val p = quad.map { Offset(it.x * w, it.y * h) }
        val outW = max((p[0] - p[1]).getDistance(), (p[3] - p[2]).getDistance()).toInt().coerceIn(1, 3600)
        val outH = max((p[0] - p[3]).getDistance(), (p[1] - p[2]).getDistance()).toInt().coerceIn(1, 3600)
        val from = floatArrayOf(p[0].x, p[0].y, p[1].x, p[1].y, p[2].x, p[2].y, p[3].x, p[3].y)
        val to = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())
        val m = Matrix()
        if (!m.setPolyToPoly(from, 0, to, 0, 4)) return src
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    fun applyFilter(src: Bitmap, matrix: FloatArray): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(matrix))
        }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /** Burns the strokes into a copy of [src]. */
    fun drawStrokes(src: Bitmap, strokes: List<DrawStroke>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (s in strokes) {
            if (s.points.size < 2) continue
            paint.color = s.color
            paint.strokeWidth = s.widthFraction * min(w, h)
            val path = Path()
            path.moveTo(s.points[0].x * w, s.points[0].y * h)
            for (i in 1 until s.points.size) path.lineTo(s.points[i].x * w, s.points[i].y * h)
            canvas.drawPath(path, paint)
        }
        return out
    }
}
