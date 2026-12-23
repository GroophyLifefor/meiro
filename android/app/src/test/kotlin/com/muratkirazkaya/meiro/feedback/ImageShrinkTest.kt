package com.muratkirazkaya.meiro.feedback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageShrinkTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Left half red, right half blue; the top edge's left quarter green. */
    private fun picture(w: Int, h: Int, format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG): File {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val p = Paint()
        Canvas(b).apply {
            drawColor(Color.RED); p.color = Color.BLUE; drawRect(w / 2f, 0f, w.toFloat(), h.toFloat(), p)
            p.color = Color.GREEN; drawRect(0f, 0f, w / 4f, h / 4f, p)
        }
        return tmp.newFile().also { f -> f.outputStream().use { b.compress(format, 95, it) } }
    }
    private fun shrink(f: File): Bitmap? { val to = File(tmp.root, "out.jpg"); return if (ImageShrink.shrink({ f.inputStream() }, to)) BitmapFactory.decodeFile(to.path) else null.also { assertFalse(to.exists()) } }
    private fun Bitmap.near(x: Float, y: Float): String { val c = getPixel((x * width).toInt(), (y * height).toInt()); return listOf("red" to Color.RED, "blue" to Color.BLUE, "green" to Color.GREEN, "white" to Color.WHITE).minByOrNull { (_, k) -> Math.abs(Color.red(c) - Color.red(k)) + Math.abs(Color.green(c) - Color.green(k)) + Math.abs(Color.blue(c) - Color.blue(k)) }!!.first }

    @Test fun theLongestSideIsTwoThousandAtMost() {
        shrink(picture(5000, 2500))!!.let { assertEquals(2000 to 1000, it.width to it.height); assertEquals("green", it.near(.1f, .1f)); assertEquals("blue", it.near(.9f, .5f)) }
        shrink(picture(1080, 2400))!!.let { assertEquals(900 to 2000, it.width to it.height) }
        shrink(picture(300, 200))!!.let { assertEquals("a small one is not made larger", 300 to 200, it.width to it.height) }
    }

    @Test fun aHugePhotoIsReadSampled() {
        assertEquals(1, ImageShrink.sample(3999, 100)); assertEquals(2, ImageShrink.sample(4000, 3000)); assertEquals(4, ImageShrink.sample(12000, 9000)); assertEquals(8, ImageShrink.sample(100, 16320))
    }

    @Test fun aTurnedPhotoIsDrawnUpright() {
        // Where the stored picture's green corner (its top left) must come out.
        val corners = mapOf(
            ExifInterface.ORIENTATION_ROTATE_90 to (.9f to .1f), ExifInterface.ORIENTATION_ROTATE_180 to (.9f to .9f), ExifInterface.ORIENTATION_ROTATE_270 to (.1f to .9f),
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL to (.9f to .1f), ExifInterface.ORIENTATION_FLIP_VERTICAL to (.1f to .9f),
            ExifInterface.ORIENTATION_TRANSPOSE to (.1f to .1f), ExifInterface.ORIENTATION_TRANSVERSE to (.9f to .9f),
        )
        for ((o, at) in corners) {
            val f = picture(2400, 1200)
            ExifInterface(f).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "$o"); setAttribute(ExifInterface.TAG_GPS_LATITUDE, "41/1,0/1,0/1"); saveAttributes() }
            val b = shrink(f)!!
            val sideways = o !in listOf(ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_HORIZONTAL, ExifInterface.ORIENTATION_FLIP_VERTICAL)
            assertEquals("orientation $o", if (sideways) 1000 to 2000 else 2000 to 1000, b.width to b.height)
            assertEquals("orientation $o", "green", b.near(at.first, at.second))
            val out = ExifInterface(File(tmp.root, "out.jpg"))
            assertTrue(out.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) in 0..1); assertNull(out.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        }
    }

    @Test fun aTransparentPngGetsAWhiteGround() {
        val b = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val f = tmp.newFile().also { x -> x.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        assertEquals("white", shrink(f)!!.near(.5f, .5f))
    }

    @Test fun whatIsNotAPictureIsRefused() {
        assertNull(shrink(tmp.newFile().apply { writeText("not a picture") })); assertNull(shrink(tmp.newFile()))
        val to = File(tmp.root, "out.jpg")
        assertFalse(ImageShrink.shrink({ null }, to)); assertFalse(ImageShrink.shrink({ throw SecurityException("gone") }, to)); assertFalse(to.exists())
    }

    @Test fun aHeavyPictureGetsALowerQuality() {
        val b = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888); val r = java.util.Random(1)
        b.setPixels(IntArray(640_000) { r.nextInt() or (0xff shl 24) }, 0, 800, 0, 0, 800, 800)
        val f = tmp.newFile().also { x -> x.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val to = File(tmp.root, "out.jpg")
        assertTrue(ImageShrink.shrink({ f.inputStream() }, to)); val full = to.length()
        assertTrue(ImageShrink.shrink({ f.inputStream() }, to, maxBytes = full - 1)); assertTrue(to.length() < full)
        assertFalse(ImageShrink.shrink({ f.inputStream() }, to, maxBytes = 100)); assertFalse(to.exists())
    }
}
