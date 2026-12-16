package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.data.Library
import java.text.Collator
import java.util.Locale

/** The order of the Library's lists (W8 item 4): the one last played first (the default), the order they were made in, or by name. */
enum class LibrarySort(val label: String) {
    Recent("Son çalınan"), Added("Eklenme"), Name("Ad");

    companion object {
        fun of(ordinal: Int): LibrarySort = entries.getOrElse(ordinal) { Recent }
    }
}

object LibrarySorting {
    /**
     * [libs] in [sort] order. [playedAt] holds when each list (by its id) last started to play, in milliseconds; a list
     * never played comes after the played ones, in the order it was made (newest first).
     */
    fun sort(libs: List<Library>, sort: LibrarySort, playedAt: Map<String, Long>): List<Library> = when (sort) {
        LibrarySort.Recent -> libs.sortedWith(
            compareByDescending<Library> { playedAt[it.id] ?: Long.MIN_VALUE }.thenByDescending { it.createdAt },
        )
        LibrarySort.Added -> libs.sortedBy { it.createdAt }
        LibrarySort.Name -> libs.sortedWith(compareBy(Collator.getInstance(Locale.forLanguageTag("tr"))) { it.name })
    }
}
