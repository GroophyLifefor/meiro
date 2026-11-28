package com.muratkirazkaya.meiro.data

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

/**
 * Time rules of the sync (PORTING 1.4.1). Last write wins by `updated_at` with sub-second precision, so every
 * timestamp is an [Instant] (nanoseconds) and goes on the wire as RFC 3339 with nanoseconds, UTC, trailing zeros
 * trimmed, exactly what Go's `time.RFC3339Nano` writes for a UTC time.
 */
object Rfc3339Nano {
    private val base = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC)

    /** Go's zero `time.Time`, 0001-01-01T00:00:00Z: what an unset time is. */
    val ZERO: Instant = Instant.parse("0001-01-01T00:00:00Z")

    fun format(t: Instant): String {
        val head = base.format(t)
        if (t.nano == 0) return head + "Z"
        val frac = t.nano.toString().padStart(9, '0').trimEnd('0')
        return "$head.${frac}Z"
    }

    /** Any RFC 3339 time: fractional seconds of any length, any offset. */
    fun parse(s: String): Instant {
        val t = s.trim()
        return fastUtc(t) ?: OffsetDateTime.parse(t).toInstant()
    }

    /**
     * The form every time this app and the server write takes, `uuuu-MM-ddTHH:mm:ss[.f…]Z`, read without the formatter
     * (`OffsetDateTime.parse` costs ~15 µs, and opening the app parses 2 times per song). Anything else, or anything
     * invalid, is null and goes the slow way, which also gives the errors.
     */
    private fun fastUtc(t: String): Instant? {
        val n = t.length
        if (n < 20 || t[n - 1] != 'Z' || t[4] != '-' || t[7] != '-' || t[10] != 'T' || t[13] != ':' || t[16] != ':') return null
        fun d(i: Int): Int { val c = t[i] - '0'; return if (c in 0..9) c else -1 }
        fun num(from: Int, len: Int): Int {
            var v = 0
            for (i in from until from + len) { val c = d(i); if (c < 0) return -1; v = v * 10 + c }
            return v
        }
        val y = num(0, 4); val mo = num(5, 2); val da = num(8, 2); val h = num(11, 2); val mi = num(14, 2); val sec = num(17, 2)
        if (y < 0 || mo < 1 || mo > 12 || da < 1 || da > 28 || h < 0 || h > 23 || mi < 0 || mi > 59 || sec < 0 || sec > 59) return null // day 29-31: the slow way checks the month
        var nano = 0
        if (n > 20) {
            if (t[19] != '.' || n - 21 < 1 || n - 21 > 9) return null
            for (i in 20 until n - 1) { val c = d(i); if (c < 0) return null; nano = nano * 10 + c }
            repeat(9 - (n - 21)) { nano *= 10 }
        }
        val day = java.time.LocalDate.of(y, mo, da).toEpochDay()
        return Instant.ofEpochSecond(day * 86400 + h * 3600L + mi * 60L + sec, nano.toLong())
    }
}

val Instant.isZero: Boolean get() = this == Rfc3339Nano.ZERO

fun Instant?.orZero(): Instant = this ?: Rfc3339Nano.ZERO

/** The clock the stores stamp changes with; tests give one they control. */
fun interface Clock {
    fun now(): Instant

    companion object {
        val System: Clock = Clock { Instant.now() }

        /** A clock that never gives the same instant twice (one microsecond apart at least). */
        fun strictlyIncreasing(): Clock {
            val last = AtomicLong(0)
            return Clock {
                val real = Instant.now()
                val micros = real.epochSecond * 1_000_000 + real.nano / 1000
                val next = last.updateAndGet { prev -> if (micros > prev) micros else prev + 1 }
                Instant.ofEpochSecond(next / 1_000_000, (next % 1_000_000) * 1000)
            }
        }
    }
}
