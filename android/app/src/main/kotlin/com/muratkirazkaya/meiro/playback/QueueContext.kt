package com.muratkirazkaya.meiro.playback

/** What kind of page or list a queue was made from. */
enum class ContextKind { None, Playlist, YtmList, Album, Artist, MbArtist, Mix, Search, History, Downloads, Home, Related, Queue, Link }

/**
 * Where a queue came from: the kind of list, its id (the list's id, an album's or artist's browse id, a MusicBrainz id,
 * the search's text; "" for the kinds that are one place: history, downloads, home) and the name the player's
 * "Çalınıyor" line and the up-next sheet show. Replaces the plain source string, so the player can open the page and a
 * page can tell that it is the one playing.
 */
data class QueueContext(val kind: ContextKind = ContextKind.None, val id: String = "", val name: String = "") {
    /** No list at all (nothing chosen yet, or an old saved queue that had no name either). */
    val isEmpty: Boolean get() = kind == ContextKind.None && name.isEmpty()

    /** Whether this is the list [other] names: the same kind and id (the name is only a label). Nothing matches [None]. */
    fun matches(other: QueueContext): Boolean = kind != ContextKind.None && kind == other.kind && id == other.id

    /** Whether a tap on the context line can open a page: the kinds that are a place of their own. */
    val opensPage: Boolean get() = kind != ContextKind.None && kind != ContextKind.Related && kind != ContextKind.Queue && kind != ContextKind.Link

    companion object {
        val NONE = QueueContext()
        fun playlist(id: String, name: String) = QueueContext(ContextKind.Playlist, id, name)
        fun ytmList(id: String, name: String) = QueueContext(ContextKind.YtmList, id, name)
        fun album(id: String, name: String) = QueueContext(ContextKind.Album, id, name)
        fun artist(id: String, name: String) = QueueContext(ContextKind.Artist, id, name)
        fun mbArtist(id: String, name: String) = QueueContext(ContextKind.MbArtist, id, name)
        fun mix(id: String, name: String = "Daily mix") = QueueContext(ContextKind.Mix, id, name)
        fun search(query: String) = QueueContext(ContextKind.Search, query, "“$query” araması")
        fun history() = QueueContext(ContextKind.History, "", "Dinleme geçmişi")
        fun downloads() = QueueContext(ContextKind.Downloads, "", "İndirilenler")
        /** The rows of Home's "Kaldığın yerden". */
        fun home() = QueueContext(ContextKind.Home, "", "Dinleme geçmişi")
        fun related() = QueueContext(ContextKind.Related, "", "Benzerler")
        fun queue() = QueueContext(ContextKind.Queue, "", "Kuyruk")
        /** What an opened or shared link plays: one track (no name) or a set. */
        fun link(name: String = "") = QueueContext(ContextKind.Link, "", name)
    }
}
