package com.muratkirazkaya.meiro.lyrics

import com.muratkirazkaya.meiro.data.Match
import com.muratkirazkaya.meiro.playback.QItem

/**
 * What YouTube adds to a title or a channel name that a lyrics database does not have: "(Official Video)",
 * "[Official Audio]", "(Lyrics)", "VEVO", "- Topic", "ft. X" and the like. LRCLIB finds a track by its exact name, so the
 * lookup asks with the cleaned name as well as with the one the row has.
 */
object TitleCleaner {
    /** Words that make a bracket group or a trailing " - ..." part noise (matched on the lower case text, whole). */
    private val NOISE = Regex(
        "(?:official|offizielles|resmi|music|lyric|lyrics|lyrical|audio|video|videoclip|clip|klip|visuali[sz]er|hd|hq|4k|8k|1080p|720p|" +
            "explicit|clean|remaster(?:ed)?|\\d{4}|version|sub|subtitulado|subtitulos|sözleri|şarkı sözleri|sozleri|with lyrics|full|song|" +
            "track|live|performance|mv|m/v|topic|\\+|and|ve|&|:|-|/|,)",
    )
    private val NOISE_PHRASES = Regex("^(?:\\s*(?:$NOISE)\\s*)+$")
    private val GROUP = Regex("\\s*[(\\[【（]([^()\\[\\]【】（）]*)[)\\]】）]")
    private val FEAT_GROUP = Regex("(?i)^(?:feat|ft|featuring|with|w/|prod|prod\\.)\\b.*")
    private val FEAT_TAIL = Regex("(?i)\\s+(?:feat\\.?|ft\\.?|featuring)\\s+.*$")
    private val SEPARATORS = listOf(" - ", " \u2013 ", " \u2014 ", " | ", " // ", " ~ ")
    private val ARTIST_TAIL = Regex("(?i)(?:\\s*-\\s*topic|\\s*vevo|\\s+official(?:\\s+(?:channel|music|artist))?|\\s+music)$")
    private val ARTIST_FEAT = Regex("(?i)(?:\\s+(?:feat\\.?|ft\\.?|featuring|&|x)\\s+|\\s*,\\s*).*$")

    private fun isNoise(text: String): Boolean = text.trim().lowercase().let { it.isNotEmpty() && NOISE_PHRASES.matches(it) }

    /** The title without what YouTube adds; the artist is only used to take a leading "Artist - " off. */
    fun title(raw: String, artist: String = ""): String {
        var t = raw.trim()
        // Bracket groups that are noise or a guest credit go; the others ("(Live at ...)", "(Acoustic)") stay: they name another recording.
        t = GROUP.replace(t) { m ->
            val inner = m.groupValues[1]
            if (isNoise(inner) || FEAT_GROUP.matches(inner.trim())) "" else m.value
        }
        t = t.replace(Regex("\\s{2,}"), " ").trim()
        // Parts split by " - ", " | ": drop the noise ones; a leading part that is the artist's name goes too.
        for (sep in SEPARATORS) {
            if (!t.contains(sep)) continue
            val parts = t.split(sep).map { it.trim() }.filter { it.isNotEmpty() }
            val kept = parts.filterIndexed { i, p -> i == 0 || !isNoise(p) }.toMutableList()
            if (kept.size >= 2 && sameArtist(kept[0], artist)) kept.removeAt(0)
            t = kept.joinToString(sep).trim()
        }
        t = FEAT_TAIL.replace(t, "").trim()
        t = t.trim('"', '\'', '“', '”', ' ')
        return t.ifEmpty { raw.trim() }
    }

    /** The channel or credit as a person's name: no " - Topic", "VEVO" or "Official", only the first of several names. */
    fun artist(raw: String): String {
        var a = raw.trim()
        a = ARTIST_FEAT.replace(a, "").trim()
        var prev: String
        do { prev = a; a = ARTIST_TAIL.replace(a, "").trim() } while (a != prev)
        return a.ifEmpty { raw.trim() }
    }

    /** "Daft Punk - Get Lucky" on a channel named after the artist: the left part is the artist's name. */
    private fun sameArtist(part: String, artist: String): Boolean {
        if (artist.isBlank()) return false
        val p = Match.normalize(part); val a = Match.normalize(artist(artist))
        return p.isNotEmpty() && a.isNotEmpty() && (p == a || p.contains(a) || a.contains(p))
    }

    /**
     * The queries to try, best first, without repeats: the name MusicBrainz has for a linked track ([linked]), the
     * cleaned name, then the row's own. [album] and the length ride along on each (LRCLIB tells versions apart by them).
     */
    fun queries(item: QItem, durationMs: Long, linked: Pair<String, String>? = null): List<LrcQuery> {
        val out = ArrayList<LrcQuery>()
        fun add(title: String, artist: String) {
            val q = LrcQuery(title.trim(), artist.trim(), item.album.trim(), durationMs)
            if (q.title.isEmpty()) return
            if (out.none { Match.fold(it.title) == Match.fold(q.title) && Match.fold(it.artist) == Match.fold(q.artist) }) out += q
        }
        linked?.let { (t, a) -> add(t, a) }
        add(title(item.title, item.artist), artist(item.artist))
        add(item.title, item.artist)
        return out
    }
}
