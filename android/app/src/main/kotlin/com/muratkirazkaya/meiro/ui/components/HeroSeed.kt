package com.muratkirazkaya.meiro.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What a page opened from a tile or a row already knows about itself: the cover, the name and the kind line the tile
 * showed. The page draws its hero from this at once and puts skeleton rows under it until the page itself is read.
 */
data class HeroSeed(
    val title: String,
    val cover: CoverSpec,
    val kind: String,
    /** An album's artist line. */
    val by: String? = null,
    val round: Boolean = false,
    val logo: Provider? = Provider.Ytm,
) {
    companion object {
        private val kindWords = setOf("Albüm", "Single", "EP")

        /** An album tile ("Daft Punk · Albüm", "Daft Punk · 2013"): the artist is the part that is neither a kind word nor a year. */
        fun album(t: TileData): HeroSeed = album(t.title, t.cover, t.meta)

        fun album(title: String, cover: CoverSpec, meta: String): HeroSeed {
            val by = meta.split(" · ").map { it.trim() }.firstOrNull { it.isNotEmpty() && it !in kindWords && !it.all { c -> c.isDigit() } }
            return HeroSeed(title, cover, "Albüm", by = by)
        }

        /** An artist tile or row: a round cover and the kind line the artist page opens with. */
        fun artist(name: String, cover: CoverSpec, kind: String) = HeroSeed(name, cover, kind, round = true, logo = null)

        /** A list of YouTube Music (a library row, a search row): its name and the line its row showed. */
        fun list(r: ListRowData) = HeroSeed(r.name, r.cover, r.meta, logo = r.logo)
    }
}

/** The seeds of the pages that are on their way to open, by the id the page is opened with; the newest 24 are kept. */
class HeroSeeds {
    private val map = object : LinkedHashMap<String, HeroSeed>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, HeroSeed>?) = size > 24
    }

    @Synchronized fun put(id: String, seed: HeroSeed) { map[id] = seed }
    @Synchronized operator fun get(id: String): HeroSeed? = map[id]
}

/** Provided by the shell; a page asks it for its seed by id. */
val LocalHeroSeeds = staticCompositionLocalOf { HeroSeeds() }
