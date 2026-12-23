package com.muratkirazkaya.meiro.playback

import kotlin.random.Random

/** What happens when a track, or the queue, ends (`repeatMode`). */
enum class RepeatMode {
    Off, // play on, and stop at the end of the queue
    Queue, // go back to the first track after the last
    Track; // play the same track again

    fun next(): RepeatMode = entries[(ordinal + 1) % entries.size]
}

/**
 * What [Queue.insert] did, so the snack's "Geri al" can take exactly that entry back: where it went, its key, the
 * play-next mark before it, and the generated tracks' boundary before it when it moved the boundary (else null).
 */
data class QueueAdd(val position: Int, val key: String, val prevPlayNext: String, val prevRecStart: Int?)

/**
 * What [Queue.clearUpcoming] dropped: the track that was playing ([current]), the tracks after it ([tail]), where the
 * generated ones began inside the tail ([recOffset], -1: none), the play-next mark, the generated keys and (set by the engine) the keys auto-play suggested.
 */
data class ClearedUpcoming(val current: String, val tail: List<QItem>, val recOffset: Int, val playNext: String, val generated: Set<String>, val suggested: Set<String> = emptySet())

/** The generated tracks a queue holds, the current one and those to come (`autoplayQueueLimit`). */
/**
 * A track [Queue.take] took out of the queue, with what [Queue.putBack] needs to put it where it stood: its place, the
 * track playing then, and whether it was the play-next mark or a generated track.
 */
data class QueueRemoval(val index: Int, val item: QItem, val current: String, val playNext: Boolean, val generated: Boolean)

const val AUTOPLAY_QUEUE_LIMIT = 100

/** How far apart two uploads' lengths can be and still be the same song (`sameSongTolerance`). */
const val SAME_SONG_TOLERANCE_MS = 3000L

/**
 * Port of `queue.go`: what plays is the tracks the user chose, followed by the tracks auto-play generated after
 * them, and the place of the one playing. Fields are changed only through the methods, which keep them consistent:
 * [index] is a place in [items] whenever it is not empty, [recStart] is -1 or a place in [items], and every
 * generated track in [items] is in [generated].
 */
class Queue(private val random: Random = Random.Default) {
    var items: MutableList<QItem> = mutableListOf(); private set
    var index = 0
    /** The place of the first generated track, or -1 when the queue holds none. */
    var recStart = -1
    var generated: MutableSet<String> = mutableSetOf(); private set
    /** The track the user asked to play next, which plays before the rest even after a reorder. */
    var playNext = ""
    /** The order the queue held before it was arranged, so shuffle off puts it back. */
    private var shuffleKept: MutableList<QItem> = mutableListOf()
    var context = QueueContext.NONE

    /** How a track that is not of [context]'s list came in: key to [OriginKind.QUEUE] or [OriginKind.RADIO]. */
    var joined: MutableMap<String, String> = mutableMapOf(); private set

    /** How [item] came into the queue when not with [context]'s list, else "". */
    fun joinedAs(item: QItem): String =
        joined[item.queueKey()] ?: if (item.queueKey() in generated) com.muratkirazkaya.meiro.sync.OriginKind.RADIO else ""

    val size get() = items.size

    /** The track at the queue's place, or null when the queue is empty. */
    fun current(): QItem? = items.getOrNull(index)

    fun at(i: Int): QItem = items[i]

    /** How many tracks follow the current one. */
    fun remaining(): Int = items.size - index - 1

    /**
     * Makes the queue [tracks], chosen from [context], with [item] at its place: [index] when that is where item is,
     * or else wherever item first is. A queue without item in it holds item alone. Generated tracks and the
     * play-next mark of the queue before are dropped.
     */
    fun replace(item: QItem, tracks: List<QItem>, index: Int, context: QueueContext, joined: Map<String, String> = emptyMap()) {
        this.joined = joined.toMutableMap()
        items = tracks.toMutableList(); generated = mutableSetOf(); recStart = -1; playNext = ""
        shuffleKept = mutableListOf(); this.context = context
        var i = index
        if (i < 0 || i >= items.size || items[i].queueKey() != item.queueKey()) {
            i = items.indexOfFirst { it.queueKey() == item.queueKey() }
        }
        if (i < 0) { items = mutableListOf(item); i = 0 }
        this.index = i
    }

