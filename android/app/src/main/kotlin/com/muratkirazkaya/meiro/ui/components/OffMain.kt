package com.muratkirazkaya.meiro.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What [rememberBuilt] built; a wrapper so a build may give null and still be told from "not built yet". */
class Built<out T>(val value: T)

/**
 * Builds a page's rows on [Dispatchers.Default] and not on the main thread: [build] runs when the composition first reaches
 * this call and again whenever one of [keys] changes (the version numbers of what the build reads), and gives null until the
 * first result is there. A result stays shown until the next one arrives, so a page never goes blank for a change. [build]
 * must only read what is safe off the main thread (the stores' immutable snapshots, values captured by it).
 */
@Composable
fun <T> rememberBuilt(vararg keys: Any?, build: () -> T): Built<T>? {
    val built by produceState<Built<T>?>(null, *keys) { value = withContext(Dispatchers.Default) { Built(build()) } }
    return built
}

/**
 * [value] after it has stayed the same for [millis] ms; an empty text (a cleared field) and the first value pass at once. A
 * typed search filters the page when the typing pauses, not on every letter.
 */
@Composable
fun rememberDebounced(value: String, millis: Long = SEARCH_DEBOUNCE_MS): String {
    var shown by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value.isEmpty()) shown = value else { delay(millis); shown = value }
    }
    return shown
}

/** How long a search field waits after the last letter before the page filters. */
const val SEARCH_DEBOUNCE_MS = 150L
