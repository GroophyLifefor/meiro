package com.muratkirazkaya.meiro.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Counts how often named parts of the UI are composed (a debug build and the tests switch it on; off it costs one check). The
 * player's clock moves 4 times a second, so what recomposes for it is what the counts show: the seek bar and the lyrics, not the
 * player screen, its queue or its covers.
 */
object Recompositions {
    @Volatile var enabled = false
    private val counts = ConcurrentHashMap<String, AtomicInteger>()

    @PublishedApi internal fun hit(name: String) { counts.getOrPut(name) { AtomicInteger() }.incrementAndGet() }

    fun count(name: String): Int = counts[name]?.get() ?: 0

    fun snapshot(): Map<String, Int> = counts.mapValues { it.value.get() }.toSortedMap()

    fun reset() = counts.clear()
}

/**
 * Counts one composition of the place this is called from, as [name], while [Recompositions.enabled]. Inline, so it is part
 * of the caller's own scope and runs each time the caller does (a function of its own would be skipped for an unchanged name).
 */
@Composable
inline fun RecompositionProbe(name: String) {
    if (Recompositions.enabled) SideEffect { Recompositions.hit(name) }
}
