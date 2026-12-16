package com.muratkirazkaya.meiro.playback

import com.muratkirazkaya.meiro.youtube.YtmLoudness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** W8 item 4: "Ses seviyesini dengele" turns a loud track down by what YouTube states, never up. */
class W8LoudnessTest {
    @Test fun aLoudTrackIsTurnedDownByItsLoudness() {
        assertEquals(1f, Loudness.volumeFor(null), 0f)
        assertEquals(1f, Loudness.volumeFor(0f), 0f)
        assertEquals(1f, Loudness.volumeFor(-4f), 0f)
        assertEquals(0.5012f, Loudness.volumeFor(6f), 0.001f)
        assertEquals(6.0f, Loudness.cutDb(Loudness.volumeFor(6f)), 0.01f)
    }

    @Test fun theCutIsCapped() {
        assertEquals(Loudness.volumeFor(Loudness.MAX_CUT_DB), Loudness.volumeFor(30f), 0f)
        assertTrue(Loudness.volumeFor(30f) > 0.2f)
    }

    @Test fun theLoudnessIsReadFromThePlayerAnswer() {
        assertEquals(5.8f, YtmLoudness.parse("""{"playerConfig":{"audioConfig":{"loudnessDb":5.8,"perceptualLoudnessDb":-12}}}""")!!, 0.001f)
        assertEquals(-3.2f, YtmLoudness.parse("""{"playerConfig":{"audioConfig":{"loudnessDb":-3.2}}}""")!!, 0.001f)
        assertNull(YtmLoudness.parse("""{"playerConfig":{"audioConfig":{}}}"""))
        assertNull(YtmLoudness.parse("not json"))
    }
}
