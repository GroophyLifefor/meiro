package com.muratkirazkaya.meiro.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant

class LibraryException(message: String) : Exception(message)

/** A track [LibraryStore.removeItem] took out of a list, and the place it had there. */
data class RemovedItem(val item: Item, val position: Int)

/**
 * Port of internal/library/library.go: the user's own lists, with the UpdatedAt rules the sync depends on.
 *
 * Every change stamps the time it was made on the list and the tracks it touched, and a track or a list taken
 * away leaves a tombstone (kept 90 days). A list's UpdatedAt moves only on list-level changes (made, renamed,
 * cover): its tracks are records of their own. State is in memory and handed to [Persistence] after each change.
 * Thread safe: changes hold the store's lock (one at a time, each writing what it changed before the next starts); reads take
 * no lock. They read an immutable snapshot that every change publishes before it writes, so the UI never waits for a write
 * (the database rewrite of a big library takes a while) and always sees whole lists, never a half-made change.
 */
class LibraryStore(
    private val persistence: Persistence = MemoryPersistence(),
    private val clock: Clock = Clock.System,
) {
    /** The writers' lock: a change (and its write to [persistence]) at a time. Readers never take it. */
    private val lock = Any()
    private var libs: MutableList<Library> = mutableListOf()
    private var deleted: MutableList<DeletedList> = mutableListOf()

    /** What every reader sees: the lists and the removals as of the last change, never changed after it is made. */
    private class Snapshot(val libs: List<Library>, val deleted: List<DeletedList>)
    @Volatile private var snapshot = Snapshot(emptyList(), emptyList())

    init {
        val file = persistence.loadLibraries()
        libs = file.libraries.toMutableList()
        deleted = file.deleted.toMutableList()
        settle(clock.now())
        snapshot = Snapshot(libs.toList(), deleted.toList())
    }

    /** Gives what an older file lacks the time it can be read as, and lets go of removals older than 90 days. */
    private fun settle(now: Instant) {
        for (i in libs.indices) {
            var lib = libs[i]
            val items = lib.items.map { if (it.updatedAt.isZero) it.copy(updatedAt = it.addedAt) else it }
            lib = lib.copy(
                items = items,
                updatedAt = if (lib.updatedAt.isZero) lib.createdAt else lib.updatedAt,
                removed = lib.removed.filterNot { Duration.between(it.removedAt, now) > TOMBSTONE_LIFE },
            )
            libs[i] = lib
        }
        deleted = deleted.filterNot { Duration.between(it.deletedAt, now) > TOMBSTONE_LIFE }.toMutableList()
    }

    private val _version = MutableStateFlow(0)

    /** Counts every change saved (made here or applied from the server); the UI re-reads the lists when it moves. */
    val version: StateFlow<Int> = _version

    /** Publishes the change to the readers, writes it, then tells the UI to read again. Called with the lock held. */
    private fun save() {
        val s = Snapshot(libs.toList(), deleted.toList())
        snapshot = s
        persistence.saveLibraries(LibraryFile(s.libs, s.deleted))
        _version.value += 1
    }

    private fun index(id: String) = libs.indexOfFirst { it.id == id }

    private fun at(id: String): Int {
        val i = index(id)
        if (i < 0) throw LibraryException("library: no library with that ID")
        return i
    }

    /** The lists, oldest first. */
    fun list(): List<Library> = snapshot.libs

    /** The lists taken away that the server has yet to be told of, oldest first. */
    fun deleted(): List<DeletedList> = snapshot.deleted

    fun get(id: String): Library? = snapshot.libs.firstOrNull { it.id == id }

    fun create(name: String): Library = synchronized(lock) {
        val n = name.trim()
        if (n.isEmpty()) throw LibraryException("library: a name is needed")
        val now = clock.now()
        val lib = Library(id = newLocalId(), name = n, createdAt = now, updatedAt = now)
        libs.add(lib)
        save()
        lib
    }

    /** Puts the given tracks in a list in place of what it held, for a list the app makes again each day. */
    fun replaceItems(id: String, items: List<Item>) = synchronized(lock) {
        val i = at(id)
        val now = clock.now()
        val kept = mutableListOf<Item>()
        for (raw in items) {
            var item = raw
            if (item.addedAt.isZero) item = item.copy(addedAt = now)
            item = item.copy(updatedAt = now)
            if (kept.any { sameItem(it, item) }) continue
            kept.add(item)
        }
        var lib = libs[i]
        var removed = lib.removed
        // The tracks the new list lacks are the ones removed; the ones it holds again, in whatever place, are told
        // to the server afresh, so a removal remembered for one of them is let go.
        for (old in lib.items) {
            if (kept.none { sameRef(it, old) }) removed = remember(removed, old.tombstone(now))
        }
        for (item in kept) removed = forget(removed, item)
        lib = lib.copy(items = kept, removed = removed)
        libs[i] = lib
        save()
    }

    fun setCover(id: String, cover: String) = synchronized(lock) {
        val i = at(id)
        libs[i] = libs[i].copy(cover = cover, updatedAt = clock.now())
        save()
    }

    fun rename(id: String, name: String) = synchronized(lock) {
        val n = name.trim()
        if (n.isEmpty()) throw LibraryException("library: a name is needed")
        val i = at(id)
        libs[i] = libs[i].copy(name = n, updatedAt = clock.now())
        save()
    }

    /** Takes a list away, and remembers it was there so the server can be told. */
    fun delete(id: String) = synchronized(lock) {
        val i = at(id)
        val lib = libs[i]
        deleted.add(DeletedList(id = lib.id, serverId = lib.serverId, name = lib.name, deletedAt = clock.now(), provider = lib.origin.provider, providerId = lib.origin.providerId))
        libs.removeAt(i)
        save()
    }

    /** Puts a track in a list unless it holds it already (same track, or same recording). True when added. */
    fun addItem(id: String, item: Item): Boolean = synchronized(lock) {
        val i = at(id)
        if (libs[i].items.any { sameItem(it, item) }) return false
        val now = clock.now()
        var it2 = item
        if (it2.addedAt.isZero) it2 = it2.copy(addedAt = now)
        it2 = it2.copy(updatedAt = now)
        val lib = libs[i]
        libs[i] = lib.copy(removed = forget(lib.removed, it2), items = lib.items + it2)
        save()
        true
    }

    /** Several tracks as [addItem] does one; writes once. Returns how many it added. */
    fun addItems(id: String, items: List<Item>): Int = synchronized(lock) {
        val i = at(id)
        var added = 0
        val now = clock.now()
        var lib = libs[i]
        for (raw in items) {
            if (lib.items.any { sameItem(it, raw) }) continue
            var item = raw
            if (item.addedAt.isZero) item = item.copy(addedAt = now)
            item = item.copy(updatedAt = now)
            lib = lib.copy(removed = forget(lib.removed, item), items = lib.items + item)
            added++
        }
        if (added == 0) return 0
        libs[i] = lib
        save()
        added
    }

    /** Takes the track with a key out of a list. Returns what it took and where it stood, for [insertItem] (the snack's "Geri al"). */
    fun removeItem(id: String, key: String): RemovedItem = synchronized(lock) {
        val i = at(id)
        var lib = libs[i]
        val now = clock.now()
        var removed = lib.removed
        val position = lib.items.indexOfFirst { it.key == key }
        val taken = lib.items.getOrNull(position)
        val items = lib.items.filter { item ->
            if (item.key != key) true else { removed = remember(removed, item.tombstone(now)); false }
        }
        if (items.size == lib.items.size || taken == null) throw LibraryException("library: no such item")
        lib = lib.copy(items = items, removed = removed)
        libs[i] = lib
        save()
        RemovedItem(taken, position)
    }

    /**
     * Puts a track [removeItem] took back in the list at its place ([position], kept inside the list), as it was but
     * stamped now, so the server hears the track again after the removal. False when the list is gone or already
     * holds the track (nothing to put back).
     */
    fun insertItem(id: String, item: Item, position: Int): Boolean = synchronized(lock) {
        val i = index(id)
        if (i < 0) return false
        val lib = libs[i]
        if (lib.items.any { sameItem(it, item) }) return false
        val back = item.copy(updatedAt = clock.now())
        val items = lib.items.toMutableList().also { it.add(position.coerceIn(0, it.size), back) }
        libs[i] = lib.copy(removed = forget(lib.removed, back), items = items)
        save()
        true
    }

    /**
     * Puts the tracks of a list in the order of [keys] (a track's key, first to last; "Sırayı düzenle"). A track [keys] does
     * not name keeps its relative place after the named ones. Each track whose place changed is stamped now, so the server
     * (which keeps a track's `position` with its record) hears the new order. False when nothing moved.
     */
    fun reorder(id: String, keys: List<String>): Boolean = synchronized(lock) {
        val i = at(id)
        val lib = libs[i]
        val byKey = lib.items.groupBy { it.key }
        val named = keys.distinct().flatMap { byKey[it].orEmpty() }
        val order = named + lib.items.filter { item -> named.none { it === item } }
        if (order.size != lib.items.size) throw LibraryException("library: the order does not match the list")
        val now = clock.now()
        val items = order.mapIndexed { place, item -> if (lib.items[place] === item) item else item.copy(updatedAt = now) }
        if (items.indices.all { lib.items[it] === items[it] }) return false
        libs[i] = lib.copy(items = items)
        save()
        true
    }

    /**
     * Makes [source] the one a track in a list plays from. The server knows a track by the provider it plays from,
     * so a switch is a removal of the track as it was and an addition as it is. True if the list held the track.
     */
    fun setSource(id: String, key: String, source: String): Boolean = synchronized(lock) {
        val i = at(id)
        var lib = libs[i]
        val j = lib.items.indexOfFirst { it.key == key }
        if (j < 0) return false
        val now = clock.now()
        var item = lib.items[j]
        val was = item.tombstone(now)
        item = item.copy(source = source)
        var removed = lib.removed
        val (active, ref) = item.activeRef()
        if (active != was.source || ref != was.key) removed = remember(removed, was)
        removed = forget(removed, item)
        item = item.copy(updatedAt = now)
        lib = lib.copy(items = lib.items.toMutableList().also { it[j] = item }, removed = removed)
        libs[i] = lib
        save()
        true
    }

    /** Records what the track with a key is linked to on MusicBrainz. True if the list held the track. */
    fun setLink(id: String, key: String, state: String, mbid: String): Boolean = synchronized(lock) {
        val i = at(id)
        val lib = libs[i]
        val j = lib.items.indexOfFirst { it.key == key }
        if (j < 0) return false
        val item = lib.items[j].copy(state = state, mbid = if (state == LinkState.MATCHED) mbid else "")
        libs[i] = lib.copy(items = lib.items.toMutableList().also { it[j] = item })
        save()
        true
    }

    /** The artist's link in every track, in every list, that credits the artist by that name once folded. */
    fun setArtistLink(artist: String, state: String, mbid: String): Int = synchronized(lock) {
        val name = Match.normalize(artist)
        if (name.isEmpty()) return 0
        var changed = 0
        for (i in libs.indices) {
            val lib = libs[i]
            val items = lib.items.map { item ->
                if (Match.normalize(item.artist) != name) item else {
                    changed++
                    item.copy(artistState = state, artistMbid = if (state == LinkState.MATCHED) mbid else "")
                }
            }
            libs[i] = lib.copy(items = items)
        }
        if (changed == 0) return 0
        save()
        changed
    }

    /** Moves the track at [from] to [to]; every track between the two places moved, so each is re-stamped. */
    fun moveItem(id: String, from: Int, to: Int): Unit = synchronized(lock) {
        val i = at(id)
        val items = libs[i].items.toMutableList()
        if (from < 0 || from >= items.size || to < 0 || to >= items.size) throw LibraryException("library: no such place")
        if (from == to) return
        val item = items.removeAt(from)
        items.add(to, item)
        val now = clock.now()
        for (j in minOf(from, to)..maxOf(from, to)) items[j] = items[j].copy(updatedAt = now)
        libs[i] = libs[i].copy(items = items)
        save()
    }

    // ---- lists brought over from YouTube Music -------------------------------------------------------------

    /** The list a YouTube Music playlist became, if it is here. */
    fun imported(providerId: String): Library? = snapshot.libs.firstOrNull { it.origin.provider == ListOrigin.YTM && it.origin.providerId == providerId }

    /** What [importSongs] did: how many songs it added, and the place after the last one of the page, for the next page. */
    data class Imported(val added: Int, val next: Int)

    /**
     * Puts the songs of one page of the playlist [providerId] in its list, all in one write; the list is made, as
     * [serverId] and with [name] and [cover], when it is not here yet. Added are the songs that are not in [seen], not
     * held already and not taken out by the listener. They go to the end, or with [atPlace] after the song before them on the
     * page, counted from [from]: what is new at the top of the playlist is then at the top of the list. The songs that
     * were there keep their stamps, so none of them is news to the server.
     */
    fun importSongs(providerId: String, serverId: String, name: String, cover: String, songs: List<Item>, seen: Set<String>, atPlace: Boolean, from: Int = 0): Imported = synchronized(lock) {
        val now = clock.now()
        var i = libs.indexOfFirst { it.origin.provider == ListOrigin.YTM && it.origin.providerId == providerId }
        val made = i < 0
        val lib = if (made) Library(id = newLocalId(), serverId = serverId, name = name.trim().ifEmpty { providerId }, createdAt = now, updatedAt = now, cover = cover, origin = ListOrigin(ListOrigin.YTM, providerId)) else libs[i]
        val gone = lib.removed.mapTo(HashSet()) { it.key }
        val held = lib.items.mapTo(HashSet()) { it.key }
        val items = lib.items.toMutableList()
        var next = from.coerceIn(0, items.size)
        var added = 0
        for (song in songs) {
            if (song.key in held) { if (atPlace) next = items.indexOfFirst { it.key == song.key } + 1; continue }
            if (song.key.isEmpty() || song.key in seen || song.key in gone) continue
            items.add(if (atPlace) next++ else items.size, song.copy(addedAt = now, updatedAt = now))
            held.add(song.key); added++
        }
        if (!made && added == 0) return Imported(0, next)
        if (made) { libs.add(lib); i = libs.lastIndex }
        libs[i] = lib.copy(items = items)
        save()
        Imported(added, next)
    }

    /**
     * Gives every list brought over the identity it has for the account signed in to ([idOf] a playlist's id), whichever
     * account or none it was made under, so the devices of the account hold it as one list.
     */
    fun adoptImported(idOf: (String) -> String) = synchronized(lock) {
        var changed = false
        for (i in libs.indices) {
            val lib = libs[i]
            if (lib.origin.provider != ListOrigin.YTM) continue
            val id = idOf(lib.origin.providerId)
            if (lib.serverId != id) { libs[i] = lib.copy(serverId = id); changed = true }
        }
        for (i in deleted.indices) {
            val gone = deleted[i]
            if (gone.provider != ListOrigin.YTM) continue
            val id = idOf(gone.providerId)
            if (gone.serverId != id) { deleted[i] = gone.copy(serverId = id); changed = true }
        }
        if (changed) save()
    }

    // ---- what the server reports --------------------------------------------------------------------------

    /**
     * Makes a list for one that came from the server, which keeps the identity the server gave it. A deletion
     * remembered for the same list is let go.
     */
    fun addRemote(serverId: String, name: String, cover: String, updated: Instant, origin: ListOrigin = ListOrigin.NONE): Library = synchronized(lock) {
        val lib = Library(id = newLocalId(), serverId = serverId, name = name, createdAt = updated, updatedAt = updated, cover = cover, origin = origin)
        deleted = deleted.filterNot { it.serverId == serverId }.toMutableList()
        libs.add(lib)
        save()
        lib
    }

    /**
     * A list's name and cover from the server, and for a list the server made its maker and line, as of the time the
     * server holds them at (not the clock's).
     */
    fun applyRemoteList(id: String, name: String, cover: String, updated: Instant, origin: ListOrigin = ListOrigin.NONE) = synchronized(lock) {
        val i = at(id)
        // An older app sends a list without where it came from: that is no news of it.
        libs[i] = libs[i].copy(name = name, cover = cover, updatedAt = updated, origin = if (origin.provider.isEmpty()) libs[i].origin else origin)
        save()
    }

    /** Takes a list away because the server says it is gone: leaves nothing to tell. */
    fun dropRemote(id: String) = synchronized(lock) {
        val i = at(id)
        libs.removeAt(i)
        save()
    }

    /**
     * Folds what the server reports of a list's tracks into the list, the later record of each winning. None of it
     * stamps the clock or leaves a tombstone: a removal the server reported must not go back as a new one. Returns
     * how many tracks changed.
     */
    fun applyRemoteItems(id: String, changes: List<RemoteItem>): Int = synchronized(lock) {
        val i = at(id)
        var lib = libs[i]
        var items = lib.items.toMutableList()
        var removed = lib.removed
        // places is where each track asks to stand: the place the server gave it, or the one it already has.
        val places = MutableList(items.size) { it }
        var changed = 0
        // New liked songs come in at the top, and the ones they push down are not stamped: here they are put in
        // where they ask to stand, after the rest is in order.
        val atPlace = lib.origin.provider == ListOrigin.YTM && lib.origin.providerId == LIKED_PLAYLIST
        val arrived = mutableListOf<RemoteItem>()
        for (change in changes) {
            val remote = change.item
            val j = items.indexOfFirst { sameRef(it, remote) }
            when {
                change.deleted -> {
                    if (j >= 0 && !remote.updatedAt.isBefore(items[j].updatedAt)) {
                        items.removeAt(j); places.removeAt(j); changed++
                    }
                }
                j >= 0 -> {
                    var held = items[j]
                    if (!remote.updatedAt.isAfter(held.updatedAt)) continue
                    held = held.copy(updatedAt = remote.updatedAt)
                    places[j] = change.position
                    if (held.thumbnail.isEmpty()) held = held.copy(thumbnail = remote.thumbnail)
                    if (held.albumThumbnail.isEmpty()) held = held.copy(albumThumbnail = remote.albumThumbnail)
                    if (held.durationMs == 0L) held = held.copy(durationMs = remote.durationMs)
                    // A newer record carries the reason it was chosen; one that carries none keeps the one held.
                    if (remote.why.isNotEmpty()) held = held.copy(why = remote.why)
                    items[j] = held
                    changed++
                }
                else -> {
                    val (src, ref) = remote.activeRef()
                    if (removed.any { it.source == src && it.key == ref && it.removedAt.isAfter(remote.updatedAt) }) continue
                    removed = forget(removed, remote)
                    changed++
                    if (atPlace) {
                        if (arrived.none { sameRef(it.item, remote) }) arrived.add(change)
                        continue
                    }
                    items.add(remote); places.add(change.position)
                }
            }
        }
        if (changed == 0) return 0
        // Two tracks may ask for one place, as two devices each put one at the end: the one with the lower
        // reference goes first, so every device that sees both puts them in the same order.
        val order = items.indices.sortedWith { x, y ->
            val c = places[x].compareTo(places[y])
            if (c != 0) c else {
                val (xs, xid) = items[x].activeRef()
                val (ys, yid) = items[y].activeRef()
                val s = compareUtf8(xs, ys)
                if (s != 0) s else compareUtf8(xid, yid)
            }
        }
        items = order.map { items[it] }.toMutableList()
        for (change in arrived.sortedBy { it.position }) items.add(change.position.coerceIn(0, items.size), change.item)
        lib = lib.copy(items = items, removed = removed)
        libs[i] = lib
        save()
        changed
    }

    /** The reference of every track of the lists that plays from [source] and whose length is not known, each once. */
    fun withoutLength(source: String): List<String> = snapshot.libs.asSequence().flatMap { it.items }.filter { it.durationMs == 0L }
        .map { it.activeRef() }.filter { it.first == source && it.second.isNotEmpty() }.map { it.second }.distinct().toList()

    /**
     * Gives the tracks of the lists that lack a length the one [lengths] holds for their reference on [source], in ms, and
     * returns how many it filled. It is no change to a list, only something learned about its tracks: it stamps no time
     * and nothing is sent to the server for it.
     */
    fun fillLengths(source: String, lengths: Map<String, Long>): Int = synchronized(lock) {
        var filled = 0
        for (i in libs.indices) {
            val before = filled
            val items = libs[i].items.map { item ->
                val (from, ref) = item.activeRef()
                val length = lengths[ref] ?: 0L
                if (item.durationMs != 0L || from != source || length <= 0) item else { filled++; item.copy(durationMs = length) }
            }
            if (filled > before) libs[i] = libs[i].copy(items = items)
        }
        if (filled > 0) save()
        filled
    }

    companion object {
        /** The playlist id of the account's liked songs. */
        const val LIKED_PLAYLIST = "LM"

        /** How long a removal is remembered. */
        val TOMBSTONE_LIFE: Duration = Duration.ofHours(90 * 24)
        private val random = SecureRandom()

        /** A list's local id: a short random hex string (8 bytes). */
        fun newLocalId(): String {
            val b = ByteArray(8)
            random.nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }

        /** Go's strings.Compare orders by UTF-8 bytes, which is code point order. */
        fun compareUtf8(a: String, b: String): Int {
            val x = a.codePoints().toArray()
            val y = b.codePoints().toArray()
            for (k in 0 until minOf(x.size, y.size)) if (x[k] != y[k]) return x[k].compareTo(y[k])
            return x.size.compareTo(y.size)
        }

        /** Whether two tracks are the one the server knows by one reference. A track with no id is the same as none. */
        fun sameRef(a: Item, b: Item): Boolean {
            val (asrc, aid) = a.activeRef()
            val (bsrc, bid) = b.activeRef()
            return aid.isNotEmpty() && asrc == bsrc && aid == bid
        }

        /** Whether a list already holds a track: same provider and key, or same recording by folded names and length. */
        fun sameItem(a: Item, b: Item): Boolean {
            if (a.source == b.source && a.key.isNotEmpty() && a.key == b.key) return true
            if (Match.normalize(a.title).isEmpty() || Match.normalize(b.title).isEmpty()) return false
            return Match.match(track(a), track(b)) == Match.Status.MATCHED
        }

        private fun track(i: Item) = Match.Track(i.title, i.artist, i.durationMs)

        private fun remember(removed: List<Tombstone>, t: Tombstone): List<Tombstone> {
            if (t.key.isEmpty()) return removed // never sent, nothing to tell
            return removed.filterNot { it.source == t.source && it.key == t.key } + t
        }

        private fun forget(removed: List<Tombstone>, item: Item): List<Tombstone> {
            val (src, id) = item.activeRef()
            return removed.filterNot { it.source == src && it.key == id }
        }
    }
}
