package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.sync.ImportEntries
import com.muratkirazkaya.meiro.sync.ImportEntry
import com.muratkirazkaya.meiro.sync.ImportPages
import com.muratkirazkaya.meiro.sync.ImportSongs
import com.muratkirazkaya.meiro.youtube.BrowsePage
import com.muratkirazkaya.meiro.youtube.YtmClient
import com.muratkirazkaya.meiro.youtube.YtmLibraryParse

/** The import's pages read with the signed-in session's [client], one request each (the Library's own reads follow a list to its end). */
class YtmImportPages(private val client: YtmClient) : ImportPages {
    override suspend fun library(token: String): ImportEntries {
        val page = if (token.isEmpty()) client.libraryPage() else client.continueBrowse(token)
        // A continuation holds its lists as loose items or as sections.
        val parts = listOf(YtmLibraryParse.library(page), YtmLibraryParse.library(page.copy(sections = emptyList())))
        val lists = parts.flatMap { listOfNotNull(it.liked) + it.playlists }.distinctBy { it.id }
        return ImportEntries(
            lists.map { ImportEntry(it.id, it.title, it.thumbnail.takeIf { t -> t.startsWith("https://") }.orEmpty()) },
            (listOf(page.continuation) + page.sections.map { it.continuationToken }).filter { it.isNotEmpty() },
        )
    }

    override suspend fun songs(id: String, token: String): ImportSongs {
        if (token.isNotEmpty()) {
            val (tracks, next) = YtmLibraryParse.playlistMore(client.continueBrowse(token))
            return ImportSongs(YtmMapping.asList(id, BrowsePage("", "", items = tracks)).items, next)
        }
        val first = client.playlist(id, all = false)
        val list = YtmMapping.asList(id, first)
        val count = YtmLibraryParse.trackCount(first.secondSubtitle) ?: YtmLibraryParse.trackCount(first.subtitle)
        return ImportSongs(list.items, YtmLibraryParse.playlistNext(first), count, list.cover)
    }
}
