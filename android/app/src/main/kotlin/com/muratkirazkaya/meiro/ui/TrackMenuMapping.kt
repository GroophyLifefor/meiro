package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.data.isZero
import com.muratkirazkaya.meiro.data.own
import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.data.LinkState
import com.muratkirazkaya.meiro.data.Match
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.data.SourceRef
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.screens.ListMenuUi
import com.muratkirazkaya.meiro.ui.screens.TrackMenuUi
import com.muratkirazkaya.meiro.youtube.SearchResult
import com.muratkirazkaya.meiro.youtube.TargetKind

/**
 * What a track ⋮ opened on: the track (which carries its album and artist ids: "Albüme git" and "Sanatçıya git" go
 * there without a search), the list it was opened from (a row of one of the user's lists, which can then take it out),
 * and the cover of the album page it was opened on.
 */
data class MenuTarget(val item: QItem, val listId: String? = null, val albumArt: String = "", val queueIndex: Int = -1)

/** The track menu, the add-to sheet and the list menu built from the store and the queue's tracks. */
object TrackMenuMapping {
    /** What the menu says of a song with no link yet (the wire state stays "unknown"). */
    const val UNLINKED = "bağsız"

    /** The mock's words right of "MusicBrainz'e bağla": "eşleşti", "diğer", else "bağsız". */
    fun linkText(state: String?): String = when (state) {
        LinkState.MATCHED -> "eşleşti"
        LinkState.OTHER -> "diğer"
        else -> UNLINKED
    }

    private fun provider(src: String) = if (src == Source.SOUNDCLOUD) Provider.Sc else Provider.Ytm

    private fun hue(s: String) = Math.floorMod(s.hashCode(), 360)

    fun menu(t: MenuTarget, linkState: String?): TrackMenuUi {
        val i = t.item
        val sources = listOf(Source.YTM, Source.SOUNDCLOUD).filter { it in i.providers() }.map(::provider)
        return TrackMenuUi(
            title = i.title, artist = i.artist,
            cover = CoverSpec(i.thumbnail.takeIf { it.startsWith("http") }, hue(i.key)),
            link = linkText(linkState), sources = sources,
            album = i.albumId.isNotEmpty() || i.album.isNotBlank(),
            inList = t.listId != null,
            inQueue = t.queueIndex >= 0,
        )
    }

    /**
     * `libraryItem`: a queue track as a list keeps it: the provider it plays from and its key (a SoundCloud track's key
     * is its page URL, kept as the URL too), what names it, its length, `unknown` (nothing is linked yet), its picture,
     * the cover of the album page it was added from, and every provider it is held by when there are more than one.
     */
    fun QItem.toListItem(albumArt: String = ""): Item {
        val src = provider()
        val refs = providers().mapNotNull { p ->
            val k = refFor(p) ?: return@mapNotNull null
            if (p == Source.SOUNDCLOUD) SourceRef(p, url = k) else SourceRef(p, id = k)
        }
        return Item(
            source = src, key = key, url = if (src == Source.SOUNDCLOUD) key else "",
            title = title, artist = artist, durationMs = durationMs(), state = LinkState.UNKNOWN,
            thumbnail = thumbnail, albumThumbnail = albumArt,
            sources = if (refs.size > 1) refs.sortedBy { if (it.source == Source.YTM) 0 else 1 } else emptyList(),
        )
    }

    /**
     * The lists a track can be added to (the mock's add-to rows): the user's lists, not the Daily mix (the app makes it
     * again each day) nor the server's Daily Mixes (the server's own), with the cover rule of the library and "N parça".
     */
    fun addToRows(libs: List<Library>, dailyMixId: String): List<ListRowData> {
        val mix = HomeMapping.dailyMix(libs, dailyMixId)?.id
        return libs.own().filter { it.id != mix }.map { ListRowData(it.id, it.name, "${it.items.size} parça", it.coverSpec()) }
    }

    /** The add-to sheet: [recent] are the lists a track went to last (newest first), [lists] all of them, [filterable] when a filter helps. */
    data class AddToUi(val recent: List<ListRowData>, val lists: List<ListRowData>, val filterable: Boolean)

    /** A filter field shows when the user has more lists than this. */
    const val ADDTO_FILTER_OVER = 8
    const val ADDTO_RECENT = 3

