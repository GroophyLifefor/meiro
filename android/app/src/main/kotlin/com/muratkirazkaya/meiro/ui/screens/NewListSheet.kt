package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.layout.heightIn
import com.muratkirazkaya.meiro.ui.components.a11y
import com.muratkirazkaya.meiro.ui.components.blockTouches
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import com.muratkirazkaya.meiro.ui.components.LocalSheetProgress
import com.muratkirazkaya.meiro.ui.components.sheetScrim
import com.muratkirazkaya.meiro.ui.components.sheetSlide
import com.muratkirazkaya.meiro.ui.components.sheetDrag
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * The mock's `SHEET.newlist`, opened by "Yeni liste" (FAB and the empty state's button): scrim, bottom sheet (28dp top
 * radius, surface-container-low) with the handle, the "Yeni liste" title, the focused "Ad" field, the note and the
 * "İptal" / "Oluştur" buttons. The mock's field holds the sample name "Yaz akşamları"; here it starts empty.
 */
@Composable
fun NewListSheet(
    name: String,
    onName: (String) -> Unit,
    onCancel: () -> Unit,
    onCreate: () -> Unit,
    bars: SystemBars,
    /** The rename sheet (not in the mock) reuses this one: its own title and button, no note. */
    title: String = "Yeni liste",
    action: String = "Oluştur",
    note: Boolean = true,
    /** Why the name cannot be used, under the field (W8 item 6); the button is dim while [enabled] is false. */
    hint: String? = null,
    enabled: Boolean = true,
) {
    val c = Meiro.colors
    val focus = remember { FocusRequester() }
    // The name starts selected (a rename: the cursor at its end, the whole name marked), so typing replaces it.
    var field by remember { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    if (field.text != name) field = TextFieldValue(name, TextRange(name.length))
    LaunchedEffect(Unit) { focus.requestFocus() }
    val prog = LocalSheetProgress.current
    Box(Modifier.fillMaxSize().sheetScrim(prog).background(c.scrim).a11y("Kapat", Role.Button).clickableNoIndication(onCancel)) {
        Column(
            Modifier.align(Alignment.BottomCenter).imePadding().fillMaxWidth().sheetSlide(prog).sheetDrag(prog, onCancel)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(c.surfaceContainerLow)
                .blockTouches()
                .padding(bottom = maxOf(20.dp, bars.bottom)),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp, bottom = 8.dp).size(width = 32.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(c.outline))
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
                MText(title, MeiroType.SheetTitle, c.onSurface, "sheet.title", Modifier.weight(1f))
            }
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp)) {
                Box(
                    Modifier.fillMaxWidth().border(BorderStroke(2.dp, c.primary), RoundedCornerShape(6.dp))
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                ) {
                    BasicTextField(
                        field, { field = it; onName(it.text) }, Modifier.fillMaxWidth().focusRequester(focus).a11y(title),
                        textStyle = MeiroType.FieldInput.toStyle(c.onSurface),
                        singleLine = true,
                        cursorBrush = SolidColor(c.primary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (enabled) onCreate() }),
                    )
                }
                Box(Modifier.offset(x = 12.dp, y = (-7).dp).background(c.surfaceContainerLow).padding(horizontal = 4.dp)) {
                    MText("Ad", MeiroType.FieldLabel, c.primary, "sheet.label")
                }
            }
            if (hint != null) MText(
                hint, MeiroType.Note, c.error, "sheet.hint",
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 6.dp),
            )
            if (note) MText(
                "Meiro hesabında tutulur. İçine YouTube Music ve SoundCloud şarkıları birlikte eklenebilir.", MeiroType.Note, c.onSurfaceVariant,
                "sheet.note", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            )
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).clickableNoIndication(Role.Button, onCancel).padding(horizontal = 12.dp), Alignment.Center) {
                    MText("İptal", MeiroType.ButtonLabel, c.primary, "sheet.cancel")
                }
                Box(
                    Modifier.heightIn(min = 40.dp).alpha(if (enabled) 1f else 0.38f).clip(RoundedCornerShape(20.dp)).background(c.primary)
                        .clickableNoIndication(Role.Button) { if (enabled) onCreate() }.padding(horizontal = 20.dp),
                    Alignment.Center,
                ) { MText(action, MeiroType.ButtonLabel, c.onPrimary, "sheet.create") }
            }
        }
    }
}
