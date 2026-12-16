package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.data.LinkState
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.parseDurationMs
import com.muratkirazkaya.meiro.search.SearchMerge
import com.muratkirazkaya.meiro.search.SearchState
import com.muratkirazkaya.meiro.ui.components.ArtistRowData
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.LinkBadge
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.TileData
import com.muratkirazkaya.meiro.ui.screens.SearchChip
import com.muratkirazkaya.meiro.ui.screens.SearchUi
import com.muratkirazkaya.meiro.youtube.ItemKind
import com.muratkirazkaya.meiro.youtube.MusicItem
import com.muratkirazkaya.meiro.youtube.TargetKind

/** What the search screen shows for a [SearchState]: the providers' answers sorted into the mock's sections. */
object SearchMapping {
    /** "Hepsi" shows this many artists and tracks; the "Sanatçılar" and "Şarkılar" chips show all of them. */
    const val ALL_ARTISTS = 3
    const val ALL_SONGS = 8

    /** "Hepsi" shows this many SoundCloud tracks of their own after the YouTube Music ones; "Şarkılar" shows all. */
    const val ALL_SC_SONGS = 4

    /** The own lists and tracks "Kütüphanende" shows at most. */
    const val LIBRARY_LISTS = 3
    const val LIBRARY_SONGS = 4

    /** The loading row's text while a provider has not answered (the mock's `search-loading`). */
    const val LOADING_YTM = "YouTube Music aranıyor…"
    const val LOADING_SC = "SoundCloud aranıyor…"

    /** The mock's offline note, over results that came from this device. */
    const val LOCAL_NOTE = "Ağ yok: sonuçlar bu cihazdan, indirilenlerden ve önbellekten."

    /** The mock's error line when YouTube Music did not answer; without its first sentence when SoundCloud was not asked (a filter). */
    const val YTM_ERROR = "SoundCloud sonuçları aşağıda. Biraz sonra tekrar denenecek."
    const val YTM_ERROR_NO_SC = "Biraz sonra tekrar denenecek."

    /** The kind words YouTube Music (hl=en) puts first in a result's subtitle. */
    private val kindWords = setOf("Song", "Video", "Album", "Single", "EP", "Artist", "Playlist", "Episode", "Podcast", "Profile")

    private fun hue(s: String) = Math.floorMod(s.hashCode(), 360)
    private fun url(s: String) = s.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    private fun firstWord(item: MusicItem) = item.subtitle.substringBefore(" • ").trim()

    fun isArtist(i: MusicItem) = i.target().first == TargetKind.Artist && firstWord(i) != "Profile"
    fun isAlbum(i: MusicItem) = i.target().first == TargetKind.Album
    fun isList(i: MusicItem) = i.target().first == TargetKind.Playlist
    fun isSong(i: MusicItem) = i.isTrack() && i.kind != ItemKind.Episode && firstWord(i) != "Episode"

    /** The YouTube Music rows of the answer, the lead card first. */
    private fun ytmRows(s: SearchState) = if (!s.ytmOn) emptyList() else listOfNotNull(s.top) + s.ytm.items

    /** YouTube Music has been asked and has neither answered nor failed (also while "Tekrar dene" asks it again). */
    fun ytmPending(s: SearchState) = s.ytmOn && !s.ytm.done && !s.ytm.failed

    /** SoundCloud was asked for this search and has not answered. */
    fun scPending(s: SearchState) = s.scOn && s.scAsked && !s.sc.done

    /**
     * The tracks the Şarkılar section lists, in its order (also the queue a tap plays). YouTube Music's come first, in its
     * order; SoundCloud's own tracks follow them, so when SoundCloud answers last (it does) no row on screen moves. SoundCloud's
     * answer is held until YouTube Music has answered, or the rows it adds would be the ones that move.
     */
    fun songs(s: SearchState): List<MusicItem> {
        s.local?.let { return it }
        val ytm = ytmRows(s).filter { isSong(it) }.distinctBy { it.key() }
        val sc = if (s.scOn && (!ytmPending(s) || s.ytm.retrying)) s.sc.items.filter { it.isTrack() } else emptyList()
        val all = s.chip == SearchChip.All
        return SearchMerge.mergeAppend(ytm, sc, shown = if (all) ALL_SONGS else null, maxOwn = if (all) ALL_SC_SONGS else Int.MAX_VALUE)
    }

