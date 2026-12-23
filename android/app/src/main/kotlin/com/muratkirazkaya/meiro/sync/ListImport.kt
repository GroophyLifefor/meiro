package com.muratkirazkaya.meiro.sync

import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.LibraryStore
import com.muratkirazkaya.meiro.data.ListOrigin
import com.muratkirazkaya.meiro.data.Persistence
import com.muratkirazkaya.meiro.youtube.YtmTurnedAway
import com.muratkirazkaya.meiro.youtube.YtmUnauthorized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.IOException

// The playlists of the YouTube Music library and its liked songs become lists of the listener's own by themselves, and
// once a day the songs new in them are added. Nothing is ever taken away here: a song the listener removed, or a list
// they deleted or renamed, stays that way. What was brought over before ("seen") is kept on the server, so the devices
// of an account agree, and on the phone, for one without an account.

/** What the account remembers of one list brought over (`POST /imports/lease`). */
@Serializable
data class ImportedList(
    @SerialName("provider_id") val providerId: String = "",
    val seen: List<String> = emptyList(),
    /** How many songs the playlist held when it was last read to its end; 0 while it was not. */
    val count: Int = 0,
    /** The listener deleted the list: it is not made again. */
    val removed: Boolean = false,
)

@Serializable
data class ImportLease(val granted: Boolean = false, val lists: List<ImportedList> = emptyList())

/** A playlist of the library, by its id without the leading "VL". */
data class ImportEntry(val id: String, val name: String, val cover: String = "")

/** One page of the library: its playlists, and the tokens of the pages after it. */
data class ImportEntries(val entries: List<ImportEntry>, val next: List<String> = emptyList())

/** One page of a playlist: its songs and the token of the next page. The first page may name [count] and the cover. */
data class ImportSongs(val songs: List<Item>, val next: String = "", val count: Int? = null, val cover: String = "")

/** YouTube Music as the import reads it, one request a call; "" asks for the first page. */
interface ImportPages {
    suspend fun library(token: String): ImportEntries
    suspend fun songs(id: String, token: String): ImportSongs
}

/** The Meiro account an import runs for. */
class ImportAccount(val client: MeiroClient, val email: String)

/** What the Library shows of the import: its line while it brings something over, nothing otherwise. */
data class ImportState(val showing: Boolean = false, val done: Int = 0, val total: Int = 0) {
    val line: String? get() = if (!showing) null else if (total == 0) "Listeler aktarılıyor" else "Listeler aktarılıyor · $done/$total"
}

/**
 * The one worker that brings the lists over. A run leases the account's turn, reads the library and then each playlist
 * a page at a time through the [pacer] it shares with the mixes, and adds what is new; without a Meiro account it
 * does the same by what the phone remembers. Its place is told to the server only after the songs are in the lists, so a
 * run cut off anywhere is taken up by the next one with nothing lost and nothing twice. YouTube turning the phone away
 * ends the run until tomorrow, for the mixes too ([stop]).
 */
