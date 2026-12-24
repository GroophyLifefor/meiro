package com.muratkirazkaya.meiro.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** The equaliser measured on sound: tones go through it as the player sends them, and what comes out is weighed. */
@RunWith(RobolectricTestRunner::class)
class EqualizerTest {
    private var gains: List<Float>? = null

    private fun processor(rate: Int = 48000, channels: Int = 2) = EqualizerProcessor { gains }.apply {
        configure(AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT)); flush()
    }

    private fun EqualizerProcessor.play(pcm: ShortArray): ShortArray {
        val out = ArrayList<Short>(pcm.size)
        var at = 0
        while (at < pcm.size) {
            val n = minOf(1920, pcm.size - at)
            val b = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until n) b.putShort(pcm[at + i])
            b.flip(); queueInput(b); at += n
            val o = output; while (o.hasRemaining()) out += o.short
        }
        return out.toShortArray()
    }

    private fun tone(f: Double, level: Double, rate: Int = 48000, channels: Int = 2, seconds: Double = 1.0) =
        ShortArray((rate * seconds).toInt() * channels) { (sin(2 * PI * f * (it / channels) / rate) * level * 32767).toInt().toShort() }

    private fun rms(a: ShortArray): Double { val t = a.drop(a.size / 2); return sqrt(t.sumOf { it.toDouble() * it } / t.size) }
    private fun db(f: Double, rate: Int = 48000, channels: Int = 2): Double =
        tone(f, 0.1, rate, channels).let { 20 * log10(rms(processor(rate, channels).play(it)) / rms(it)) }

    @Test fun offTheSoundIsUntouched() {
        val t = tone(440.0, 0.9)
        assertArrayEquals(t, processor().play(t))
    }

    @Test fun aBandRaisesItsOwnFrequencyAndNotTheFarOnes() {
        for (rate in listOf(44100, 48000)) for (ch in listOf(1, 2)) {
            gains = List(10) { if (it == 5) 6f else 0f }
            assertEquals("the raised band", 6.0, db(1000.0, rate, ch) - db(62.0, rate, ch), 0.2)
            gains = List(10) { if (it == 5) -9f else 0f }
            assertEquals("the cut band", -9.0, db(1000.0, rate, ch) - db(62.0, rate, ch), 0.2)
        }
    }

    @Test fun noCurveDistortsAFullTone() {
        val curves = Equalizer.PRESETS.map { it.bands } + listOf(List(10) { 12f }, List(10) { if (it % 2 == 0) 12f else -12f })
        for (c in curves) for (f in listOf(31.0, 45.0, 62.0, 88.0, 125.0, 1000.0, 4000.0, 8000.0, 16000.0)) {
            gains = c
            val top = processor().play(tone(f, 0.99)).drop(48000).maxOf { abs(it.toInt()) }
            assertTrue("$c at $f reaches $top", top < 32767)
        }
    }

    @Test fun movingASliderDoesNotClick() {
        val p = processor()
        gains = Equalizer.FLAT
        val t = tone(200.0, 0.3, seconds = 0.5)
        val whole = p.play(t).toMutableList()
        gains = List(10) { if (it == 3) 12f else 0f }; whole += p.play(t).toList()
        gains = null; whole += p.play(t).toList()
        val left = whole.filterIndexed { i, _ -> i % 2 == 0 }
        val jump = left.zipWithNext { a, b -> abs(a - b) }.max()
        // The tone's own steepest step is 257 at this level; a cut in the sound would jump by thousands.
        assertTrue("the largest step is $jump", jump < 400)
        assertEquals("and it ends untouched", t.last(), whole.last())
    }

    @Test fun aSampleRateTooLowForTheHighBandsLeavesThemOut() {
        gains = Equalizer.FLAT.toMutableList().also { it[9] = 12f; it[8] = 12f }
        val out = processor(16000, 1).play(tone(500.0, 0.5, 16000, 1))
        assertTrue(rms(out) > 1000)
    }

    @Test fun theBandsAreKeptAndBrokenOnesAreFlat() {
        for (p in Equalizer.PRESETS) { assertEquals(p.bands, Equalizer.read(Equalizer.write(p.bands))); assertEquals(p.name, Equalizer.nameOf(p.bands)) }
        assertEquals(Equalizer.FLAT, Equalizer.read(null)); assertEquals(Equalizer.FLAT, Equalizer.read("1,2")); assertEquals(Equalizer.FLAT, Equalizer.read("a,b,c,d,e,f,g,h,i,j"))
        assertEquals(Equalizer.FLAT, Equalizer.read(List(10) { "NaN" }.joinToString(",")))
        assertEquals(12f, Equalizer.read(List(10) { "99" }.joinToString(",")).first())
        assertEquals("Kendi ayarın", Equalizer.nameOf(List(10) { 1f }))
    }
}
