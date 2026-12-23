package com.muratkirazkaya.meiro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.muratkirazkaya.meiro.playback.PlaybackHost
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import com.muratkirazkaya.meiro.ui.MeiroApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The saved theme choice is applied before the window exists and starts the first composition (no light frame before the dark one).
        val boot = ThemeBoot.beforeCreate(this)
        super.onCreate(savedInstanceState)
        ThemeBoot.edgeToEdge(this, boot)
        val app = application as MeiroApplication
        // A sync every time the app comes to the foreground (and on start), then today's Daily Mixes are asked for. The
        // mixes' worker runs only while the app can be seen: it stops when the app leaves the screen.
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                lifecycleScope.launch {
                    val c = app.container()
                    c.mixes.setVisible(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
                    launch { c.updates.refresh() }
                    c.sync("foreground")
                    c.mixes.refresh("foreground")
                    c.imports.request("foreground")
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                app.containerNow()?.mixes?.setVisible(false)
            }
        })
        // The media and download notifications need the notification permission (Android 13+): asked once, when
        // something first plays or a download is first asked for (M6e).
        val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
        lifecycleScope.launch {
            val downloads = app.container().downloader.state
            merge(PlaybackHost.ui.map { it != null }, downloads.map { it.isNotEmpty() }).first { it }
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // yt-dlp is unpacked and updated (once a day) now, not under the first song: that one waited seconds for it.
        lifecycleScope.launch {
            kotlinx.coroutines.delay(com.muratkirazkaya.meiro.playback.YtdlpSetup.WARM_AFTER_MS)
            try {
                com.muratkirazkaya.meiro.playback.YtdlpSetup.ensure(applicationContext) { com.muratkirazkaya.meiro.applog.Log.i(com.muratkirazkaya.meiro.playback.AudioResolver.TAG, it) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                com.muratkirazkaya.meiro.applog.Log.i(com.muratkirazkaya.meiro.playback.AudioResolver.TAG, "yt-dlp could not be readied at the start: $e")
            }
        }
        // A cold start with a queue from the last run: the playback service starts and shows its last track paused.
        if (PlaybackHost.ui.value == null && com.muratkirazkaya.meiro.playback.FileQueueStore(com.muratkirazkaya.meiro.playback.PlaybackService.queueFile(this)).exists()) {
            PlaybackHost.withEngine(this) {}
        }
        // A debug build counts what recomposes and writes the counts to the log every 10 s (what recomposes for the player's clock: `meiro-recomp`).
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            com.muratkirazkaya.meiro.ui.components.Recompositions.enabled = true
            lifecycleScope.launch { while (true) { kotlinx.coroutines.delay(10_000); android.util.Log.i("meiro-recomp", com.muratkirazkaya.meiro.ui.components.Recompositions.snapshot().toString()) } }
        }
        // A link this activity was started with (a VIEW or a SEND) or a notification's tap waits for the shell; not again after a rotation.
        if (savedInstanceState == null) com.muratkirazkaya.meiro.links.LinkInbox.offer(intent)
        setContent { MeiroApp(app, boot) }
    }

    /** The activity is already open (singleTop): a link opened from outside, or a notification tapped. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.muratkirazkaya.meiro.links.LinkInbox.offer(intent)
    }
}