class ListImport(
    private val scope: CoroutineScope,
    /** YouTube Music with the session signed in to; null without one. */
    private val pages: () -> ImportPages?,
    /** The Meiro account signed in to and syncing; null keeps it all on the phone. */
    private val account: () -> ImportAccount?,
    private val libraries: LibraryStore,
    private val persistence: Persistence,
    private val pacer: YtmPacer,
    /** Sends the lists and reads the account's; false when the server was not reached. */
    private val sync: suspend () -> Boolean,
    /** The local date, YYYY-MM-DD. */
    private val today: () -> String,
    private val stoppedOn: () -> String,
    private val stop: (String) -> Unit,
    private val deviceName: String = "phone",
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val onSessionEnded: (Throwable) -> Unit = {},
    private val log: (String) -> Unit = {},
) {
    @Serializable
    private data class Memory(
        /** This phone among the account's devices: two of one model are not the same. */
        val device: String = "",
        val lists: Map<String, ImportedList> = emptyMap(),
        /** The day a run without an account last ended. */
        val day: String = "",
        /** A sign in to YouTube Music whose first import has not ended. */
        val force: Boolean = false,
    )

    private val _state = MutableStateFlow(ImportState())
    val state: StateFlow<ImportState> = _state

    @Volatile private var memory: Memory = persistence.loadImportsJson()
        ?.let { try { SyncJson.decodeFromString(Memory.serializer(), it) } catch (_: Exception) { null } } ?: Memory()
    private var job: Job? = null
    private var retryAtMs = 0L
    private var leasedAtMs = 0L
    private var olderServerLogged = false

    @Synchronized private fun remember(f: (Memory) -> Memory) {
        val m = f(memory)
        if (m == memory) return
        memory = m
        persistence.saveImportsJson(SyncJson.encodeToString(Memory.serializer(), m))
    }

    /** The listener signed in to YouTube Music: its lists come over now, not tomorrow. */
    fun signedIn() {
        remember { it.copy(force = true) }
        synchronized(this) { retryAtMs = 0 }
        request("ytm sign-in")
    }

    /**
     * Starts a run when it may be time for one: a YouTube Music session, no run on its way, YouTube not having turned the
     * phone away today, and [ASK_EVERY_MS] since the last. Whether the day's import was made already is the server's to
     * say, or without an account the phone's.
     */
    @Synchronized fun request(reason: String): Boolean {
        if (job?.isActive == true) return false
        val source = pages() ?: return false
        if (stoppedOn() == today() || nowMs() < retryAtMs) return false
        val acc = account()
        if (acc == null && !memory.force && memory.day == today()) return false
        retryAtMs = nowMs() + ASK_EVERY_MS
        log("import ($reason): asking, account=${acc != null}")
        val j = scope.launch(start = CoroutineStart.LAZY) { run(source, acc) }
        job = j
        j.start()
        return true
    }

    /** Ends a run on its way: an account was left or signed in to, and the next request starts afresh. */
    @Synchronized fun reset() {
        job?.cancel(); job = null
        retryAtMs = 0
        _state.value = ImportState()
    }

    /** Tests: waits for the run on its way, if any, to end. */
    internal suspend fun settle() { synchronized(this) { job }?.join() }

    private suspend fun run(source: ImportPages, acc: ImportAccount?) {
        try {
            bringOver(source, acc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("import: stopped: $e")
            when {
                turnedAway(e) -> stop(today())
                sessionEnded(e) -> onSessionEnded(e)
            }
            synchronized(this) { retryAtMs = nowMs() + RETRY_AFTER_MS }
        }
        _state.value = ImportState()
    }

    /** HTTP 429, and 403 with or without the session: YouTube asks to be left alone. */
    private fun turnedAway(e: Exception) = e is YtmTurnedAway || (e is YtmUnauthorized && e.status == 403)

    private suspend fun lease(acc: ImportAccount, force: Boolean): ImportLease {
        if (memory.device.isEmpty()) remember { it.copy(device = "$deviceName ${Ids.newId().take(8)}") }
        return acc.client.leaseImport(memory.device, force).also { leasedAtMs = nowMs() }
    }

    private suspend fun bringOver(source: ImportPages, acc: ImportAccount?) {
        val force = memory.force
        if (acc != null) {
            libraries.adoptImported { Ids.importedListId(acc.email, it) }
            // The account's lists come first, so none it holds is made again here.
            if (!sync()) throw IOException("the server was not reached")
            val lease = try { lease(acc, force) } catch (e: ApiException) {
                if (e.status != 404) throw e
                if (!olderServerLogged) log("import: this server does not know imports yet")
                olderServerLogged = true
                return
            }
            remember { m -> m.copy(lists = joined(m.lists, lease.lists), force = m.force && lease.granted) }
            if (!lease.granted) { log("import: made today already, or another device is at it"); return }
        }
        for (gone in libraries.deleted()) if (gone.provider == ListOrigin.YTM) {
            remember { m -> m.copy(lists = m.lists + (gone.providerId to (m.lists[gone.providerId] ?: ImportedList(gone.providerId)).copy(removed = true))) }
        }
        // The first import shows from its start; a later day's look only once it brings something over.
        if (force || memory.lists.isEmpty()) _state.value = ImportState(showing = true)
        val told = HashMap<String, Set<String>>() // what the server has been told of each list
        if (acc != null) for ((id, l) in serverLists) told[id] = l
        val entries = readLibrary(source)
        log("import: ${entries.size} lists")
        var failures = 0
        entries.forEachIndexed { i, entry ->
            _state.value = _state.value.copy(done = i, total = entries.size)
            try {
                importList(source, acc, entry, told[entry.id].orEmpty())
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One playlist that cannot be read does not hold the others back; the server or YouTube being away does.
                if (e !is com.muratkirazkaya.meiro.youtube.YtmException || e is YtmTurnedAway || e is YtmUnauthorized || ++failures >= FAILURES_IN_A_ROW) throw e
                log("import: list ${i + 1}: $e")
            }
        }
        _state.value = _state.value.copy(done = entries.size, total = entries.size)
        if (acc != null) acc.client.finishImport()
        remember { it.copy(day = today(), force = false) }
        log("import: done")
    }

    /** What the server was known to hold when the turn was leased. */
    private var serverLists: Map<String, Set<String>> = emptyMap()

    private fun joined(here: Map<String, ImportedList>, server: List<ImportedList>): Map<String, ImportedList> {
        serverLists = server.associate { it.providerId to it.seen.toHashSet() }
        val out = LinkedHashMap(here)
        for (l in server) {
            val mine = here[l.providerId]
            out[l.providerId] = l.copy(seen = (l.seen + mine?.seen.orEmpty()).distinct())
        }
        return out
    }

    private suspend fun readLibrary(source: ImportPages): List<ImportEntry> {
        // The liked songs are always there, whether or not the library's page shows them.
        val found = LinkedHashMap<String, ImportEntry>()
        found[LibraryStore.LIKED_PLAYLIST] = ImportEntry(LibraryStore.LIKED_PLAYLIST, LIKED_NAME)
        val queue = ArrayDeque(listOf(""))
        val asked = HashSet<String>()
        while (queue.isNotEmpty() && asked.size < MAX_PAGES) {
            val token = queue.removeFirst()
            if (!asked.add(token)) continue
            val page = pacer.page { source.library(token) }
            for (e in page.entries) when (e.id) {
                "", EPISODES -> {}
                LibraryStore.LIKED_PLAYLIST -> found[e.id] = e.copy(name = LIKED_NAME)
                else -> found.putIfAbsent(e.id, e)
            }
            queue += page.next
        }
        return found.values.toList()
    }

    private suspend fun importList(source: ImportPages, acc: ImportAccount?, entry: ImportEntry, told: Set<String>) {
        val known = memory.lists[entry.id] ?: ImportedList(entry.id)
        if (known.removed) return
        // Brought over before and no longer here: deleted on a device this one has not heard the whole story from.
        if (known.seen.isNotEmpty() && libraries.imported(entry.id) == null) { log("import: a list known but not here is left alone"); return }
        val liked = entry.id == LibraryStore.LIKED_PLAYLIST
        val serverId = if (acc != null) Ids.importedListId(acc.email, entry.id) else ""
        val seen = LinkedHashSet(known.seen)
        val untold = LinkedHashSet(known.seen).apply { removeAll(told) }

        /** The songs so far are in the list: they are sent, and then remembered as brought over. */
        suspend fun keep(count: Int) {
            if (acc != null) {
                if (!sync()) throw IOException("the server was not reached")
                if (nowMs() - leasedAtMs > RENEW_AFTER_MS && !lease(acc, false).granted) throw IOException("another device took the turn")
                acc.client.putImport(entry.id, untold.toList(), count)
                untold.clear()
            }
            // A list deleted while it was read is not brought back by the pages after.
            remember { m -> m.copy(lists = m.lists + (entry.id to ImportedList(entry.id, seen.toList(), count, m.lists[entry.id]?.removed == true))) }
        }

        var token = ""
        var total: Int? = null
        var read = 0
        var place = 0
        var unkept = 0
        val asked = HashSet<String>()
        do {
            asked.add(token)
            val page = pacer.page { source.songs(entry.id, token) }
            val fresh = page.songs.filter { it.key !in seen }
            if (token.isEmpty()) {
                total = page.count
                val grown = known.count == 0 || (total != null && total > known.count)
                if (fresh.isEmpty() && !grown) {
                    if (acc != null && untold.isNotEmpty()) keep(known.count)
                    return
                }
                if (known.seen.isEmpty() && page.songs.isEmpty()) return // an empty playlist is no list yet
            } else if (libraries.imported(entry.id) == null) return
            read += page.songs.size
            val made = libraries.importSongs(entry.id, serverId, entry.name, entry.cover.ifEmpty { page.cover }, page.songs, seen, atPlace = liked, from = place)
            place = made.next
            if (made.added > 0) _state.value = _state.value.copy(showing = true)
            for (s in fresh) { seen += s.key; untold += s.key }
            token = page.next
            // Until the end is reached the count stays 0, so a run cut off here is not taken for a whole one.
            if (++unkept >= KEEP_EVERY_PAGES && token.isNotEmpty()) { keep(0); unkept = 0 }
        } while (token.isNotEmpty() && token !in asked && asked.size < MAX_PAGES)
        keep(total ?: read)
        log("import: a list read to its end, $read songs")
    }

    companion object {
        /** How long a run that ended, or found nothing to do, is not asked for again. */
        const val ASK_EVERY_MS = 60 * 60_000L
        /** How long after an error the next run waits. */
        const val RETRY_AFTER_MS = 10 * 60_000L
        /** The lease lasts 30 minutes on the server; a longer run renews it before that. */
        const val RENEW_AFTER_MS = 10 * 60_000L
        const val FAILURES_IN_A_ROW = 3
        /** A long playlist's songs are sent and remembered every this many pages. */
        const val KEEP_EVERY_PAGES = 5
        /** A list that names more pages than this is a runaway. */
        const val MAX_PAGES = 200
        private const val LIKED_NAME = "Beğenilenler"
        /** YouTube's own "Episodes for Later": podcasts, not songs. */
        private const val EPISODES = "SE"
    }
}
