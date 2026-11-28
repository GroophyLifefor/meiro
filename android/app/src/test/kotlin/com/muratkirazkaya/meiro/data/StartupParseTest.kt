package com.muratkirazkaya.meiro.data

import com.muratkirazkaya.meiro.data.db.fastSourceRefs
import com.muratkirazkaya.meiro.sync.SyncJson
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The app's start reads every time and every song's sources by hand; both must read what the slow, general readers read. */
class StartupParseTest {
    @Serializable private data class Dto(val source: String, val id: String = "", val url: String = "")

    @Test fun timesReadTheSameAsTheFormatter() {
        val cases = listOf(
            "2026-11-28T12:00:00Z", "2026-11-28T12:00:00.5Z", "2026-11-28T12:00:00.123456789Z", "0001-01-01T00:00:00Z",
            "2024-02-29T23:59:59.000000001Z", "2026-11-28T12:00:00+03:00", "2026-11-28T12:00:00.25-05:30", "2026-11-28t12:00:00z",
            "2026-02-28T00:00:00Z", "9999-12-31T23:59:59.999999999Z", " 2026-11-28T12:00:00Z ",
        )
        for (s in cases) assertEquals(s, OffsetDateTime.parse(s.trim()).toInstant(), Rfc3339Nano.parse(s))
        val rnd = Random(3)
        repeat(20_000) {
            val d = java.time.Instant.ofEpochSecond(rnd.nextLong(-62_000_000_000L, 250_000_000_000L), rnd.nextLong(0, 1_000_000_000))
            val s = Rfc3339Nano.format(d)
            assertEquals(s, OffsetDateTime.parse(s).toInstant(), Rfc3339Nano.parse(s))
        }
    }

    @Test fun badTimesStillFailAndNothingIsGuessed() {
        for (s in listOf("2026-13-01T00:00:00Z", "2026-02-30T00:00:00Z", "2026-11-28T24:00:00Z", "2026-11-28T12:00:00.Z", "garbage", "", "2026-11-28T12:00:00.1234567890Z")) {
            val slow = runCatching { OffsetDateTime.parse(s.trim()).toInstant() }
            val fast = runCatching { Rfc3339Nano.parse(s) }
            assertEquals(s, slow.isSuccess, fast.isSuccess)
            if (slow.isSuccess) assertEquals(s, slow.getOrNull(), fast.getOrNull())
        }
    }

    private fun slow(json: String) = SyncJson.decodeFromString(ListSerializer(Dto.serializer()), json).map { SourceRef(it.source, it.id, it.url) }

    @Test fun sourcesReadTheSameAsTheSerializer() {
        val rnd = Random(5)
        val words = listOf("", "youtube", "soundcloud", "abc123", "a b", "ş ö ü", "https://x.y/z?q=1&r=2", "é")
        repeat(3_000) {
            val list = List(rnd.nextInt(0, 4)) { Dto(words.random(rnd), words.random(rnd), words.random(rnd)) }
            val json = SyncJson.encodeToString(ListSerializer(Dto.serializer()), list)
            val fast = fastSourceRefs(json)
            if (fast != null) assertEquals(json, slow(json), fast)
            else assertTrue(json, json.contains('\\') || json.contains(": "))
        }
        // What this app writes is read by the fast path, not only by the fallback.
        assertEquals(listOf(SourceRef("youtube", "k1", "")), fastSourceRefs(SyncJson.encodeToString(ListSerializer(Dto.serializer()), listOf(Dto("youtube", "k1")))))
    }

    @Test fun oddSourcesGoToTheSerializer() {
        for (json in listOf("""[{"source":"a\"b","id":"x"}]""", """[ {"source":"a"} ]""", """[{"source":"a","extra":"b"}]""", """[{"source":"a"}""", "[]x", """[{"source":1}]""", "null")) {
            assertNull(json, fastSourceRefs(json))
        }
    }
}
