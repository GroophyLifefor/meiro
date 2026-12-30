package com.muratkirazkaya.meiro

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.muratkirazkaya.meiro.applog.Log
import androidx.room.Room
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.muratkirazkaya.meiro.data.LibraryStore
import com.muratkirazkaya.meiro.data.db.MeiroDatabase
import com.muratkirazkaya.meiro.data.db.RoomPersistence
import com.muratkirazkaya.meiro.sync.EncryptedTokenStore
import com.muratkirazkaya.meiro.sync.LinksStore
import com.muratkirazkaya.meiro.sync.Outbox
import com.muratkirazkaya.meiro.sync.SyncEngine
import com.muratkirazkaya.meiro.sync.SyncLog
import com.muratkirazkaya.meiro.data.HistoryEntry
import com.muratkirazkaya.meiro.data.History
import com.muratkirazkaya.meiro.playback.PlayStore
import com.muratkirazkaya.meiro.playback.origin
import com.muratkirazkaya.meiro.sync.ListenerSignal
import com.muratkirazkaya.meiro.sync.SignalKind
import java.util.concurrent.Executors
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.playback.YtdlpSetup
import com.muratkirazkaya.meiro.playback.clockText
import com.muratkirazkaya.meiro.search.PrefsRecentStore
import com.muratkirazkaya.meiro.search.SearchController
import com.muratkirazkaya.meiro.search.SearchProviders
import com.muratkirazkaya.meiro.search.SoundCloudSearch
import com.muratkirazkaya.meiro.youtube.MusicItem
import com.muratkirazkaya.meiro.youtube.SearchResult
import com.muratkirazkaya.meiro.youtube.YtmClient
import com.muratkirazkaya.meiro.ui.toQItem
import com.muratkirazkaya.meiro.youtube.BrowsePage
import com.muratkirazkaya.meiro.youtube.YtmRelated
import com.muratkirazkaya.meiro.recommend.DailyMixMaker
import com.muratkirazkaya.meiro.recommend.RelatedCache
import com.muratkirazkaya.meiro.recommend.RelatedSources
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.TimeUnit

/** The phone's own settings screen values that change behaviour (theme, colour from the cover, recommendations, Wi-Fi only, pausing the history). */
data class AppPrefs(
    val theme: com.muratkirazkaya.meiro.ui.screens.ThemeChoice = com.muratkirazkaya.meiro.ui.screens.ThemeChoice.System,
    val coverColor: Boolean = true,
    val suggestions: Boolean = true,
    /** Percent of the Daily mix by artists never played (desktop `Explore`, 30). */
    val explore: Int = 30,
    /** Downloads and the mixes' songs wait for Wi-Fi; off, they come in on mobile data too. */
    val wifiOnly: Boolean = false,
    /** "Mix şarkılarını indir": the mixes' songs are fetched ahead (downloads/MixKeeper.kt). Off unless chosen: every song is a request to YouTube. */
    val keepMixes: Boolean = false,
    val historyPaused: Boolean = false,
    /** M6h: the colour every other grows from ("#rrggbb", a swatch or the hue slider's; the mock's first swatch is its own palette), and "Duvar kağıdından renk". */
    val seed: String = com.muratkirazkaya.meiro.ui.theme.SeedColors.DEFAULT,
    val wallpaper: Boolean = false,
    /** How boldly the seed is used (the desktop's "Palette"), and whether the cover of the song that plays is the seed. */
    val palette: com.muratkirazkaya.meiro.ui.theme.PaletteStyle = com.muratkirazkaya.meiro.ui.theme.PaletteStyle.TonalSpot,
    val coverApp: Boolean = false,
    /** "Hesapsız devam et" was chosen; kept until "Giriş yap" or a sign-in, so a restart does not ask again. */
    val guest: Boolean = false,
    /** "Ses seviyesini dengele": loud tracks are played quieter, as YouTube states their loudness. */
    val loudness: Boolean = false,
    /** The equaliser's switch, and its bands in dB, kept while it is off. */
    val eqOn: Boolean = false,
    val eqBands: List<Float> = com.muratkirazkaya.meiro.playback.Equalizer.FLAT,
    /** "Mobil veride ses kalitesi": on mobile data the audio format is the low one (about 70 kbps at most). */
    val mobileLow: Boolean = true,
    /** The Library's order ([com.muratkirazkaya.meiro.ui.LibrarySort] ordinal; 0: the list last played first). */
    val librarySort: Int = 0,
)

/** What the UI needs to know about the account, read from the engine. */
data class Session(val signedIn: Boolean, val expired: Boolean, val email: String, val server: String)

/** Manual DI: the Room database, the encrypted token store and the sync engine, created once per process. */
class AppContainer(private val context: Context) {
    private val db = Room.databaseBuilder(context, MeiroDatabase::class.java, "meiro.db").addMigrations(*MeiroDatabase.MIGRATIONS).build()
    private val persistence = RoomPersistence(db)
    val libraries = LibraryStore(persistence)
    val links = LinksStore(persistence)
    val engine: SyncEngine

    /** The downloads (`internal/downloads`): kept in the app's own files, never evicted, removed only by the user. */
    val downloads = com.muratkirazkaya.meiro.downloads.DownloadStore(java.io.File(context.filesDir, "downloads"))
    private val dlScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetch = com.muratkirazkaya.meiro.downloads.AudioFetch()

    /** The playback caches, one per provider (`YouTubeCacheMB`, `SoundCloudCacheMB`: 512 MB each). */
    val ytCache = com.muratkirazkaya.meiro.downloads.AudioCache(java.io.File(context.cacheDir, "audio/ytm"), fetch = fetch, scope = dlScope, log = { Log.i(DL_TAG, it) })
    val scCache = com.muratkirazkaya.meiro.downloads.AudioCache(java.io.File(context.cacheDir, "audio/soundcloud"), fetch = fetch, scope = dlScope, log = { Log.i(DL_TAG, it) })
    fun cacheFor(source: String) = if (source == Source.SOUNDCLOUD) scCache else ytCache

    /** The mixes' songs, in the app's own files so Android does not clear them with the caches; [mixKeeper] says what stays. */
    val mixStore = com.muratkirazkaya.meiro.downloads.AudioCache(java.io.File(context.filesDir, "mixes"), limitBytes = Long.MAX_VALUE, fetch = fetch, scope = dlScope, log = { Log.i(DL_TAG, it) })

    private val dislikePrefs = context.getSharedPreferences("dislikes", Context.MODE_PRIVATE)
    /** "Bunu önerme" and "Bu sanatçıyı önerme": kept on this phone, and with an account the same on every device. */
    val dislikes = com.muratkirazkaya.meiro.recommend.DislikeStore(
        load = { dislikePrefs.getString("all", "").orEmpty() },
        save = { dislikePrefs.edit().putString("all", it).apply() },
    )

    /** The dislikes kept before they were signals (0.1.0) are filed once, to go with the first sync of an account. */
    private fun fileOldDislikes() {
        if (dislikePrefs.getBoolean("filed", false)) return
        val old = dislikes.trackNames().map { (title, artist) -> ListenerSignal(kind = SignalKind.DISLIKE, track = com.muratkirazkaya.meiro.sync.Track(title = title, artist = artist)) } +
            dislikes.snapshot().artists.map { ListenerSignal(kind = SignalKind.DISLIKE_ARTIST, artist = it) }
        if (old.isNotEmpty()) { engine.signal(*old.toTypedArray()); Log.i(TAG, "dislikes: ${old.size} kept from before are filed to be sent") }
        dislikePrefs.edit().putBoolean("filed", true).apply()
    }

    init {
        SyncLog.sink = { Log.i(TAG, it) }
        engine = SyncEngine(
            libraries, Outbox(persistence), EncryptedTokenStore(context), persistence, links,
            deviceName = Build.MODEL,
            downloads = { downloadSnapshot() },
            onDislikes = { d -> if (dislikes.replace(d.tracks.map { it.title to it.artist }, d.artists)) Log.i(TAG, "dislikes: the account's taken over, ${d.tracks.size} songs, ${d.artists.size} artists") },
        )
        fileOldDislikes()
        // Reads the saved session token (this is the first use of the Keystore) and sends/reads what waits.
        val s = engine.settings
        Log.i(TAG, "start: account=${s.syncEmail.ifEmpty { "none" }} server=${s.syncUrl}")
        if (s.syncEmail.isNotEmpty()) {
            kotlinx.coroutines.runBlocking { engine.loadSyncToken() }
            Log.i(TAG, "start: saved session ${if (engine.expired) "missing" else "read"}")
            SyncScheduler.schedule(context)
        }
    }

    /**
     * MusicBrainz linking (`mblink.go`): the client with the desktop's User-Agent, its 1 request a second and its cache
     * (in the app's cache dir), the link store, the lists, and the sync's link queue. Links the lists held before the
     * store knew them are taken in first (`importListLinks`).
     */
    /** The one MusicBrainz client: linking, the search's artists and the artist page share its 1 request a second queue. */
    val mbClient: com.muratkirazkaya.meiro.musicbrainz.MusicBrainzClient by lazy {
        com.muratkirazkaya.meiro.musicbrainz.MusicBrainzClient(
            cache = com.muratkirazkaya.meiro.musicbrainz.MbCache(java.io.File(context.cacheDir, "musicbrainz")),
            log = { Log.i(LINK_TAG, it) },
        )
    }

    /** M6d: the MusicBrainz artists the search showed, by id, so their page has the country and years at once. */
    private val mbArtistsSeen = java.util.concurrent.ConcurrentHashMap<String, com.muratkirazkaya.meiro.musicbrainz.MbArtist>()

