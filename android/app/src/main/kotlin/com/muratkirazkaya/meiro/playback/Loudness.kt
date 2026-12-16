package com.muratkirazkaya.meiro.playback

import kotlin.math.pow

/**
 * "Ses seviyesini dengele" (W8 item 4): YouTube states how much louder than its reference level a track was mastered
 * (`loudnessDb`, e.g. +5.8 for a loud master, negative for a quiet one). Playing it [volumeFor] quieter evens the tracks
 * out, the way YouTube Music's own "Stable volume" does: a loud track is turned down, a quiet one is left alone (the
 * volume only goes down, so nothing clips).
 */
object Loudness {
    /** The most a track is turned down: 12 dB (a factor of about 0.25). */
    const val MAX_CUT_DB = 12f

    /** The player volume (0..1) for a track of [loudnessDb]; 1 when it is not known or the track is not louder than the reference. */
    fun volumeFor(loudnessDb: Float?): Float {
        if (loudnessDb == null || loudnessDb.isNaN() || loudnessDb <= 0f) return 1f
        val cut = minOf(loudnessDb, MAX_CUT_DB)
        return 10f.pow(-cut / 20f)
    }

    /** The cut in dB the volume stands for, for the log. */
    fun cutDb(volume: Float): Float = if (volume >= 1f) 0f else (-20f * kotlin.math.log10(volume))
}

/** Where a track's loudness comes from (YouTube's player answer); null when it is not known. */
fun interface LoudnessSource {
    suspend fun loudnessDb(item: QItem): Float?
}
