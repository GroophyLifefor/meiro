package com.muratkirazkaya.meiro.ui.components

import androidx.compose.ui.semantics.customActions
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.components.a11y
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import com.muratkirazkaya.meiro.ui.inv.invDim
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.icons.MeiroLogos
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/**
 * A cover: the picture at [url] when there is one, else (and under the picture while it loads) the mock's gradient
 * placeholder, whose hue comes from the list or track ([coverBrush]). Radius and size are the caller's.
 */
data class CoverSpec(
    val url: String? = null, val hue: Int = 0, val spread: Int = 50, val brush: Brush? = null,
    /** The memory cache key this picture is stored under (the mini player's small cover, so the full player can start from it). */
    val memoryKey: String? = null,
    /** The memory cache key of a smaller copy of the same picture, shown while [url] loads (the full player's cover). */
    val placeholderKey: String? = null,
)

/** The key the mini player's cover is cached under; the full player's cover of the same track shows it while the large one loads. */
fun miniCoverKey(url: String) = "mini:$url"

/** The Daily mix's own background (the mock's `.mix` card and the mix page's cover): linear-gradient(135deg, #5b3fb0, #a2365f). */
val MixBrush: Brush = Brush.linearGradient(listOf(Color(0xFF5B3FB0), Color(0xFFA2365F)))

@Composable
fun Cover(spec: CoverSpec, radius: Dp, key: String?, modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}) {
    val shape = RoundedCornerShape(radius)
    RecompositionProbe("cover")
    // A null key draws a cover the mock's inventory does not list (the art of a shelf tile).
    Box(modifier.then(if (key != null) Modifier.inv(key, radiusDp = radius.value) else Modifier).clip(shape).background(spec.brush ?: coverBrush(spec.hue, spec.spread))) {
        if (!spec.url.isNullOrBlank()) {
            val ctx = LocalContext.current
            val request = remember(spec.url, spec.memoryKey, spec.placeholderKey) {
                ImageRequest.Builder(ctx).data(spec.url)
                    .apply {
                        if (isVideoThumbnail(spec.url)) transformations(LetterboxTrim())
                        if (spec.memoryKey != null) memoryCacheKey(spec.memoryKey)
                        if (spec.placeholderKey != null) placeholderMemoryCacheKey(spec.placeholderKey)
                    }.build()
            }
            AsyncImage(request, null, modifier = Modifier.fillMaxSize(), imageLoader = LocalCoverImageLoader.current ?: ctx.imageLoader, contentScale = ContentScale.Crop)
        }
        content()
    }
}

/** One of the source logos (14dp); the one a track does not play from is dimmed to 35%. */
@Composable
fun SourceLogo(key: String, source: Provider, dim: Boolean) {
    val icon = when (source) { Provider.Ytm -> MeiroLogos.Ytm; Provider.Sc -> MeiroLogos.Sc; Provider.Meiro -> MeiroLogos.Meiro }
    Image(icon, null, Modifier.size(14.dp).alpha(if (dim) 0.35f else 1f).inv(key).semantics { invDim = dim })
}

enum class Provider { Ytm, Sc, Meiro }

/** What the library list shows for one list. [meta] is the line under the name (the [logo] is added before it). */
data class ListRowData(
    val id: String, val name: String, val meta: String, val cover: CoverSpec, val logo: Provider = Provider.Meiro,
    /** The list the queue plays from: primary tint, a coloured name and, while it plays, the equaliser on its cover (the mock's `.row.now`). */
    val now: Boolean = false,
    /** The add-to sheet: the list holds the track (a check; a tap takes it out). */
    val holds: Boolean = false,
)

/**
 * The mock's `listRow`: 48dp cover (8dp radius), name, logo and meta line, the ⋮ button ([onMore]: the list menu). The
 * list that is playing ([ListRowData.now]) is marked as the playing song's row is; [playing] says the audio runs.
 */
