package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.muratkirazkaya.meiro.ui.components.EmptyState
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.Spinner
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.components.a11y
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.inv.InvText
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.inv.invText
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType
import java.io.File

/** What the feedback page shows. */
data class FeedbackUi(
    val text: String = "",
    val images: List<File> = emptyList(),
    /** Chosen pictures are being made ready: the "Ekle" tile turns a circle. */
    val adding: Boolean = false,
    val sending: Boolean = false,
    val canSend: Boolean = false,
    /** Why it was not sent; the button then says "Yeniden dene", or "Giriş yap" when only that helps. */
    val error: String? = null,
    val errorNeedsSignIn: Boolean = false,
    val signedIn: Boolean = true,
)

class FeedbackActions(
    val onBack: () -> Unit = {},
    val onText: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onRemove: (Int) -> Unit = {},
    val onSend: () -> Unit = {},
    val onSignIn: () -> Unit = {},
)

private const val PLACES = 3

/**
 * Mock screens `feedback`, `-full`, `-sending`, `-failed` and `-signin` ("Geri bildirim", from the account sheet and from
 * Ayarlar, Hakkında): the text, up to three screenshots (the "Ekle" tile goes at three), why it was not sent, the button.
 */
@Composable
fun FeedbackScreen(ui: FeedbackUi, actions: FeedbackActions = FeedbackActions()) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Geri bildirim", onBack = actions.onBack, avatar = false)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (!ui.signedIn) EmptyState(
                "Önce giriş yap", "Geri bildirim Meiro hesabınla gönderilir.", "Giriş yap", onButton = actions.onSignIn, error = true, icon = MeiroIcons.Feedback,
            ) else Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)) { Form(ui, actions) }
        }
    }
}

@Composable
private fun Form(ui: FeedbackUi, actions: FeedbackActions) {
    val c = Meiro.colors
    TextArea(ui.text, actions.onText, enabled = !ui.sending)
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        MText("Ekran görüntüleri", MeiroType.FeedbackLabel, c.onSurface, "fb.shots", Modifier.weight(1f, fill = false))
        MText("${ui.images.size}/$PLACES", MeiroType.Body, c.onSurfaceVariant, "fb.count", maxLines = 1)
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        ui.images.forEachIndexed { i, f -> Shot(i, f, if (ui.sending) null else ({ actions.onRemove(i) })) }
        if (ui.images.size < PLACES) AddTile(ui.adding, enabled = !ui.sending && !ui.adding, actions.onAdd)
    }
    if (ui.error != null) {
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().inv("fb.error", bg = c.errorContainer, radiusDp = 16f).background(c.errorContainer, RoundedCornerShape(16.dp))
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 12.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            MIcon(MeiroIcons.Alert, c.onErrorContainer, "fb.error.icon", size = 20)
            MText(ui.error, MeiroType.Body, c.onErrorContainer, "fb.error.text", Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(20.dp))
    val signIn = ui.error != null && ui.errorNeedsSignIn
    SendButton(
        when { ui.sending -> "Gönderiliyor…"; signIn -> "Giriş yap"; ui.error != null -> "Yeniden dene"; else -> "Gönder" },
        enabled = ui.canSend || signIn, busy = ui.sending,
    ) { if (signIn) actions.onSignIn() else actions.onSend() }
}

/** `.fb .ta`: at least 108dp high, it grows with the text and the page scrolls; 2dp primary around it while it is typed in. */
@Composable
private fun TextArea(text: String, onText: (String) -> Unit, enabled: Boolean) {
    val c = Meiro.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        text, onText,
        Modifier.fillMaxWidth().heightIn(min = 108.dp).inv("fb.text", bg = c.surfaceContainerHigh, radiusDp = 16f).semantics {
            contentDescription = PLACEHOLDER
            invText = InvText(MeiroType.FeedbackText, if (text.isEmpty()) c.onSurfaceVariant else c.onSurface)
        }.onFocusChanged { focused = it.isFocused },
        enabled = enabled,
        textStyle = MeiroType.FeedbackText.toStyle(c.onSurface),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { inner ->
            Box(
                Modifier.background(c.surfaceContainerHigh, shape).border(2.dp, if (focused && enabled) c.primary else Color.Transparent, shape)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                if (text.isEmpty()) MText(PLACEHOLDER, MeiroType.FeedbackText, c.onSurfaceVariant, "fb.placeholder")
                inner()
            }
        },
    )
}

private const val PLACEHOLDER = "Ne oldu, ne olsun isterdin?"

/** One chosen picture, cropped to the tile, with its remove button (28dp drawn, 48dp to touch); null [onRemove]: none while it is being sent. */
@Composable
private fun Shot(i: Int, file: File, onRemove: (() -> Unit)?) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.size(88.dp, 120.dp)) {
        AsyncImage(
            file, "${i + 1}. görsel",
            Modifier.fillMaxSize().inv("fb.shot${i + 1}", radiusDp = 12f).clip(shape).border(1.dp, c.outlineVariant, shape),
            contentScale = ContentScale.Crop,
        )
        if (onRemove != null) Box(
            Modifier.align(Alignment.TopEnd).size(48.dp).a11y("${i + 1}. görseli kaldır").clickableNoIndication(Role.Button, onRemove).padding(top = 4.dp, end = 4.dp),
            Alignment.TopEnd,
        ) {
            Box(Modifier.size(28.dp).inv("fb.rm${i + 1}", bg = c.onSurface, radiusDp = 14f).background(c.onSurface, CircleShape), Alignment.Center) {
                MIcon(MeiroIcons.Close, c.surface, "fb.rm${i + 1}.icon", size = 16)
            }
        }
    }
}

/** `.fb .addshot`: the dashed tile that opens the photo picker; a turning circle while what was chosen is made ready. */
@Composable
private fun AddTile(adding: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = Meiro.colors
    val line = c.outline
    Column(
        Modifier.size(88.dp, 120.dp).inv("fb.add", radiusDp = 12f).clip(RoundedCornerShape(12.dp))
            .drawBehind {
                val w = 1.dp.toPx()
                drawRoundRect(
                    line, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(12.dp.toPx() - w / 2),
                    Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                )
            }
            .clickableNoIndication(Role.Button) { if (enabled) onClick() }.semantics { if (!enabled) disabled() },
        Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        if (adding) Spinner("fb.add.busy", 24, 3f, c.outlineVariant, c.primary) else MIcon(MeiroIcons.Addphoto, c.onSurfaceVariant, "fb.add.icon")
        MText("Ekle", MeiroType.FeedbackAdd, c.onSurfaceVariant, "fb.add.label", maxLines = 1)
    }
}

/** `.btn.filled.block`; `.off` with nothing to send; busy, dimmed with a turning ring. */
@Composable
private fun SendButton(label: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    val c = Meiro.colors
    val on = enabled || busy
    val bg = if (on) c.primary else c.surfaceContainerHigh
    val fg = if (on) c.onPrimary else c.outline
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).inv("fb.send", bg = bg, radiusDp = 24f).alpha(if (busy) 0.7f else 1f)
            .background(bg, RoundedCornerShape(24.dp)).clickableNoIndication(Role.Button) { if (enabled) onClick() }
            .semantics { if (!enabled) disabled() }.padding(horizontal = 20.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (busy) Spinner("fb.send.busy", 18, 2f, Color.Transparent, fg)
        MText(label, MeiroType.ButtonLabel, fg, "fb.send.label")
    }
}
