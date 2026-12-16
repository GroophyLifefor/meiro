package com.muratkirazkaya.meiro.ui.components

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * What a screen reader says about a control: its [label] (the node's description), its [role] and, for a control with a
 * state (shuffle, repeat, the heart, a switch), the [state] in words. One modifier for every shared component, so the
 * words are not decided call by call. Order does not matter: it adds to the semantics of the node it sits on.
 */
fun Modifier.a11y(label: String? = null, role: Role? = null, state: String? = null): Modifier =
    if (label == null && role == null && state == null) this
    else semantics {
        if (label != null) contentDescription = label
        if (role != null) this.role = role
        if (state != null) stateDescription = state
    }

/**
 * What lies under a modal (a sheet, a menu, the full player) is not reached by a screen reader while it is [hidden]: the
 * page stays drawn and composed, but its nodes leave the accessibility tree, so swiping through the sheet does not wander
 * into the page behind it. (Tests read the unmerged tree, which keeps them.)
 */
fun Modifier.hiddenFromReader(hidden: Boolean): Modifier = if (hidden) clearAndSetSemantics { } else this

/**
 * A surface that only takes the touches that land on it (a sheet's panel over its scrim, the full player over the
 * page): not a button, so a screen reader does not find an empty one (a `clickable {}` merged the whole screen into
 * one nameless button).
 */
fun Modifier.blockTouches(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** The Turkish names of the mock's glyphs when one is an icon button on its own (by [ImageVector.name]); a call may give its own. */
object IconLabels {
    fun of(icon: ImageVector): String = when (icon.name) {
        "search" -> "Ara"
        "download" -> "İndir"
        "done" -> "İndirildi"
        "settings" -> "Ayarlar"
        "play" -> "Çal"
        "pause" -> "Duraklat"
        "next" -> "Sonraki şarkı"
        "prev" -> "Önceki şarkı"
        "more" -> "Diğer seçenekler"
        "link" -> "Bağla"
        "shuffle" -> "Karıştır"
        "repeat", "repeatone" -> "Tekrarla"
        "heart", "heartf" -> "Beğen"
        "down" -> "Oynatıcıyı küçült"
        "back" -> "Geri"
        "close" -> "Kapat"
        "check" -> "Tamam"
        "add" -> "Ekle"
        "queue" -> "Kuyruğa ekle"
        "playnext" -> "Sıradaki olarak çal"
        "sort" -> "Sırala"
        "del" -> "Sil"
        "stats" -> "Özet"
        "sync" -> "Yenile"
        "share" -> "Paylaş"
        "copy" -> "Kopyala"
        "edit" -> "Düzenle"
        else -> ""
    }
}
