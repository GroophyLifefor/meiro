package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.muratkirazkaya.meiro.ui.components.DetailHero
import com.muratkirazkaya.meiro.ui.components.EmptyState
import com.muratkirazkaya.meiro.ui.components.HeroSeed
import com.muratkirazkaya.meiro.ui.components.LocalOffline
import com.muratkirazkaya.meiro.ui.components.OfflineBanner
import com.muratkirazkaya.meiro.ui.components.SkeletonList
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons

/** What a page that could not be read says, in Turkish: [title], what to do ([body]), and whether it is the missing network ([offline]). */
data class DetailFailure(val title: String, val body: String, val offline: Boolean)

/** The wording of a failed page read, one place for the album, artist, list and MusicBrainz pages. */
object DetailErrors {
    const val OFFLINE_TITLE = "Bağlantı yok"
    const val OFFLINE_BODY = "İnternete bağlanınca sayfa kendiliğinden yeniden denenecek."

    /**
     * No network ([online] false) is "Bağlantı yok", which the page retries by itself when the network is back; a network
     * error with the network up, and any other failure, name the [service] and never the exception's own text.
     */
    fun of(e: Throwable?, online: Boolean, service: String = "YouTube Music"): DetailFailure = when {
        !online -> DetailFailure(OFFLINE_TITLE, OFFLINE_BODY, true)
        e is java.io.IOException -> DetailFailure("$service'a ulaşılamadı", "Bağlantı kurulamadı. Biraz sonra tekrar dene.", false)
        else -> DetailFailure("$service cevap vermedi", "Sayfa okunamadı. Biraz sonra tekrar dene.", false)
    }
}

/**
 * The body of a detail page whose page is not here: the failure ([error]; with the offline banner while the phone is
 * offline) or, while it is read, the hero from the tile that opened it ([seed], else nothing) over skeleton rows.
 */
@Composable
fun DetailPending(
    seed: HeroSeed?, error: String?, errorTitle: String, errorOffline: Boolean, onRetry: () -> Unit, animate: Boolean = com.muratkirazkaya.meiro.ui.components.LocalSkeletonAnimates.current,
) {
    if (error != null) {
        Column(Modifier.fillMaxSize()) {
            if (LocalOffline.current) OfflineBanner()
            EmptyState(errorTitle, error, "Tekrar dene", onButton = onRetry, error = true, icon = if (errorOffline) MeiroIcons.Offline else null)
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (seed != null) DetailHero(seed.cover, seed.title, seed.kind, seed.logo, seed.round, by = seed.by, actions = null)
        SkeletonList(if (seed != null) 5 else 6, animate)
    }
}
