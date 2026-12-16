package com.muratkirazkaya.meiro.recommend

/**
 * What the listener asked never to be recommended ("Bunu önerme", W8 item 2): songs by their folded title and artist
 * (so a recording on two providers is one song) and whole artists. The server has no field for this, so it is kept on
 * this phone only.
 */
class Dislikes(val tracks: Set<String> = emptySet(), val artists: Set<String> = emptySet()) {
    /** Whether the song, or its artist, is one never to recommend. */
    fun bans(title: String, artist: String): Boolean =
        Taste.trackKey(title, artist).let { it.isNotEmpty() && it in tracks } || Taste.artistKey(artist).let { it.isNotEmpty() && it in artists }

    fun isEmpty() = tracks.isEmpty() && artists.isEmpty()
}

/** The dislikes kept as one text ([load] and [save] are where it lives: a preference on the phone, a string in a test). */
class DislikeStore(private val load: () -> String, private val save: (String) -> Unit) {
    private val lock = Any()
    private var tracks = LinkedHashSet<String>()
    private var artists = LinkedHashSet<String>()

    init {
        for (line in load().lineSequence()) when {
            line.startsWith("t:") -> tracks.add(line.substring(2))
            line.startsWith("a:") -> artists.add(line.substring(2))
        }
    }

    fun snapshot(): Dislikes = synchronized(lock) { Dislikes(tracks.toSet(), artists.toSet()) }

    /** "Bunu önerme" on a song. Returns false when it was one already. */
    fun addTrack(title: String, artist: String): Boolean = change { Taste.trackKey(title, artist).let { it.isNotEmpty() && tracks.add(it) } }
    fun removeTrack(title: String, artist: String): Boolean = change { tracks.remove(Taste.trackKey(title, artist)) }

    /** "Bu sanatçıyı önerme". */
    fun addArtist(artist: String): Boolean = change { Taste.artistKey(artist).let { it.isNotEmpty() && artists.add(it) } }
    fun removeArtist(artist: String): Boolean = change { artists.remove(Taste.artistKey(artist)) }

    private fun change(f: () -> Boolean): Boolean = synchronized(lock) {
        val did = f()
        if (did) save((tracks.map { "t:$it" } + artists.map { "a:$it" }).joinToString("\n"))
        did
    }
}