    /** M6d, `loadArtists`: the search's MusicBrainz artists (most listened first), remembered for their pages. */
    suspend fun searchMbArtists(query: String): List<com.muratkirazkaya.meiro.musicbrainz.MbArtist> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            com.muratkirazkaya.meiro.musicbrainz.Artists.search(mbClient, query).also { list -> list.forEach { mbArtistsSeen[it.id] = it } }
        }

    /** M6d, `loadMBArtist`: a MusicBrainz artist page as it loads. */
    fun mbArtistPage(mbid: String): kotlinx.coroutines.flow.Flow<com.muratkirazkaya.meiro.musicbrainz.Artists.Page> =
        com.muratkirazkaya.meiro.musicbrainz.Artists.load(mbClient, mbid, mbArtistsSeen[mbid]) { Log.i(LINK_TAG, it) }
            .flowOn(Dispatchers.IO)

    /** The name a MusicBrainz artist had in the search, for the page's heading while it loads. */
    fun mbArtistName(mbid: String): String = mbArtistsSeen[mbid]?.name.orEmpty()

    val linker: com.muratkirazkaya.meiro.musicbrainz.Linker by lazy {
        com.muratkirazkaya.meiro.musicbrainz.Linker(
            mbClient, links, libraries, { engine.queueLinks(it) }, CoroutineScope(SupervisorJob() + Dispatchers.IO), log = { Log.i(LINK_TAG, it) },
        ).also { it.importListLinks() }
    }

    private val linkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * `afterEnter`'s `autoLink`: each new track that starts playing is linked to its MusicBrainz recording when the match
     * is certain (at most once in 30 days per song unless it is linked or marked "other").
     */
    fun startAutoLink() {
        linkScope.launch {
            var last: Pair<String, String>? = null
            com.muratkirazkaya.meiro.playback.PlaybackHost.core.collect { p ->
                val item = p?.item ?: return@collect
                val k = item.provider() to item.key
                if (k == last) return@collect
                last = k
                linker.autoLinkAll(listOf(item))
            }
        }
    }

    private val _historyVersion = MutableStateFlow(0L)

    /** Grows when the listening history changes (a play starts or ends here, or a sync brings plays from elsewhere). */
    val historyVersion: StateFlow<Long> = _historyVersion

    private val playWriter = Executors.newSingleThreadExecutor { r -> Thread(r, "meiro-plays") }
    private val playStore = object : PlayStore {
        // The history is written to Room, which must not happen on the main thread; one writer keeps the order.
        override fun begin(entry: HistoryEntry) {
            // "Kaydı duraklat": while paused a play is not filed at all (not in the history, not sent).
            if (prefs.value.historyPaused) { Log.i(TAG, "play: not recorded (history paused) ${entry.source}:${entry.videoId}"); return }
            playWriter.execute {
                engine.beginPlay(entry)
                _historyVersion.value += 1
                Log.i(TAG, "play: begin event=${entry.eventId} ${entry.source}:${entry.videoId} duration=${entry.durationMs} ms")
            }
        }

        override fun finish(eventId: String, playedMs: Long, completed: Boolean, reason: String, start: com.muratkirazkaya.meiro.playback.PlayStart) {
            playWriter.execute {
                val how = com.muratkirazkaya.meiro.sync.PlayHow(reason, start.origin { libraries.get(it) }, start.automatic)
                val e = engine.finishPlay(eventId, playedMs, completed, how)
                _historyVersion.value += 1
                Log.i(
                    TAG,
                    "play: finish event=$eventId played=$playedMs ms completed=$completed reason=$reason origin=${how.origin?.kind ?: "none"} automatic=${start.automatic} " +
                        (if (e == null) "(not in the history any more)" else "counted=${History.counted(e)} queued, outbox=${engine.outbox.eventCount()}"),
                )
            }
        }
    }

    /** The search page's state and its two providers; it lives as long as the process, so a tab switch keeps it. */
    private val searchProviders: AppSearchProviders by lazy { AppSearchProviders(context) }

    /** W7: the tracks a shared or opened link plays (a YouTube Music or SoundCloud track, a SoundCloud set). */
    val linkResolver: com.muratkirazkaya.meiro.links.LinkResolver by lazy {
        com.muratkirazkaya.meiro.links.LinkResolver(
            ytm, soundCloudSet = { searchProviders.soundCloudPage(it) }, toQItem = { with(com.muratkirazkaya.meiro.ui.SearchMapping) { it.toQItem() } },
            log = { Log.i(TAG, it) },
        )
    }

    val search: SearchController by lazy {
        SearchController(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            searchProviders,
            PrefsRecentStore(context),
            localItems = { localTracks() },
            online = { com.muratkirazkaya.meiro.downloads.Online.state.value },
            log = { Log.i(SEARCH_TAG, it) },
            mbArtists = { searchMbArtists(it) },
            onSubmitted = { noteSearch(it) },
        )
    }

    // ---- what the listener does besides playing (sync/Wire.kt ListenerSignal) ---------------------------------

    /** Files signals off the main thread, on the plays' writer; "Kaydı duraklat" stops all but the dislikes. */
    private fun note(vararg s: ListenerSignal) {
        val kept = if (prefs.value.historyPaused) s.filter { it.kind in SignalKind.DISLIKES } else s.toList()
        if (kept.isNotEmpty()) playWriter.execute { engine.signal(*kept.toTypedArray()) }
    }

    private fun wire(item: com.muratkirazkaya.meiro.playback.QItem) =
        com.muratkirazkaya.meiro.sync.trackFor(item.provider(), item.key, "", item.title, item.artist, item.durationMs()).copy(thumbnail = item.thumbnail)

    private fun noteSearch(query: String) = note(ListenerSignal(kind = SignalKind.SEARCH, text = query.take(200)))

    /** A song of the results was played. */
    fun noteSearchPick(query: String, item: com.muratkirazkaya.meiro.playback.QItem) =
        note(ListenerSignal(kind = SignalKind.SEARCH_PICK, text = query.take(200), track = wire(item)))

    /** Songs were put in the queue by hand. */
    fun noteQueued(items: List<com.muratkirazkaya.meiro.playback.QItem>, playNext: Boolean) =
        note(*items.map { ListenerSignal(kind = if (playNext) SignalKind.QUEUE_NEXT else SignalKind.QUEUE_ADD, track = wire(it)) }.toTypedArray())

    /** The listener put a song in a list of theirs, or took it out. */
    private fun noteList(kind: String, id: String, item: com.muratkirazkaya.meiro.data.Item) {
        val serverId = com.muratkirazkaya.meiro.sync.libraryServerId(id, libraries.get(id)?.serverId.orEmpty())
        note(ListenerSignal(kind = kind, track = wire(item.toQItem()), libraryId = serverId))
    }

    private fun noteDislike(title: String, artist: String, wholeArtist: Boolean, undo: Boolean) = engine.signal(
        if (wholeArtist) ListenerSignal(kind = if (undo) SignalKind.UNDISLIKE_ARTIST else SignalKind.DISLIKE_ARTIST, artist = artist)
        else ListenerSignal(kind = if (undo) SignalKind.UNDISLIKE else SignalKind.DISLIKE, track = com.muratkirazkaya.meiro.sync.Track(title = title, artist = artist)),
    )

    /**
     * The tracks this device holds for a search without a network (`localItems`): the downloads, the mixes' songs, then
     * what the playback caches hold (YouTube Music, then SoundCloud), each once.
     */
    fun localTracks(): List<MusicItem> =
        (downloads.list().map { it.toQItem() } + mixStore.metas().map { it.toQItem() } + ytCache.metas().map { it.toQItem() } + scCache.metas().map { it.toQItem() })
            .map { q ->
                if (q.provider() == Source.SOUNDCLOUD) MusicItem(source = Source.SOUNDCLOUD, url = q.key, title = q.title, subtitle = q.artist, artist = q.artist, artists = q.artist, duration = q.duration, thumbnail = q.thumbnail)
                else MusicItem(source = Source.YTM, videoId = q.key, id = q.key, title = q.title, subtitle = q.artist, artist = q.artist, artists = q.artist, duration = q.duration, thumbnail = q.thumbnail)
            }.distinctBy { it.source + ":" + it.key() }

    /** `findAudio`'s local places: the downloaded file, the mixes' kept songs, then the provider's playback cache. */
    fun localAudio(item: com.muratkirazkaya.meiro.playback.QItem): java.io.File? =
        downloads.file(item.provider(), item.key) ?: mixStore.get(item.key) ?: cacheFor(item.provider()).get(item.key)

    /** Once audio plays: a downloaded track is marked as listened now; a streamed one is cached from its URL (`audioStarted`). */
    /**
     * `loudnessDb` of a YouTube Music track (the player answer's `audioConfig`), asked once per track with the signed-in
     * account's client: YouTube answers an anonymous player request with LOGIN_REQUIRED and no loudness, so without a
     * YouTube Music sign-in the loudness is unknown and the volume stays 1 (the log says so).
     */
    val loudnessSource = com.muratkirazkaya.meiro.playback.LoudnessSource { item ->
        if (item.provider() != Source.YTM) return@LoudnessSource null
        val s = ytmAccount.session.value ?: return@LoudnessSource null
        val known = loudnessMemo.getOrPut(item.key) {
            try {
                val auth = com.muratkirazkaya.meiro.youtube.YtmCookieAuth.create(s.cookie, onBehalfOfUser = s.channel)
                com.muratkirazkaya.meiro.youtube.YtmClient(auth = auth).loudnessDb(item.key) ?: Float.NaN
            } catch (e: IllegalArgumentException) { Float.NaN }
        }
        known.takeIf { !it.isNaN() }
    }
    private val loudnessMemo = java.util.concurrent.ConcurrentHashMap<String, Float>()

    /** The settings as the playback reads them. */
    fun loudnessOn(): Boolean = _prefs.value.loudness

    /** A stream starts in the low format when "Mobil veride ses kalitesi" is on and the network is mobile data (not unmetered). */
    fun lowQualityNow(): Boolean = _prefs.value.mobileLow && !com.muratkirazkaya.meiro.downloads.Online.unmetered.value

    val audioHooks = com.muratkirazkaya.meiro.playback.AudioHooks { item, r ->
        if (downloads.get(item.provider(), item.key) != null) { downloads.touch(item.provider(), item.key); pushDownloadsLater() }
        else if (!r.local) cacheFor(item.provider()).add(item, r.url, r.hls)
    }

    /** The resolver the downloads use (yt-dlp on the phone, its own URL cache). */
    private val dlResolver by lazy { com.muratkirazkaya.meiro.playback.AudioResolver(context, dlScope, log = { Log.i(DL_TAG, it) }) }

    /** The mixes' songs follow the network as a stream does: "Mobil veride ses kalitesi" holds for them too. */
    private val mixResolver by lazy { com.muratkirazkaya.meiro.playback.AudioResolver(context, dlScope, log = { Log.i(DL_TAG, it) }, lowQuality = ::lowQualityNow) }

    /** The songs of every mix: the server's lists, and the Daily mix a phone without an account makes itself. */
    private fun mixSongs(): List<com.muratkirazkaya.meiro.playback.QItem>? {
        val libs = libraries.list()
        val lists = libs.filter { it.origin.provider == com.muratkirazkaya.meiro.sync.MIX_PROVIDER }
            .ifEmpty { listOfNotNull(com.muratkirazkaya.meiro.ui.HomeMapping.dailyMix(libs, engine.settings.dailyMixId)) }
        // Signed in without a mix, the sync has not brought them yet: that says nothing about the songs kept.
        if (lists.isEmpty() && session().signedIn) return null
        return lists.flatMap { it.items }.map { it.toQItem() }
    }

    /** Keeps the mixes' songs on the phone (downloads/MixKeeper.kt). */
    val mixKeeper: com.muratkirazkaya.meiro.downloads.MixKeeper by lazy {
        com.muratkirazkaya.meiro.downloads.MixKeeper(
            mixStore, dlScope, wanted = ::mixSongs, fetching = { _prefs.value.keepMixes },
            quietUntil = { settingsPrefs.getLong("mixesQuietUntil", 0) }, setQuietUntil = { settingsPrefs.edit().putLong("mixesQuietUntil", it).apply() },
            allowed = { com.muratkirazkaya.meiro.downloads.Online.state.value && downloadAllowed() },
            busy = { com.muratkirazkaya.meiro.playback.PlaybackHost.core.value?.loading == true || downloader.state.value.any { it.running > 0 } },
            downloaded = { downloads.get(it.provider(), it.key) != null },
            cached = { cacheFor(it.provider()).get(it.key) },
            resolve = { mixResolver.get(it) }, forget = { mixResolver.forget(it) },
            playing = { com.muratkirazkaya.meiro.playback.PlaybackHost.core.value?.item?.key },
            freeBytes = { android.os.StatFs(context.filesDir.path).availableBytes },
            onKept = { if (it.thumbnail.startsWith("http")) coil.Coil.imageLoader(context).enqueue(coil.request.ImageRequest.Builder(context).data(it.thumbnail).build()) },
            log = { Log.i(DL_TAG, it) },
        )
    }

    /** Follows the mixes for as long as the app lives: they, and the network, are what it waits for. */
    fun startMixKeeper() {
        mixKeeper.start()
        dlScope.launch { libraries.version.collect { mixKeeper.poke() } }
        dlScope.launch { com.muratkirazkaya.meiro.downloads.Online.state.collect { mixResolver.forgetAll(); mixKeeper.poke() } }
        dlScope.launch { com.muratkirazkaya.meiro.downloads.Online.unmetered.collect { mixKeeper.poke() } }
    }

    /** A snack the downloads ask for; [retry] gives it "Tekrar dene", which asks for the failed tracks again. */
    class DownloadEvent(val message: String, val retry: Boolean = false)

    private val _downloadEvents = kotlinx.coroutines.flow.MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 8)
    /** Snacks the downloads ask for (a failure, mostly); the shell shows them. */
    val downloadEvents: kotlinx.coroutines.flow.SharedFlow<DownloadEvent> = _downloadEvents

    /** The download queue: 2 at a time, 30 minutes each, a batch per list or track asked for. */
    val downloader: com.muratkirazkaya.meiro.downloads.Downloader by lazy {
        com.muratkirazkaya.meiro.downloads.Downloader(
            downloads, dlScope,
            resolve = { YtdlpSetup.ensure(context) { m -> Log.i(DL_TAG, m) }; dlResolver.network(it) },
            fetch = fetch,
            cached = { cacheFor(it.provider()).get(it.key) },
            onFinished = { b ->
                Log.i(DL_TAG, "download: \"${b.name}\" ended, ${b.done} kept, ${b.failed} failed")
                // A failure says so and offers "Tekrar dene" (the failed tracks stay in the downloads page too).
                if (b.failed > 0) _downloadEvents.tryEmit(DownloadEvent(if (b.single) "\u201C${b.name}\u201D indirilemedi" else "${b.failed} şarkı indirilemedi", retry = true))
            },
            onQueueEnded = { done, failed -> postDownloadSummary(done, failed) },
            onStored = { rec ->
                pushDownloadsLater()
                // The cover is kept with the file: fetched now into the cover cache, so it shows offline.
                if (rec.thumbnail.startsWith("http")) coil.Coil.imageLoader(context).enqueue(coil.request.ImageRequest.Builder(context).data(rec.thumbnail).build())
            },
            log = { Log.i(DL_TAG, it) },
            allowed = { downloadAllowed() },
        )
    }

    /**
     * The notification when the queue has run dry ("12 şarkı indirildi · 2 indirilemedi"): it opens İndirilenler and goes
     * when tapped. Nothing is posted without the notification permission.
     */
    private fun postDownloadSummary(done: Int, failed: Int) {
        val text = com.muratkirazkaya.meiro.ui.DownloadsMapping.summary(done, failed)
        Log.i(DL_TAG, "download: summary notification \"$text\"")
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val nm = androidx.core.app.NotificationManagerCompat.from(context)
        nm.createNotificationChannel(androidx.core.app.NotificationChannelCompat.Builder(com.muratkirazkaya.meiro.downloads.DownloadService.CHANNEL, androidx.core.app.NotificationManagerCompat.IMPORTANCE_DEFAULT).setName("İndirmeler").setShowBadge(false).setSound(null, null).setVibrationEnabled(false).build())
        nm.notify(
            com.muratkirazkaya.meiro.downloads.DownloadService.SUMMARY_ID,
            androidx.core.app.NotificationCompat.Builder(context, com.muratkirazkaya.meiro.downloads.DownloadService.CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_download).setSubText("İndirme").setContentTitle("İndirme bitti").setContentText(text)
                .setAutoCancel(true).setOnlyAlertOnce(true).setCategory(androidx.core.app.NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(com.muratkirazkaya.meiro.links.LinkInbox.showIntent(context, com.muratkirazkaya.meiro.links.LinkInbox.DOWNLOADS))
                .build(),
        )
    }

    /** The download service's rules (M6e): it runs while the queue has a batch, so downloads go on in the background. */
    val downloadForeground: com.muratkirazkaya.meiro.downloads.DownloadForeground by lazy {
        com.muratkirazkaya.meiro.downloads.DownloadForeground(downloader.state) { Log.i(DL_TAG, it) }
    }

    /** Starts [com.muratkirazkaya.meiro.downloads.DownloadService] whenever the queue has a batch and it is not running. */
    fun startDownloadService() {
        downloadForeground.watch(dlScope) { com.muratkirazkaya.meiro.downloads.DownloadService.start(context) }
    }

    /**
     * "İndirildi · kaldır" with an undo: the download leaves the app's views at once ([hideDownload]) but its record and
     * file stay until the snack closes. Then [finishRemoveDownload] does the real removal; "Geri al" calls
     * [unhideDownload] instead. If the app dies in between nothing was deleted and the track is still downloaded.
     */
    fun hideDownload(source: String, key: String): Boolean = downloads.hide(source, key)
    fun unhideDownload(source: String, key: String) = downloads.unhide(source, key)
    fun finishRemoveDownload(source: String, key: String) { dlScope.launch { removeDownload(source, key) } }

    /** Takes a download out (its file goes); signed in, the removal is sent as `deleted` (`removeDownload`). */
    fun removeDownload(source: String, key: String) {
        val gone = downloads.remove(source, key)
        Log.i(DL_TAG, "download: removed $source:$key ${if (gone == null) "(was not kept)" else gone.file}")
        pushDownloadsLater()
    }

    /** Settings' "Bütün indirilenleri sil": every kept track goes, its file with it. Returns how many and how many bytes. */
    suspend fun deleteAllDownloads(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val (bytes, n) = downloads.usage()
        downloads.list().forEach { downloads.remove(it.source, it.key) }
        pushDownloadsLater()
        Log.i(DL_TAG, "download: all removed ($n tracks, $bytes bytes)")
        n to bytes
    }

    /** The downloads as the server wants them (`syncSnapshot`'s downloads): every kept track and every removal. */
    private fun downloadSnapshot(): List<com.muratkirazkaya.meiro.sync.Download> = com.muratkirazkaya.meiro.downloads.DownloadSync.snapshot(downloads, Build.MODEL)

    private val pushes = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED).also { ch ->
        dlScope.launch {
            for (u in ch) {
                try {
                    delay(500)
                    engine.syncSnapshot().queue(engine.outbox)
                    engine.syncNow(); engine.settled()
                    Log.i(DL_TAG, "download: pushed, outbox pending=${engine.outbox.pending()} error=${engine.lastError.ifEmpty { "none" }}")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.i(DL_TAG, "download: push failed: $e") }
            }
        }
    }

    /** Signed in, the downloads are queued and sent (the desktop sends them with its next sync); changes close together go once. */
    fun pushDownloadsLater() {
        if (session().signedIn) pushes.trySend(Unit)
    }

    /** Where the playback engine files plays: the history and the sync outbox (`recordHistory`, `queueEvent`). */
    fun playStore(): PlayStore = playStore

    fun session(): Session {
        val s = engine.settings
        return Session(s.syncEmail.isNotEmpty() && !engine.expired, engine.expired, s.syncEmail, s.syncUrl)
    }

    private val _firstRead = MutableStateFlow(false)

    /**
     * A sign-in's first read of the account (lists, plays) is on its way. Home shows the mock's `loading` skeleton
     * meanwhile, while the phone holds no list and no play.
     */
    val firstRead: StateFlow<Boolean> = _firstRead

    /** Signs in to [server] (a bare host means https://). Returns the error to show, or null once signed in. */
    suspend fun signIn(server: String, email: String, password: String): String? = withContext(Dispatchers.IO) {
        val url = normalizeServer(server)
        engine.setSyncUrl(url)
        Log.i(TAG, "sign-in: server=${engine.settings.syncUrl} email=${email.trim()}")
        engine.signIn(email, password)
        if (engine.token.isNotEmpty()) {
            Log.i(TAG, "sign-in: ok, account ${engine.settings.syncEmail}")
            feedback.signedIn()
            SyncScheduler.schedule(context)
            _firstRead.value = true
            dlScope.launch {
                try { sync("sign-in") } finally { _firstRead.value = false; Log.i(TAG, "sign-in: first read done") }
                mixes.refresh("sign-in")
                imports.reset(); imports.request("sign-in")
            }
            null
        } else {
            val err = engine.lastError.ifEmpty { "Giriş yapılamadı" }
            Log.i(TAG, "sign-in: failed: $err")
            err
        }
    }

    /**
     * Makes a list (`library.Create`): into the local store, and, when signed in, into the outbox right away (so it
     * waits there if the server cannot be reached) and on its way to the server. Returns the new list's local id.
     */
    suspend fun createList(name: String): String = withContext(Dispatchers.IO) {
        val t0 = SystemClock.elapsedRealtime()
        val lib = libraries.create(name)
        Log.i(TAG, "list: created id=${lib.id} name=${lib.name}")
        pushLists("create")
        Log.i(TAG, "list: create returned after ${SystemClock.elapsedRealtime() - t0} ms (the push goes on in the background)")
        lib.id
    }

    /**
     * `duplicateAsMeiro` (`librarypage.go:164`): a new list named [name] holding [items], with [cover] as its picture,
     * then (signed in) queued and sent as [createList] does. Returns the new list's local id and how many tracks it got.
     */
    suspend fun copyAsList(name: String, cover: String, items: List<com.muratkirazkaya.meiro.data.Item>): Pair<String, Int> = withContext(Dispatchers.IO) {
        val t0 = SystemClock.elapsedRealtime()
        val lib = libraries.create(name.trim().ifEmpty { "Kopyalanan liste" })
        if (cover.isNotEmpty()) libraries.setCover(lib.id, cover)
        val added = libraries.addItems(lib.id, items)
        Log.i(TAG, "list: copied id=${lib.id} name=${lib.name} tracks=$added")
        // The desktop links the copied tracks to MusicBrainz in the background (`autoLinkAll(copied)`).
        linker.autoLinkAll(items.map { it.toQItem() })
        pushLists("copy")
        Log.i(TAG, "list: copy returned after ${SystemClock.elapsedRealtime() - t0} ms (the push goes on in the background)")
        lib.id to added
    }

    /** Signed in, the lists' changes are queued in the outbox and sent (as [createList] does); [what] names them in the log. */
    private fun pushLists(what: String) {
        if (!session().signedIn) return
        listPush.request(what)
    }

    /** The lists' changes go to the server one push at a time, after the action that made them has returned (W8 item 1). */
    val listPush = com.muratkirazkaya.meiro.sync.ListPush(dlScope, { Log.i(TAG, it) }) { what ->
        val t0 = SystemClock.elapsedRealtime()
        engine.syncSnapshot().queue(engine.outbox)
        engine.syncNow(); engine.settled()
        Log.i(TAG, "list: $what pushed in ${SystemClock.elapsedRealtime() - t0} ms, outbox pending=${engine.outbox.pending()} error=${engine.lastError.ifEmpty { "none" }}")
    }

    /**
     * `addItemToLibrary`: puts [item] in the list [id] unless it holds it already (the same track, or the same recording
     * from the other provider). True when it was added. Signed in, the change goes to the server.
     */
    suspend fun addToList(id: String, item: com.muratkirazkaya.meiro.data.Item): Boolean = withContext(Dispatchers.IO) {
        val t0 = SystemClock.elapsedRealtime()
        val added = libraries.addItem(id, item)
        Log.i(TAG, "list: add ${item.source}:${item.key} to id=$id added=$added")
        if (added) { noteList(SignalKind.LIST_ADD, id, item); pushLists("add"); linker.autoLinkAll(listOf(item.toQItem())) }
        Log.i(TAG, "list: add returned after ${SystemClock.elapsedRealtime() - t0} ms (the push goes on in the background)")
        added
    }

    /** `removeFromLibrary`: takes the track with [key] out of the list [id] (a tombstone the server is told of). */
    suspend fun removeFromList(id: String, key: String): com.muratkirazkaya.meiro.data.RemovedItem = withContext(Dispatchers.IO) {
        val taken = libraries.removeItem(id, key)
        noteList(SignalKind.LIST_REMOVE, id, taken.item)
        Log.i(TAG, "list: removed $key from id=$id at ${taken.position}")
        pushLists("remove")
        taken
    }

    /** The snack's "Geri al" after [removeFromList]: the track goes back to its place in the list (and to the server). */
    suspend fun restoreToList(id: String, taken: com.muratkirazkaya.meiro.data.RemovedItem): Boolean = withContext(Dispatchers.IO) {
        val back = libraries.insertItem(id, taken.item, taken.position)
        Log.i(TAG, "list: restored ${taken.item.key} to id=$id at ${taken.position} back=$back")
        if (back) { noteList(SignalKind.LIST_ADD, id, taken.item); pushLists("restore") }
        back
    }

    /** "Sırayı düzenle" > "Bitti": the list's tracks in the order of [keys], written locally and pushed in the background. True when the order changed. */
    suspend fun reorderList(id: String, keys: List<String>): Boolean = withContext(Dispatchers.IO) {
        val changed = libraries.reorder(id, keys)
        Log.i(TAG, "list: reordered id=$id changed=$changed first=${keys.firstOrNull().orEmpty()}")
        if (changed) pushLists("reorder")
        changed
    }

    suspend fun renameList(id: String, name: String) = withContext(Dispatchers.IO) {
        libraries.rename(id, name)
        Log.i(TAG, "list: renamed id=$id to $name")
        pushLists("rename")
    }

    suspend fun deleteList(id: String) = withContext(Dispatchers.IO) {
        libraries.delete(id)
        Log.i(TAG, "list: deleted id=$id")
        pushLists("delete")
    }

    /** "Sanatçıya git" for a track whose artist page is not known: YouTube Music's search for the artist's name. */
    suspend fun findArtist(name: String): String? = withContext(Dispatchers.IO) {
        com.muratkirazkaya.meiro.ui.TrackMenuMapping.pickArtist(ytm.search(name), name)
            .also { Log.i(TAG, "menu: artist \"$name\" -> ${it ?: "none"}") }
    }

    /** "Albüme git": YouTube Music's search for the album's name and the artist. */
    suspend fun findAlbum(album: String, artist: String): String? = withContext(Dispatchers.IO) {
        com.muratkirazkaya.meiro.ui.TrackMenuMapping.pickAlbum(ytm.search("$album $artist".trim()), album)
            .also { Log.i(TAG, "menu: album \"$album\" -> ${it ?: "none"}") }
    }

    /** "Kaynağı değiştir" on a row of the list [id]: the list plays the track at [key] from [source] from now on. */
    suspend fun setListSource(id: String, key: String, source: String): Boolean = withContext(Dispatchers.IO) {
        val changed = libraries.setSource(id, key, source)
        Log.i(TAG, "list: source of $key in id=$id -> $source changed=$changed")
        if (changed) pushLists("source")
        changed
    }

    /** The anonymous YouTube Music client the album and artist pages read (the search has its own). */
    val ytm: YtmClient by lazy { YtmClient() }

    /** Auto-play's generated queue (`GetUpNext`): YouTube Music's tracks after a video, as queue items. */
    val upNextSource = com.muratkirazkaya.meiro.playback.UpNextSource { videoId, playlistId, continuation ->
        val page = ytm.upNext(videoId, playlistId, continuation)
        val items = page.items.filter { it.videoId.isNotEmpty() }.map { m ->
            with(com.muratkirazkaya.meiro.ui.SearchMapping) { m.toQItem() }
                .copy(kind = if (m.kind == com.muratkirazkaya.meiro.youtube.ItemKind.Video) com.muratkirazkaya.meiro.playback.Kind.Video else com.muratkirazkaya.meiro.playback.Kind.Track)
        }
        com.muratkirazkaya.meiro.playback.GeneratedPage(items, page.continuation, page.playlistId)
    }

    /**
     * Meiro's own picks for the queue (`recs.picks`): the stored Daily mix's tracks, with their reasons. The desktop keeps
     * the day's ranking in memory; the phone ranks only when it makes the mix, so the mix is the ranking it keeps.
     */
    fun suggestionPicks(): List<com.muratkirazkaya.meiro.playback.QItem> =
        if (!_prefs.value.suggestions) emptyList() else {
            val no = dislikes.snapshot()
            com.muratkirazkaya.meiro.ui.HomeMapping.dailyMix(libraries.list(), engine.settings.dailyMixId)?.items?.filterNot { no.bans(it.title, it.artist) }?.map { it.toQItem() }.orEmpty()
        }

    /**
     * "Bunu önerme" ([artist] false) or "Bu sanatçıyı önerme": the song or the artist is never recommended again, and what
     * today's Daily mix holds of it goes now. Returns what left the mix, for the snack's "Geri al" ([undoDislike]).
     */
    suspend fun dislike(title: String, artist: String, wholeArtist: Boolean): List<com.muratkirazkaya.meiro.data.RemovedItem> = withContext(Dispatchers.IO) {
        if (if (wholeArtist) dislikes.addArtist(artist) else dislikes.addTrack(title, artist)) {
            noteDislike(title, artist, wholeArtist, undo = false)
            pushLists("dislike")
        }
        val no = com.muratkirazkaya.meiro.recommend.Dislikes(
            if (wholeArtist) emptySet() else setOf(com.muratkirazkaya.meiro.recommend.Taste.trackKey(title, artist)),
            if (wholeArtist) setOf(com.muratkirazkaya.meiro.recommend.Taste.artistKey(artist)) else emptySet(),
        )
        val mix = com.muratkirazkaya.meiro.ui.HomeMapping.dailyMix(libraries.list(), engine.settings.dailyMixId)
        val gone = mix?.items.orEmpty().filter { no.bans(it.title, it.artist) }.map { libraries.removeItem(mix!!.id, it.key) }
        Log.i(MIX_TAG, "dislike: ${if (wholeArtist) "artist" else "track"} \"$title\" by \"$artist\", ${gone.size} left today's mix; ${dislikes.snapshot().tracks.size} tracks and ${dislikes.snapshot().artists.size} artists are never recommended")
        gone
    }

    suspend fun undoDislike(title: String, artist: String, wholeArtist: Boolean, gone: List<com.muratkirazkaya.meiro.data.RemovedItem>) = withContext(Dispatchers.IO) {
        if (if (wholeArtist) dislikes.removeArtist(artist) else dislikes.removeTrack(title, artist)) {
            noteDislike(title, artist, wholeArtist, undo = true)
            pushLists("dislike undo")
        }
        val mix = com.muratkirazkaya.meiro.ui.HomeMapping.dailyMix(libraries.list(), engine.settings.dailyMixId)
        if (mix != null) gone.forEach { libraries.insertItem(mix.id, it.item, it.position) }
        Log.i(MIX_TAG, "dislike: undone for \"$title\", ${gone.size} back in today's mix")
    }

    private val playPrefs = context.getSharedPreferences("meiro-playback", Context.MODE_PRIVATE)
    /** Auto-play (`settings.AutoPlay`), on unless turned off; kept on this device only (the desktop keeps it in its settings file). */
    fun autoPlay(): Boolean = playPrefs.getBoolean("autoPlay", true)
    fun saveAutoPlay(on: Boolean) { playPrefs.edit().putBoolean("autoPlay", on).apply() }

    private val _staticLyrics = MutableStateFlow(playPrefs.getBoolean("staticLyrics", false))
    /** "Düz" chosen over "Senkron" for timed lyrics (`settings.StaticLyrics`); kept on this device only. */
    val staticLyrics: StateFlow<Boolean> = _staticLyrics
    fun saveStaticLyrics(on: Boolean) { _staticLyrics.value = on; playPrefs.edit().putBoolean("staticLyrics", on).apply() }

    /** The loads behind the player's "Sözler" and "Benzerler" tabs: YouTube Music then LRCLIB, and YouTube Music's related tab. */
    val trackTabs: com.muratkirazkaya.meiro.lyrics.TrackTabs by lazy {
        val lrclib = com.muratkirazkaya.meiro.lyrics.LrclibClient(log = { Log.i(TAG, it) })
        com.muratkirazkaya.meiro.lyrics.TrackTabs(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            com.muratkirazkaya.meiro.lyrics.LyricsFinder(
                { ytm.lyrics(it) { m -> Log.i(TAG, m) } }, { lrclib.get(it) }, { Log.i(TAG, it) },
                linked = { item -> linkedName(item) },
            ),
            { videoId ->
                val t0 = System.nanoTime()
                YtmRelated.tracks(ytm.related(videoId)).distinctBy { it.videoId }
                    .also { Log.i(TAG, "related: $videoId ${it.size} tracks in ${(System.nanoTime() - t0) / 1_000_000} ms") }
            },
            log = { Log.i(LYRICS_TAG, it) },
        )
    }

    /**
     * The title and artist MusicBrainz has for a track that is linked to a recording (the lyrics lookup asks LRCLIB with
     * them first); null when it is not linked or MusicBrainz does not answer within 3 s.
     */
    private suspend fun linkedName(item: com.muratkirazkaya.meiro.playback.QItem): Pair<String, String>? {
        val song = linker.linkOf(item) ?: return null
        if (song.state != com.muratkirazkaya.meiro.data.LinkState.MATCHED || song.mbid.isEmpty()) return null
        val rec = try {
            kotlinx.coroutines.withTimeoutOrNull(3_000) { mbClient.lookupRecording(song.mbid) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } ?: return null
        Log.i(LYRICS_TAG, "lyrics: linked ${item.key} is \"${rec.title}\" by \"${rec.artist}\" at MusicBrainz")
        return rec.title to rec.artist
    }

    private val lyricsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Lyrics are looked for in the background: once a track's audio plays (not while it is only found), its lyrics are
     * loaded, and those of the track after it are prefetched, so the "Sözler" tab shows them without a wait.
     */
    fun startLyrics() {
        lyricsScope.launch {
            var last = ""
            com.muratkirazkaya.meiro.playback.PlaybackHost.core.collect { p ->
                if (p == null || !p.playing || p.loading) return@collect
                val key = p.item.key
                if (key == last) return@collect
                last = key
                trackTabs.loadLyrics(p.item, p.durationMs)
                p.queue.items.getOrNull(p.queue.index + 1)?.let { trackTabs.prefetchLyrics(it) }
            }
        }
    }

    /**
     * `setLibrarySource`: the lists that hold the track that played under [oldKey] and also hold it at [source] play it
     * from [source] from now on; signed in, the change is queued and sent.
     */
    suspend fun switchListSource(oldKey: String, source: String) = withContext(Dispatchers.IO) {
        var changed = 0
        for (lib in libraries.list()) for (item in lib.items) {
            val holds = item.sources.any { it.source == source } || item.source == source
            val same = item.key == oldKey || item.sources.any { it.id == oldKey || it.url == oldKey }
            if (holds && same && libraries.setSource(lib.id, item.key, source)) changed++
        }
        Log.i(TAG, "source: $changed list tracks now play from $source")
        if (changed > 0 && session().signedIn) {
            engine.syncSnapshot().queue(engine.outbox)
            engine.syncNow(); engine.settled()
        }
    }

    private val pages = object : LinkedHashMap<String, BrowsePage>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BrowsePage>?) = size > 20
    }

    /**
     * An album (`MPR...`) or artist (`UC...`) page, read once per process and kept for the last 20 pages, so going
     * back to a page shows it at once (the desktop keeps its pages the same way while the app runs).
     */
    suspend fun browsePage(id: String): BrowsePage {
        synchronized(pages) { pages[id] }?.let { return it }
        val t0 = System.nanoTime()
        val page = if (com.muratkirazkaya.meiro.youtube.isAlbumId(id)) ytm.album(id) else ytm.artist(id)
        Log.i(TAG, "browse: $id \"${page.title}\" ${page.sections.size} sections in ${(System.nanoTime() - t0) / 1_000_000} ms")
        synchronized(pages) { pages[id] = page }
        return page
    }

    /** An album or artist page read before and still in the cache, else null (nothing is asked). */
    fun cachedBrowsePage(id: String): BrowsePage? = synchronized(pages) { pages[id] }

    /** A signed-out YouTube Music list read before and still in the cache, else null; a signed-in list is in [ytmFeed]'s own cache. */
    fun cachedYtmPlaylist(id: String): BrowsePage? = synchronized(pages) { pages["pl:${id.removePrefix("VL")}"] }

    private val recScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val _mixBusy = MutableStateFlow(false)
    /** A Daily mix run is on its way (the settings say so and keep "Şimdi yap" from asking twice). */
    val mixBusy: StateFlow<Boolean> = _mixBusy

    /**
     * The server's Daily Mixes and its other lists (sync/Mixes.kt): with a Meiro account the server makes them and this phone fetches the
     * YouTube Music pages it asks for, with the anonymous client and a pause of 10 s before each page. One
     * worker for the app, running only while the app is visible (MainActivity) or plays ([startMixesWhilePlaying]) and asked when Home shows.
     */
    val mixes: com.muratkirazkaya.meiro.sync.MixWorker by lazy {
        val http = com.muratkirazkaya.meiro.sync.MeiroClient.defaultHttp()
        com.muratkirazkaya.meiro.sync.MixWorker(
            recScope,
            client = { engine.token.takeIf { it.isNotEmpty() && !engine.expired }?.let { com.muratkirazkaya.meiro.sync.MeiroClient(engine.settings.syncUrl, it, http) } },
            pages = object : com.muratkirazkaya.meiro.sync.MixPages {
                override suspend fun related(videoId: String) = ytm.relatedRaw(videoId)
                override suspend fun search(query: String) = ytm.searchRaw(query)
                override suspend fun artist(browseId: String) = ytm.artistRaw(browseId)
                override suspend fun album(browseId: String) = ytm.albumRaw(browseId)
            },
            today = { java.time.LocalDate.now().toString() },
            // The server's Daylist and weeks go by the phone's own time zone.
            tz = { com.muratkirazkaya.meiro.sync.MixWorker.zoneName(java.time.ZoneId.systemDefault()) },
            pauseMs = com.muratkirazkaya.meiro.sync.MixWorker.PAUSE_PAGE_MS,
            stoppedOn = { mixPrefs.getString("stoppedOn", "").orEmpty() },
            stop = { mixPrefs.edit().putString("stoppedOn", it).apply() },
            // The mixes are lists on the server now: the sync brings them.
            onReady = { engine.pullChanges(); engine.settled() },
            onSessionEnded = { engine.sessionFailed(it) },
            log = { Log.i(MIX_TAG, it) },
            pacer = ytmPacer,
        )
    }

    /** Keeps the mixes being made while music plays with the app off the screen. */
    fun startMixesWhilePlaying() {
        recScope.launch { mixes.followPlayback(com.muratkirazkaya.meiro.playback.PlaybackHost.core.map { it?.playing == true }) }
    }

    private val mixPrefs = context.getSharedPreferences("meiro-mixes", Context.MODE_PRIVATE)
    /** The background pages of YouTube Music, the mixes' and the import's: one at a time, ten seconds apart. */
    private val ytmPacer = com.muratkirazkaya.meiro.sync.YtmPacer(com.muratkirazkaya.meiro.sync.MixWorker.PAUSE_PAGE_MS)

    /** The lists of the YouTube Music library come over by themselves (sync/ListImport.kt). */
    val imports: com.muratkirazkaya.meiro.sync.ListImport by lazy {
        val http = com.muratkirazkaya.meiro.sync.MeiroClient.defaultHttp()
        com.muratkirazkaya.meiro.sync.ListImport(
            ytmScope,
            pages = {
                val s = ytmAccount.session.value
                // An account whose session ended, or whose sync is paused, is still the account: nothing is made beside it.
                val waits = engine.settings.syncEmail.isNotEmpty() && (engine.token.isEmpty() || !engine.settings.syncEnabled)
                val auth = if (s == null || waits) null else try {
                    com.muratkirazkaya.meiro.youtube.YtmCookieAuth.create(s.cookie, onBehalfOfUser = s.channel)
                } catch (e: IllegalArgumentException) { null }
                auth?.let { com.muratkirazkaya.meiro.ui.YtmImportPages(com.muratkirazkaya.meiro.youtube.YtmClient(auth = it)) }
            },
            account = {
                engine.token.takeIf { it.isNotEmpty() && !engine.expired }?.let {
                    com.muratkirazkaya.meiro.sync.ImportAccount(com.muratkirazkaya.meiro.sync.MeiroClient(engine.settings.syncUrl, it, http), engine.settings.syncEmail)
                }
            },
            libraries = libraries, persistence = persistence, pacer = ytmPacer,
            sync = {
                engine.settled(); engine.syncNow(); engine.settled(); engine.pullChanges(); engine.settled()
                engine.token.isNotEmpty() && engine.lastError.isEmpty()
            },
            today = { java.time.LocalDate.now().toString() },
            stoppedOn = { mixPrefs.getString("stoppedOn", "").orEmpty() },
            stop = { mixPrefs.edit().putString("stoppedOn", it).apply() },
            deviceName = Build.MODEL,
            onSessionEnded = { engine.sessionFailed(it) },
            log = { Log.i(YTM_TAG, it) },
        )
    }

    /** Finds the lengths the songs of the lists lack (youtube/TrackLengths.kt). */
    private val lengths by lazy {
        com.muratkirazkaya.meiro.youtube.TrackLengths(
            libraries, ask = { ytm.lengths(it) },
            today = { java.time.LocalDate.now().toString() },
            stoppedOn = { mixPrefs.getString("stoppedOn", "").orEmpty() },
            stop = { mixPrefs.edit().putString("stoppedOn", it).apply() },
            log = { Log.i(YTM_TAG, it) },
        )
    }

    /** Makes the Daily mix (recommendations.go): related songs from YouTube Music and SoundCloud, kept for a day on disk. */
    val dailyMix: DailyMixMaker by lazy {
        DailyMixMaker(AppRelatedSources(context, ytm), RelatedCache(java.io.File(context.filesDir, "recommendations-cache.json")) { Log.i(MIX_TAG, it) }, log = { Log.i(MIX_TAG, it) })
    }

    /**
     * M6f: the optional YouTube Music account (`account.go`). The cookie lives in its own EncryptedSharedPreferences
     * file (`meiro-ytm-session`, AES-256 keys in the Keystore) and is never logged. Search, browse, lyrics, related and
     * up next stay on the anonymous client, as on the desktop; only the account's own requests carry the session.
     */
    val ytmAccount: com.muratkirazkaya.meiro.youtube.YtmAccount by lazy {
        com.muratkirazkaya.meiro.youtube.YtmAccount(
            EncryptedTokenStore(context, "meiro-ytm-session"),
            newClient = { auth -> com.muratkirazkaya.meiro.youtube.YtmClient(auth = auth) },
            log = { Log.i(YTM_TAG, it) },
        )
    }
    private val ytmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * M6g: the signed-in account's library (liked songs, playlists, saved albums) and new releases, read with the
     * session's own client; signed out it holds nothing and asks nothing.
     */
    val ytmFeed: com.muratkirazkaya.meiro.youtube.YtmLibraryFeed by lazy {
        com.muratkirazkaya.meiro.youtube.YtmLibraryFeed(
            ytmAccount.session, newClient = { auth -> com.muratkirazkaya.meiro.youtube.YtmClient(auth = auth) }, scope = ytmScope,
            log = { Log.i(YTM_TAG, it) },
        )
    }

    /** M6h: the hearts of the signed-in account (liking a track); signed out it holds nothing and writes nothing. */
    val ytmLikes: com.muratkirazkaya.meiro.youtube.YtmLikes by lazy {
        com.muratkirazkaya.meiro.youtube.YtmLikes(
            ytmAccount.session, newClient = { auth -> com.muratkirazkaya.meiro.youtube.YtmClient(auth = auth) }, scope = ytmScope,
            log = { Log.i(YTM_TAG, it) },
        )
    }

    /**
     * M6h: a YouTube Music playlist's page with all its tracks: with the session when signed in (the account's own and
     * private lists, kept by [ytmFeed]), else anonymously (a public list from the search). The liked songs' tracks teach
     * [ytmLikes] that they are liked.
     */
    suspend fun ytmPlaylist(id: String): BrowsePage {
        var last: BrowsePage? = null
        ytmPlaylistPages(id).collect { last = it }
        return last!!
    }

    /**
     * [ytmPlaylist] as it is read: the list's first page of tracks at once, then the list again with each next page
     * appended; the last one is the whole list. Signed out, a list read before comes from the same last-20 cache the album
     * and artist pages use ([browsePage]); signed in, the account's own cache holds the last 8.
     */
    fun ytmPlaylistPages(id: String): kotlinx.coroutines.flow.Flow<BrowsePage> = kotlinx.coroutines.flow.flow {
        val signedIn = ytmAccount.session.value != null
        val cacheKey = "pl:${id.removePrefix("VL")}"
        val cached = if (signedIn) null else synchronized(pages) { pages[cacheKey] }
        var last: BrowsePage? = null
        if (cached != null) { last = cached; emit(cached) }
        else {
            val t0 = System.nanoTime()
            var n = 0
            (if (signedIn) ytmFeed.playlistPages(id) else ytm.playlistPages(id)).collect {
                last = it; n++
                if (n == 1) Log.i(TAG, "ytm list: first page ${it.tracks().size} tracks in ${(System.nanoTime() - t0) / 1_000_000} ms")
                else Log.i(TAG, "ytm list: appended, now ${it.tracks().size} tracks (${(System.nanoTime() - t0) / 1_000_000} ms)")
                emit(it)
            }
            if (!signedIn) last?.let { whole -> synchronized(pages) { pages[cacheKey] = whole } }
        }
        val whole = last ?: return@flow
        if (id.removePrefix("VL") == com.muratkirazkaya.meiro.youtube.YtmLibraryParse.LIKED_ID) {
            ytmLikes.learnLiked(whole.tracks().map { it.videoId })
        }
    }

    /**
     * Pull to refresh on Home and Library: the lists are synced with the account (nothing signed out) and the YouTube Music
     * library and shelves are read again (nothing without a YouTube Music session); returns when both are done.
     */
    suspend fun pullRefresh(where: String) = kotlinx.coroutines.coroutineScope {
        val t0 = System.nanoTime()
        Log.i(TAG, "pull to refresh ($where): start, meiro account=${session().signedIn} youtube music=${ytmAccount.session.value != null}")
        val a = async { try { sync("pull to refresh") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.i(TAG, "pull to refresh: sync failed (${e.javaClass.simpleName})") } }
        val b = async { try { ytmFeed.refreshNow() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.i(TAG, "pull to refresh: youtube music failed (${e.javaClass.simpleName})") } }
        a.await(); b.await()
        Log.i(TAG, "pull to refresh ($where): done in ${(System.nanoTime() - t0) / 1_000_000} ms, lists=${libraries.list().size}")
    }

    /** `restoreAccount` at start, then `watchSession`: a check every minute while the process lives and a session is in use. */
    fun startYtmAccount() {
        ytmFeed.start()
        ytmLikes.start()
        ytmScope.launch { lengths.watch() }
        ytmScope.launch {
            try { ytmAccount.restore() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.i(YTM_TAG, "ytm: restore failed (${e.javaClass.simpleName})") }
            while (true) {
                // Asks at most once an hour, and the day's import is made once.
                imports.request("schedule")
                delay(com.muratkirazkaya.meiro.youtube.YtmAccount.CHECK_EVERY_MS)
                try { ytmAccount.check() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.i(YTM_TAG, "ytm: check failed (${e.javaClass.simpleName})") }
            }
        }
    }

    /**
     * The desktop's `recommendTick`, on its schedule: the first check 45 s after the app starts, then every hour while
     * the process lives. The phone uses the ranking only for the Daily mix (its queue takes no suggestions yet), so a
     * check does nothing once today's mix is made, here or on another device.
     */
    fun startRecommendations() {
        recScope.launch {
            delay(DailyMixMaker.FIRST_CHECK.toMillis())
            while (true) {
                try { recommendTick("schedule") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.i(MIX_TAG, "daily mix: run failed: $e") }
                delay(DailyMixMaker.CHECK_EVERY.toMillis())
            }
        }
    }

    /**
     * One run (`refreshRecommendations` + `writeDailyMix`): nothing when today's mix is made or a run is on its way;
     * otherwise gather, rank, write the mix when there are at least 5 picks and (signed in) send it. True when it wrote.
     */
    suspend fun recommendTick(reason: String, remake: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!_prefs.value.suggestions) { Log.i(MIX_TAG, "daily mix ($reason): recommendations are off"); return@withContext false }
        // With a Meiro account the server makes the Daily Mixes: the phone makes no mix of its own (and asks YouTube nothing for one).
        if (engine.settings.syncEmail.isNotEmpty()) { Log.i(MIX_TAG, "daily mix ($reason): the Meiro server makes the Daily Mixes"); return@withContext false }
        if (!remake && engine.dailyMixMadeToday()) { Log.i(MIX_TAG, "daily mix ($reason): today's mix is made (${engine.settings.dailyMixDate})"); return@withContext false }
        if (!recBusy.compareAndSet(false, true)) return@withContext false
        _mixBusy.value = true
        try {
            val t0 = System.nanoTime()
            val items = kotlinx.coroutines.withTimeoutOrNull(DailyMixMaker.RUN_TIMEOUT.toMillis()) {
                dailyMix.make(
                    profileNow = {
                        val dl = downloads.list().map { com.muratkirazkaya.meiro.recommend.Signal(it.source, it.key, it.title, it.artist, com.muratkirazkaya.meiro.recommend.SignalKind.Downloaded, java.time.Instant.ofEpochMilli(it.downloadedAt)) }
                        dailyMix.profile(engine.history(), libraries.list(), engine.settings.dailyMixId, java.time.Instant.now(), dl, dislikes.snapshot())
                    },
                    history = { engine.history() }, now = java.time.Instant.now(), zone = java.time.ZoneId.systemDefault(),
                    explore = _prefs.value.explore / 100.0,
                )
            }
            if (items == null) { Log.i(MIX_TAG, "daily mix ($reason): gave up after ${DailyMixMaker.RUN_TIMEOUT.toMinutes()} min"); return@withContext false }
            val wrote = engine.writeDailyMix(items, remake)
            Log.i(MIX_TAG, "daily mix ($reason): ${items.size} picks in ${(System.nanoTime() - t0) / 1_000_000} ms, written=$wrote")
            if (wrote && session().signedIn) {
                engine.syncSnapshot().queue(engine.outbox)
                engine.syncNow(); engine.settled()
                Log.i(MIX_TAG, "daily mix ($reason): pushed, outbox pending=${engine.outbox.pending()} error=${engine.lastError.ifEmpty { "none" }}")
            }
            wrote
        } finally {
            recBusy.set(false)
            _mixBusy.value = false
        }
    }

    /** One round of what the desktop does every 5 minutes: send what waits, read the lists and the plays. */
    suspend fun sync(reason: String) = withContext(Dispatchers.IO) {
        if (!session().signedIn) { Log.i(TAG, "sync ($reason): skipped, not signed in"); return@withContext }
        engine.loadSyncToken()
        engine.settled()
        engine.syncNow(); engine.pullChanges(); engine.pullEvents()
        engine.settled()
        _historyVersion.value += 1
        val s = engine.settings
        Log.i(
            TAG,
            "sync ($reason): done, lists=${libraries.list().size} lastAt=${s.syncLastAt} cursor=${s.syncCursor} " +
                "error=${engine.lastError.ifEmpty { "none" }} sessionEnded=${engine.expired}",
        )
    }

    // ---- M6b: settings, history, stats, account ---------------------------------------------------------------

    private val settingsPrefs = context.getSharedPreferences("meiro-settings", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(loadPrefs())

    /** The phone's own settings (the desktop keeps the same ones in its settings file; none of them is synced). */
    val prefs: StateFlow<AppPrefs> = _prefs

    init { shapeSound(_prefs.value) }

    /** Gives the player the equaliser's bands: it hears a change while a song plays. */
    private fun shapeSound(p: AppPrefs) { com.muratkirazkaya.meiro.playback.Equalizer.gains = p.eqBands.takeIf { p.eqOn } }

    private fun loadPrefs() = AppPrefs(
        theme = com.muratkirazkaya.meiro.ui.screens.ThemeChoice.entries.getOrElse(settingsPrefs.getInt("theme", 0)) { com.muratkirazkaya.meiro.ui.screens.ThemeChoice.System },
        coverColor = settingsPrefs.getBoolean("coverColor", true),
        suggestions = settingsPrefs.getBoolean("suggestions", true),
        explore = settingsPrefs.getInt("explore", 30),
        // "wifiOnly" was on for everyone and saved with any other setting, so what it holds is nobody's choice.
        wifiOnly = settingsPrefs.getBoolean("wifiOnlyChosen", false),
        keepMixes = settingsPrefs.getBoolean("keepMixesChosen", false),
        historyPaused = settingsPrefs.getBoolean("historyPaused", false),
        seed = settingsPrefs.getString("seed", null)?.takeIf { com.muratkirazkaya.meiro.ui.theme.SeedColors.parse(it) != null } ?: com.muratkirazkaya.meiro.ui.theme.SeedColors.DEFAULT,
        wallpaper = settingsPrefs.getBoolean("wallpaper", false),
        palette = com.muratkirazkaya.meiro.ui.theme.PaletteStyle.entries.firstOrNull { it.name == settingsPrefs.getString("palette", "") } ?: com.muratkirazkaya.meiro.ui.theme.PaletteStyle.TonalSpot,
        coverApp = settingsPrefs.getBoolean("coverApp", false),
        guest = settingsPrefs.getBoolean("guest", false),
        loudness = settingsPrefs.getBoolean("loudness", false),
        eqOn = settingsPrefs.getBoolean("eqOn", false),
        eqBands = com.muratkirazkaya.meiro.playback.Equalizer.read(settingsPrefs.getString("eqBands", null)),
        mobileLow = settingsPrefs.getBoolean("mobileLow", true),
        librarySort = settingsPrefs.getInt("librarySort", 0),
    )

    /** Changes the settings and writes them at once. */
    fun updatePrefs(f: (AppPrefs) -> AppPrefs) {
        val p = f(_prefs.value)
        _prefs.value = p
        shapeSound(p)
        settingsPrefs.edit().putInt("theme", p.theme.ordinal).putBoolean("coverColor", p.coverColor).putBoolean("suggestions", p.suggestions)
            .putInt("explore", p.explore).putBoolean("wifiOnlyChosen", p.wifiOnly).putBoolean("keepMixesChosen", p.keepMixes).putBoolean("historyPaused", p.historyPaused)
            .putString("seed", p.seed).putBoolean("wallpaper", p.wallpaper).putString("palette", p.palette.name).putBoolean("coverApp", p.coverApp).putBoolean("guest", p.guest)
            .putBoolean("loudness", p.loudness).putBoolean("eqOn", p.eqOn)
            .putString("eqBands", com.muratkirazkaya.meiro.playback.Equalizer.write(p.eqBands)).putBoolean("mobileLow", p.mobileLow).putInt("librarySort", p.librarySort).apply()
        Log.i(TAG, "settings: $p")
        mixKeeper.poke()
    }

    private val listPlays = context.getSharedPreferences("listPlayed", Context.MODE_PRIVATE)

    /** When a Meiro list last started to play (the queue came from it), for the Library's "Son çalınan". */
    fun noteListPlayed(id: String) { listPlays.edit().putLong(id, System.currentTimeMillis()).apply() }
    fun listsPlayedAt(): Map<String, Long> = listPlays.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()

    /** "Yalnız Wi-Fi'de indir": a download may start only on an unmetered network while it is on. */
    fun downloadAllowed(): Boolean = !_prefs.value.wifiOnly || com.muratkirazkaya.meiro.downloads.Online.unmetered.value

    /** "Geçmişi temizle" (`clearHistory`): every play goes here; signed in, the account's history on every device. */
    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        engine.clearHistory()
        _historyVersion.value += 1
        Log.i(TAG, "history: cleared (signed in: ${session().signedIn}), pending clear=${engine.settings.historyClearPending}")
        if (session().signedIn) {
            engine.settled()
            Log.i(TAG, "history: clear pushed, pending clear=${engine.settings.historyClearPending} clearedAt=${engine.settings.historyClearedAt} error=${engine.lastError.ifEmpty { "none" }}")
        }
    }

    /**
     * "Özet" for [period]: the server's summary signed in (every device), else the one folded from this device's history.
     * The second value says where it came from ("server" or "local"); a server that cannot be reached falls back to local.
     */
    suspend fun stats(period: com.muratkirazkaya.meiro.ui.StatsPeriod, now: java.time.ZonedDateTime): Pair<com.muratkirazkaya.meiro.sync.StatsSummary, String> = withContext(Dispatchers.IO) {
        val anchor = com.muratkirazkaya.meiro.ui.StatsMapping.anchor(period, now)
        if (session().signedIn && engine.token.isNotEmpty()) {
            try {
                val s = com.muratkirazkaya.meiro.sync.MeiroClient(engine.settings.syncUrl, engine.token).statsSummary(if (period == com.muratkirazkaya.meiro.ui.StatsPeriod.Year) "year" else "month", anchor)
                Log.i(TAG, "stats: server $anchor plays=${s.totals.plays} playedMs=${s.totals.playedMs} tracks=${s.totals.uniqueTracks} artists=${s.totals.uniqueArtists}")
                return@withContext s to "server"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                Log.i(TAG, "stats: server failed ($e), folding the local history")
            }
        }
        val s = com.muratkirazkaya.meiro.ui.StatsMapping.local(engine.history(), period, now)
        Log.i(TAG, "stats: local $anchor plays=${s.totals.plays} playedMs=${s.totals.playedMs}")
        s to "local"
    }

    /** "Çıkış yap" (`signOutSync`): the account is forgotten (its token leaves the disk); the lists and plays here stay. */
    suspend fun signOut() = withContext(Dispatchers.IO) {
        // The engine writes its settings to Room, which must not happen on the main thread.
        mixes.reset(); imports.reset()
        engine.signOut()
        WorkManager.getInstance(context).cancelUniqueWork(SyncScheduler.NAME)
        _historyVersion.value += 1
        Log.i(TAG, "sign-out: done, account=${engine.settings.syncEmail.ifEmpty { "none" }}")
    }

    /** The playback caches' and the other caches' sizes, for the settings ("480 MB / 512 MB · 112 şarkı"). */
    fun coverCacheUsage(): Pair<Long, Int> {
        val dir = java.io.File(context.cacheDir, "covers")
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        // Coil keeps each picture as a ".1" data file beside its ".0" metadata file.
        return files.sumOf { it.length() } to files.count { it.name.endsWith(".1") }
    }

    fun clearCoverCache() {
        val loader = coil.Coil.imageLoader(context)
        loader.diskCache?.clear(); loader.memoryCache?.clear()
        Log.i(TAG, "settings: cover cache cleared")
    }

    private val mbDir get() = java.io.File(context.cacheDir, "musicbrainz")
    fun mbCacheUsage(): Long = mbDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    fun clearMbCache() {
        val n = mbDir.listFiles()?.count { it.isFile && it.delete() } ?: 0
        Log.i(TAG, "settings: MusicBrainz cache cleared ($n files)")
    }

    /** The bundled yt-dlp's version ("2026.10.12"), null when it cannot be read. */
    suspend fun ytdlpVersion(): String? = withContext(Dispatchers.IO) {
        try {
            YtdlpSetup.ensure(context) { Log.i(TAG, it) }
            YoutubeDL.getInstance().version(context.applicationContext)
                ?: YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList()).apply { addOption("--version") }).out.trim().takeIf { it.isNotEmpty() }
        } catch (e: Throwable) { Log.i(TAG, "yt-dlp version: $e"); null }
    }

    /** "Güncelle": yt-dlp is updated now (it is also updated once a day by itself). Returns the snack. */
    suspend fun updateYtdlp(): String = withContext(Dispatchers.IO) {
        try {
            YtdlpSetup.ensure(context) { Log.i(TAG, it) }
            val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            context.getSharedPreferences("meiro-ytdlp", Context.MODE_PRIVATE).edit().putLong("updatedAt", System.currentTimeMillis()).apply()
            Log.i(TAG, "yt-dlp update (settings): $status")
            if (status == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE) "yt-dlp güncel" else "yt-dlp güncellendi"
        } catch (e: Throwable) {
            Log.i(TAG, "yt-dlp update (settings) failed: $e")
            "yt-dlp güncellenemedi"
        }
    }

    /** Whether this version is too old for the server (sync/AppUpdate.kt); asked at each start, with or without an account. */
    val updates: com.muratkirazkaya.meiro.sync.UpdateCheck by lazy {
        val p = context.getSharedPreferences("meiro-update", Context.MODE_PRIVATE)
        com.muratkirazkaya.meiro.sync.UpdateCheck(
            installed = appVersion(),
            ask = { com.muratkirazkaya.meiro.sync.MeiroClient(engine.settings.syncUrl).appVersions() },
            load = { if (p.contains("hard")) com.muratkirazkaya.meiro.sync.AppVersions(p.getString("soft", "").orEmpty(), p.getString("hard", "").orEmpty()) else null },
            save = { p.edit().putString("soft", it.soft).putString("hard", it.hard).apply() },
            closedOn = { p.getString("closedOn", "").orEmpty() },
            saveClosedOn = { p.edit().putString("closedOn", it).apply() },
            today = { java.time.LocalDate.now().toString() },
            log = { Log.i(TAG, it) },
        )
    }

    /** The feedback being written ("Geri bildirim"): kept over a restart, sent with the app's log. */
    val feedback = com.muratkirazkaya.meiro.feedback.Feedback<android.net.Uri>(
        java.io.File(context.filesDir, "feedback"), dlScope,
        shrink = { uri, to -> com.muratkirazkaya.meiro.feedback.ImageShrink.shrink({ context.contentResolver.openInputStream(uri) }, to) },
        post = { f ->
            val token = engine.token.ifEmpty { throw com.muratkirazkaya.meiro.sync.ApiException(401, "") }
            // Without the log it still goes: the words matter more.
            val logs = try { Log.readAll()?.let { com.muratkirazkaya.meiro.feedback.LogPack.pack(it) } } catch (e: Exception) { Log.i(TAG, "feedback: the log could not be read: $e"); null }
            com.muratkirazkaya.meiro.sync.MeiroClient(engine.settings.syncUrl, token).sendFeedback(
                com.muratkirazkaya.meiro.sync.FeedbackPost(f.id, f.text.trim(), appVersion(), Build.MODEL, "Android ${Build.VERSION.RELEASE}", f.images, logs),
            )
        },
    )

    /** The app's own version, as the package names it. */
    fun appVersion(): String = try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }

    // What the import remembers is read here, with the other stores, off the main thread.
    init { imports }

    companion object {
        const val TAG = "MeiroSync"
        const val SEARCH_TAG = "MeiroSearch"
        const val MIX_TAG = "MeiroMix"
        const val LINK_TAG = "MeiroLink"
        const val LYRICS_TAG = "MeiroLyrics"
        const val DL_TAG = "MeiroDownload"
        const val YTM_TAG = "MeiroYtm"

        /** The server field takes a bare host as the mock shows it; anything with a scheme is kept. */
        fun normalizeServer(s: String): String {
            val t = s.trim()
            return if (t.isEmpty() || t.contains("://")) t else "https://$t"
        }

        /** The server field shows the address without https://, as the mock does. */
        fun displayServer(url: String): String = url.removePrefix("https://")
    }
}

