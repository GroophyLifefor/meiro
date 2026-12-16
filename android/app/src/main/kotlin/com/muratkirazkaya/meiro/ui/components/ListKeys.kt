package com.muratkirazkaya.meiro.ui.components

/**
 * Stable keys for the rows of a lazy list: [key] of each item, then `#n` for the n-th time that key has shown so far
 * (a track twice in one list gets `x#0` and `x#1`), behind [prefix] so two sections of one list never meet. A row keeps
 * its key when rows around it come and go or move, so the list can animate a removal, an undo and a sort
 * (`Modifier.animateItem()`) instead of redrawing every row under a new index.
 */
fun <T> stableKeys(items: List<T>, prefix: String = "", key: (T) -> String): List<String> {
    val seen = HashMap<String, Int>(items.size * 2)
    return items.map { item ->
        val k = key(item)
        val n = seen.merge(k, 1, Int::plus)!! - 1
        "$prefix$k#$n"
    }
}

/** What kind of row a lazy list item is, so the list reuses a slot's composition only for a row of the same kind. */
object RowType {
    const val Song = "song"
    const val List = "list"
    const val Tile = "tile"
    const val Artist = "artist"
    const val Label = "label"
    const val Day = "day"
    const val Chip = "chip"
    const val Result = "result"
    const val Recent = "recent"
    const val Rank = "rank"
    const val Pending = "pending"
}
