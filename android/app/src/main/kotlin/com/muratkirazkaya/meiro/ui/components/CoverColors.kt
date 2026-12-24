package com.muratkirazkaya.meiro.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult

/**
 * The full player's background from the cover's colours (the mock's `cov(h, 70)`: a 135° gradient from a lighter to a
 * darker colour). The picture is read small; the mean colour of its top-left and of its bottom-right quarter give the two
 * hues, set to the mock's lightness (52% and 26%) so the white text keeps its contrast.
 *
 * Meant to be called by the shell, for the track that plays, so the colours are ready before the player opens (it does
 * not flash the hue gradient) and are read once per track. A new track keeps the old colours until its own are read and
 * then fades to them over [BACKDROP_MS]; a track without a picture (or with the colour setting off, [url] null) fades to
 * the hue gradient of [hue]. The gradient is a state read in the draw phase, so the fade does not recompose the caller.
 */
@Composable
fun rememberCoverBackdrop(url: String?, hue: Int): State<Brush> {
    val read = rememberCoverColours(url)
    val target = read ?: hueColours(hue)
    val a = animateColorAsState(target.first, tween(BACKDROP_MS), label = "backdrop.a")
    val b = animateColorAsState(target.second, tween(BACKDROP_MS), label = "backdrop.b")
    return remember { derivedStateOf { Brush.linearGradient(listOf(a.value, b.value)) } }
}

/** The two colours of the cover at [url] ([coverColours]); null without one, or until the first is read. */
@Composable
fun rememberCoverColours(url: String?): Pair<Color, Color>? {
    val ctx = LocalContext.current
    val loader = LocalCoverImageLoader.current ?: ctx.imageLoader
    // produceState keeps its value when the key changes: the old track's colours stay until the new ones arrive.
    return produceState<Pair<Color, Color>?>(null, url) {
        if (url.isNullOrBlank()) { value = null; return@produceState }
        val req = ImageRequest.Builder(ctx).data(url).size(24, 24).allowHardware(false)
            .apply { if (isVideoThumbnail(url)) transformations(LetterboxTrim()) }.build()
        val bmp = ((loader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
        value = bmp?.let { coverColours(it) }
    }.value
}

/** How long the player's background takes to change from one track's colours to the next. */
const val BACKDROP_MS = 400

/** The two colours of the mock's hue gradient for [hue] (the player's `cov(h, 70)`): what [coverBrush] draws. */
fun hueColours(hue: Int, spread: Int = 70): Pair<Color, Color> =
    Color.hsl(hue.toFloat(), 0.55f, 0.52f) to Color.hsl(((hue + spread) % 360).toFloat(), 0.60f, 0.26f)

/** The two colours of [coverColours]: the top-left quarter at 52% lightness, the bottom-right one at 26%. */
fun coverColours(b: Bitmap): Pair<Color, Color>? {
    if (b.width < 2 || b.height < 2) return null
    fun mean(x0: Int, y0: Int, x1: Int, y1: Int): FloatArray {
        var r = 0L; var g = 0L; var bl = 0L; var n = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val p = b.getPixel(x, y)
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; bl += p and 0xFF; n++
        }
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.RGBToHSL((r / n).toInt(), (g / n).toInt(), (bl / n).toInt(), hsl)
        return hsl
    }
    val w = b.width; val h = b.height
    val a = mean(0, 0, w / 2, h / 2)
    val z = mean(w / 2, h / 2, w, h)
    // A grey cover keeps a little colour, as the mock's covers all have (55% and 60% saturation there).
    fun colour(hsl: FloatArray, light: Float, sat: Float) = Color.hsl(hsl[0], maxOf(hsl[1], 0.15f).coerceAtMost(sat), light)
    return colour(a, 0.52f, 0.55f) to colour(z, 0.26f, 0.60f)
}