    /**
     * The add-to sheet for [target]: a list that holds it is marked ([ListRowData.holds]); "Son kullanılan" is the (up to
     * three) lists whose newest track was added last, only those that had one added at all.
     */
    fun addTo(libs: List<Library>, dailyMixId: String, target: com.muratkirazkaya.meiro.data.Item): AddToUi {
        val mix = HomeMapping.dailyMix(libs, dailyMixId)?.id
        val own = libs.own().filter { it.id != mix }
        fun row(l: Library) = ListRowData(l.id, l.name, "${l.items.size} parça", l.coverSpec(), holds = heldIn(l, target) != null)
        val recent = own.map { it to (it.items.maxOfOrNull { i -> i.addedAt } ?: com.muratkirazkaya.meiro.data.Rfc3339Nano.ZERO) }
            .filter { !it.second.isZero }.sortedByDescending { it.second }.take(ADDTO_RECENT).map { row(it.first) }
        return AddToUi(recent, own.map(::row), own.size > ADDTO_FILTER_OVER)
    }

    /** The track of [lib] that is [target] (the same track or the same recording from the other provider), null when it is not in the list. */
    fun heldIn(lib: Library, target: com.muratkirazkaya.meiro.data.Item): com.muratkirazkaya.meiro.data.Item? =
        lib.items.firstOrNull { com.muratkirazkaya.meiro.data.LibraryStore.sameItem(it, target) }

    /** The list menu of one of the user's lists: how many of its tracks are not linked to MusicBrainz. */
    fun listMenu(lib: Library): ListMenuUi = ListMenuUi(lib.items.count { it.state != LinkState.MATCHED && it.state != LinkState.OTHER }, own = true)

    /**
     * "Sanatçıya git": the artist page id the track carries; only without one, [search] looks for the first credited
     * artist's name (null: none found).
     */
    suspend fun artistPage(i: QItem, search: suspend (String) -> String?): String? =
        i.artistId.ifEmpty { null } ?: firstArtist(i.artist).takeIf { it.isNotEmpty() }?.let { search(it) }

    /** "Albüme git": the album page id the track carries; only without one, [search] looks for the album's name and artist. */
    suspend fun albumPage(i: QItem, search: suspend (String, String) -> String?): String? =
        i.albumId.ifEmpty { null } ?: i.album.takeIf { it.isNotBlank() }?.let { search(it, firstArtist(i.artist)) }

    /** The first artist a credit names ("Daft Punk, Pharrell Williams" -> "Daft Punk"). */
    fun firstArtist(credit: String): String =
        credit.split(", ", " & ", " feat. ", " ft. ", " x ", " • ").firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /**
     * "Sanatçıya git" without the artist's page id: the YouTube Music search for the artist's name, its first artist
     * whose name is the same once folded, else its first artist at all; null when it names none.
     */
    fun pickArtist(r: SearchResult, name: String): String? {
        val artists = (listOfNotNull(r.top) + r.items).filter { it.target().first == TargetKind.Artist }
        val folded = Match.normalize(name)
        return (artists.firstOrNull { Match.normalize(it.title) == folded } ?: artists.firstOrNull())?.browseId
    }

    /** "Albüme git" without the album's page id: the search for "album artist", the album of that name first. */
    fun pickAlbum(r: SearchResult, album: String): String? {
        val albums = (listOfNotNull(r.top) + r.items).filter { it.target().first == TargetKind.Album }
        val folded = Match.normalize(album)
        return (albums.firstOrNull { Match.normalize(it.title) == folded } ?: albums.firstOrNull())?.browseId
    }

    /** `itemLink`: the SoundCloud page, else the YouTube Music watch page. */
    fun shareLink(i: QItem): String? = when {
        i.provider() == Source.SOUNDCLOUD && i.key.startsWith("http") -> i.key
        i.refFor(Source.YTM) != null -> "https://music.youtube.com/watch?v=${i.refFor(Source.YTM)}"
        else -> null
    }

    /** The provider "Kaynağı değiştir" moves a track to: the other one it is held by, null when it has only one. */
    fun otherSource(i: QItem): String? {
        val other = if (i.provider() == Source.YTM) Source.SOUNDCLOUD else Source.YTM
        return other.takeIf { i.refFor(it) != null }
    }

    /** The mock's name of a provider in a snack ("SoundCloud'da bu şarkı bulunamadı"). */
    fun sourceName(src: String) = if (src == Source.SOUNDCLOUD) "SoundCloud" else "YouTube Music"
}
