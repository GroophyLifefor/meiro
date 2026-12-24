package com.muratkirazkaya.meiro.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The ten-band equaliser, the desktop's (`player/equalizer.go`, `eq.go`): the same bands, filters and presets, so a curve
 * sounds the same on both. It is part of the app and not the phone maker's audio effect, which differs from phone to phone.
 */
object Equalizer {
    /** The bands' centres in Hz, ten ISO octaves. */
    val FREQUENCIES = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    /** How far a band may be raised or cut, in dB. */
    const val RANGE_DB = 12f

    val FLAT: List<Float> = List(FREQUENCIES.size) { 0f }

    class Preset(val name: String, vararg bands: Float) { val bands: List<Float> = bands.toList() }

    val PRESETS = listOf(
        Preset("Düz", 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        Preset("Bas", 7.5f, 7f, 5.5f, 3.5f, 1f, 0f, 0f, 0f, 0f, 0f),
        Preset("Tiz", 0f, 0f, 0f, 0f, 0f, 1f, 2.5f, 4f, 5.5f, 7f),
        Preset("Vokal", -2f, -1.5f, 0f, 2.5f, 4.5f, 4.5f, 3f, 1.5f, 0f, -1f),
        Preset("Akustik", 4f, 3.5f, 2f, 1f, 1.5f, 1.5f, 2.5f, 3f, 3.5f, 3f),
        Preset("Pop", -1.5f, -1f, 0f, 2f, 4f, 4f, 2.5f, 0f, -1f, -1.5f),
        Preset("Rock", 5.5f, 4.5f, 3.5f, 1.5f, -1.5f, -1.5f, 1.5f, 4f, 5f, 5.5f),
        Preset("Caz", 4f, 3f, 1.5f, 2f, -1.5f, -1.5f, 0f, 1.5f, 3f, 4f),
        Preset("Klasik", 4f, 3f, 2f, 0f, -1f, -1f, 0f, 2f, 3f, 4f),
        Preset("Elektronik", 6f, 5.5f, 2f, 0f, -2f, -1f, 0f, 2f, 4f, 5.5f),
    )

    /** The name of the preset [bands] are, or that they are the user's own. */
    fun nameOf(bands: List<Float>): String = PRESETS.firstOrNull { it.bands == bands }?.name ?: "Kendi ayarın"

    /** The bands as the settings file keeps them, and back; anything that is not ten gains in range is flat. */
    fun write(bands: List<Float>): String = bands.joinToString(",")

    fun read(saved: String?): List<Float> =
        saved?.split(",")?.map { it.toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(-RANGE_DB, RANGE_DB) ?: return FLAT }
            ?.takeIf { it.size == FREQUENCIES.size } ?: FLAT

    /** What the player shapes the sound with; null while the equaliser is off. Written by the settings, read by the audio thread. */
    @Volatile var gains: List<Float>? = null
}

/** A second-order filter, normalised to a0 = 1. */
internal class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
    /** How much it raises [frequency], in dB. */
    fun db(frequency: Double, sampleRate: Int): Double {
        val w = 2 * PI * frequency / sampleRate
        fun size(c0: Double, c1: Double, c2: Double) = hypot(c0 + c1 * cos(w) + c2 * cos(2 * w), c1 * sin(w) + c2 * sin(2 * w))
        return 20 * log10(size(b0, b1, b2) / size(1.0, a1, a2))
    }

    companion object {
        val IDENTITY = Biquad(1.0, 0.0, 0.0, 0.0, 0.0)

        /** `peakingEQ`; a band the sample rate can not hold is left alone. */
        fun peaking(frequency: Int, gainDb: Double, sampleRate: Int): Biquad {
            if (gainDb == 0.0 || frequency >= sampleRate * 0.49) return IDENTITY
            val a = 10.0.pow(gainDb / 40.0)
            val w = 2 * PI * frequency / sampleRate
            val alpha = sin(w) / (2 * 1.4)
            val a0 = 1 + alpha / a
            return Biquad((1 + alpha * a) / a0, -2 * cos(w) / a0, (1 - alpha * a) / a0, -2 * cos(w) / a0, (1 - alpha / a) / a0)
        }
    }
}

