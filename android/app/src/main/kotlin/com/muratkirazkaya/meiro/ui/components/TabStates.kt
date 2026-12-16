package com.muratkirazkaya.meiro.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The scroll of each tab's root page, held by the shell so that a tab keeps its place while another tab (or a page
 * opened from it) is shown. The Library's two tabs have a state each. A tap on the tab that is already open scrolls
 * it to its top ([retap]); on Ara it also asks the search field to take the focus and select its text ([searchFocus]).
 */
class TabStates(val home: LazyListState, val search: LazyListState, val libraryMeiro: LazyListState, val libraryYtm: LazyListState, val downloads: LazyListState) {
    /** Counts up with each tap on Ara while it is open. */
    var searchFocus by mutableIntStateOf(0)
        private set

    fun of(tab: Tab, libraryYtmShown: Boolean): LazyListState = when (tab) {
        Tab.Home -> home
        Tab.Search -> search
        Tab.Library -> if (libraryYtmShown) libraryYtm else libraryMeiro
        Tab.Downloads -> downloads
    }

    /** What a tap on the open tab does: scrolls it to the top (animated); Ara asks for the field's focus too. Returns what it did, for the log. */
    fun retap(tab: Tab, libraryYtmShown: Boolean, scope: CoroutineScope): String {
        val state = of(tab, libraryYtmShown)
        val from = "item ${state.firstVisibleItemIndex} offset ${state.firstVisibleItemScrollOffset}"
        scope.launch { state.animateScrollToItem(0) }
        if (tab == Tab.Search) searchFocus++
        return "scroll to top from $from" + if (tab == Tab.Search) ", search field focused and its text selected" else ""
    }
}

@Composable
fun rememberTabStates(): TabStates {
    val h = rememberLazyListState(); val s = rememberLazyListState(); val lm = rememberLazyListState(); val ly = rememberLazyListState(); val d = rememberLazyListState()
    return remember(h, s, lm, ly, d) { TabStates(h, s, lm, ly, d) }
}