@Composable
fun ListRow(p: String, row: ListRowData, onClick: () -> Unit, modifier: Modifier = Modifier, onMore: () -> Unit = {}, playing: Boolean = false) {
    val c = Meiro.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp)
            .then(if (row.now) Modifier.background(c.primary.copy(alpha = 0.12f)) else Modifier)
            // `.row:active`: the surface container's colour while a finger is on the row.
            .pressClickable(c.surfaceContainer, onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val eq = row.now && playing
        Cover(row.cover, 8.dp, if (eq) "$p.cv" else "$p.cover", Modifier.size(48.dp)) { if (eq) Equaliser("$p.eq") }
        Column(Modifier.weight(1f)) {
            MText(row.name, MeiroType.ListTitle, if (row.now) c.primary else c.onSurface, "$p.title", Modifier.fillMaxWidth(), maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceLogo("$p.logo", row.logo, false)
                MText(row.meta, MeiroType.ListMeta, c.onSurfaceVariant, "$p.meta", Modifier.weight(1f, fill = false), maxLines = 1)
            }
        }
        IconButton("$p.moreBtn", "$p.more.icon", MeiroIcons.More, c.onSurfaceVariant, onMore)
    }
}

enum class LinkBadge { None, Unknown, Other }

/** What a playlist row shows for one track. [subtitle] is "artist · duration". */
data class SongRowData(
    val key: String,
    val title: String,
    val subtitle: String,
    val ytm: Boolean,
    val sc: Boolean,
    val activeYtm: Boolean,
    val cover: CoverSpec,
    val downloaded: Boolean = false,
    val link: LinkBadge = LinkBadge.None,
    val now: Boolean = false,
    /** SoundCloud gives only a 30 s preview of the track (the mock's "önizleme" chip). */
    val preview: Boolean = false,
    /** Why the Daily mix recommends the track (the mock's `.why` line under the meta); empty elsewhere. */
    val why: String = "",
    /** The history's line under the meta (the mock's `.why.muted`: when, which device, how much was heard); empty elsewhere. */
    val note: String = "",
    /** A play the stats do not count, faded to 55% (the mock's `.hrow.skip .row`); also a recording with nothing to play (`.row.na`). */
    val dim: Boolean = false,
    /** The ⋮ button; an artist page's recording with nothing to play has none (the mock's `naRow`, M6d). */
    val menu: Boolean = true,
    /** A second key that also marks the row as playing: the SoundCloud address of a track that plays from YouTube Music (else ""). */
    val alt: String = "",
) {
    /** Whether the player's track [playingKey] is this row's track. */
    fun isPlaying(playingKey: String?): Boolean = playingKey != null && (key == playingKey || (alt.isNotEmpty() && alt == playingKey))
}

/**
 * The rows with the one the player plays marked ([SongRowData.now]) and the others not. A page is mapped once with no track
 * playing and this puts the mark on, which touches no row's mapping; the same list comes back when nothing changes.
 */
fun List<SongRowData>.markingNow(playingKey: String?): List<SongRowData> {
    var changed = false
    val out = map { r ->
        val now = r.isPlaying(playingKey)
        if (now != r.now) { changed = true; r.copy(now = now) } else r
    }
    return if (changed) out else this
}

/**
 * The mock's `songRow`: cover, title, source logos (the one it plays from at full strength), the "downloaded" mark,
 * "artist · duration", the MusicBrainz link button for a track that is `unknown` (solid) or `other` (dashed), and ⋮.
 * The track that is playing has the primary tint, a coloured title and the equaliser on its cover. [num] is the track
 * number an album page puts first.
 */
