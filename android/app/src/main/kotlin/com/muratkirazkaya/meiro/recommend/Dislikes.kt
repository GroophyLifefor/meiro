package com.muratkirazkaya.meiro.recommend

/**
 * What the listener asked never to be recommended ("Bunu önerme", W8 item 2): songs by their folded title and artist
 * (so a recording on two providers is one song) and whole artists. With a Meiro account they are the account's: each is
 * sent as a signal, and the server's state is taken over at each sync ([DislikeStore.replace]).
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

    /** The account's dislikes in place of the ones held here. */
    fun replace(tracks: Collection<Pair<String, String>>, artists: Collection<String>): Boolean = change {
        val t = tracks.map { (title, artist) -> Taste.trackKey(title, artist) }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
        val a = artists.map { Taste.artistKey(it) }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
        val differs = t != this.tracks || a != this.artists
        this.tracks = t; this.artists = a
        differs
    }

    /** The songs as the title and artist they were folded to, for the server. */
    fun trackNames(): List<Pair<String, String>> = snapshot().tracks.map { it.substringBefore(Taste.KEY_SEPARATOR) to it.substringAfter(Taste.KEY_SEPARATOR, "") }

    private fun change(f: () -> Boolean): Boolean = synchronized(lock) {
        val did = f()
        if (did) save((tracks.map { "t:$it" } + artists.map { "a:$it" }).joinToString("\n"))
        did
    }
}
