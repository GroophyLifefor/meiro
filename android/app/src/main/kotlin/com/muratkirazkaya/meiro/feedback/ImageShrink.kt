package com.muratkirazkaya.meiro.feedback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A chosen picture as the server takes it: the longest side at most [MAX_SIDE], upright (a photo's EXIF turn is drawn in),
 * JPEG, without anything else the file carried (a photo's location). A huge photo is read already sampled down, so it is
 * never in memory whole.
 */
object ImageShrink {
    const val MAX_SIDE = 2000
    const val QUALITY = 85
    const val MAX_BYTES = 2L shl 20

    /** Writes the picture [open] reads into [to]; false when it is not a picture this phone can read. */
    fun shrink(open: () -> InputStream?, to: File, maxBytes: Long = MAX_BYTES): Boolean = try {
        val out = draw(open)
        if (out == null) false
        else try { write(out, to, maxBytes) } finally { out.recycle() }
    } catch (e: Exception) {
        com.muratkirazkaya.meiro.applog.Log.i(TAG, "feedback: a picture could not be read: $e"); false
    } catch (e: OutOfMemoryError) {
        com.muratkirazkaya.meiro.applog.Log.i(TAG, "feedback: no memory for a picture"); false
    }.also { if (!it) to.delete() }

    /** Half as large again and again while the longest side stays at [MAX_SIDE] or more. */
    fun sample(w: Int, h: Int): Int {
        var s = 1
        while (max(w, h) / (s * 2) >= MAX_SIDE) s *= 2
        return s
    }

    private fun draw(open: () -> InputStream?): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (open() ?: return null).use { BitmapFactory.decodeStream(it, null, size) }
        if (size.outWidth <= 0 || size.outHeight <= 0) return null
        val turn = try { open()?.use { matrix(ExifInterface(it)) } } catch (_: Exception) { null } ?: Matrix()
        val read = open()?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                inSampleSize = sample(size.outWidth, size.outHeight)
                inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            })
        } ?: return null
        try {
            val k = minOf(1f, MAX_SIDE.toFloat() / max(read.width, read.height))
            turn.preScale(k, k)
            // The turned picture's corner may lie left of or above 0,0: it is moved back.
            val box = android.graphics.RectF(0f, 0f, read.width.toFloat(), read.height.toFloat()).also { turn.mapRect(it) }
            turn.postTranslate(-box.left, -box.top)
            val out = Bitmap.createBitmap(max(1, box.width().roundToInt()), max(1, box.height().roundToInt()), Bitmap.Config.ARGB_8888)
            Canvas(out).apply {
                drawColor(Color.WHITE) // JPEG has no transparency
                drawBitmap(read, turn, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            return out
        } finally { read.recycle() }
    }

    private fun matrix(exif: ExifInterface): Matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }

    private fun write(b: Bitmap, to: File, maxBytes: Long): Boolean {
        for (q in intArrayOf(QUALITY, 70, 55, 40)) {
            if (!to.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, q, it) }) return false
            if (to.length() <= maxBytes) return true
        }
        return false
    }

    private const val TAG = "MeiroFeedback"
}
