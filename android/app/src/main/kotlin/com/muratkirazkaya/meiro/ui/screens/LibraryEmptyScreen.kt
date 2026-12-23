package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.EmptyState
import com.muratkirazkaya.meiro.ui.components.LibraryTabs
import com.muratkirazkaya.meiro.ui.components.TopBar

/**
 * Mock screen `empty`: Kütüphane with no Meiro lists yet. With a YouTube Music sign-in ([ytmTab]) its tab shows beside
 * "Meiro listeleri" as on the `library` screen, and a tap on it gives [onTab] true.
 */
@Composable
fun LibraryEmptyScreen(onNew: () -> Unit = {}, ytmTab: Boolean = false, onTab: (Boolean) -> Unit = {}, importing: String? = null) {
    Column {
        TopBar("Kütüphane")
        LibraryTabs(ytmTab = ytmTab, onTab = onTab)
        if (importing != null) ImportingLine(importing, Modifier.padding(top = 8.dp)) // where the lists' own line stands
        EmptyState(
            title = "Henüz liste yok",
            body = "Bir şarkının ⋮ menüsünden \"Listeye ekle\" ya da bir albümü Meiro listesine kopyala.",
            buttonLabel = "Yeni liste",
            onButton = onNew,
        )
    }
}