@Composable
fun SongRow(
    p: String, row: SongRowData, playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, num: String? = null,
    /** The up-next list's drag handle (the mock's `.drag` glyph first in the row), with the gesture that moves the row. */
    dragHandle: Modifier? = null,
    /** The ⋮ button: the track menu. */
    onMore: () -> Unit = {},
    /** The MusicBrainz link button (shown for an `unknown` or `other` track): the link sheet. */
    onLink: () -> Unit = {},
    /** The queue's rows (the ones with a drag handle): swiped left a row takes its track out of the queue ("Kuyruktan çıkar"). */
    onSwipeRemove: (() -> Unit)? = null,
    /** What a screen reader can do with the row besides open it (move it up or down, take it out): [rowMoveActions]. */
    moveActions: List<androidx.compose.ui.semantics.CustomAccessibilityAction> = emptyList(),
) {
    val c = Meiro.colors
    RecompositionProbe("row")
    // A row with ⋮ swiped left plays its track next (the mock's row swipe); a queue row (it has a drag handle) takes its track out of the queue.
    val playNext = LocalRowPlayNext.current
    val swipe = when {
        dragHandle != null -> if (onSwipeRemove != null) RowSwipe("Kuyruktan çıkar", MeiroIcons.Del, onSwipeRemove) else null
        playNext != null && row.menu -> RowSwipe("Sıradaki", MeiroIcons.Playnext) { playNext(onMore) }
        else -> null
    }
    Row(
        modifier.rowSwipe(swipe?.commit, swipe?.label ?: "Sıradaki", swipe?.icon ?: MeiroIcons.Playnext)
            .fillMaxWidth().heightIn(min = 64.dp).then(if (row.dim) Modifier.alpha(0.55f) else Modifier)
            .then(if (row.now) Modifier.background(c.primary.copy(alpha = 0.12f)) else Modifier)
            // `.row:active`, and a long press opens the row's ⋮ menu (a row without one has no long press).
            .pressClickable(c.surfaceContainer, onLongClick = if (row.menu) onMore else null, onClick = onClick)
            .then(if (moveActions.isEmpty()) Modifier else Modifier.semantics { customActions = moveActions })
            // A queue row's 48dp drag handle takes 12dp of the 16dp start padding; the glyph stays where the mock draws it.
            .padding(start = if (dragHandle != null) 4.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The mock's `.num` (an album's track number): 24dp wide, centred.
        if (num != null) MText(num, MeiroType.Body, c.onSurfaceVariant, "$p.num", Modifier.width(24.dp), maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        // The mock's inventory lists the equaliser (not the cover under it) for the playing row.
        val eq = row.now && playing
        if (dragHandle != null) {
            // The handle's touch area is 48dp square (the 24dp glyph in its middle) and ends where the cover begins (4 + 48 = 16 + 24 + 12).
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).then(dragHandle), Alignment.Center) { MIcon(MeiroIcons.Drag, c.onSurfaceVariant, "$p.drag") }
                Cover(row.cover, 8.dp, if (eq) "$p.cv" else "$p.cover", Modifier.size(48.dp)) { if (eq) Equaliser("$p.eq") }
            }
        } else Cover(row.cover, 8.dp, if (eq) "$p.cv" else "$p.cover", Modifier.size(48.dp)) { if (eq) Equaliser("$p.eq") }
        Column(Modifier.weight(1f)) {
            MText(row.title, MeiroType.ListTitle, if (row.now) c.primary else c.onSurface, "$p.title", Modifier.fillMaxWidth(), maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                // A row with no source (an artist page's recording with nothing to play, M6d) has no logo box, so no gap either.
                if (row.ytm || row.sc) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (row.ytm) SourceLogo("$p.src.ytm", Provider.Ytm, !row.activeYtm)
                    if (row.sc) SourceLogo("$p.src.sc", Provider.Sc, row.activeYtm)
                }
                // The downloaded mark: the row's own flag, or (in the app) the downloads store holding the track it plays.
                val dl = row.downloaded || "${if (row.activeYtm) com.muratkirazkaya.meiro.data.Source.YTM else com.muratkirazkaya.meiro.data.Source.SOUNDCLOUD}:${row.key}" in LocalDownloaded.current
                if (dl) MIcon(MeiroIcons.Done, c.primary, "$p.dl", size = 14)
                MText(row.subtitle, MeiroType.ListMeta, c.onSurfaceVariant, "$p.meta", Modifier.weight(1f, fill = false), maxLines = 1)
            }
            if (row.why.isNotEmpty()) MText(row.why, MeiroType.Why, c.primary, "$p.why", Modifier.fillMaxWidth(), maxLines = 1)
            if (row.note.isNotEmpty()) MText(row.note, MeiroType.WhyMuted, c.onSurfaceVariant, "$p.note", Modifier.fillMaxWidth(), maxLines = 1)
        }
        if (row.preview) PreviewChip("$p.preview")
        if (row.link != LinkBadge.None) LinkButton(p, row.link == LinkBadge.Other, onLink)
        if (row.menu) IconButton("$p.moreBtn", "$p.more.icon", MeiroIcons.More, c.onSurfaceVariant, onMore)
    }
}