    /** "Hepsi" cut some tracks off: "Tümü" opens the "Şarkılar" chip. */
    fun moreSongs(s: SearchState): Boolean {
        if (s.chip != SearchChip.All || s.local != null) return false
        val ytm = ytmRows(s).filter { isSong(it) }.distinctBy { it.key() }
        val sc = if (s.scOn && (!ytmPending(s) || s.ytm.retrying)) s.sc.items.filter { it.isTrack() } else emptyList()
        return SearchMerge.mergeAppend(ytm, sc).size > songs(s).size
    }

    /** The own lists and tracks that match what was searched (see [libraryHits]). */
    class LibraryHits(val lists: List<com.muratkirazkaya.meiro.data.Library>, val songs: List<com.muratkirazkaya.meiro.data.Item>) {
        val empty get() = lists.isEmpty() && songs.isEmpty()
        companion object { val NONE = LibraryHits(emptyList(), emptyList()) }
    }

    /**
     * "Kütüphanende": the user's own lists whose name holds the query and the tracks (of any list, each once) whose title or
     * artist does, compared without case or accents (the way the list and history searches do).
     */
    fun libraryHits(query: String, libs: List<com.muratkirazkaya.meiro.data.Library>): LibraryHits {
        val q = com.muratkirazkaya.meiro.data.Match.fold(query.trim())
        if (q.isEmpty()) return LibraryHits.NONE
        val lists = libs.filter { com.muratkirazkaya.meiro.data.Match.fold(it.name).contains(q) }.take(LIBRARY_LISTS)
        val songs = libs.asSequence().flatMap { it.items.asSequence() }
            .filter { com.muratkirazkaya.meiro.data.Match.fold(it.title).contains(q) || com.muratkirazkaya.meiro.data.Match.fold(it.artist).contains(q) }
            .distinctBy { it.activeRef() }.take(LIBRARY_SONGS).toList()
        return LibraryHits(lists, songs)
    }

