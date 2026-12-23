package com.muratkirazkaya.meiro.youtube

import com.muratkirazkaya.meiro.data.LibraryStore
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.playback.parseDurationMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Finds the lengths the songs of the lists lack (the desktop's `lengths.go`). Some pages of YouTube Music give none, the
 * ones most songs of the mixes come from among them, so those songs join a list without one. All that are missing are
 * asked for in one request ([ask], [MAX] at most); one YouTube Music gave no length for is not asked about again while
 * the app runs. Turned away, it stops for the day, as the mixes do.
 */
class TrackLengths(
    private val libraries: LibraryStore,
    private val ask: suspend (List<String>) -> Map<String, String>,
    private val today: () -> String,
    private val stoppedOn: () -> String,
    private val stop: (String) -> Unit,
    private val log: (String) -> Unit = {},
) {
    private val asked = HashSet<String>()

    /** Looks after the lists for as long as it is not cancelled: once soon after the start and after every change of them. */
    suspend fun watch() {
        libraries.version.collect {
            delay(SETTLE_MS)
            while (!fill()) delay(RETRY_MS)
        }
    }

    /** Fills what is missing now; false when a request failed and is worth another try later. */
    suspend fun fill(): Boolean {
        while (stoppedOn() != today()) {
            val ids = libraries.withoutLength(Source.YTM).filter { it !in asked }.take(MAX)
            if (ids.isEmpty()) return true
            val lengths = try { ask(ids) } catch (e: CancellationException) { throw e } catch (e: YtmTurnedAway) {
                log("lengths: turned away, no more today: $e")
                stop(today())
                return true
            } catch (e: Exception) {
                log("lengths: asking for ${ids.size}: $e")
                return false
            }
            asked += ids
            val filled = libraries.fillLengths(Source.YTM, lengths.mapValues { parseDurationMs(it.value) })
            log("lengths: ${lengths.size} of ${ids.size} found, $filled list entries filled")
        }
        return true
    }

    companion object {
        /** How many songs one request may ask about. */
        const val MAX = 250
        /** A sync changes the lists many times in a row, and the app's opening comes first. */
        const val SETTLE_MS = 10_000L
        const val RETRY_MS = 60 * 60_000L
    }
}