    /** The order the queue held before shuffle arranged it (empty when it was not arranged), for [QueueSnapshot]. */
    fun keptOrder(): List<QItem> = shuffleKept.toList()

    /** Puts back a saved queue (a cold start): [items] with the place [index], the generated boundary and set, the play-next mark. */
    fun load(items: List<QItem>, index: Int, context: QueueContext, recStart: Int, generated: Set<String>, playNext: String, kept: List<QItem>, joined: Map<String, String> = emptyMap()) {
        this.joined = joined.toMutableMap()
        this.items = items.toMutableList()
        this.index = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        this.context = context
        this.recStart = if (recStart in items.indices) recStart else -1
        this.generated = generated.toMutableSet()
        this.playNext = playNext
        shuffleKept = kept.toMutableList()
    }

    /** The end of what may play: the whole queue, or only the chosen tracks when auto-play is off. */
    fun limit(autoPlay: Boolean): Int = if (!autoPlay && recStart >= 0) recStart else items.size

    /** The place of the track that follows the current one, or null when the queue is over. */
    fun next(autoPlay: Boolean, repeat: RepeatMode): Int? {
        if (playNext.isNotEmpty()) {
            for (i in maxOf(index + 1, 0) until items.size) if (items[i].queueKey() == playNext) return i
        }
        val limit = limit(autoPlay)
        return when {
            limit == 0 || index >= limit -> null
            index + 1 < limit -> index + 1
            repeat == RepeatMode.Queue -> 0
            else -> null
        }
    }

    /** Makes the track at [i] the current one. */
    fun moveTo(i: Int): QItem {
        index = i
        if (items[i].queueKey() == playNext) playNext = ""
        return items[i]
    }

    fun find(key: String): Int = items.indexOfFirst { it.queueKey() == key }

    fun setSource(key: String, source: String) {
        val i = find(key)
        if (i >= 0) items[i] = items[i].copy(source = source)
    }

    /**
     * Puts [item] in place of the track at [i] (the same song from another provider, whose key differs): the play-next
     * mark and the generated set follow the new key.
     */
    fun replaceAt(i: Int, item: QItem) {
        if (i !in items.indices) return
        val old = items[i].queueKey()
        items[i] = item
        if (playNext == old) playNext = item.queueKey()
        if (generated.remove(old)) generated.add(item.queueKey())
        joined.remove(old)?.let { joined[item.queueKey()] = it }
        for (j in shuffleKept.indices) if (shuffleKept[j].queueKey() == old) shuffleKept[j] = item
    }

    /**
     * Adds a chosen track: after the current one when [playNext] is set, and otherwise at the end of the chosen
     * tracks, ahead of the generated ones.
     */
    fun insert(item: QItem, playNext: Boolean, autoPlay: Boolean): QueueAdd {
        val prevPlayNext = this.playNext
        var boundary: Int? = null
        var position = if (recStart >= 0) recStart else items.size
        if (playNext) position = index + 1
        position = position.coerceIn(0, items.size)
        items.add(position, item)
        if (position <= index) index++
        if (recStart >= 0 && position <= recStart) recStart++
        if (playNext) {
            this.playNext = item.queueKey()
            // With auto-play off the queue stops at the generated tracks, so a track to play next placed among them
            // moves the boundary past it.
            if (!autoPlay && recStart >= 0 && position >= recStart) { boundary = recStart; recStart = position + 1 }
        }
        return QueueAdd(position, item.queueKey(), prevPlayNext, boundary)
    }

