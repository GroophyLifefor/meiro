package com.muratkirazkaya.meiro.feedback

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/** The log as the server takes it: gzipped, within its two limits, the oldest lines cut first. */
object LogPack {
    const val MAX_PLAIN = 20 shl 20
    const val MAX_PACKED = 2 shl 20

    fun pack(log: ByteArray, maxPlain: Int = MAX_PLAIN, maxPacked: Int = MAX_PACKED): ByteArray? {
        var from = newest(log, maxPlain)
        while (from < log.size) {
            val packed = gzip(log, from)
            if (packed.size <= maxPacked) return packed
            // As much less as it is over, and a tenth more, so this ends after a turn or two.
            val left = log.size - from
            from = newest(log, minOf((left.toLong() * maxPacked / packed.size * 9 / 10).toInt(), left - 1))
        }
        return null
    }

    /** Where the last [bytes] of [log] start, moved on to the start of a line. */
    private fun newest(log: ByteArray, bytes: Int): Int {
        if (log.size <= bytes) return 0
        var i = log.size - bytes
        while (i < log.size && log[i - 1] != '\n'.code.toByte()) i++
        return i
    }

    private fun gzip(b: ByteArray, from: Int): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(b, from, b.size - from) } }.toByteArray()
}
