package com.muratkirazkaya.meiro.lyrics

import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.youtube.MusicItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** The lyrics tab of one track, as far as it is loaded. */
sealed interface LyricsState {
    data object Loading : LyricsState
    data class Found(val lyrics: FoundLyrics) : LyricsState
    /** Nothing anywhere; [instrumental] when LRCLIB says the track has no words. */
    data class None(val instrumental: Boolean) : LyricsState
    /** The lookup failed (not that there are none); opening the tab again tries again. */
    data object Failed : LyricsState
}

/** The related tab of one track. */
sealed interface RelatedState {
    data object Loading : RelatedState
    data class Found(val items: List<MusicItem>) : RelatedState
    /** YouTube Music lists nothing related, or the track has no YouTube Music copy to ask about. */
    data object None : RelatedState
    data object Failed : RelatedState
}

/**
 * The loads behind the player's "Sözler" and "Benzerler" tabs (`loadLyrics`, `loadRelated` in lyrics.go and
 * nowplaying.go). Lyrics are loaded in the background for the track that plays and the one after it, and kept (the last
 * [LYRICS_KEPT] tracks, least recently used out first), so the tab shows them at once; a lookup runs once however many
 * ask for it and ends after [timeoutMs]. A failure is not kept, so the next showing tries again. Each state carries the
 * key of the track it belongs to; a new track does not cancel a load of the one before, which is still worth keeping.
 */
class TrackTabs(
    private val scope: CoroutineScope,
    private val finder: LyricsFinder,
    private val fetchRelated: suspend (videoId: String) -> List<MusicItem>,
    private val timeoutMs: Long = LYRICS_TIMEOUT_MS,
    private val log: (String) -> Unit = {},
) {
    private val _lyrics = MutableStateFlow<Pair<String, LyricsState>?>(null)
    /** The lyrics of the track last asked for with [loadLyrics] (the one playing). */
    val lyrics: StateFlow<Pair<String, LyricsState>?> = _lyrics
    private val _related = MutableStateFlow<Pair<String, RelatedState>?>(null)
    val related: StateFlow<Pair<String, RelatedState>?> = _related
    private var relatedJob: Job? = null

    /** Found and "none" answers by track key, the most recently used last. */
    private val kept = object : LinkedHashMap<String, LyricsState>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsState>?) = size > LYRICS_KEPT
    }
    private val running = HashMap<String, Job>()
    private var wanted = ""

    /** The keys of the tracks whose lyrics are kept (the least recently used first), for tests. */
    fun keptKeys(): List<String> = kept.keys.toList()

    /** The lyrics of the track the player shows: from the kept ones at once, else a load starts (or the one running is awaited). */
    fun loadLyrics(item: QItem, totalMs: Long) {
        val key = item.key
        if (key.isEmpty()) return
        wanted = key
        val have = kept[key]
        if (have != null) { _lyrics.value = key to have; return }
        _lyrics.value = key to LyricsState.Loading
        start(item, totalMs)
    }

    /** The lyrics of a track that will play soon, loaded quietly so they are there when it does. */
    fun prefetchLyrics(item: QItem, totalMs: Long = 0) {
        val key = item.key
        if (key.isEmpty() || kept.containsKey(key) || running.containsKey(key)) return
        log("lyrics: prefetch ${item.provider()}:$key \"${item.title}\"")
        start(item, totalMs)
    }

    private fun start(item: QItem, totalMs: Long) {
        val key = item.key
        if (running.containsKey(key)) return
        running[key] = scope.launch {
            val state = try {
                val found = withTimeoutOrNull(timeoutMs) { finder.find(item, totalMs) }
                when {
                    found == null -> LyricsState.Failed // the timeout
                    found.empty() -> LyricsState.None(found.instrumental)
                    else -> LyricsState.Found(found)
                }
            } catch (e: CancellationException) {
                running.remove(key)
                throw e
            } catch (e: Exception) {
                LyricsState.Failed
            }
            running.remove(key)
            if (state !is LyricsState.Failed) kept[key] = state
            log("lyrics: $key -> ${state::class.simpleName}${if (wanted == key) " (shown)" else " (kept)"}")
            if (wanted == key) _lyrics.value = key to state
        }
    }

    fun loadRelated(item: QItem) {
        val key = item.key
        val have = _related.value
        if (key.isEmpty() || (have != null && have.first == key && have.second != RelatedState.Failed)) return
        relatedJob?.cancel()
        val videoId = item.refFor(Source.YTM)
        if (videoId == null) { _related.value = key to RelatedState.None; return }
        _related.value = key to RelatedState.Loading
        relatedJob = scope.launch {
            val state = try {
                val items = withTimeout(timeoutMs) { fetchRelated(videoId) }
                if (items.isEmpty()) RelatedState.None else RelatedState.Found(items)
            } catch (e: CancellationException) {
                if (_related.value?.first != key) throw e
                RelatedState.Failed
            } catch (e: Exception) {
                RelatedState.Failed
            }
            if (_related.value?.first == key) _related.value = key to state
        }
    }

    companion object {
        /** How many tracks' lyrics are kept. */
        const val LYRICS_KEPT = 20
        /** A lyrics lookup ends after this long (the tab then says it could not load them). */
        const val LYRICS_TIMEOUT_MS = 15_000L
    }
}