    /**
     * Takes back the entry [insert] made (the snack's "Geri al"): the entry [add] names, found where it was put or, if
     * the queue moved under it, the nearest entry with its key after the current track. A track that has begun to play or
     * has played is not taken out. The play-next mark and the generated tracks' boundary go back to what they were.
     * Reports whether an entry was removed.
     */
    fun undoAdd(add: QueueAdd): Boolean {
        val at = items.indices.filter { it > index && items[it].queueKey() == add.key }.minByOrNull { Math.abs(it - add.position) } ?: return false
        if (!remove(at)) return false
        if (playNext.isEmpty() && add.prevPlayNext.isNotEmpty() && find(add.prevPlayNext) > index) playNext = add.prevPlayNext
        if (add.prevRecStart != null && recStart == at) recStart = if (add.prevRecStart >= items.size) -1 else add.prevRecStart
        return true
    }

    /**
     * Drops the track at [i], which must not be the current one. The current place, the play-next mark and the
     * boundary of the generated tracks follow. Reports whether anything was removed.
     */
    fun remove(i: Int): Boolean {
        if (i < 0 || i >= items.size || i == index) return false
        val id = items[i].queueKey()
        items.removeAt(i)
        if (i < index) index--
        if (id == playNext) playNext = ""
        if (recStart >= 0) {
            if (i < recStart) recStart-- else generated.remove(id)
            if (recStart >= items.size) recStart = -1
        }
        return true
    }

    /**
     * [remove] for a track the user takes out (a swipe, "Kuyruktan çıkar"): the track [key] at [hint], or where that key
     * stands now if the queue moved under the finger; never the one playing nor one already played. Hands back what
     * [putBack] needs, or null when nothing was removed.
     */
    fun take(hint: Int, key: String): QueueRemoval? {
        val i = if (items.getOrNull(hint)?.queueKey() == key) hint else items.indices.firstOrNull { it > index && items[it].queueKey() == key } ?: return null
        if (i <= index) return null
        val item = items[i]
        val r = QueueRemoval(i, item, items[index].queueKey(), item.queueKey() == playNext, item.queueKey() in generated)
        return if (remove(i)) r else null
    }

    /**
     * Puts back what [take] removed (the snack's "Geri al"): at the place it had when the same track still plays, else
     * right after the track playing now (a track that has played is not put before it). The play-next mark and the
     * generated tracks' boundary follow. False when the track is in the queue again already.
     */
    fun putBack(r: QueueRemoval): Boolean {
        if (items.isEmpty() || find(r.item.queueKey()) >= 0) return false
        val at = if (r.index > index) r.index.coerceAtMost(items.size) else index + 1
        items.add(at, r.item)
        val key = r.item.queueKey()
        if (r.generated) { generated.add(key); recStart = items.indexOfFirst { it.queueKey() in generated } }
        else if (recStart >= 0 && at <= recStart) recStart++
        if (r.playNext && playNext.isEmpty()) playNext = key
        return true
    }

    /** Drops every track that follows the current one, the generated tracks included. */
    fun clearUpcoming(): Boolean = takeUpcoming() != null

    /** [clearUpcoming] that hands back what it dropped, for [restoreUpcoming]; null when nothing followed the current track. */
    fun takeUpcoming(): ClearedUpcoming? {
        if (remaining() < 1) return null
        val current = items[index].queueKey()
        val tail = items.subList(index + 1, items.size).toList()
        val cleared = ClearedUpcoming(current, tail, if (recStart >= 0) recStart - (index + 1) else -1, playNext, generated.toSet())
        items = items.subList(0, index + 1).toMutableList()
        playNext = ""; recStart = -1; generated = mutableSetOf()
        return cleared
    }

    /**
     * Puts back the tracks [clearUpcoming] dropped (the snack's "Geri al"), when the same track is still playing: after
     * the current track come the chosen tracks it had, then those the user chose since, then its generated tracks;
     * generated tracks the queue gained since are dropped. Reports whether anything was put back.
     */
    fun restoreUpcoming(c: ClearedUpcoming): Boolean {
        if (items.isEmpty() || items[index].queueKey() != c.current) return false
        val chosenBefore = if (c.recOffset >= 0) c.tail.subList(0, c.recOffset) else c.tail
        val generatedBefore = if (c.recOffset >= 0) c.tail.subList(c.recOffset, c.tail.size) else emptyList()
        val chosenSince = items.subList(index + 1, items.size).filterNot { it.queueKey() in generated }
        val head = items.subList(0, index + 1).toList()
        val newPlayNext = when {
            playNext.isNotEmpty() && chosenSince.any { it.queueKey() == playNext } -> playNext
            c.playNext.isNotEmpty() && chosenBefore.any { it.queueKey() == c.playNext } -> c.playNext
            else -> ""
        }
        items = (head + chosenBefore + chosenSince + generatedBefore).toMutableList()
        recStart = if (generatedBefore.isEmpty()) -1 else head.size + chosenBefore.size + chosenSince.size
        generated = generatedBefore.map { it.queueKey() }.toMutableSet()
        playNext = newPlayNext
        return true
    }

