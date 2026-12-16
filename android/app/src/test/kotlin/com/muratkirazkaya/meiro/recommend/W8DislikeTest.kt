package com.muratkirazkaya.meiro.recommend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** W8 item 2: "Bunu önerme" (a song, a whole artist) and a song left early twice. */
class W8DislikeTest {
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private fun heard(title: String, artist: String, daysAgo: Long) =
        Play(title = title, artist = artist, at = now.minus(Duration.ofDays(daysAgo)), playedMs = 200_000, durationMs = 200_000)
    private fun left(title: String, artist: String, hoursAgo: Long) =
        Play(title = title, artist = artist, at = now.minus(Duration.ofHours(hoursAgo)), playedMs = 3_000, durationMs = 200_000)
    private fun cand(title: String, artist: String, seed: Double = 1.0) = Candidate(title, artist, Unit, Relation.YouTubeRelated, 0.0, Seed("Seed", seed))
    private val opts = RankOptions(now = now, salt = "2027-01-15", explore = 0.0)

    @Test fun aDislikedTrackAndADislikedArtistNeverAppear() {
        val dislikes = Dislikes(setOf(Taste.trackKey("Bad Song", "Band")), setOf(Taste.artistKey("Hated Artist")))
        val p = Taste.build(listOf(heard("Love", "Seed", 1)), emptyList(), now, dislikes)
        val titles = Rank.rank(p, listOf(
            cand("Bad Song", "Band", 5.0), cand("Other Song", "Band"), cand("Anything", "Hated Artist", 5.0), cand("More", "hated artist"), cand("Fine", "Someone"),
        ), opts).map { it.title }
        assertFalse(titles.toString(), "Bad Song" in titles)
        assertFalse(titles.toString(), "Anything" in titles || "More" in titles)
        assertTrue(titles.toString(), "Other Song" in titles && "Fine" in titles)
    }

    @Test fun withoutTheDislikeTheSameTrackIsPicked() {
        val p = Taste.build(listOf(heard("Love", "Seed", 1)), emptyList(), now)
        assertTrue(Rank.rank(p, listOf(cand("Bad Song", "Band")), opts).any { it.title == "Bad Song" })
    }

    @Test fun aTrackLeftEarlyTwiceIsDemotedAndOneSkipIsNot() {
        // Both tracks are saved in a list (a vote for), so neither is left out as a negative one; one was left early twice.
        fun saved(t: String, a: String) = Signal(title = t, artist = a, kind = SignalKind.Saved, at = now.minus(Duration.ofDays(1)))
        val plays = listOf(heard("Love", "Seed", 1), left("Twice", "Band2", 80), left("Twice", "Band2", 50), left("Once", "Band3", 60))
        val p = Taste.build(plays, listOf(saved("Twice", "Band2"), saved("Once", "Band3"), saved("Never", "Band4")), now)
        assertEquals(2, p.trackSkips("Twice", "Band2")); assertEquals(1, p.trackSkips("Once", "Band3")); assertEquals(0, p.trackSkips("Never", "Band4"))
        val picks = Rank.rank(p, listOf(cand("Twice", "Band2"), cand("Once", "Band3"), cand("Never", "Band4")), opts.copy(recent = Duration.ofHours(1)))
        val score = picks.associate { it.title to it.score }
        assertTrue(score.toString(), score.getValue("Twice") < score.getValue("Never") * (Taste.DEMOTED + 0.5))
        assertTrue(score.toString(), score.getValue("Twice") < score.getValue("Once"))
        // The demoted track is last of the three.
        assertEquals("Twice", picks.last().title)
    }

    @Test fun theStoreKeepsDislikesAndUndoesThem() {
        var text = ""
        val s = DislikeStore({ text }) { text = it }
        assertTrue(s.addTrack("Bad Song", "Band")); assertFalse(s.addTrack("bad song", "BAND"))
        assertTrue(s.addArtist("Hated Artist"))
        assertTrue(s.snapshot().bans("Bad Song", "Band")); assertTrue(s.snapshot().bans("Whatever", "hated artist"))
        // A restart reads what was kept.
        val again = DislikeStore({ text }) { text = it }
        assertTrue(again.snapshot().bans("Bad Song", "Band")); assertTrue(again.snapshot().bans("x", "Hated Artist"))
        assertTrue(again.removeTrack("Bad Song", "Band")); assertTrue(again.removeArtist("Hated Artist"))
        assertTrue(again.snapshot().isEmpty())
        assertTrue(DislikeStore({ text }) { text = it }.snapshot().isEmpty())
    }

    @Test fun anEmptyTitleIsNeverAdded() {
        val s = DislikeStore({ "" }) {}
        assertFalse(s.addTrack("", "Band")); assertFalse(s.addArtist(""))
    }
}