    fun toUi(
        s: SearchState, linkState: (String, String) -> String? = { _, _ -> null }, playingKey: String? = null,
        /** An artist's MusicBrainz state by name ("" or null: not linked): a linked artist has no link button. */
        artistState: (String) -> String? = { null },
        /** W7: what the user's own lists hold for the search ("Kütüphanende"), and the link states those tracks show. */
        library: LibraryHits = LibraryHits.NONE, links: com.muratkirazkaya.meiro.sync.LinksStore? = null,
    ): SearchUi {
        val typing = s.field.trim()
        val suggestions = if (s.submitted.isEmpty() && typing.isNotEmpty()) s.suggest.items else emptyList()
        val base = SearchUi(
            query = s.field, results = s.submitted.isNotEmpty(), recent = s.recent, chip = s.chip, ytmOn = s.ytmOn, scOn = s.scOn,
            suggestions = suggestions,
        )
        if (s.submitted.isEmpty()) return base
        val own = if (s.chip == SearchChip.All) library else LibraryHits.NONE
        val libLists = own.lists.map { it.toRow().copy(now = false) }
        val libSongs = own.songs.map { it.toSongRow(links, playingKey) }
        fun SearchUi.withLibrary() = copy(libraryLists = libLists, librarySongs = libSongs)
        if (s.local != null) {
            val rows = s.local.map { it.toSongRow(linkState, playingKey) }
            return base.copy(note = LOCAL_NOTE, songs = rows).withLibrary().emptyAs(s.submitted)
        }
        if (s.ytm.failed && s.ytmOn) {
            // The mock's `error`: YouTube Music did not answer, SoundCloud's tracks follow (artists, albums and lists
            // come from YouTube Music only, so there are none).
            return base.copy(ytmError = if (s.scAsked) YTM_ERROR else YTM_ERROR_NO_SC, songs = songs(s).map { it.toSongRow(linkState, playingKey) }).withLibrary()
        }
        val rows = ytmRows(s)
        val chip = s.chip
        fun shows(c: SearchChip) = chip == SearchChip.All || chip == c
        val ytmArtists = if (shows(SearchChip.Artists)) rows.filter { isArtist(it) }.distinctBy { it.browseId } else emptyList()
        val albums = if (shows(SearchChip.Albums)) rows.filter { isAlbum(it) }.distinctBy { it.browseId } else emptyList()
        val lists = if (shows(SearchChip.Lists)) rows.filter { isList(it) }.distinctBy { it.target().second } else emptyList()
        val songs = if (shows(SearchChip.Songs)) songs(s) else emptyList()
        val ytmArtistRows = ytmArtists.map { a ->
            ArtistRowData(a.browseId, a.title, "YouTube Music sanatçısı", CoverSpec(url(a.thumbnail), hue(a.browseId)), Provider.Ytm, link = artistState(a.title) != LinkState.MATCHED)
        }
        return base.copy(
            artists = artistRows(s, ytmArtistRows),
            moreArtists = allArtistRows(s, ytmArtistRows).size > artistRows(s, ytmArtistRows).size,
            moreSongs = moreSongs(s),
            songs = songs.map { it.toSongRow(linkState, playingKey) },
            albums = albums.map { a -> TileData(a.browseId, a.title, bylineText(a), CoverSpec(url(a.thumbnail), hue(a.browseId), 80)) },
            lists = lists.map { l ->
                val id = l.target().second
                ListRowData(id, l.title, "YouTube Music listesi", CoverSpec(url(l.thumbnail), hue(id), 80), Provider.Ytm)
            },
        ).withLibrary().waiting(s).emptyAs(s.submitted)
    }

    /** The loading row's text while a provider that matters has not answered; null once nothing is awaited. */
    private fun SearchUi.waiting(s: SearchState): SearchUi {
        val text = when {
            ytmPending(s) -> LOADING_YTM
            scPending(s) && isEmpty -> LOADING_SC
            else -> null
        }
        return if (text == null) this else copy(loading = text)
    }

    /** Nothing to show and nothing awaited: the "“q” için sonuç yok" state. */
    private fun SearchUi.emptyAs(query: String): SearchUi = if (loading == null && isEmpty && results) copy(noResultsFor = query) else this

    /** An artist row's key for a MusicBrainz artist: it opens the MusicBrainz artist page, not a YouTube Music one. */
    const val MB_ARTIST_PREFIX = "mb:"

    /**
     * "Sanatçılar" (M6d, `artistSection`): the MusicBrainz artists of the search, most listened first (at most
     * `ARTISTS_SHOWN`), as the mock's first row ("MusicBrainz · Fransa · elektronik": country, then MusicBrainz's own
     * disambiguation); then YouTube Music's artists whose name is not already among them. While MusicBrainz has not
     * answered, or when it failed, YouTube Music's artists are what shows. "Hepsi" shows [ALL_ARTISTS] rows.
     */
    fun artistRows(s: SearchState, ytm: List<ArtistRowData>): List<ArtistRowData> =
        allArtistRows(s, ytm).let { if (s.chip == SearchChip.All) it.take(ALL_ARTISTS) else it }