    /** Moves the track at [i] by [delta] places, across the divider if it is in the way. */
    fun shift(i: Int, delta: Int): Boolean {
        val target = i + delta
        if (i < 0 || i >= items.size || target < 0 || target >= items.size) return false
        var to = rowOf(target)
        if (delta > 0) to++
        return moveRows(listOf(rowOf(i)), to)
    }

    /** Counts the generated tracks again from the boundary, for a queue that goes back to auto-play. */
    fun regenerate() {
        generated = mutableSetOf()
        if (recStart < 0) return
        for (item in items.subList(recStart, items.size)) if (item.queueKey().isNotEmpty()) generated.add(item.queueKey())
    }

    /**
     * Adds the recommendations the provider returned that the queue does not already hold, keeping at most
     * [AUTOPLAY_QUEUE_LIMIT] generated tracks: played tracks are dropped first to make room, without touching the one
     * playing.
     */
    fun appendGenerated(incoming: List<QItem>) {
        val seen = HashSet<String>()
        val versions = HashMap<SongId, MutableList<Long>>()
        for (queued in items) {
            if (queued.queueKey().isNotEmpty()) seen.add(queued.queueKey())
            noteVersion(versions, queued)
        }
        val fresh = mutableListOf<QItem>()
        for (item in incoming) {
            if (item.queueKey().isEmpty() || item.kind == Kind.Video) continue
            if (!seen.add(item.queueKey())) continue
            if (hasVersion(versions, item)) continue
            noteVersion(versions, item)
            fresh.add(item)
            if (fresh.size > AUTOPLAY_QUEUE_LIMIT) break
        }
        if (generated.size + fresh.size > AUTOPLAY_QUEUE_LIMIT && index > 0) {
            val played = index
            for (queued in items.subList(0, played)) generated.remove(queued.queueKey())
            items = items.subList(played, items.size).toMutableList()
            index = 0
            if (recStart >= 0) recStart = maxOf(0, recStart - played)
        }
        for (item in fresh) {
            if (generated.size >= AUTOPLAY_QUEUE_LIMIT) break
            if (recStart < 0) recStart = items.size
            items.add(item)
            generated.add(item.queueKey())
        }
    }

    /**
     * Arranges the whole queue behind the track that is playing, which moves to the top; the songs before it are not
     * left out. The generated tracks keep their place at the end. The order the chosen tracks were in is kept for
     * [restoreQueue].
     */
    fun shuffleQueue() {
        var limit = items.size
        if (recStart in 0 until limit) limit = recStart
        if (limit <= 1 || index < 0 || index >= limit) return
        shuffleKept = items.subList(0, limit).toMutableList()
        val current = items[index]
        val rest = (items.subList(0, index) + items.subList(index + 1, limit)).toMutableList()
        rest.shuffle(random)
        val ordered = listOf(current) + rest
        for (i in 0 until limit) items[i] = ordered[i]
        index = 0
        if (recStart >= 0) recStart = limit
    }