/** What a swiped song row does: the room's [label] and [icon], and [commit] past the commit point. */
private class RowSwipe(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val commit: () -> Unit)

/** The mock's `.linkbtn`: 32dp circle, 1dp outline (dashed and 70% for `other`), an 18dp link glyph; opens the link sheet. */
@Composable
internal fun LinkButton(p: String, other: Boolean, onClick: () -> Unit = {}) {
    val c = Meiro.colors
    val outline = c.outline
    val dashed = Modifier.drawBehind {
        val w = 1.dp.toPx()
        drawCircle(
            outline, radius = (size.minDimension - w) / 2,
            style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))),
        )
    }
    Box(
        Modifier.size(32.dp).inv("$p.link", radiusDp = 16f).alpha(if (other) 0.7f else 1f)
            .then(if (other) dashed else Modifier.border(1.dp, outline, CircleShape))
            .clip(CircleShape).a11y(if (other) "Bağı değiştir" else "MusicBrainz'e bağla", Role.Button).clickableNoIndication(onClick),
        Alignment.Center,
    ) { MIcon(MeiroIcons.Link, c.onSurfaceVariant, "$p.link.icon", size = 18) }
}

/** The mock's `.chip` "önizleme" beside a track SoundCloud only previews: 24dp, 1dp outline-variant border, 8dp radius, 12px text. */
@Composable
private fun PreviewChip(key: String) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        // 10dp padding plus the 1dp border CSS adds outside it.
        Modifier.heightIn(min = 24.dp).inv(key, radiusDp = 8f).border(1.dp, c.outlineVariant, shape).padding(horizontal = 11.dp),
        Alignment.Center,
    ) { MText("önizleme", MeiroType.ChipSmall, c.onSurfaceVariant, "$key.label", maxLines = 1) }
}

/** The mock's `.eq`: 45% black over the cover, three 3dp white bars that grow and shrink (6..16dp, 1 s, 0.2 s apart). */
@Composable
internal fun Equaliser(key: String) {
    RecompositionProbe("eq")
    val t = rememberInfiniteTransition(label = "eq")
    Row(
        Modifier.fillMaxSize().inv(key, bg = Color.Black.copy(alpha = 0.45f), radiusDp = 8f).background(Color.Black.copy(alpha = 0.45f)),
        Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        for (i in 0..2) {
            // The bar is 16dp tall and scaled to 6..16dp from its middle while drawing: the animation changes a layer, not the composition.
            val h = t.animateFloat(
                6f, 16f,
                infiniteRepeatable(tween(500, delayMillis = 0, easing = LinearEasing), RepeatMode.Reverse, androidx.compose.animation.core.StartOffset(i * 200)),
                label = "eq$i",
            )
            Box(Modifier.width(3.dp).height(16.dp).graphicsLayer { scaleY = h.value / 16f }.clip(RoundedCornerShape(2.dp)).background(Color.White))
        }
    }
}

/** The equaliser of a tile's badge (the mock's `.tile .art .eq`): three 2dp white bars that grow and shrink (4..10dp). */
@Composable
internal fun MiniEqualiser() {
    val t = rememberInfiniteTransition(label = "eqmini")
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0..2) {
            val h = t.animateFloat(
                4f, 10f,
                infiniteRepeatable(tween(500, delayMillis = 0, easing = LinearEasing), RepeatMode.Reverse, androidx.compose.animation.core.StartOffset(i * 200)),
                label = "eqm$i",
            )
            Box(Modifier.width(2.dp).height(10.dp).graphicsLayer { scaleY = h.value / 10f }.clip(RoundedCornerShape(1.dp)).background(Color.White))
        }
    }
}

/** The mock's extended FAB (`.fab`): 56dp, 16dp radius, primary container, "add" glyph and label. */
@Composable
fun NewListFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.heightIn(min = 56.dp).inv("fab", bg = c.primaryContainer, radiusDp = 16f)
            .shadow(4.dp, shape).background(c.primaryContainer, shape).clip(shape)
            .clickableNoIndication(Role.Button, onClick).padding(start = 16.dp, end = 20.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        MIcon(MeiroIcons.Add, c.onPrimaryContainer, "fab.icon")
        MText("Yeni liste", MeiroType.ButtonLabel, c.onPrimaryContainer, "fab.label", maxLines = 1)
    }
}
