package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.data.Library

/**
 * The MusicBrainz state of a track by provider and key, for the rows of a screen: the links store's answer first, else the
 * state the track carries in the first list that holds it. The lists are read into one map on the first lookup, once for
 * this index (the player's, made again when the lists or the links change), so a row asks a hash map and does not walk
 * every list.
 */
class LinkIndex(private val libs: () -> List<Library>, private val links: (String, String) -> String?) {
    /** How many times the lists were read (a test counts them). */
    var builds = 0
        private set

    private val byRef: Map<String, String> by lazy(LazyThreadSafetyMode.NONE) {
        builds++
        val m = HashMap<String, String>()
        for (lib in libs()) for (item in lib.items) {
            val (src, key) = item.activeRef()
            m.putIfAbsent(src + SEP + key, item.state)
        }
        m
    }

    fun state(src: String, key: String): String? = links(src, key)?.takeIf { it.isNotEmpty() } ?: byRef[src + SEP + key]

    private companion object { const val SEP = "\u0000" }
}