    /**
     * Puts the queue back in the order it held before it was arranged, with the track that is playing where it was,
     * and the tracks the queue gained while it was arranged after the rest.
     */
    fun restoreQueue() {
        if (shuffleKept.isEmpty()) return
        var limit = items.size
        if (recStart in 0 until limit) limit = recStart
        if (limit == 0) return
        val playing = if (index in 0 until limit) items[index].queueKey() else ""
        val left = items.subList(0, limit).toMutableList()
        val ordered = mutableListOf<QItem>()
        // Each arranged track once, in the order it is put back: a playlist holding a song twice keeps both copies.
        for (want in shuffleKept) {
            val i = left.indexOfFirst { it.queueKey() == want.queueKey() }
            if (i >= 0) { ordered.add(left[i]); left.removeAt(i) }
        }
        ordered.addAll(left)
        for (i in 0 until limit) items[i] = ordered[i]
        shuffleKept = mutableListOf()
        if (playing.isEmpty()) return
        for (i in 0 until limit) if (items[i].queueKey() == playing) { index = i; break }
    }

    // The queue's list shows a divider between the chosen and the generated tracks, when there are both. Rows of
    // that list are not places in the queue: these translate between the two.

    fun hasDivider(): Boolean = recStart > 0 && recStart < items.size
    fun rows(): Int = if (hasDivider()) items.size + 1 else items.size
    fun isDivider(row: Int): Boolean = hasDivider() && row == recStart

    /** The place in the queue a row of the list shows, or null for the divider or a row past the end. */
    fun trackAt(row: Int): Int? {
        if (isDivider(row)) return null
        val r = if (hasDivider() && row > recStart) row - 1 else row
        return if (r in 0 until items.size) r else null
    }

    fun rowOf(i: Int): Int = if (hasDivider() && i >= recStart) i + 1 else i

    /**
     * Carries out a reorder of the list: the tracks the rows show move to before the row [to], as the list stood
     * before the move. The current track, the play-next mark and the boundary of the generated tracks follow.
     */
    fun moveRows(rows: List<Int>, to: Int): Boolean {
        val indices = rows.mapNotNull { trackAt(it) }
        if (indices.isEmpty()) return false
        var toIndex = to
        if (hasDivider() && to > recStart) toIndex--
        val current = current()
        val moved = reorder(items, indices, toIndex)
        val idx = moved.indexOfFirst { it.queueKey() == (current?.queueKey() ?: "") }
        if (idx < 0) return false
        items = moved.toMutableList(); index = idx
        recStart = -1
        if (generated.isNotEmpty()) recStart = moved.indexOfFirst { generated.contains(it.queueKey()) }
        return true
    }

    companion object {
        /** Moves the items at [indices], in any order, to before [to] (a place before the move); a new list. */
        fun reorder(items: List<QItem>, indices: List<Int>, to: Int): List<QItem> {
            val at = indices.filter { it in items.indices }.toSortedSet()
            val moving = mutableListOf<QItem>()
            val rest = mutableListOf<QItem>()
            for ((i, item) in items.withIndex()) if (i in at) moving.add(item) else rest.add(item)
            // Each item taken from before the destination pulls it back by one.
            var insert = to
            for (i in at) if (i < to) insert--
            insert = insert.coerceIn(0, rest.size)
            return rest.subList(0, insert) + moving + rest.subList(insert, rest.size)
        }
    }
}

/** A song by its title and artist, ignoring case, spacing and punctuation, so two uploads of it compare equal. */
data class SongId(val title: String, val artist: String)

fun songIdOf(item: QItem) = SongId(normalizeName(item.title), normalizeName(item.artist))

/** Lowercases text and keeps only its letters and digits. */
fun normalizeName(text: String): String = buildString { for (ch in text) if (ch.isLetterOrDigit()) append(ch.lowercaseChar()) }

private fun noteVersion(versions: MutableMap<SongId, MutableList<Long>>, item: QItem) {
    val key = songIdOf(item)
    if (key.title.isNotEmpty()) versions.getOrPut(key) { mutableListOf() }.add(item.durationMs())
}

/** Another upload of a song already noted: same title and artist and nearly the same length (or a length unknown). */
private fun hasVersion(versions: Map<SongId, List<Long>>, item: QItem): Boolean {
    val key = songIdOf(item)
    if (key.title.isEmpty()) return false
    val d = item.durationMs()
    return versions[key].orEmpty().any { o -> d <= 0 || o <= 0 || Math.abs(d - o) <= SAME_SONG_TOLERANCE_MS }
}