/**
 * Periodic sync. Android runs periodic work at most every 15 minutes (the desktop syncs every 5); the app also syncs
 * when it comes to the foreground and right after signing in. Needs a network.
 */
object SyncScheduler {
    const val NAME = "meiro-sync"
    const val INTERVAL_MINUTES = 15L

    fun schedule(context: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as MeiroApplication).container().sync("worker")
        return Result.success()
    }
}

/** What the Daily mix asks: YouTube Music's "Related" tab, and SoundCloud's recommendations through the bundled yt-dlp. */
class AppRelatedSources(private val context: Context, private val ytm: YtmClient) : RelatedSources {
    private val pids = AtomicLong()

    override suspend fun youtube(videoId: String): List<MusicItem> = YtmRelated.tracks(ytm.related(videoId))

    override suspend fun soundCloud(pageUrl: String): List<MusicItem> {
        YtdlpSetup.ensure(context) { Log.i(AppContainer.MIX_TAG, it) }
        val pid = "screlated-${pids.incrementAndGet()}"
        val cache = java.io.File(context.cacheDir, "yt-dlp").apply { mkdirs() }
        val req = YoutubeDLRequest(emptyList()).apply { addCommands(listOf("--cache-dir", cache.path) + SoundCloudSearch.relatedArgs(pageUrl)) }
        val out = try {
            runInterruptible(Dispatchers.IO) { YoutubeDL.getInstance().execute(req, pid, null).out }
        } catch (e: kotlinx.coroutines.CancellationException) {
            YoutubeDL.getInstance().destroyProcessById(pid)
            throw e
        }
        return SoundCloudSearch.parse(out)
    }
}

