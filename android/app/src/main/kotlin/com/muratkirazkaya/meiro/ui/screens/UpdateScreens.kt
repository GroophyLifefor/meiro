package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** The one line of both the notice and the block. */
const val UPDATE_TEXT = "Güncelleme var, Murat'tan iste"

private fun installedLine(installed: String) = if (installed.isEmpty()) "" else "Yüklü sürüm $installed."

/** A newer version is out: a sheet that a tap on "Tamam", the scrim or a pull down closes for the day. */
@Composable
fun UpdateNoticeSheet(installed: String, bars: SystemBars, onClose: () -> Unit) {
    val c = Meiro.colors
    MenuSheetFrame("update", bars, onClose, scrimKey = true) {
        SheetTitleHead("update", UPDATE_TEXT)
        MText(
            "${installedLine(installed)} Meiro bu sürümle de çalışır.".trim(), MeiroType.Note, c.onSurfaceVariant, "update.note",
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        )
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), Alignment.CenterEnd) {
            Box(
                Modifier.heightIn(min = 40.dp).inv("update.ok", bg = c.primary, radiusDp = 20f).clip(RoundedCornerShape(20.dp))
                    .background(c.primary).clickableNoIndication(Role.Button, onClose).padding(horizontal = 20.dp),
                Alignment.Center,
            ) { MText("Tamam", MeiroType.ButtonLabel, c.onPrimary, "update.ok.label", maxLines = 1) }
        }
    }
}

/** This version no longer works with the server: nothing else can be opened, and nothing closes it. */
@Composable
fun UpdateBlockScreen(installed: String, bars: SystemBars) {
    val c = Meiro.colors
    Column(
        Modifier.fillMaxSize().background(c.surface).verticalScroll(rememberScrollState())
            .padding(start = 32.dp, end = 32.dp, top = bars.top + 24.dp, bottom = bars.bottom + 24.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        MIcon(MeiroIcons.Download, c.outline, "block.icon", size = 56)
        Spacer(Modifier.height(14.dp))
        MText(UPDATE_TEXT, MeiroType.SheetTitle, c.onSurface, "block.title", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        MText(
            "${installedLine(installed)} Bu sürüm artık açılmıyor. Yenisini kurunca listelerin ve indirdiklerin yerinde durur.".trim(),
            MeiroType.EmptyBody, c.onSurfaceVariant, "block.text", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
    }
}
