package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.Skel
import com.muratkirazkaya.meiro.ui.components.SkeletonRows
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.components.rememberSkelPhase

/**
 * Mock screen `loading` (`V.loading`, "İskelet ekran"): Home while the first read of a new account's lists and plays is
 * on its way and the phone holds nothing of it yet. The top bar "Meiro" with the avatar (no summary button: there is
 * nothing to sum up yet), then the skeleton of Home: greeting, the minutes line, the Daily mix card and four rows. Each
 * block is the mock's `.skel`: a surface-container / surface-container-high / surface-container gradient twice the
 * block's width that sweeps across it every 1.4 s.
 */
@Composable
fun HomeLoadingScreen(animate: Boolean = com.muratkirazkaya.meiro.ui.components.LocalSkeletonAnimates.current) {
    val phase = rememberSkelPhase(animate)
    Column(Modifier.fillMaxSize()) {
        TopBar("Meiro")
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Skel("skel.title", Modifier.fillMaxWidth(0.7f).height(34.dp), 8.dp, phase)
            Spacer(Modifier.height(10.dp))
            Skel("skel.sub", Modifier.fillMaxWidth(0.4f).height(14.dp), 8.dp, phase)
            Spacer(Modifier.height(24.dp))
            Skel("skel.card", Modifier.fillMaxWidth().height(128.dp), 24.dp, phase)
            Spacer(Modifier.height(24.dp))
            SkeletonRows(4, phase)
        }
    }
}
