package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.ListRow
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.RowType
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.components.stableKeys
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** The mock's note under the list of releases. */
const val RELEASES_NOTE = "YouTube Music'in senin için seçtiği yeni çıkanlar."

/**
 * Mock screen `releases` (`V.releases`): Home's "Yeni çıkanlar · Tümü". The top bar with back (no avatar), then every
 * release of the shelf as a list row (cover, name, "Artist · Albüm", the YouTube Music mark); a tap opens the album.
 */
@Composable
fun ReleasesScreen(rows: List<ListRowData>, onBack: () -> Unit, onOpen: (String) -> Unit, state: LazyListState = rememberLazyListState()) {
    val c = Meiro.colors
    Column(Modifier.fillMaxSize()) {
        TopBar("Yeni çıkanlar", onBack = onBack, avatar = false)
        LazyColumn(Modifier.fillMaxSize(), state) {
            item(key = "top") { Spacer(Modifier.height(8.dp)) }
            val keys = stableKeys(rows, "r/") { it.id }
            itemsIndexed(rows, key = { i, _ -> keys[i] }, contentType = { _, _ -> RowType.List }) { i, r ->
                ListRow("row${i + 1}", r, { onOpen(r.id) })
            }
            item(key = "note") { MText(RELEASES_NOTE, MeiroType.Note, c.onSurfaceVariant, "note", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
        }
    }
}