/** The real providers: the anonymous YouTube Music client, and SoundCloud through the bundled yt-dlp (`scsearch50:`). */
class AppSearchProviders(private val context: Context) : SearchProviders {
    private val ytm = YtmClient()
    private val pids = AtomicLong()

    override suspend fun ytm(query: String, params: String): SearchResult = ytm.search(query, params)
    override suspend fun ytmMore(token: String): SearchResult = ytm.continueSearch(token)
    override suspend fun suggest(query: String): List<String> = ytm.suggestions(query).queries.take(8)

    override suspend fun soundCloud(query: String): List<MusicItem> = SoundCloudSearch.parse(runYtdlp(SoundCloudSearch.args(query)))

    /** A SoundCloud page of tracks (a set), read through the same yt-dlp. */
    suspend fun soundCloudPage(url: String): List<MusicItem> = SoundCloudSearch.parse(runYtdlp(SoundCloudSearch.pageArgs(url)))

    private suspend fun runYtdlp(args: List<String>): String {
        YtdlpSetup.ensure(context) { Log.i(AppContainer.SEARCH_TAG, it) }
        val pid = "scsearch-${pids.incrementAndGet()}"
        // youtubedl-android passes --no-cache-dir; a cache lets yt-dlp keep SoundCloud's client id instead of reading
        // soundcloud.com and its scripts again on every search (two requests fewer each time).
        val cache = java.io.File(context.cacheDir, "yt-dlp").apply { mkdirs() }
        val req = YoutubeDLRequest(emptyList()).apply { addCommands(listOf("--cache-dir", cache.path) + args) }
        return try {
            // Interruptible, so the 7 s search timeout really ends it; the yt-dlp process is ended with it.
            runInterruptible(Dispatchers.IO) { YoutubeDL.getInstance().execute(req, pid, null).out }
        } catch (e: kotlinx.coroutines.CancellationException) {
            YoutubeDL.getInstance().destroyProcessById(pid)
            throw e
        }
    }
}