    /** [artistRows] before "Hepsi" cuts it ("Tümü" shows there are more). */
    fun allArtistRows(s: SearchState, ytm: List<ArtistRowData>): List<ArtistRowData> {
        if (s.chip != SearchChip.All && s.chip != SearchChip.Artists) return emptyList()
        val mb = if (s.mb.query == s.submitted) s.mb.artists.take(com.muratkirazkaya.meiro.musicbrainz.Artists.ARTISTS_SHOWN) else emptyList()
        val mbRows = mb.map { a ->
            val meta = listOf("MusicBrainz", com.muratkirazkaya.meiro.musicbrainz.Artists.countryName(a.country), a.disambiguation.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
            ArtistRowData(MB_ARTIST_PREFIX + a.id, a.name, meta, CoverSpec(null, hue(a.id)))
        }
        val names = mb.map { com.muratkirazkaya.meiro.data.Match.normalize(it.name) }.toSet()
        return mbRows + ytm.filter { com.muratkirazkaya.meiro.data.Match.normalize(it.name) !in names }
    }

    /** "Daft Punk · 2013" from "Album • Daft Punk • 2013": the kind word dropped, the parts joined as the mock joins them. */
    fun bylineText(i: MusicItem): String {
        val parts = i.subtitle.split(" • ").map { it.trim() }.filter { it.isNotEmpty() }
        return (if (parts.firstOrNull()?.let { it in kindWords } == true) parts.drop(1) else parts).joinToString(" · ")
    }

    /** The artists a track credits, else its byline without the kind word; then the length: "Daft Punk, Pharrell Williams · 4:08". */
    fun songSubtitle(i: MusicItem): String {
        val who = i.artists.ifEmpty { bylineText(i) }
        return listOf(who, i.duration).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun MusicItem.hasYtm() = videoId.isNotEmpty() && (source == Source.YTM || sources.any { it.source == Source.YTM } || source.isEmpty())
    private fun MusicItem.hasSc() = source == Source.SOUNDCLOUD || sources.any { it.source == Source.SOUNDCLOUD }

    /** The provider a track plays from: YouTube Music when it has it (the default), else SoundCloud. */
    private fun MusicItem.playsYtm() = hasYtm()

    private fun MusicItem.scUrl() = if (source == Source.SOUNDCLOUD) url else sources.firstOrNull { it.source == Source.SOUNDCLOUD }?.url.orEmpty()

    fun MusicItem.toSongRow(linkState: (String, String) -> String?, playingKey: String?): SongRowData {
        val ytm = hasYtm(); val sc = hasSc()
        val active = if (playsYtm()) Source.YTM to videoId else Source.SOUNDCLOUD to scUrl()
        val state = linkState(active.first, active.second)?.takeIf { it.isNotEmpty() } ?: LinkState.UNKNOWN
        val ms = parseDurationMs(duration)
        return SongRowData(
            key = key(),
            title = title.ifEmpty { key() },
            subtitle = songSubtitle(this),
            ytm = ytm, sc = sc, activeYtm = playsYtm(),
            cover = CoverSpec(url(thumbnail), hue(key())),
            link = when (state) { LinkState.MATCHED -> LinkBadge.None; LinkState.OTHER -> LinkBadge.Other; else -> LinkBadge.Unknown },
            now = playingKey != null && (playingKey == videoId || playingKey == scUrl()),
            preview = !ytm && sc && ms in 29_000..31_000,
            alt = scUrl().takeIf { it.isNotEmpty() && it != key() }.orEmpty(),
        )
    }

    fun MusicItem.toQItem(): QItem {
        val ytm = playsYtm()
        val providers = buildList { if (hasYtm()) add(Source.YTM); if (hasSc()) add(Source.SOUNDCLOUD) }
        return QItem(
            source = if (ytm) Source.YTM else Source.SOUNDCLOUD,
            key = if (ytm) videoId else scUrl(),
            title = title, artist = artists.ifEmpty { artist.ifEmpty { bylineText(this) } }, duration = duration,
            thumbnail = url(thumbnail).orEmpty(), sources = providers, album = album, albumId = albumId, artistId = artistId,
            refs = buildMap { if (hasYtm()) put(Source.YTM, videoId); if (hasSc() && scUrl().isNotEmpty()) put(Source.SOUNDCLOUD, scUrl()) },
        )
    }
}