/**
 * The equaliser in the player's audio path. A change of the bands blends in over 50 ms, in decibels, so a moving slider
 * neither stops the sound nor clicks or swells in it. Neighbouring bands add up, so the whole is turned down by the most
 * the curve raises any frequency: a loud track never distorts.
 */
@OptIn(UnstableApi::class)
internal class EqualizerProcessor(private val gains: () -> List<Float>? = { Equalizer.gains }) : BaseAudioProcessor() {
    private val bands = Equalizer.FREQUENCIES.size
    private var target: List<Float>? = null
    private var started = false

    /** Each band's gain and, last, what the whole is turned down by, all in dB: where the blend began, and where it goes. */
    private var from = DoubleArray(bands + 1)
    private var to = DoubleArray(bands + 1)
    private var blend = 0
    private var blended = 0

    /** Five coefficients a band, and the whole's factor, as they are in use. */
    private val coefficients = DoubleArray(bands * 5)
    private var factor = 1.0
    private var state = DoubleArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() {
        started = false
        blended = blend
        state = DoubleArray(bands * 2 * maxOf(1, inputAudioFormat.channelCount))
    }

    private val blending get() = blended < blend

    private fun at(i: Int) = if (blending) from[i] + (to[i] - from[i]) * blended / blend else to[i]

    private fun levels(gains: List<Float>?): DoubleArray {
        val out = DoubleArray(bands + 1)
        if (gains == null) return out
        val rate = inputAudioFormat.sampleRate
        val filters = Equalizer.FREQUENCIES.mapIndexed { i, f -> out[i] = gains[i].toDouble(); Biquad.peaking(f, out[i], rate) }
        for (i in 0..PEAK_POINTS) {
            val f = 20 * 1000.0.pow(i.toDouble() / PEAK_POINTS)
            if (f < rate / 2.0) out[bands] = maxOf(out[bands], filters.sumOf { it.db(f, rate) })
        }
        return out
    }

    private fun refresh() {
        val g = gains()
        if (started && g == target) return
        val now = DoubleArray(bands + 1) { at(it) }
        target = g
        to = levels(g)
        from = if (started) now else to
        blend = if (started) inputAudioFormat.sampleRate / 20 else 0
        blended = 0
        started = true
        tune()
    }

    /** Sets the filters to where the blend is. */
    private fun tune() {
        for (i in 0 until bands) {
            val f = Biquad.peaking(Equalizer.FREQUENCIES[i], at(i), inputAudioFormat.sampleRate)
            val c = i * 5
            coefficients[c] = f.b0; coefficients[c + 1] = f.b1; coefficients[c + 2] = f.b2; coefficients[c + 3] = f.a1; coefficients[c + 4] = f.a2
        }
        factor = 10.0.pow(-at(bands) / 20)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        refresh()
        val out = replaceOutputBuffer(size)
        // Off and at rest: the samples pass as they are.
        if (target == null && !blending) { out.put(inputBuffer); out.flip(); return }
        val channels = inputAudioFormat.channelCount
        var frames = size / (2 * channels)
        while (frames > 0) {
            val block = if (blending) minOf(frames, BLOCK_FRAMES, blend - blended) else frames
            if (blending) { blended += block; tune() }
            repeat(block) { for (ch in 0 until channels) out.putShort(filter(inputBuffer.short / 32768.0, ch)) }
            frames -= block
        }
        out.flip()
    }

    private fun filter(sample: Double, channel: Int): Short {
        var v = sample
        for (b in 0 until bands) {
            val c = b * 5
            val s = (channel * bands + b) * 2
            val y = coefficients[c] * v + state[s]
            state[s] = coefficients[c + 1] * v - coefficients[c + 3] * y + state[s + 1]
            state[s + 1] = coefficients[c + 2] * v - coefficients[c + 4] * y
            v = y
        }
        return (v * factor * 32768).roundToInt().coerceIn(-32768, 32767).toShort()
    }

    private companion object {
        const val BLOCK_FRAMES = 32
        const val PEAK_POINTS = 200
    }
}

/** ExoPlayer's own renderers, with the equaliser in the way of the sound. */
@OptIn(UnstableApi::class)
internal class EqualizedRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(EqualizerProcessor()))
            .setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).build()
}
