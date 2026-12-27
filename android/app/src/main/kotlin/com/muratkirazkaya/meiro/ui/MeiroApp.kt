package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.ui.components.markingNow
import com.muratkirazkaya.meiro.ui.components.HeroSeed
import com.muratkirazkaya.meiro.ui.components.HeroSeeds
import com.muratkirazkaya.meiro.ui.components.LocalHeroSeeds
import com.muratkirazkaya.meiro.ui.components.PullRefreshState
import com.muratkirazkaya.meiro.ui.components.TabStates
import com.muratkirazkaya.meiro.ui.components.rememberPullRefresh
import com.muratkirazkaya.meiro.ui.components.rememberTabStates
import com.muratkirazkaya.meiro.ui.screens.DetailErrors
import androidx.compose.foundation.lazy.LazyListState
import com.muratkirazkaya.meiro.ui.components.rememberDebounced
import com.muratkirazkaya.meiro.ui.components.rememberBuilt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import com.muratkirazkaya.meiro.ui.components.Motion
import com.muratkirazkaya.meiro.ui.components.SheetPresence
import com.muratkirazkaya.meiro.ui.components.popEnter
import com.muratkirazkaya.meiro.ui.components.popExit
import com.muratkirazkaya.meiro.ui.components.pushEnter
import com.muratkirazkaya.meiro.ui.components.pushExit
import com.muratkirazkaya.meiro.ui.components.LocalRowPlayNext
import com.muratkirazkaya.meiro.ui.components.LocalTabSwipeGuard
import com.muratkirazkaya.meiro.ui.components.TabSwipeGuard
import com.muratkirazkaya.meiro.ui.components.isTabRoute
import com.muratkirazkaya.meiro.ui.components.swipeEnter
import com.muratkirazkaya.meiro.ui.components.swipeExit
import com.muratkirazkaya.meiro.ui.components.tabAfterSwipe
import com.muratkirazkaya.meiro.ui.components.tabSwipe
import com.muratkirazkaya.meiro.ui.components.SnackHost
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.muratkirazkaya.meiro.AppContainer
import com.muratkirazkaya.meiro.MeiroApplication
import com.muratkirazkaya.meiro.Session
import com.muratkirazkaya.meiro.sync.SESSION_ENDED_MESSAGE
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import com.muratkirazkaya.meiro.playback.PlaybackHost
import com.muratkirazkaya.meiro.playback.ContextKind
import com.muratkirazkaya.meiro.playback.QueueContext
import com.muratkirazkaya.meiro.ui.components.SheetPull
import com.muratkirazkaya.meiro.ui.components.lyricsPull
import com.muratkirazkaya.meiro.ui.components.toMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.screens.HomeLoadingScreen
import com.muratkirazkaya.meiro.ui.screens.LibraryEmptyScreen
import com.muratkirazkaya.meiro.ui.screens.LibraryScreen
import com.muratkirazkaya.meiro.ui.screens.NewListSheet
import com.muratkirazkaya.meiro.ui.screens.PlaylistScreen
import com.muratkirazkaya.meiro.ui.screens.AlbumScreen
import com.muratkirazkaya.meiro.ui.screens.ArtistScreen
import com.muratkirazkaya.meiro.ui.screens.DetailActions
import com.muratkirazkaya.meiro.youtube.BrowsePage
import com.muratkirazkaya.meiro.ui.screens.SearchActions
import com.muratkirazkaya.meiro.ui.screens.SearchScreen
import com.muratkirazkaya.meiro.ui.screens.ListMenuUi
import com.muratkirazkaya.meiro.data.LinkState
import com.muratkirazkaya.meiro.data.own
import com.muratkirazkaya.meiro.ui.components.Snack
import com.muratkirazkaya.meiro.ui.components.SnackState
import com.muratkirazkaya.meiro.ui.components.PlayerPresence
import com.muratkirazkaya.meiro.ui.components.PlayerSlide
import com.muratkirazkaya.meiro.ui.components.LocalPlayerDragGuard
import com.muratkirazkaya.meiro.ui.components.playerDrag
import com.muratkirazkaya.meiro.ui.components.SnackUndo
import com.muratkirazkaya.meiro.ui.components.LocalAvatarInitial
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.PlaceholderScreen
import com.muratkirazkaya.meiro.ui.screens.HomeActions
import com.muratkirazkaya.meiro.ui.screens.HomeScreen
import com.muratkirazkaya.meiro.ui.screens.MixScreen
import java.time.ZonedDateTime
import com.muratkirazkaya.meiro.ui.screens.SignInField
import com.muratkirazkaya.meiro.ui.screens.SignInScreen
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The app: theme, then the sign-in screen or the shell. Signed in (a saved session) opens the shell; otherwise the
 * sign-in screen, from which "Hesapsız devam et" opens the shell without an account.
 */
@Composable
fun MeiroApp(app: MeiroApplication, boot: com.muratkirazkaya.meiro.ui.screens.ThemeChoice = com.muratkirazkaya.meiro.ui.screens.ThemeChoice.System) {
    val container by produceState<AppContainer?>(null) { value = app.container() }
    val c = container
    // "Tema" (Sistem / Açık / Koyu): the system's setting unless one is chosen. Until the settings are loaded the choice the
    // activity read before the window ([boot]) stands in, so the first frames are the chosen theme's and not the system's.
    val theme = c?.prefs?.collectAsState()?.value?.theme ?: boot
    val dark = com.muratkirazkaya.meiro.ThemeBoot.isDark(theme, androidx.compose.foundation.isSystemInDarkTheme())
    ThemedStatusBar(dark)
    // Where the app's colours come from: the cover of the song that plays, the wallpaper (Android 12+), or the chosen colour
    // (the first swatch in the first palette is the mock's own set). One is on at a time; the settings see to that.
    val prefsNow = c?.prefs?.collectAsState()?.value
    val ctx = LocalContext.current
    val core by com.muratkirazkaya.meiro.playback.PlaybackHost.core.collectAsState()
    val cover = com.muratkirazkaya.meiro.ui.components.rememberCoverColours(core?.item?.thumbnail?.takeIf { prefsNow?.coverApp == true })
    val seed = cover?.first?.takeIf { prefsNow?.coverApp == true }?.let(com.muratkirazkaya.meiro.ui.theme.SeedColors::hex) ?: prefsNow?.seed
    val colors = remember(seed, prefsNow?.wallpaper, prefsNow?.palette, dark) {
        prefsNow?.let { p -> (if (p.wallpaper) com.muratkirazkaya.meiro.ui.theme.SeedColors.wallpaper(ctx, dark) else null) ?: com.muratkirazkaya.meiro.ui.theme.SeedColors.of(seed ?: p.seed, dark, p.palette) }
    }
    MeiroTheme(darkTheme = dark, colors = colors) {
        val sb = WindowInsets.systemBars.asPaddingValues()
        val bars = SystemBars(sb.calculateTopPadding(), sb.calculateBottomPadding())
        if (c == null) Box(Modifier.fillMaxSize().background(Meiro.colors.surface)) else UpdateGate(c, bars) { AppRoot(c, bars) }
    }
}

/** The status and navigation bar icons follow the theme in use (dark icons on the light theme), also when it is chosen in the settings. */
@Composable
private fun ThemedStatusBar(dark: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view, dark) {
        val window = (view.context as? android.app.Activity)?.window
        window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }?.let {
            it.isAppearanceLightStatusBars = !dark
            it.isAppearanceLightNavigationBars = !dark
        }
        onDispose {}
    }
}

/**
 * What the server says of this version comes before everything, signed in or not: a version it no longer takes shows only
 * the block (back leaves the app, what plays goes on), an older one the notice over the app until it is closed.
 */
@Composable
private fun UpdateGate(c: AppContainer, bars: SystemBars, content: @Composable () -> Unit) {
    val need by c.updates.need.collectAsState()
    val uris = androidx.compose.ui.platform.LocalUriHandler.current
    // A phone without a browser cannot open it: the notice stays, nothing breaks.
    val get: () -> Boolean = { runCatching { uris.openUri(com.muratkirazkaya.meiro.ui.screens.downloadPage(c.engine.settings.syncUrl)) }.isSuccess }
    if (need == com.muratkirazkaya.meiro.sync.UpdateNeed.Hard) { com.muratkirazkaya.meiro.ui.screens.UpdateBlockScreen(c.appVersion(), bars) { get() }; return }
    Box(Modifier.fillMaxSize()) {
        content()
        SheetPresence(if (need == com.muratkirazkaya.meiro.sync.UpdateNeed.Soft) Unit else null) {
            BackHandler { c.updates.dismiss() }
            com.muratkirazkaya.meiro.ui.screens.UpdateNoticeSheet(c.appVersion(), bars, { c.updates.dismiss() }) { if (get()) c.updates.dismiss() }
        }
    }
}

@Composable
private fun AppRoot(c: AppContainer, bars: SystemBars) {
    // The engine has no change notifications; its account state is read twice a second.
    var session by remember { mutableStateOf(c.session()) }
    LaunchedEffect(c) { while (true) { session = c.session(); delay(500) } }
    // Guest mode is kept in the settings (rotation, restart and process death keep it); only "Giriş yap" or a sign-in clears it.
    val prefs by c.prefs.collectAsState()
    val guest = prefs.guest
    val setGuest: (Boolean) -> Unit = { g -> c.updatePrefs { it.copy(guest = g) } }
    LaunchedEffect(session.signedIn) { if (session.signedIn && prefs.guest) setGuest(false) }

    // "Çıkış yap" signs out and comes back here; without an account ("Giriş yap", the server's "Değiştir") it only leaves
    // guest mode, so the sign-in screen shows again.
    val scope = rememberCoroutineScope()
    val exit: () -> Unit = {
        if (session.signedIn) scope.launch { c.signOut(); session = c.session(); setGuest(false) } else setGuest(false)
    }
    if (session.signedIn || guest) MainShell(c, bars, if (session.signedIn) session.email else "", session.signedIn, exit)
    else SignInRoute(c, session, bars, onSkip = { setGuest(true) })
}

@Composable
private fun SignInRoute(c: AppContainer, session: Session, bars: SystemBars, onSkip: () -> Unit) {
    var server by remember { mutableStateOf(AppContainer.displayServer(session.server)) }
    var email by remember { mutableStateOf(session.email) }
    var password by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf<SignInField?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The server stopped taking the session: the sign-in screen shows the engine's message.
    LaunchedEffect(session.expired) { if (session.expired) message = SESSION_ENDED_MESSAGE }

    SignInScreen(
        server, email, password,
        { server = it; message = null }, { email = it; message = null }, { password = it; message = null },
        focused, { f, on -> if (on) focused = f else if (focused == f) focused = null },
        bars,
        onSubmit = {
            if (!busy) {
                busy = true; message = null
                scope.launch {
                    message = c.signIn(server, email, password)
                    busy = false
                }
            }
        },
        onSkip = onSkip,
        message = message, busy = busy,
    )
}

private const val PLAYLIST_ROUTE = "playlist/{id}"
/** The Daily mix page; `id` names the list (a server's Daily Mix, or the phone's mix), "" the phone's own Daily mix. */
private const val MIX_ROUTE = "mix?id={id}"
private const val ALBUM_ROUTE = "album/{id}?tab={tab}"
private const val ARTIST_ROUTE = "artist/{id}?tab={tab}"
private const val MB_ARTIST_ROUTE = "mbartist/{id}?tab={tab}"
private const val HISTORY_ROUTE = "history?tab={tab}"
private const val RELEASES_ROUTE = "releases?tab={tab}"
private const val STATS_ROUTE = "stats?tab={tab}"
private const val SETTINGS_ROUTE = "settings?tab={tab}"
private const val FEEDBACK_ROUTE = "feedback?tab={tab}"
private const val EQUALIZER_ROUTE = "equalizer?tab={tab}"
private const val YTM_LOGIN_ROUTE = "ytmlogin?tab={tab}"
/** M6g: a playlist of the YouTube Music account (the liked songs too), on the playlist screen. */
private const val YTM_LIST_ROUTE = "ytmlist/{id}?tab={tab}"

/** The shell with the four tab routes; Library lists the lists, and a list opens as `playlist/<id>`. */
@Composable
private fun MainShell(c: AppContainer, bars: SystemBars, email: String, signedIn: Boolean, onExit: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val playing by PlaybackHost.core.collectAsState()
    val route = entry?.destination?.route
    // A list keeps the tab it was opened from selected (Kütüphane, or Ana sayfa for a quick pick), as the mock's stack
    // does; an album or artist page carries the tab it was opened from (it can be several pages deep).
    val from = when (route) {
        PLAYLIST_ROUTE, MIX_ROUTE -> nav.previousBackStackEntry?.destination?.route
        ALBUM_ROUTE, ARTIST_ROUTE, MB_ARTIST_ROUTE, HISTORY_ROUTE, RELEASES_ROUTE, STATS_ROUTE, SETTINGS_ROUTE, FEEDBACK_ROUTE, EQUALIZER_ROUTE, YTM_LOGIN_ROUTE, YTM_LIST_ROUTE -> entry?.arguments?.getString("tab")
        else -> route
    }
    val selected = Tab.entries.firstOrNull { it.route == from } ?: if (route == PLAYLIST_ROUTE) Tab.Library else Tab.Home
    // A page is not stacked on top of itself: the same route with the same id is already what is shown.
    val onPage = { pattern: String, id: String -> route == pattern && entry?.arguments?.getString("id") == id }
    val openAlbum = { id: String -> if (!onPage(ALBUM_ROUTE, id)) nav.navigate("album/$id?tab=${selected.route}") }
    val openMbArtist = { mbid: String -> if (!onPage(MB_ARTIST_ROUTE, mbid)) nav.navigate("mbartist/$mbid?tab=${selected.route}") }
    // M6d: a search row of a MusicBrainz artist ("mb:<mbid>") opens the MusicBrainz artist page.
    val openArtist = { id: String ->
        if (id.startsWith(SearchMapping.MB_ARTIST_PREFIX)) openMbArtist(id.removePrefix(SearchMapping.MB_ARTIST_PREFIX))
        else if (!onPage(ARTIST_ROUTE, id)) nav.navigate("artist/$id?tab=${selected.route}")
    }
    val openYtmList = { id: String -> if (!onPage(YTM_LIST_ROUTE, id)) nav.navigate("ytmlist/$id?tab=${selected.route}") }
    val openPlaylist = { id: String -> if (!onPage(PLAYLIST_ROUTE, id)) nav.navigate("playlist/$id") }
    val openMix = { id: String -> if (!onPage(MIX_ROUTE, id)) nav.navigate("mix?id=$id") }
    // M6b: the history, the stats and the settings keep the tab they were opened from selected.
    val openHistory = { if (route != HISTORY_ROUTE) nav.navigate("history?tab=${selected.route}") else Unit }
    val openStats = { nav.navigate("stats?tab=${selected.route}") }
    val openReleases = { if (route != RELEASES_ROUTE) nav.navigate("releases?tab=${selected.route}") else Unit }
    val openFeedback = { if (route != FEEDBACK_ROUTE) nav.navigate("feedback?tab=${selected.route}") else Unit }
    val openSettings = { nav.navigate("settings?tab=${selected.route}") }
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var histMenu by rememberSaveable { mutableStateOf(false) }
    var clearAsk by rememberSaveable { mutableStateOf(false) }
    // A sign-out asks first: "meiro" for the account, "ytm" for YouTube Music, "" for neither (W8 item 9).
    var signOutAsk by rememberSaveable { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    // Each tab root keeps its scroll while another tab or a page is shown; the Library's two tabs have a state each.
    val tabStates = rememberTabStates()
    var libraryYtm by rememberSaveable { mutableStateOf(false) }
    // What a tile or a row knows of the page it opens (cover, name, kind), so the page draws its hero before it is read.
    val seeds = remember { HeroSeeds() }
    val snacks = remember { SnackState() }
    val snack: (String) -> Unit = { snacks.show(it) }
    val snackUndo: (String, SnackUndo?) -> Unit = { m, u -> snacks.show(m, u) }
    // Leaving the shell closes the snack, so a removal waiting for it to close is carried out.
    androidx.compose.runtime.DisposableEffect(snacks) { onDispose { snacks.hide() } }
    val openSheet = { newName = ListNaming.defaultName(c.libraries.list().map { it.name }); sheet = true }
    // The full player (the mock's `.np`, opened by the mini player or the playing track's row) and its queue sheet.
    var npOpen by rememberSaveable { mutableStateOf(false) }
    // The tab the queue sheet shows ("Sıradakiler", "Sözler", "Benzerler"), null while it is closed.
    var sheetTab by rememberSaveable { mutableStateOf<com.muratkirazkaya.meiro.ui.screens.PlayerTab?>(null) }
    val openYtmLoginFromPlayer = { sheetTab = null; npOpen = false; nav.navigate("ytmlogin?tab=${selected.route}") }
    // The list the queue plays from is remembered as the last played (the Library's "Son çalınan").
    val playedContext = PlaybackHost.core.collectAsState().value?.queue?.context
    LaunchedEffect(playedContext?.kind, playedContext?.id) { if (playedContext?.kind == ContextKind.Playlist) c.noteListPlayed(playedContext.id) }
    LaunchedEffect(playing == null) { if (playing == null) { npOpen = false; sheetTab = null } }
    val openPlayer = { if (PlaybackHost.ui.value != null) npOpen = true }
    // Where the full player is between closed and open: a finger holds it (a pull down on it, a swipe up on the mini player).
    val playerSlide = remember { PlayerSlide(if (npOpen) 0f else 1f) }
    // A swipe up on the full player raises the lyrics under the finger.
    val lyricsPull = remember { SheetPull() }
    val playerGuard = remember { TabSwipeGuard() }
    // The track menu, the list menu and the sheets they open (M4h), over everything else.
    val menus = MenuSaver.remember { id -> c.libraries.get(id) }
    // A song row swiped left (the mock's row swipe) runs the row's ⋮ with this set, and the track opener then does
    // what the menu's "Sıradaki olarak çal" does instead of opening the menu: the same track, the same snack.
    val rowPlayNext = remember { booleanArrayOf(false) }
    val openers = remember {
        MenuOpeners(
            { t -> if (rowPlayNext[0]) { enqueueWithUndo(ctx, t.item, true, snackUndo) } else menus.track = t },
            { menus.list = it }, { menus.link = it }, { menus.sort = it }, { menus.libSort = it },
        )
    }
    val swipePlayNext: (() -> Unit) -> Unit = remember { { more -> rowPlayNext[0] = true; try { more() } finally { rowPlayNext[0] = false } } }
    // The tab swipe (the mock's GEST tab): the direction the last swipe went, read by the NavHost's transitions (0: a tap,
    // no motion), and what keeps a touch on a shelf, the chips or the search field out of it.
    val tabSwipeDir = remember { intArrayOf(0) }
    val tabGuard = remember { TabSwipeGuard() }
    LaunchedEffect(route) { if (tabSwipeDir[0] != 0) { delay(Motion.TAB_SWIPE_MS + 100L); tabSwipeDir[0] = 0 } }
    // M5: the downloaded marks, the offline banner, and the downloads' own snacks (a download that failed).
    val downloaded by c.downloads.keys.collectAsState()
    val online by com.muratkirazkaya.meiro.downloads.Online.state.collectAsState()
    LaunchedEffect(c) {
        c.downloadEvents.collect { e ->
            if (e.retry) snackUndo(e.message, SnackUndo({ c.downloader.retryAll() }, label = "Tekrar dene")) else snack(e.message)
        }
    }
    // A track passed over because it did not play (the mock's `playerr` snack, the desktop's notice).
    LaunchedEffect(c) { PlaybackHost.notices.collect { snack(it) } }
    // M6f: YouTube Music stopped taking the session (the desktop's `sessionExpiredNotice`).
    LaunchedEffect(c) { c.ytmAccount.notices.collect { snack(it) } }
    // A feedback that went: back to where its page was opened from, when it is still open; the snack comes wherever the user is.
    LaunchedEffect(c) {
        c.feedback.events.collect { e ->
            when (e) {
                com.muratkirazkaya.meiro.feedback.FeedbackEvent.Sent -> {
                    if (nav.currentDestination?.route == FEEDBACK_ROUTE) nav.popBackStack()
                    snack("Geri bildirimin gönderildi")
                }
                is com.muratkirazkaya.meiro.feedback.FeedbackEvent.Notice -> snack(e.text)
            }
        }
    }

    CompositionLocalProvider(
        LocalAvatarInitial provides avatarInitial(email), LocalOpenPlayer provides openPlayer, LocalMenus provides openers,
        com.muratkirazkaya.meiro.ui.components.LocalOpenAccount provides { accountOpen = true },
        com.muratkirazkaya.meiro.ui.components.LocalDownloaded provides downloaded, com.muratkirazkaya.meiro.ui.components.LocalOffline provides !online,
        LocalRowPlayNext provides swipePlayNext, LocalTabSwipeGuard provides tabGuard, LocalHeroSeeds provides seeds,
    ) { Box(Modifier.fillMaxSize()) {
        // The mock's 'tab' action: a tab opens at its own first page, whatever was open (`st.stack = []`). The saved stack
        // of a tab is not brought back: it put a list opened from Kütüphane back over it, so the tab could not be left to
        // its own page. The bottom bar's tap and the tab swipe both open a tab this way.
        val openTab = { tab: Tab ->
            nav.navigate(tab.route) {
                popUpTo(Tab.Home.route) { saveState = false }
                launchSingleTop = true
                restoreState = false
            }
        }
        // The page a queue was made from (the player's "Çalınıyor" line): the list, album or artist, the search, the history...
        val openContext: (QueueContext) -> Unit = { q ->
            when (q.kind) {
                ContextKind.Playlist -> openPlaylist(q.id)
                ContextKind.YtmList -> openYtmList(q.id)
                ContextKind.Album -> openAlbum(q.id)
                ContextKind.Artist -> openArtist(q.id)
                ContextKind.MbArtist -> openMbArtist(q.id)
                ContextKind.Mix -> openMix(q.id)
                ContextKind.History -> openHistory()
                ContextKind.Search -> { openTab(Tab.Search); if (c.search.state.value.submitted != q.id) c.search.submit(q.id) }
                ContextKind.Downloads -> openTab(Tab.Downloads)
                ContextKind.Home -> openTab(Tab.Home)
                ContextKind.Related, ContextKind.Queue, ContextKind.Link, ContextKind.None -> {}
            }
        }
        // W7: a link from outside (VIEW, SEND) or a notification's tap, queued by the activity (see LinkInbox): a page opens, a track
        // plays, the notification's player opens at once; anything Meiro cannot open says so in a snack.
        LaunchedEffect(c) {
            com.muratkirazkaya.meiro.links.LinkInbox.requests.collect { r ->
                when (r) {
                    is com.muratkirazkaya.meiro.links.LinkInbox.Request.Unknown -> snack("Bu bağlantı Meiro'da açılamıyor")
                    is com.muratkirazkaya.meiro.links.LinkInbox.Request.Show -> when (r.where) {
                        com.muratkirazkaya.meiro.links.LinkInbox.PLAYER -> {
                            // A cold start restores the queue a moment after the activity is up.
                            val p = kotlinx.coroutines.withTimeoutOrNull(5_000) { PlaybackHost.core.filterNotNull().first() }
                            if (p != null) npOpen = true
                        }
                        com.muratkirazkaya.meiro.links.LinkInbox.DOWNLOADS -> { npOpen = false; sheetTab = null; openTab(Tab.Downloads) }
                    }
                    is com.muratkirazkaya.meiro.links.LinkInbox.Request.Open -> {
                        val link = r.link
                        com.muratkirazkaya.meiro.applog.Log.i(AppContainer.TAG, "link: opening $link")
                        when (link) {
                            is com.muratkirazkaya.meiro.links.Link.Album -> { npOpen = false; sheetTab = null; openAlbum(link.id) }
                            is com.muratkirazkaya.meiro.links.Link.Artist -> { npOpen = false; sheetTab = null; openArtist(link.id) }
                            is com.muratkirazkaya.meiro.links.Link.YtmList -> { npOpen = false; sheetTab = null; openYtmList(link.id) }
                            is com.muratkirazkaya.meiro.links.Link.YtmTrack, is com.muratkirazkaya.meiro.links.Link.ScTrack, is com.muratkirazkaya.meiro.links.Link.ScSet -> {
                                snack(if (link is com.muratkirazkaya.meiro.links.Link.ScSet) "Liste okunuyor…" else "Şarkı açılıyor…")
                                val queue = c.linkResolver.tracks(link)
                                if (queue.isEmpty()) snack("Bu bağlantıda çalınacak bir şey bulunamadı")
                                else {
                                    com.muratkirazkaya.meiro.applog.Log.i(AppContainer.TAG, "link: playing ${queue.size} tracks, first ${queue[0].title}")
                                    PlaybackHost.playQueue(ctx, queue, 0, QueueContext.link(if (queue.size > 1) "Kuyruk" else ""))
                                }
                            }
                        }
                    }
                }
            }
        }
        MeiroShell(
            selected = selected,
            onSelect = { tab ->
                tabSwipeDir[0] = 0
                // A tap on the tab that is open (at its root) scrolls it to the top; on Ara it also focuses the field.
                if (tab == selected && isTabRoute(route)) {
                    com.muratkirazkaya.meiro.applog.Log.i(AppContainer.TAG, "tab ${tab.route}: tapped while open: ${tabStates.retap(tab, libraryYtm, scope)}")
                } else openTab(tab)
            },
            bars = bars,
            mini = playing?.toMini(),
            onPlayPause = { PlaybackHost.togglePlay(ctx) },
            onNext = { PlaybackHost.next(ctx) },
            onPrev = { PlaybackHost.previous(ctx) },
            onOpenPlayer = openPlayer,
            miniProgress = PlaybackHost.progress.collectAsState(),
            covered = npOpen || menus.open || sheet || accountOpen || histMenu || clearAsk,
            // The mock's `mini` swipe: the full player rises under the finger; the same two numbers open it.
            miniModifier = Modifier.playerDrag(
                playerSlide, opening = true, enabled = playing != null && !npOpen && !menus.open && !sheet && !accountOpen && !histMenu && !clearAsk, guard = null,
            ) { openPlayer() },
        ) {
            NavHost(
                nav, startDestination = Tab.Home.route,
                // A sideways swipe on a tab's own page, with nothing over it (a sheet, a menu, the full player).
                modifier = Modifier.tabSwipe(
                    isTabRoute(route) && !npOpen && !menus.open && !sheet && !accountOpen && !histMenu && !clearAsk, tabGuard,
                ) { dir -> tabAfterSwipe(selected, dir)?.let { tabSwipeDir[0] = dir; openTab(it) } },
                // The mock's page slide (Android-style, shared axis X); a tap on the bottom bar's tabs does not move, a
                // tab swipe slides the new tab in from the side it was swiped from.
                enterTransition = { swipeEnter(tabSwipeDir[0], initialState.destination.route, targetState.destination.route) ?: pushEnter(targetState.destination.route) },
                exitTransition = { swipeExit(tabSwipeDir[0], initialState.destination.route, targetState.destination.route) ?: pushExit(targetState.destination.route) },
                popEnterTransition = { swipeEnter(tabSwipeDir[0], initialState.destination.route, targetState.destination.route) ?: popEnter(initialState.destination.route, targetState.destination.route) },
                popExitTransition = { swipeExit(tabSwipeDir[0], initialState.destination.route, targetState.destination.route) ?: popExit(initialState.destination.route, targetState.destination.route) },
            ) {
                composable(Tab.Home.route) {
                    HomeRoute(c, email, onOpen = openPlaylist, onMix = openMix, onSnack = { snack(it) }, onStats = openStats, onHistory = openHistory, onYtmList = openYtmList, onAlbum = openAlbum, onReleases = openReleases, state = tabStates.home)
                }
                composable(RELEASES_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Home.route })) {
                    ReleasesRoute(c, onBack = { nav.popBackStack() }, onAlbum = openAlbum)
                }
                composable(Tab.Search.route) { SearchRoute(c, openAlbum, openArtist, openYtmList, openPlaylist, tabStates.search, tabStates.searchFocus) }
                composable(Tab.Library.route) {
                    LibraryRoute(
                        c, onOpen = openPlaylist, onMix = openMix, onNew = openSheet, onYtmList = openYtmList, onAlbum = openAlbum,
                        tabStates = tabStates, ytmSelected = libraryYtm, onYtmSelected = { libraryYtm = it },
                    )
                }
                composable(Tab.Downloads.route) { DownloadsRoute(c, onSnack = { snack(it) }, onSnackUndo = snackUndo, state = tabStates.downloads, onLibrary = { openTab(Tab.Library) }) }
                composable(ALBUM_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Search.route })) { e ->
                    AlbumRoute(c, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onSnack = { snack(it) }, onArtist = openArtist, onSnackOpen = { m, id -> snackUndo(m, SnackUndo({ openPlaylist(id) }, label = "Aç")) })
                }
                composable(ARTIST_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Search.route })) { e ->
                    ArtistRoute(c, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, openAlbum, openArtist, openYtmList)
                }
                composable(MB_ARTIST_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Search.route })) { e ->
                    MbArtistRoute(c, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, openMbArtist)
                }
                composable(MIX_ROUTE, listOf(navArgument("id") { defaultValue = "" })) { e ->
                    MixRoute(c, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onSnack = { snack(it) }, onSettings = openSettings)
                }
                composable(HISTORY_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Home.route })) {
                    HistoryRoute(c, signedIn, onBack = { nav.popBackStack() }, onMenu = { histMenu = true })
                }
                composable(STATS_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Home.route })) { StatsRoute(c, signedIn, onBack = { nav.popBackStack() }) }
                composable(SETTINGS_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Home.route })) {
                    SettingsRoute(
                        c, email, signedIn, onBack = { nav.popBackStack() }, onHistory = openHistory, onExit = onExit, onSnack = { snack(it) }, onAskSignOut = { signOutAsk = it },
                        onYtmLogin = { nav.navigate("ytmlogin?tab=${selected.route}") }, onFeedback = openFeedback,
                        onEqualizer = { nav.navigate("equalizer?tab=${selected.route}") },
                    )
                }
                composable(EQUALIZER_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Home.route })) {
                    val p by c.prefs.collectAsState()
                    com.muratkirazkaya.meiro.ui.screens.EqualizerScreen(
                        com.muratkirazkaya.meiro.ui.screens.EqualizerUi(p.eqOn, p.eqBands),
                        com.muratkirazkaya.meiro.ui.screens.EqualizerActions(
                            onBack = { nav.popBackStack() }, onToggle = { c.updatePrefs { it.copy(eqOn = !it.eqOn) } }, onBands = { b -> c.updatePrefs { it.copy(eqBands = b) } },
                        ),
                    )
                }
                composable(FEEDBACK_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Home.route })) {
                    FeedbackRoute(c, signedIn, onBack = { nav.popBackStack() }, onSignIn = onExit, onSnack = { snack(it) })
                }
                composable(YTM_LOGIN_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Home.route })) {
                    YtmLoginRoute(c, onBack = { nav.popBackStack() }, onDone = { msg -> nav.popBackStack(); snack(msg) }, onSnack = { snack(it) })
                }
                composable(YTM_LIST_ROUTE, listOf(navArgument("tab") { defaultValue = Tab.Library.route })) { e ->
                    YtmListRoute(c, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onSnack = { snack(it) })
                }
                composable(PLAYLIST_ROUTE) { e ->
                    PlaylistRoute(c, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onSnack = { snack(it) })
                }
            }
        }
        BackHandler(enabled = sheet) { sheet = false }
        SheetPresence(if (sheet) Unit else null) {
            val check = ListNaming.check(newName, c.libraries.list().map { it.name })
            val create = {
                val n = newName.trim()
                if (check == ListNaming.Check.Ok) {
                    sheet = false
                    scope.launch { val id = c.createList(n); snackUndo("\u201C$n\u201D oluşturuldu", SnackUndo({ openPlaylist(id) }, label = "Aç")) }
                }
            }
            NewListSheet(newName, { newName = it }, { sheet = false }, create, bars, hint = ListNaming.hint(check), enabled = ListNaming.enabled(check))
        }
        // The player's background: the cover's colours, read here for the track that plays so the player opens with them and
        // a new track fades to its own ("Rengi kapaktan al" off: the mock's hue gradient).
        val coverColor = c.prefs.collectAsState().value.coverColor
        val backdrop = com.muratkirazkaya.meiro.ui.components.rememberCoverBackdrop(
            playing?.item?.thumbnail?.takeIf { it.isNotBlank() && coverColor }, Math.floorMod(playing?.item?.key.orEmpty().hashCode(), 360),
        )
        // The next track's cover is fetched at the player's size while this one plays, so a skip has it ready.
        val nextCover = playing?.let { it.queue.items.getOrNull(it.queue.index + 1)?.thumbnail }?.takeIf { it.isNotBlank() }
        val coverLoader = com.muratkirazkaya.meiro.ui.components.LocalCoverImageLoader.current ?: coil.Coil.imageLoader(ctx)
        LaunchedEffect(nextCover) {
            if (nextCover != null) {
                coverLoader.enqueue(coil.request.ImageRequest.Builder(ctx).data(com.muratkirazkaya.meiro.playback.CoverUrl.hiRes(nextCover)).build())
            }
        }
        // The last state stays drawn while the player slides away after playback stopped.
        val shown = remember { mutableStateOf<com.muratkirazkaya.meiro.playback.PlayerUi?>(null) }
        if (playing != null) shown.value = playing
        // The player follows a finger pulling it down (not from the seek bar, not with its sheet open); see [playerDrag].
        // The player stays composed off the screen after its first open (a swipe up starts without a hitch); then it ignores the clock and the account.
        PlayerPresence(playerSlide, npOpen && playing != null, keep = true) { live ->
            shown.value?.let { p ->
                Box(
                    Modifier.fillMaxSize()
                        .playerDrag(playerSlide, opening = false, enabled = sheetTab == null, guard = playerGuard) { sheetTab = null; npOpen = false }
                        .lyricsPull(lyricsPull, enabled = sheetTab == null && !menus.open, guard = playerGuard) { sheetTab = com.muratkirazkaya.meiro.ui.screens.PlayerTab.Lyrics },
                ) {
                    CompositionLocalProvider(LocalPlayerDragGuard provides playerGuard) {
                        PlayerRoute(
                            c, p, bars, sheetTab, { sheetTab = it }, onClose = { sheetTab = null; npOpen = false }, onSnack = { snack(it) }, onSnackUndo = snackUndo,
                            pull = lyricsPull, nav = MenuNav(openArtist, openAlbum, closePlayer = { sheetTab = null; npOpen = false }, openList = openPlaylist, openYtmLogin = openYtmLoginFromPlayer), onContext = openContext,
                            backdrop = backdrop, live = live, menuOpen = menus.open,
                        )
                    }
                }
            }
        }
        BackHandler(enabled = npOpen) { if (sheetTab != null) sheetTab = null else npOpen = false }
        // The status and navigation bar icons turn light as the (dark) player passes half open, and back as it closes.
        com.muratkirazkaya.meiro.ui.components.PlayerSystemBars(playerSlide, Meiro.dark)
        MenuLayer(c, menus, bars, MenuNav(openArtist, openAlbum, closePlayer = { sheetTab = null; npOpen = false }, openList = openPlaylist, openYtmLogin = openYtmLoginFromPlayer), snack = { snack(it) }, snackUndo = snackUndo)
        // M6b: the account sheet (every tab's avatar), the history menu and the question before clearing the history.
        if (accountOpen) BackHandler { accountOpen = false }
        SheetPresence(if (accountOpen) Unit else null) {
            // "N dk önce" follows the clock and the sync while the sheet is open.
            var tick by remember { mutableStateOf(0) }
            LaunchedEffect(Unit) { while (true) { delay(5_000); tick++ } }
            val ui = remember(email, signedIn, syncing, tick) { AccountMapping.sheet(c, email, signedIn, syncing) }
            com.muratkirazkaya.meiro.ui.screens.AccountSheet(
                ui, bars,
                com.muratkirazkaya.meiro.ui.screens.AccountActions(
                    onDismiss = { accountOpen = false },
                    onHistory = { accountOpen = false; openHistory() },
                    onStats = { accountOpen = false; openStats() },
                    onSettings = { accountOpen = false; openSettings() },
                    onFeedback = { accountOpen = false; openFeedback() },
                    onSync = {
                        // Signed out the row says "Giriş yap" and goes to the sign-in page; signed in the snack says how it went.
                        if (!signedIn) { accountOpen = false; onExit() }
                        else if (!syncing) {
                            syncing = true
                            scope.launch {
                                try { c.sync("manual") } finally { syncing = false }
                                snack(AccountMapping.syncDone(c.engine.lastError, c.engine.expired))
                            }
                        }
                    },
                    onSignOut = { accountOpen = false; if (signedIn) signOutAsk = "meiro" else onExit() },
                ),
            )
        }
        val prefs by c.prefs.collectAsState()
        if (histMenu) BackHandler { histMenu = false }
        SheetPresence(if (histMenu) Unit else null) {
            com.muratkirazkaya.meiro.ui.screens.HistoryMenuSheet(
                prefs.historyPaused, signedIn, bars,
                com.muratkirazkaya.meiro.ui.screens.HistoryMenuActions(
                    onDismiss = { histMenu = false },
                    onPause = {
                        histMenu = false
                        val paused = !prefs.historyPaused
                        c.updatePrefs { it.copy(historyPaused = paused) }
                        snack(if (paused) "Geçmiş kaydı duraklatıldı" else "Geçmiş kaydı sürdürüldü")
                    },
                    onStats = { histMenu = false; openStats() },
                    onClear = { histMenu = false; clearAsk = true },
                ),
            )
        }
        if (signOutAsk.isNotEmpty()) BackHandler { signOutAsk = "" }
        SheetPresence(signOutAsk.takeIf { it.isNotEmpty() }) { which ->
            if (which == "deldl") {
                val (kept, bytes) = remember { c.downloads.usage().let { it.second to it.first } }
                com.muratkirazkaya.meiro.ui.screens.ConfirmSheet(
                    "deldl", "Bütün indirilenleri sil", "$kept şarkı (${com.muratkirazkaya.meiro.ui.components.sizeText(bytes)}) bu telefondan silinir, çevrimdışı çalmaz. Bu geri alınamaz.", "Sil", bars,
                    onCancel = { signOutAsk = "" },
                ) {
                    signOutAsk = ""
                    scope.launch { val (n, b) = c.deleteAllDownloads(); snack("Bütün indirilenler silindi · ${com.muratkirazkaya.meiro.ui.components.sizeText(b)} boşaldı") }
                }
            } else if (which == "meiro") com.muratkirazkaya.meiro.ui.screens.ConfirmSheet(
                "signout", "Çıkış yap", "Bu cihazdaki listeler ve çalmalar kalır. Meiro hesabına yeniden girene kadar eşitleme durur.", "Çık", bars,
                onCancel = { signOutAsk = "" },
            ) { signOutAsk = ""; onExit() }
            else com.muratkirazkaya.meiro.ui.screens.ConfirmSheet(
                "ytmout", "YouTube Music'ten çık", "YouTube Music girişi bu cihazdan kalkar. Meiro listelerin etkilenmez.", "Çık", bars,
                onCancel = { signOutAsk = "" },
            ) {
                signOutAsk = ""
                scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.imports.reset(); c.ytmAccount.signOut() }; snack("YouTube Music oturumu kapatıldı") }
            }
        }
        if (clearAsk) BackHandler { clearAsk = false }
        SheetPresence(if (clearAsk) Unit else null) {
            com.muratkirazkaya.meiro.ui.screens.ClearHistorySheet(signedIn, bars, onCancel = { clearAsk = false }) {
                clearAsk = false
                scope.launch { c.clearHistory(); snack("Dinleme geçmişi temizlendi") }
            }
        }
        // The timer is keyed on the counter, not the text: the same message shown again starts it over.
        snacks.message?.let { LaunchedEffect(snacks.seq) { delay(snacks.millis); snacks.hide() } }
        SnackHost(snacks.message, snacks.undo != null, snacks.seq, { if (snacks.undo != null) snacks.takeUndo() else snacks.hide() }, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 160.dp), onDismiss = { snacks.hide() },
            actionLabel = snacks.undo?.label ?: "Geri al", extraLabel = snacks.undo?.extra?.label, onExtra = { snacks.takeExtra() })
    } }
}

/**
 * `downloadCollection`: the list's tracks that are not kept or on their way go to the download queue as one batch;
 * returns the snack: the mock's "İndirme başladı", or why nothing started.
 */
internal fun downloadAll(c: AppContainer, items: List<com.muratkirazkaya.meiro.playback.QItem>, name: String, cover: String): String {
    val ask = c.downloader.download(items, name, cover)
    return when {
        ask.started > 0 -> DOWNLOAD_STARTED
        ask.kept > 0 && ask.pending == 0 -> "\u201C$name\u201D zaten indirildi"
        ask.pending > 0 -> "\u201C$name\u201D zaten iniyor"
        else -> "\u201C$name\u201D içinde indirilecek şarkı yok"
    }
}

/** "Hepsini durdur" and a batch's ×: the snack says what stopped, and "Geri al" asks for the tracks that were left again. */
private fun stopped(show: (String, SnackUndo?) -> Unit, c: AppContainer, batches: List<com.muratkirazkaya.meiro.downloads.StoppedBatch>, message: String) {
    val left = batches.filter { it.items.isNotEmpty() }
    if (left.isEmpty()) return
    show(message, SnackUndo({ left.forEach { b -> c.downloader.download(b.items, b.name, b.cover) } }))
}

/** The mock's snack when a download starts (`SHEET.menu` "İndir"). */
const val DOWNLOAD_STARTED = "İndirme başladı"

/**
 * The downloads tab: the storage summary (read again every few seconds and on every change), the batches on their way,
 * the kept tracks in the chosen order. A row plays the downloads from that track; ⋮ opens the track menu; × stops a
 * batch; "Sırala" goes round newest, title and size.
 */
@Composable
private fun DownloadsRoute(c: AppContainer, onSnack: (String) -> Unit, onSnackUndo: (String, SnackUndo?) -> Unit, state: LazyListState, onLibrary: () -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val version by c.downloads.version.collectAsState()
    val ytv by c.ytCache.version.collectAsState()
    val scv by c.scCache.version.collectAsState()
    val mixv by c.mixStore.version.collectAsState()
    val batches by c.downloader.state.collectAsState()
    val failed by c.downloader.failed.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    val online by com.muratkirazkaya.meiro.downloads.Online.state.collectAsState()
    val now by PlaybackHost.core.collectAsState()
    var sort by rememberSaveable { mutableStateOf(DownloadSort.Newest) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(5_000); tick++ } }
    val meter by produceState<com.muratkirazkaya.meiro.ui.screens.MeterUi?>(null, version, ytv, scv, mixv, tick) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val (dlBytes, n) = c.downloads.usage()
            val free = try { android.os.StatFs(ctx.filesDir.path).availableBytes } catch (e: Exception) { 0L }
            DownloadsMapping.meter(dlBytes, n, c.ytCache.usage(), c.scCache.usage(), free, mixBytes = c.mixStore.usage())
        }
    }
    val items = remember(version, sort) { DownloadsMapping.sorted(c.downloads.list(), sort) }
    val playingKey = now?.item?.key
    val m = meter ?: DownloadsMapping.meter(0, 0, 0, 0, 0)
    val ui = remember(items, batches, m, linkVersion, playingKey, online, failed, sort) {
        DownloadsMapping.build(items, batches, m, { src, key -> c.links.song(src, key)?.state }, playingKey, !online, failed, sort)
    }
    val queue = remember(items) { items.map { it.toQItem() } }
    val from = QueueContext.downloads()
    com.muratkirazkaya.meiro.ui.screens.DownloadsScreen(
        ui, playing = now?.playing == true, state = state,
        actions = com.muratkirazkaya.meiro.ui.screens.DownloadsActions(
            onLibrary = onLibrary,
            // A stop says so and "Geri al" asks for what was left again (W8 item 3).
            onStopAll = { stopped(onSnackUndo, c, c.downloader.cancelAll(), "Bütün indirmeler durduruldu") },
            onStop = { id -> c.downloader.cancel(id)?.let { stopped(onSnackUndo, c, listOf(it), "İndirme durduruldu") } },
            onNow = { id -> c.downloader.startNow(id); onSnack("Mobil veride indiriliyor") },
            onRetry = { i -> failed.getOrNull(i)?.let { c.downloader.retry(it.item); onSnack("Yeniden deneniyor") } },
            onRetryAll = { c.downloader.retryAll(); onSnack("Yeniden deneniyor") },
            onDismissFailed = { i -> failed.getOrNull(i)?.let { c.downloader.dismissFailed(it.item) } },
            onSort = {
                sort = DownloadSort.entries[(sort.ordinal + 1) % DownloadSort.entries.size]
            },
            onRow = { i -> playRow(ctx, queue, i, from, openPlayer) },
            onMore = { i -> queue.getOrNull(i)?.let { menus.track(MenuTarget(it)) } },
            onLink = { i -> queue.getOrNull(i)?.let { menus.link(LinkTarget.song(it)) } },
        ),
    )
}

/** Opens the full player (the mini player's tap, or the mock's `play` on the track already playing). */
internal val LocalOpenPlayer = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

/**
 * The mock's `play` on the track that is playing opens the full player instead of starting the track again: only in the
 * list it plays from. The same song in another list starts that list from that song.
 */
internal fun openIfPlaying(items: List<com.muratkirazkaya.meiro.playback.QItem>, i: Int, from: QueueContext, open: () -> Unit): Boolean {
    val k = items.getOrNull(i)?.key ?: return false
    val now = PlaybackHost.ui.value ?: return false
    if (now.item.key != k || !now.queue.context.matches(from)) return false
    open(); return true
}

private fun playRow(ctx: android.content.Context, items: List<com.muratkirazkaya.meiro.playback.QItem>, i: Int, from: QueueContext, open: () -> Unit) {
    if (!openIfPlaying(items, i, from, open)) PlaybackHost.playQueue(ctx, items, i, from)
}

/** The hero's play button: on the page of the list that is playing it pauses or resumes it; anywhere else it plays the list from its start. */
private fun heroPlay(ctx: android.content.Context, here: Boolean, start: () -> Unit) { if (here) PlaybackHost.togglePlay(ctx) else start() }

/** The least time the circle turns after a pull, whatever the read took (the mock's `GEST.PTR_MS`). */
private const val PULL_MIN_MS = 800L

/** Pull to refresh for [where]: the circle's state, and what a let go does ([AppContainer.pullRefresh]). */
@Composable
private fun rememberAppRefresh(c: AppContainer, where: String): PullRefreshState {
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    return rememberPullRefresh(refreshing) {
        refreshing = true
        scope.launch {
            val t0 = android.os.SystemClock.elapsedRealtime()
            try { c.pullRefresh(where) } finally {
                // A read that is over at once still shows the circle for a moment (the mock's GEST.PTR_MS).
                delay((PULL_MIN_MS - (android.os.SystemClock.elapsedRealtime() - t0)).coerceAtLeast(0))
                refreshing = false
            }
        }
    }
}

/**
 * The tracks of the list a context names, for the places that can give them at once: a Meiro list or the Daily mix from the
 * store, an album, an artist or a YouTube Music list from the pages read before (null when the page is not there).
 */
private fun contextItems(c: AppContainer, q: QueueContext): List<com.muratkirazkaya.meiro.playback.QItem>? = when (q.kind) {
    ContextKind.Playlist, ContextKind.Mix -> c.libraries.get(q.id)?.items?.map { it.toQItem() }
    ContextKind.Album -> c.cachedBrowsePage(q.id)?.let { BrowseMapping.album(q.id, it).queue }
    ContextKind.Artist -> c.cachedBrowsePage(q.id)?.let { BrowseMapping.artist(q.id, it).queue }
    ContextKind.YtmList -> c.cachedYtmPlaylist(q.id)?.let { p -> YtmMapping.asList(q.id, p).items.map { it.toQItem() } }
    else -> null
}

/** A row of "Kaldığın yerden": the track starts where it was left, within the list it was playing from when that is known. */
private fun resumeFrom(ctx: android.content.Context, c: AppContainer, item: com.muratkirazkaya.meiro.playback.QItem, open: () -> Unit) {
    val point = com.muratkirazkaya.meiro.playback.ResumePoints.of(com.muratkirazkaya.meiro.playback.ResumePoints.file(ctx)).get(ResumeMapping.key(item))
    val plan = ResumeMapping.plan(item, point) { contextItems(c, it) }
    com.muratkirazkaya.meiro.applog.Log.i(AppContainer.TAG, "resume: ${item.queueKey()} at ${plan.startAtMs} ms in ${plan.context.kind} ${plan.context.id.take(24)} (${plan.items.size} tracks, place ${plan.index}); saved place=${point?.positionMs ?: -1}")
    if (!openIfPlaying(plan.items, plan.index, plan.context, open)) PlaybackHost.playQueue(ctx, plan.items, plan.index, plan.context, startAtMs = plan.startAtMs)
}

/** The account avatar's letter: the first letter of the greeting's name, "M" without an account. */
internal fun avatarInitial(email: String): String =
    HomeMapping.firstName(email)?.take(1)?.uppercase(java.util.Locale.forLanguageTag("tr")) ?: "M"

/**
 * Home: rebuilt from the store when the lists, the history or what plays change, and every half minute (the greeting
 * and "today" follow the clock). The Daily mix card opens the mix page; the history button leads to a screen that does
 * not exist yet.
 */
@Composable
private fun HomeRoute(
    c: AppContainer, email: String, onOpen: (String) -> Unit, onMix: (String) -> Unit, onSnack: (String) -> Unit, onStats: () -> Unit, onHistory: () -> Unit,
    onYtmList: (String) -> Unit = {}, onAlbum: (String) -> Unit = {}, onReleases: () -> Unit = {}, state: LazyListState,
) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val seeds = LocalHeroSeeds.current
    val pull = rememberAppRefresh(c, "home")
    val version by c.libraries.version.collectAsState()
    val historyVersion by c.historyVersion.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    val now by PlaybackHost.core.collectAsState()
    var clock by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); clock = ZonedDateTime.now() } }
    val playingKey = now?.item?.key
    val minute = clock.withSecond(0).withNano(0)
    val firstRead by c.firstRead.collectAsState()
    // With a Meiro account the server makes the Daily Mixes and its other lists: Home asks for today's as it shows, and
    // again every minute while it is shown (a run that stopped is taken up after its wait, a new day's mixes are asked
    // for, and once all lists are ready the worker asks the server again every 30 minutes, for the Daylist of the time
    // of day and a new week).
    val account = email.isNotEmpty()
    val mixState by c.mixes.state.collectAsState()
    if (account) LaunchedEffect(Unit) { while (true) { c.mixes.refresh("home"); delay(60_000) } }
    // The page is mapped off the main thread, for no track playing; the playing row is marked afterwards ([markingNow]).
    val built = rememberBuilt(version, historyVersion, linkVersion, minute, email, mixState) {
        val libs = c.libraries.list()
        val history = c.engine.history()
        HomeBuilt(HomeMapping.build(email, ZonedDateTime.now(), history, libs, c.links, c.engine.settings.dailyMixId, null, mixState.takeIf { account }), libs.isEmpty() && history.isEmpty())
    }
    // The mock's `loading`: a new account's first read is on its way and nothing of it is here yet; the same skeleton shows until the page is built.
    if (built == null || (firstRead && built.value.empty)) { HomeLoadingScreen(); return }
    val data = built.value.data
    // M6g: signed in to YouTube Music, the liked songs join the quick picks and (online) the new releases shelf shows.
    val feed by c.ytmFeed.state.collectAsState()
    val online by com.muratkirazkaya.meiro.downloads.Online.state.collectAsState()
    LaunchedEffect(Unit) { c.ytmFeed.refresh() }
    val liked = feed?.library?.liked
    val picks = remember(data, liked) { YtmMapping.picks(data.ui.picks, liked) }
    val resumeRows = remember(data, playingKey) { data.ui.resume.markingNow(playingKey) }
    val from = now?.queue?.context
    val mixHere = data.mixId != null && from?.matches(QueueContext.mix(data.mixId)) == true
    val releases = remember(feed, online) { if (feed != null && online) feed?.releases.orEmpty() else emptyList() }
    HomeScreen(
        data.ui.copy(
            picks = picks.markingTilesPlaying(from), mixShelf = data.ui.mixShelf.markingTilesPlaying(from), listShelf = data.ui.listShelf.markingTilesPlaying(from), resume = resumeRows, releases = releases.map { YtmMapping.releaseTile(it) }, mixPlaying = mixHere && now?.playing == true,
        ),
        playing = now?.playing == true, state = state, pull = pull,
        actions = HomeActions(
            onStats = onStats,
            onHistory = onHistory,
            onMix = { if (data.mixId != null) onMix("") },
            onServerMix = { i -> data.serverMixIds.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let(onMix) },
            onServerList = { i -> data.serverListIds.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let(onMix) },
            onPlayMix = {
                if (mixHere) PlaybackHost.togglePlay(ctx)
                else if (data.mixItems.isNotEmpty() && data.mixId != null) {
                    PlaybackHost.playQueue(ctx, data.mixItems, 0, QueueContext.mix(data.mixId))
                    onSnack("Daily mix çalıyor")
                }
            },
            onPick = { i ->
                val key = picks.getOrNull(i)?.key
                if (key != null && key.startsWith(YtmMapping.PLAYLIST_PREFIX)) {
                    val id = key.removePrefix(YtmMapping.PLAYLIST_PREFIX)
                    picks.getOrNull(i)?.let { t -> seeds.put(id, HeroSeed(t.title, t.cover, t.meta)) }
                    onYtmList(id)
                }
                else data.pickIds.getOrNull(if (liked != null && i > 0) i - 1 else i)?.let(onOpen)
            },
            onReleases = onReleases,
            onRelease = { i -> releases.getOrNull(i)?.let { a -> seeds.put(a.browseId, HeroSeed.album(YtmMapping.releaseTile(a))); onAlbum(a.browseId) } },
            // The desktop plays a history row on its own (`historyPlay`); the phone picks it up where it was left, in its list when that is known.
            onResume = { i -> data.resume.getOrNull(i)?.let { resumeFrom(ctx, c, it, openPlayer) } },
            onResumeMore = { i -> data.resume.getOrNull(i)?.let { menus.track(MenuTarget(it)) } },
            onResumeLink = { i -> data.resume.getOrNull(i)?.let { menus.link(LinkTarget.song(it)) } },
        ),
    )
}

/** Home's "Yeni çıkanlar · Tümü": every release YouTube Music names, as rows; a tap opens the album. */
@Composable
private fun ReleasesRoute(c: AppContainer, onBack: () -> Unit, onAlbum: (String) -> Unit) {
    val seeds = LocalHeroSeeds.current
    val feed by c.ytmFeed.state.collectAsState()
    val releases = remember(feed) { feed?.releases.orEmpty() }
    val rows = remember(releases) { releases.map { a -> YtmMapping.releaseTile(a).let { t -> com.muratkirazkaya.meiro.ui.components.ListRowData(a.browseId, t.title, t.meta, t.cover, t.logo) } } }
    com.muratkirazkaya.meiro.ui.screens.ReleasesScreen(rows, onBack, onOpen = { id ->
        releases.firstOrNull { it.browseId == id }?.let { a -> seeds.put(a.browseId, HeroSeed.album(YtmMapping.releaseTile(a))) }
        onAlbum(id)
    })
}

@Composable
private fun LibraryRoute(
    c: AppContainer, onOpen: (String) -> Unit, onMix: (String) -> Unit, onNew: () -> Unit,
    onYtmList: (String) -> Unit = {}, onAlbum: (String) -> Unit = {},
    tabStates: TabStates, ytmSelected: Boolean, onYtmSelected: (Boolean) -> Unit,
) {
    val seeds = LocalHeroSeeds.current
    val pull = rememberAppRefresh(c, "library")
    val version by c.libraries.version.collectAsState()
    val appPrefs by c.prefs.collectAsState()
    val order = LibrarySort.of(appPrefs.librarySort)
    // Which list started to play last follows the queue's context (the list a track came from).
    val playingNow by PlaybackHost.core.collectAsState()
    val playedVersion = playingNow?.queue?.context?.takeIf { it.kind == ContextKind.Playlist }?.id
    val (rows, mixId) = remember(version, order, playedVersion) {
        // The server's Daily Mixes are not the listener's own lists: they are on Home.
        val libs = LibrarySorting.sort(c.libraries.list().own(), order, c.listsPlayedAt())
        val mix = HomeMapping.dailyMix(libs, c.engine.settings.dailyMixId)
        val now = ZonedDateTime.now()
        // The Daily mix is the mock's "Daily mix" row ("Meiro · bugün · 30 parça"), which opens the mix page.
        libs.map { if (it.id == mix?.id) MixMapping.libraryRow(it, now.toLocalDate(), now.zone) else it.toRow() } to mix?.id
    }
    val menus = LocalMenus.current
    val now by PlaybackHost.core.collectAsState()
    // M6g: the "YouTube Music" tab, only while signed in to YouTube Music (`st.ytm`).
    val feed by c.ytmFeed.state.collectAsState()
    val signedIn = feed != null
    LaunchedEffect(signedIn) { if (signedIn) c.ytmFeed.refresh() else onYtmSelected(false) }
    val lib = feed?.library
    val ytmRows = remember(lib) { YtmMapping.libraryRows(lib) }
    val onTab = { ytm: Boolean -> onYtmSelected(ytm); if (ytm) c.ytmFeed.refresh() }
    val importing by c.imports.state.collectAsState()
    if (!(signedIn && ytmSelected) && rows.isEmpty()) { LibraryEmptyScreen(onNew, ytmTab = signedIn, onTab = onTab, importing = importing.line); return }
    val from = now?.queue?.context
    val shownRows = remember(rows, from) { rows.markingPlaying(from) }
    LibraryScreen(
        shownRows, { id -> if (id == mixId) onMix("") else onOpen(id) }, onNew,
        ytmTab = signedIn,
        onMore = { id -> c.libraries.get(id)?.let { menus.list(ListMenuTarget.own(it)) } },
        onSort = { menus.libSort(LibSortTarget(order) { f -> c.updatePrefs { it.copy(librarySort = f.ordinal) } }) },
        ytmSelected = ytmSelected, onTab = onTab, ytmRows = remember(ytmRows, from) { ytmRows.markingPlaying(from) },
        onYtmOpen = { key ->
            val row = ytmRows.firstOrNull { it.id == key }
            when {
                key.startsWith(YtmMapping.PLAYLIST_PREFIX) -> key.removePrefix(YtmMapping.PLAYLIST_PREFIX).let { id -> row?.let { seeds.put(id, HeroSeed.list(it)) }; onYtmList(id) }
                key.startsWith(YtmMapping.ALBUM_PREFIX) -> key.removePrefix(YtmMapping.ALBUM_PREFIX).let { id -> row?.let { seeds.put(id, HeroSeed.album(it.name, it.cover, it.meta)) }; onAlbum(id) }
            }
        },
        onYtmMore = { key -> YtmMapping.entry(lib, key)?.let { e -> menus.list(ytmListMenu(c, e)) } },
        playing = now?.playing == true,
        meiroState = tabStates.libraryMeiro, ytmState = tabStates.libraryYtm, pull = pull,
        // The account's lists are not read yet: skeleton rows (a read that failed shows what it has, which is nothing).
        ytmLoading = signedIn && feed?.loaded == false && lib == null,
        importing = importing.line,
    )
}

/**
 * The list menu of a row of the YouTube Music tab: copy, download and link read the list's tracks first (a playlist
 * with the session, an album as its page). "N unknown" is the number of tracks the library names (0 when it names none).
 */
private fun ytmListMenu(c: AppContainer, e: com.muratkirazkaya.meiro.youtube.YtmListEntry): ListMenuTarget {
    val name = YtmMapping.listName(e.id, e.title)
    val cover = e.thumbnail.takeIf { it.startsWith("https://") }.orEmpty()
    return ListMenuTarget(
        null, ListMenuUi(null, own = false), name, cover, emptyList(),
        load = {
            if (e.album) {
                val d = BrowseMapping.album(e.id, c.browsePage(e.id))
                d.cover to d.listItems()
            } else {
                val l = YtmMapping.asList(e.id, c.ytmPlaylist(e.id))
                l.cover to l.items
            }
        },
    )
}

/**
 * The Daily mix page: the list [id] names (one of the server's Daily Mixes, or the phone's mix), or with no id the
 * stored mix (the list the settings name, else the one under the shared mix id), rebuilt when the lists or what plays
 * change. Rows play the mix from that track; play and shuffle play all of it. A server's mix is not the listener's:
 * its tracks offer no "Listeden çıkar".
 */
@Composable
private fun MixRoute(c: AppContainer, id: String, onBack: () -> Unit, onSnack: (String) -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val version by c.libraries.version.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    val now by PlaybackHost.core.collectAsState()
    val lib = remember(version, id) { if (id.isNotEmpty()) c.libraries.get(id) else HomeMapping.dailyMix(c.libraries.list(), c.engine.settings.dailyMixId) }
    // The mix is gone (no mix stored any more): back to where it was opened from.
    if (lib == null) { LaunchedEffect(Unit) { onBack() }; return }
    val server = lib.serverMade
    val playingKey = now?.item?.key
    val built = rememberBuilt(lib, linkVersion) {
        val t = ZonedDateTime.now()
        if (server) MixMapping.serverPage(lib, c.links, null) else MixMapping.page(lib, c.links, null, t.toLocalDate(), t.zone)
    }
    val ui = remember(built, playingKey) { built?.value?.let { u -> u.copy(rows = u.rows.markingNow(playingKey)) } }
    val pendingKind = remember(lib) { val t = ZonedDateTime.now(); if (server) MixMapping.serverKind(lib) else MixMapping.kind(lib, t.toLocalDate(), t.zone) }
    val name = if (server) lib.name else "Daily mix"
    val page = QueueContext.mix(lib.id, name)
    val here = now?.queue?.context?.matches(page) == true
    fun play(from: Int, items: List<com.muratkirazkaya.meiro.playback.QItem>, shuffled: Boolean = false) { if (items.isNotEmpty()) PlaybackHost.playQueue(ctx, items, from, page, shuffled) }
    // Until the page is built (a frame or two) the hero and skeleton rows are drawn.
    MixScreen(
        ui, playing = now?.playing == true, heroPlaying = here && now?.playing == true, pendingKind = pendingKind, pendingTitle = name,
        actions = DetailActions(
            onBack = onBack,
            onPlay = { heroPlay(ctx, here) { play(0, lib.items.map { it.toQItem() }) } },
            onShuffle = { play(0, lib.items.map { it.toQItem() }, shuffled = true) },
            onRow = { i -> lib.items.map { it.toQItem() }.let { q -> if (!openIfPlaying(q, i, page, openPlayer)) play(i, q) } },
            onMore = { i -> lib.items.getOrNull(i)?.let { menus.track(MenuTarget(it.toQItem(), listId = lib.id.takeUnless { server })) } },
            onLink = { i -> lib.items.getOrNull(i)?.let { menus.link(LinkTarget.song(it.toQItem())) } },
            onDownload = { onSnack(downloadAll(c, lib.items.map { it.toQItem() }, lib.name, lib.cover)) },
            onSettings = onSettings,
            // ⋮: copy, download, add to the queue. Share: the day's tracks as text, to any app.
            onListMenu = { menus.list(ListMenuTarget(null, ListMenuUi(null, own = false, mix = true, mixName = name), name, lib.cover, lib.items)) },
            onShare = { share(ctx, name, MixMapping.shareText(lib.items, name)) },
        ),
    )
}

@Composable
private fun SearchRoute(c: AppContainer, onAlbum: (String) -> Unit, onArtist: (String) -> Unit, onYtmList: (String) -> Unit, onOpenList: (String) -> Unit, state: LazyListState, focusSignal: Int) {
    val seeds = LocalHeroSeeds.current
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val ctl = c.search
    val s by ctl.state.collectAsState()
    val now by PlaybackHost.core.collectAsState()
    val listsVersion by c.libraries.version.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    val playingKey = now?.item?.key
    // "Kütüphanende": the own lists and tracks that match the search, read again when a list changes.
    val library = remember(s.submitted, listsVersion) { SearchMapping.libraryHits(s.submitted, c.libraries.list().own()) }
    val ui = remember(s, playingKey, listsVersion, linkVersion, library) {
        SearchMapping.toUi(s, { src, id -> c.links.song(src, id)?.state }, playingKey, { c.linker.artistState(it) }, library, c.links)
    }
    // The track rows in order each time they change: the proof that SoundCloud's rows only come after the rows shown.
    LaunchedEffect(ui.songs.map { it.key }) {
        if (ui.songs.isNotEmpty()) com.muratkirazkaya.meiro.applog.Log.i(AppContainer.SEARCH_TAG, "search: rows ${ui.songs.map { it.title.take(18) + (if (it.sc && !it.ytm) " [SC]" else "") }}")
    }
    SearchScreen(
        ui, playing = now?.playing == true, state = state, focusSignal = focusSignal,
        actions = SearchActions(
            onQuery = ctl::setField,
            onSubmit = { ctl.submit() },
            onClear = ctl::clear,
            onRecent = { ctl.submit(it) },
            onForget = ctl::forget,
            onClearRecent = ctl::clearRecent,
            onChip = ctl::selectChip,
            onProvider = ctl::toggleProvider,
            onSong = { i ->
                val items = SearchMapping.songs(ctl.state.value)
                val queue = with(SearchMapping) { items.map { it.toQItem() } }
                queue.getOrNull(i)?.let { c.noteSearchPick(s.submitted, it) }
                playRow(ctx, queue, i, QueueContext.search(s.submitted), openPlayer)
            },
            onSongMore = { i -> with(SearchMapping) { SearchMapping.songs(ctl.state.value).getOrNull(i)?.let { menus.track(MenuTarget(it.toQItem())) } } },
            onEnd = ctl::loadMore,
            onArtist = { i -> ui.artists.getOrNull(i)?.let { a -> seeds.put(a.key.removePrefix(SearchMapping.MB_ARTIST_PREFIX), HeroSeed.artist(a.name, a.cover, BrowseMapping.ARTIST_KIND)); onArtist(a.key) } },
            onAlbum = { i -> ui.albums.getOrNull(i)?.let { t -> seeds.put(t.key, HeroSeed.album(t)); onAlbum(t.key) } },
            onSongLink = { i -> with(SearchMapping) { SearchMapping.songs(ctl.state.value).getOrNull(i)?.let { menus.link(LinkTarget.song(it.toQItem())) } } },
            onArtistLink = { i -> ui.artists.getOrNull(i)?.let { menus.link(LinkTarget.artist(it.name)) } },
            onRetry = ctl::retryYtm,
            onSuggestion = { q -> ctl.submit(q) },
            onLibraryList = { i -> library.lists.getOrNull(i)?.let { onOpenList(it.id) } },
            onLibraryListMore = { i -> library.lists.getOrNull(i)?.let { menus.list(ListMenuTarget.own(it)) } },
            onLibrarySong = { i ->
                val items = library.songs.map { it.toQItem() }
                items.getOrNull(i)?.let { c.noteSearchPick(s.submitted, it) }
                playRow(ctx, items, i, QueueContext.search(s.submitted), openPlayer)
            },
            onLibrarySongMore = { i -> library.songs.getOrNull(i)?.let { menus.track(MenuTarget(it.toQItem())) } },
            onLibrarySongLink = { i -> library.songs.getOrNull(i)?.let { menus.link(LinkTarget.song(it.toQItem())) } },
            onList = { i -> ui.lists.getOrNull(i)?.let { l -> seeds.put(l.id, HeroSeed.list(l)); onYtmList(l.id) } },
            onListMore = { i -> ui.lists.getOrNull(i)?.let { l -> menus.list(ytmListMenu(c, com.muratkirazkaya.meiro.youtube.YtmListEntry(l.id, l.name, l.cover.url.orEmpty()))) } },
        ),
    )
}

@Composable
private fun PlaylistRoute(c: AppContainer, id: String, onBack: () -> Unit, onSnack: (String) -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val version by c.libraries.version.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    val now by PlaybackHost.core.collectAsState()
    val lib = remember(version, id) { c.libraries.get(id) }
    // The list is gone (deleted on another device, say): back to the lists.
    if (lib == null) { LaunchedEffect(Unit) { onBack() }; return }
    val playingKey = now?.item?.key
    val tools = rememberSaveable(id, saver = PlaylistToolsState.Saver) { PlaylistToolsState() }
    BackHandler(enabled = tools.searching) { tools.searching = false; tools.query = "" }
    // The search filters when the typing pauses; the rows are searched, ordered and mapped off the main thread, for no track
    // playing, and the playing row is marked afterwards. The page plays what it shows, in the order it shows it ([PlaylistBuilt.queue]).
    val searched = rememberDebounced(tools.query)
    val built = rememberBuilt(lib, searched, tools.sort, linkVersion) {
        val order = PlaylistView.order(lib.items, searched, tools.sort)
        val shown = order.map { lib.items[it] }
        PlaylistBuilt(lib.toPlaylistUi(c.links, null).let { u -> u.copy(rows = order.map { u.rows[it] }) }, shown, shown.map { it.toQItem() })
    }?.value
    // "Sırayı düzenle": the rows in the order being edited (the keys of [PlaylistToolsState.order]); Bitti saves it.
    val view = remember(built, tools.order) { built?.inOrder(tools.order) }
    val ui = remember(view, playingKey) { view?.ui?.let { u -> u.copy(rows = u.rows.markingNow(playingKey)) } }
    val shown = view?.items.orEmpty()
    val scope = rememberCoroutineScope()
    fun finishEdit() {
        val keys = tools.order
        tools.editing = false
        // The rows keep the new order until the write is in the list (they would flash the old one otherwise).
        scope.launch { if (keys != null) c.reorderList(id, keys); tools.order = null }
    }
    BackHandler(enabled = tools.editing) { finishEdit() }
    val page = QueueContext.playlist(id, lib.name)
    val here = now?.queue?.context?.matches(page) == true
    fun play(from: Int, items: List<com.muratkirazkaya.meiro.playback.QItem>, shuffled: Boolean = false) = PlaybackHost.playQueue(ctx, items, from, page, shuffled)
    fun queue() = view?.queue.orEmpty()
    PlaylistScreen(
        ui, playing = now?.playing == true, onBack = onBack, heroPlaying = here && now?.playing == true,
        onPlay = { heroPlay(ctx, here) { play(0, queue()) } },
        onShuffle = { play(0, queue(), shuffled = true) },
        onRow = { i -> queue().let { q -> if (!openIfPlaying(q, i, page, openPlayer)) play(i, q) } },
        onMore = { i -> shown.getOrNull(i)?.let { menus.track(MenuTarget(it.toQItem(), listId = lib.id)) } },
        onListMenu = { menus.list(ListMenuTarget.own(lib)) },
        onLink = { i -> shown.getOrNull(i)?.let { menus.link(LinkTarget.song(it.toQItem())) } },
        onDownload = { onSnack(downloadAll(c, lib.items.map { it.toQItem() }, lib.name, lib.cover)) },
        tools = tools.ui(share = false),
        toolActions = tools.actions(menus,
            onEdit = { if (tools.editing) finishEdit() else tools.startEditing(lib.items.map { it.key }) },
            onMove = { from, to -> tools.order = shown.map { it.key }.toMutableList().also { k -> if (from in k.indices && to in k.indices) k.add(to, k.removeAt(from)) } },
        ),
        seed = lib.heroSeed(),
    )
}

/** A playlist page as built off the main thread: what it shows, the tracks behind its rows and the queue they play. */
private class PlaylistBuilt(val ui: com.muratkirazkaya.meiro.ui.screens.PlaylistUi, val items: List<com.muratkirazkaya.meiro.data.Item>, val queue: List<com.muratkirazkaya.meiro.playback.QItem>) {
    /** The same page with its tracks in the order of [keys] (a track the keys lack follows the named ones); this page when [keys] is null. */
    fun inOrder(keys: List<String>?): PlaylistBuilt {
        if (keys == null) return this
        val named = keys.mapNotNull { k -> items.indexOfFirst { it.key == k }.takeIf { it >= 0 } }.distinct()
        val at = named + items.indices.filter { it !in named }
        return PlaylistBuilt(ui.copy(rows = at.map { ui.rows[it] }), at.map { items[it] }, at.map { queue[it] })
    }
}

/** The home page as built off the main thread, and whether there is nothing at all behind it (no list and no play). */
private class HomeBuilt(val data: HomeData, val empty: Boolean)

/**
 * M6h: a playlist page's search and order, held while the page is open (the desktop opens every playlist page
 * unfiltered, with its search closed and in the list's own order). Back closes an open search first.
 */
internal class PlaylistToolsState {
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")
    var sort by mutableStateOf(PlSort())
    /** "Sırayı düzenle" is open, and the keys of the list's tracks in the order being made (null when it is not). */
    var editing by mutableStateOf(false)
    var order by mutableStateOf<List<String>?>(null)

    /** The edit opens on the list's own order (a search or a sort would hide what a move means). */
    fun startEditing(keys: List<String>) { searching = false; query = ""; sort = PlSort(); order = keys; editing = true }

    companion object {
        /** The page's search and order survive the activity being recreated (a theme change) and the process being killed. */
        val Saver = androidx.compose.runtime.saveable.Saver<PlaylistToolsState, List<Any>>(
            save = { listOf(it.searching, it.query, it.sort.field.name, it.sort.desc, it.editing, ArrayList(it.order.orEmpty()), it.order != null) },
            restore = { v ->
                PlaylistToolsState().also {
                    it.searching = v[0] as Boolean; it.query = v[1] as String
                    it.sort = PlSort(PlSortField.entries.firstOrNull { f -> f.name == v[2] } ?: PlSortField.Original, v[3] as Boolean)
                    it.editing = v.getOrNull(4) as? Boolean ?: false
                    @Suppress("UNCHECKED_CAST") if (v.getOrNull(6) == true) it.order = (v[5] as List<String>)
                }
            },
        )
    }

    fun ui(share: Boolean, canEdit: Boolean = true) = com.muratkirazkaya.meiro.ui.screens.PlaylistTools(searching, query, sort.label, share, editing, canEdit)

    fun actions(menus: MenuOpeners, onShare: () -> Unit = {}, onEdit: () -> Unit = {}, onMove: (Int, Int) -> Unit = { _, _ -> }) = com.muratkirazkaya.meiro.ui.screens.PlaylistToolActions(
        onSearch = { if (!editing) { searching = !searching; query = "" } },
        onQuery = { query = it },
        onSort = { menus.sort(SortTarget(sort) { f -> sort = sort.choose(f) }) },
        onShare = onShare,
        onEdit = onEdit,
        onMove = onMove,
    )
}

/**
 * M6g: a playlist of the YouTube Music account (the mock's `open-playlist` from the YouTube Music tab or Home's
 * "Beğenilenler"), read with the session and shown on the playlist screen with the YouTube Music logo. Rows play the
 * list from that track; ⋮ opens the list menu as an album's (copy, download, link; no rename or delete).
 */
@Composable
private fun YtmListRoute(c: AppContainer, id: String, onBack: () -> Unit, onSnack: (String) -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val seed = LocalHeroSeeds.current[id]
    val now by PlaybackHost.core.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    var retry by remember { mutableStateOf(0) }
    // The first page of tracks shows at once and the next pages are added to it as they are read (`more` while they are on their way).
    val loaded by produceState<YtmListLoad?>(null, id, retry) {
        value = null
        try {
            c.ytmPlaylistPages(id).collect { page -> value = YtmListLoad(YtmMapping.asList(id, page, seed?.title.orEmpty()), null, more = true) }
            value = value?.copy(more = false)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.muratkirazkaya.meiro.applog.Log.i(AppContainer.TAG, "ytm list: read failed (${e.javaClass.simpleName})")
            val have = value
            // A page of tracks that failed after the first ones came leaves those on the screen.
            value = if (have?.lib != null && have.lib.items.isNotEmpty()) have.copy(more = false) else YtmListLoad(null, DetailErrors.of(e, com.muratkirazkaya.meiro.downloads.Online.state.value), false)
        }
    }
    RetryWhenBackOnline(loaded?.failure, "ytm list") { retry++ }
    val lib = loaded?.lib
    val playingKey = now?.item?.key
    val tools = rememberSaveable(id, saver = PlaylistToolsState.Saver) { PlaylistToolsState() }
    BackHandler(enabled = tools.searching) { tools.searching = false; tools.query = "" }
    val searched = rememberDebounced(tools.query)
    val built = rememberBuilt(lib, searched, tools.sort, linkVersion) {
        lib?.let { l ->
            val order = PlaylistView.order(l.items, searched, tools.sort)
            val shown = order.map { l.items[it] }
            PlaylistBuilt(YtmMapping.playlistUi(l, c.links, null).let { u -> u.copy(rows = order.map { u.rows[it] }) }, shown, shown.map { it.toQItem() })
        }
    }?.value
    val ui = remember(built, playingKey) { built?.ui?.let { u -> u.copy(rows = u.rows.markingNow(playingKey)) } }
    val shown = built?.items.orEmpty()
    fun queue() = built?.queue.orEmpty()
    val page = QueueContext.ytmList(id, lib?.name.orEmpty())
    val here = now?.queue?.context?.matches(page) == true
    fun play(from: Int, items: List<com.muratkirazkaya.meiro.playback.QItem>, shuffled: Boolean = false) { if (items.isNotEmpty()) PlaybackHost.playQueue(ctx, items, from, page, shuffled) }
    PlaylistScreen(
        ui, playing = now?.playing == true, onBack = onBack, heroPlaying = here && now?.playing == true,
        onPlay = { heroPlay(ctx, here) { play(0, queue()) } },
        onShuffle = { play(0, queue(), shuffled = true) },
        onRow = { i -> queue().let { q -> if (!openIfPlaying(q, i, page, openPlayer)) play(i, q) } },
        onMore = { i -> shown.getOrNull(i)?.let { menus.track(MenuTarget(it.toQItem())) } },
        onListMenu = {
            lib?.let { l -> menus.list(ListMenuTarget(null, ListMenuUi(l.items.count { c.linker.stateOf(it.toQItem()).let { s -> s != LinkState.MATCHED && s != LinkState.OTHER } }, own = false), l.name, l.cover, l.items)) }
        },
        onLink = { i -> shown.getOrNull(i)?.let { menus.link(LinkTarget.song(it.toQItem())) } },
        onDownload = { lib?.let { l -> onSnack(downloadAll(c, l.items.map { it.toQItem() }, l.name, l.cover)) } },
        error = loaded?.failure?.body,
        errorTitle = loaded?.failure?.title ?: "YouTube Music cevap vermedi",
        errorOffline = loaded?.failure?.offline == true,
        seed = seed, loadingMore = loaded?.more == true,
        onRetry = { retry++ },
        tools = tools.ui(share = lib != null, canEdit = false),
        // M6h: the desktop's "Copy link" (`BrowseURL` of the list's page), through Android's share sheet.
        toolActions = tools.actions(menus, onShare = { lib?.let { l -> share(ctx, l.name, browseUrl(if (id.startsWith("VL")) id else "VL$id")) } }),
    )
}

/** A YouTube Music list as it is read: the tracks so far ([more]: more pages are on their way), or why it could not be read. */
private data class YtmListLoad(val lib: com.muratkirazkaya.meiro.data.Library?, val failure: com.muratkirazkaya.meiro.ui.screens.DetailFailure?, val more: Boolean)

/**
 * A page that could not be read while the phone was offline reads itself again as the network comes back ([onRetry]); a
 * failure with the network up waits for "Tekrar dene".
 */
@Composable
private fun RetryWhenBackOnline(failure: com.muratkirazkaya.meiro.ui.screens.DetailFailure?, what: String, onRetry: () -> Unit) {
    val online by com.muratkirazkaya.meiro.downloads.Online.state.collectAsState()
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(failure, online) {
        if (failure == null) { waiting = false; return@LaunchedEffect }
        if (failure.offline || !online) waiting = true
        if (waiting && online) {
            waiting = false
            com.muratkirazkaya.meiro.applog.Log.i(AppContainer.TAG, "$what: the network is back, reading the page again")
            onRetry()
        }
    }
}

/** A browse page as it loads: null while it loads, then the page or why it could not be read. */
private class Loaded(val page: BrowsePage? = null, val failure: com.muratkirazkaya.meiro.ui.screens.DetailFailure? = null)

@Composable
private fun rememberBrowsePage(c: AppContainer, id: String, retry: Int): Loaded? {
    val loaded by produceState<Loaded?>(null, id, retry) {
        value = null
        value = try {
            Loaded(c.browsePage(id))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.muratkirazkaya.meiro.applog.Log.i(AppContainer.TAG, "browse: $id failed: ${e.javaClass.simpleName}")
            Loaded(failure = DetailErrors.of(e, com.muratkirazkaya.meiro.downloads.Online.state.value))
        }
    }
    return loaded
}

/**
 * An album page (`browse` `MPR...`): rows play the album from that track, play and shuffle play all of it, and the copy
 * button makes a Meiro list of it with the mock's snack.
 */
@Composable
private fun AlbumRoute(c: AppContainer, id: String, onBack: () -> Unit, onSnack: (String) -> Unit, onArtist: (String) -> Unit, onSnackOpen: (String, String) -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val seed = LocalHeroSeeds.current[id]
    val scope = rememberCoroutineScope()
    val now by PlaybackHost.core.collectAsState()
    val version by c.libraries.version.collectAsState()
    var retry by remember { mutableStateOf(0) }
    val loaded = rememberBrowsePage(c, id, retry)
    RetryWhenBackOnline(loaded?.failure, "album") { retry++ }
    val linkVersion by c.linker.version.collectAsState()
    val playingKey = now?.item?.key
    // Mapped off the main thread for no track playing; the playing row is marked afterwards.
    val data = rememberBuilt(loaded, version, linkVersion) {
        loaded?.page?.let { BrowseMapping.album(id, it, { src, key -> c.links.song(src, key)?.state }, null) }
    }?.value
    val shownUi = remember(data, playingKey) { data?.ui?.let { u -> u.copy(rows = u.rows.markingNow(playingKey)) } }
    val page = QueueContext.album(id, data?.ui?.title.orEmpty())
    val here = now?.queue?.context?.matches(page) == true
    fun play(from: Int, items: List<com.muratkirazkaya.meiro.playback.QItem>, shuffled: Boolean = false) = PlaybackHost.playQueue(ctx, items, from, page, shuffled)
    AlbumScreen(
        shownUi, playing = now?.playing == true, heroPlaying = here && now?.playing == true,
        actions = DetailActions(
            onBack = onBack,
            onPlay = { data?.let { if (it.tracks.isNotEmpty()) heroPlay(ctx, here) { play(0, it.queue) } } },
            onShuffle = { data?.let { if (it.tracks.isNotEmpty()) play(0, it.queue, shuffled = true) } },
            onRow = { i -> data?.let { if (!openIfPlaying(it.queue, i, page, openPlayer)) play(i, it.queue) } },
            onCopy = {
                data?.let { d ->
                    if (d.tracks.isNotEmpty()) scope.launch {
                        val (listId, _) = c.copyAsList(d.ui.title, d.cover, d.listItems())
                        onSnackOpen("\u201C${d.ui.title}\u201D Meiro listesi olarak kopyalandı", listId)
                    }
                }
            },
            onRetry = { retry++ },
            onBy = { data?.ui?.artistId?.takeIf { it.isNotEmpty() }?.let(onArtist) },
            onMore = { i -> data?.let { d -> d.queue.getOrNull(i)?.let { menus.track(MenuTarget(it, albumArt = d.cover)) } } },
            onLink = { i -> data?.queue?.getOrNull(i)?.let { menus.link(LinkTarget.song(it)) } },
            onListMenu = {
                data?.let { d -> menus.list(ListMenuTarget(null, ListMenuUi(d.queue.count { c.linker.stateOf(it).let { s -> s != LinkState.MATCHED && s != LinkState.OTHER } }, own = false), d.ui.title, d.cover, d.listItems())) }
            },
            // An album's songs carry no cover of their own: the album's is what they are kept with (`pageArt`).
            onDownload = { data?.let { d -> onSnack(downloadAll(c, d.queue.map { q -> if (q.thumbnail.isEmpty()) q.copy(thumbnail = d.cover) else q }, d.ui.title, d.cover)) } },
            // M6h: the desktop's "Copy link" (`BrowseURL`), through Android's share sheet as the track menu's share.
            onShare = { data?.let { d -> share(ctx, d.ui.title, browseUrl(id)) } },
        ),
        error = loaded?.failure?.body, errorTitle = loaded?.failure?.title ?: "YouTube Music cevap vermedi", errorOffline = loaded?.failure?.offline == true,
        seed = seed,
    )
}

/** An artist page (`browse` `UC...`): its popular tracks play, its album tiles open the album, similar artists open theirs. */
@Composable
private fun ArtistRoute(c: AppContainer, id: String, onBack: () -> Unit, onAlbum: (String) -> Unit, onArtist: (String) -> Unit, onYtmList: (String) -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val seeds = LocalHeroSeeds.current
    val now by PlaybackHost.core.collectAsState()
    val version by c.libraries.version.collectAsState()
    var retry by remember { mutableStateOf(0) }
    val loaded = rememberBrowsePage(c, id, retry)
    RetryWhenBackOnline(loaded?.failure, "artist") { retry++ }
    val linkVersion by c.linker.version.collectAsState()
    val playingKey = now?.item?.key
    val data = rememberBuilt(loaded, version, linkVersion) {
        loaded?.page?.let { BrowseMapping.artist(id, it, { src, key -> c.links.song(src, key)?.state }, null) }
    }?.value
    val shownUi = remember(data, playingKey) { data?.ui?.let { u -> u.copy(popular = u.popular.markingNow(playingKey)) } }
    val page = QueueContext.artist(id, data?.ui?.name.orEmpty())
    val here = now?.queue?.context?.matches(page) == true
    fun play(from: Int, items: List<com.muratkirazkaya.meiro.playback.QItem>, shuffled: Boolean = false) = PlaybackHost.playQueue(ctx, items, from, page, shuffled)
    ArtistScreen(
        shownUi, playing = now?.playing == true, heroPlaying = here && now?.playing == true,
        actions = DetailActions(
            onBack = onBack,
            onPlay = { data?.let { if (it.tracks.isNotEmpty()) heroPlay(ctx, here) { play(0, it.queue) } } },
            onShuffle = { data?.let { if (it.tracks.isNotEmpty()) play(0, it.queue, shuffled = true) } },
            onRow = { i -> data?.let { if (!openIfPlaying(it.queue, i, page, openPlayer)) play(i, it.queue) } },
            onAlbum = { i -> data?.albumIds?.getOrNull(i)?.let { aid -> data.ui.albums.getOrNull(i)?.let { t -> seeds.put(aid, HeroSeed.album(t)) }; onAlbum(aid) } },
            onSingle = { i -> data?.singleIds?.getOrNull(i)?.let { aid -> data.ui.singles.getOrNull(i)?.let { t -> seeds.put(aid, HeroSeed.album(t)) }; onAlbum(aid) } },
            onArtist = { i -> data?.artistIds?.getOrNull(i)?.let { aid -> data.ui.similar.getOrNull(i)?.let { t -> seeds.put(aid, HeroSeed.artist(t.title, t.cover, BrowseMapping.ARTIST_KIND)) }; onArtist(aid) } },
            // "Tümü" of "Popüler": the playlist of all the artist's popular songs, on the list page.
            onAll = { data?.allSongsId?.takeIf { it.isNotEmpty() }?.let { lid -> seeds.put(lid.removePrefix("VL"), HeroSeed("${data.ui.name} · Popüler", data.ui.cover, "YouTube Music listesi")); onYtmList(lid.removePrefix("VL")) } },
            onRetry = { retry++ },
            onMore = { i -> data?.queue?.getOrNull(i)?.let { menus.track(MenuTarget(it)) } },
            onLink = { i -> data?.queue?.getOrNull(i)?.let { menus.link(LinkTarget.song(it)) } },
            onArtistLink = { data?.ui?.name?.takeIf { it.isNotBlank() }?.let { menus.link(LinkTarget.artist(it)) } },
        ),
        error = loaded?.failure?.body, errorTitle = loaded?.failure?.title ?: "YouTube Music cevap vermedi", errorOffline = loaded?.failure?.offline == true,
        seed = seeds[id],
    )
}

/**
 * M6d, a MusicBrainz artist page (`mbArtistPage`): the top recordings as they load and light up, a playable one plays
 * the artist's playable recordings from it (the desktop's `playFrom`), one with nothing to play does nothing; play and
 * shuffle play the playable ones; a similar artist opens its own page; "Bağı değiştir" opens the artist's link sheet.
 */
@Composable
private fun MbArtistRoute(c: AppContainer, mbid: String, onBack: () -> Unit, onArtist: (String) -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val now by PlaybackHost.core.collectAsState()
    val version by c.libraries.version.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    var retry by remember { mutableStateOf(0) }
    val page by produceState<com.muratkirazkaya.meiro.musicbrainz.Artists.Page?>(null, mbid, retry) {
        c.mbArtistPage(mbid).collect { value = it }
    }
    val playingKey = now?.item?.key
    val p = page
    val mbFailure = remember(p) { p?.error?.takeIf { it.isNotEmpty() }?.let { DetailErrors.of(null, com.muratkirazkaya.meiro.downloads.Online.state.value, "MusicBrainz") } }
    RetryWhenBackOnline(mbFailure, "mb artist") { retry++ }
    val data = remember(p, playingKey, version, linkVersion) {
        p?.takeIf { !it.loading && it.error.isEmpty() }?.let { MbArtistMapping.page(it, c.mbArtistName(mbid), { src, key -> c.links.song(src, key)?.state }, playingKey) }
    }
    val pageCtx = QueueContext.mbArtist(mbid, data?.ui?.name.orEmpty())
    val here = now?.queue?.context?.matches(pageCtx) == true
    fun play(from: Int, items: List<com.muratkirazkaya.meiro.playback.QItem>, shuffled: Boolean = false) { if (items.isNotEmpty()) PlaybackHost.playQueue(ctx, items, from, pageCtx, shuffled) }
    ArtistScreen(
        data?.ui, playing = now?.playing == true, heroPlaying = here && now?.playing == true,
        actions = DetailActions(
            onBack = onBack,
            onPlay = { data?.let { heroPlay(ctx, here) { play(0, it.queue) } } },
            onShuffle = { data?.let { play(0, it.queue, shuffled = true) } },
            onRow = { i -> data?.let { d -> d.queueIndex(i).takeIf { it >= 0 }?.let { q -> if (!openIfPlaying(d.queue, q, pageCtx, openPlayer)) play(q, d.queue) } } },
            onArtist = { i -> data?.similarIds?.getOrNull(i)?.let(onArtist) },
            onRetry = { retry++ },
            onMore = { i -> data?.let { d -> d.queue.getOrNull(d.queueIndex(i))?.let { menus.track(MenuTarget(it)) } } },
            onLink = { i -> data?.let { d -> d.queue.getOrNull(d.queueIndex(i))?.let { menus.link(LinkTarget.song(it)) } } },
            onArtistLink = { data?.ui?.name?.takeIf { it.isNotBlank() }?.let { menus.link(LinkTarget.artist(it)) } },
        ),
        error = mbFailure?.body,
        errorTitle = mbFailure?.title ?: "MusicBrainz cevap vermedi",
        errorOffline = mbFailure?.offline == true,
        seed = LocalHeroSeeds.current[mbid],
    )
}

/**
 * The full player over the shell, and its queue sheet on tab [sheetTab] (null: closed): what plays, the seek bar, the
 * controls (shuffle and repeat change the queue's behaviour), the source buttons (a switch plays on from the other
 * provider at the same place, and the lists holding the track follow it), the up-next list, the lyrics (loaded when the
 * tab shows, again for each new track while it shows) and the related tracks (a tap plays the related list from that
 * track). The status bar turns light over its dark background.
 */
@Composable
private fun PlayerRoute(
    c: AppContainer, p0: com.muratkirazkaya.meiro.playback.PlayerUi, bars: SystemBars, sheetTab: com.muratkirazkaya.meiro.ui.screens.PlayerTab?,
    onSheet: (com.muratkirazkaya.meiro.ui.screens.PlayerTab?) -> Unit,
    onClose: () -> Unit, onSnack: (String) -> Unit, onSnackUndo: (String, SnackUndo?) -> Unit,
    /** The swipe up that raises the lyrics, the pages the title, the artist and the context line open, and what opens a context. */
    pull: SheetPull, nav: MenuNav, onContext: (QueueContext) -> Unit,
    /** The cover's colours behind the player, read by the shell for the track that plays. */
    backdrop: androidx.compose.runtime.State<androidx.compose.ui.graphics.Brush>,
    /** On the screen (or on its way): false while the player waits composed off the screen, when it follows neither the clock nor the account. */
    live: Boolean = true,
    /** A menu is over the player (its sheets are the player's own): a screen reader does not read the player under it. */
    menuOpen: Boolean = false,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val menus = LocalMenus.current
    com.muratkirazkaya.meiro.ui.components.RecompositionProbe("player.route")
    val version by c.libraries.version.collectAsState()
    // The clock (every 250 ms) is handed down as a State and read by the seek bar, its time labels and the lyrics alone: this
    // function, the player screen and the queue are not recomposed for it. [p0] is the player's state with the position zeroed.
    val position = PlaybackHost.position.collectAsState()
    val clock = if (live) position else remember { androidx.compose.runtime.mutableLongStateOf(0L) as androidx.compose.runtime.State<Long> }
    val p = p0
    val linkVersion by c.linker.version.collectAsState()
    // The links of the rows: one map per version of the lists and the links, read on the first lookup.
    val linkIndex = remember(version, linkVersion) { LinkIndex({ c.libraries.list() }) { src, key -> c.links.song(src, key)?.state } }
    val linkOf: (String, String) -> String? = remember(linkIndex) { linkIndex::state }
    // M6h: the heart is the account's YouTube Music like of the track's video; signed out it stays empty and does nothing.
    val likes by c.ytmLikes.state.collectAsState()
    val ytmSession by c.ytmAccount.session.collectAsState()
    val videoId = p.item.refFor(com.muratkirazkaya.meiro.data.Source.YTM)
    LaunchedEffect(videoId, ytmSession, live) { if (live) c.ytmLikes.learn(videoId) }
    val liked = videoId != null && likes[videoId] == com.muratkirazkaya.meiro.youtube.LikeStatus.Liked
    val ui = remember(p, linkIndex, liked) { NowPlayingMapping.player(p, linkOf(p.item.provider(), p.item.key), null, liked = liked) }
    com.muratkirazkaya.meiro.ui.screens.NowPlayingScreen(
        ui, bars,
        backdrop = backdrop, clock = clock, covered = sheetTab != null || menuOpen,
        actions = com.muratkirazkaya.meiro.ui.screens.NowPlayingActions(
            onClose = onClose,
            onSeek = { PlaybackHost.seekTo(ctx, it) },
            onToggle = { PlaybackHost.togglePlay(ctx) },
            onPrev = { PlaybackHost.previous(ctx) },
            onNext = { PlaybackHost.next(ctx) },
            onShuffle = { PlaybackHost.setShuffle(ctx, !p.shuffle) },
            onRepeat = { PlaybackHost.cycleRepeat(ctx) },
            onSource = { prov ->
                val src = if (prov == com.muratkirazkaya.meiro.ui.components.Provider.Sc) com.muratkirazkaya.meiro.data.Source.SOUNDCLOUD else com.muratkirazkaya.meiro.data.Source.YTM
                val name = if (src == com.muratkirazkaya.meiro.data.Source.SOUNDCLOUD) "SoundCloud" else "YouTube Music"
                when {
                    src == p.item.provider() -> {}
                    p.item.refFor(src) == null -> onSnack("$name'da bu şarkı bulunamadı")
                    else -> PlaybackHost.switchSource(ctx, src) { old -> scope.launch { c.switchListSource(old, src) } }
                }
            },
            onTab = { onSheet(it) },
            onMore = { menus.track(MenuTarget(p.item)) },
            onLink = { menus.link(LinkTarget.song(p.item)) },
            // The line over the cover, the title and the artist are links: the list the queue plays from, the album, the artist.
            onContext = { p.queue.context.takeIf { it.opensPage }?.let { q -> onClose(); onContext(q) } },
            onTitle = {
                if (p.item.albumId.isNotEmpty() || p.item.album.isNotBlank()) scope.launch {
                    val id = TrackMenuMapping.albumPage(p.item) { al, ar -> c.findAlbum(al, ar) }
                    if (id == null) onSnack("Albüm bulunamadı") else { nav.closePlayer(); nav.openAlbum(id) }
                }
            },
            onArtist = {
                if (p.item.artistId.isNotEmpty() || p.item.artist.isNotBlank()) scope.launch {
                    val id = TrackMenuMapping.artistPage(p.item) { c.findArtist(it) }
                    if (id == null) onSnack("Sanatçı bulunamadı") else { nav.closePlayer(); nav.openArtist(id) }
                }
            },
            onLike = { likeTrack(c, videoId, p.item.title, onSnackUndo, nav.openYtmLogin) },
        ),
    )
    SheetPresence(sheetTab, pull, com.muratkirazkaya.meiro.ui.screens.PlayerTab.Lyrics) { shownTab ->
        val tabs = c.trackTabs
        val key = p.item.key
        // The tab's load starts when it shows and again when the track changes under it (`loadPanel`).
        LaunchedEffect(shownTab, key) {
            when (shownTab) {
                com.muratkirazkaya.meiro.ui.screens.PlayerTab.Lyrics -> tabs.loadLyrics(p.item, p.durationMs)
                com.muratkirazkaya.meiro.ui.screens.PlayerTab.Related -> tabs.loadRelated(p.item)
                else -> {}
            }
        }
        val lyricsState by tabs.lyrics.collectAsState()
        val relatedState by tabs.related.collectAsState()
        val static by c.staticLyrics.collectAsState()
        val lyrics = remember(key, lyricsState, static) { NowPlayingMapping.lyrics(key, lyricsState, static) }
        val (related, relatedQueue) = remember(key, relatedState, version, linkVersion) { NowPlayingMapping.related(key, relatedState, key, linkOf) }
        val upNext = remember(p, linkIndex) { NowPlayingMapping.upNext(p, linkOf) }
        com.muratkirazkaya.meiro.ui.screens.UpNextSheet(
            upNext, p.playing, bars,
            com.muratkirazkaya.meiro.ui.screens.UpNextActions(
                onClose = { onSheet(null) },
                onAutoPlay = { PlaybackHost.setAutoPlay(ctx, it) },
                // "Temizle" (the mock's `snack-keep`): the sheet stays, the snack offers to put the tracks back.
                onClear = {
                    PlaybackHost.clearUpcoming(ctx) { cleared ->
                        if (cleared != null) onSnackUndo("Kuyruk temizlendi", SnackUndo({ PlaybackHost.restoreUpcoming(ctx, cleared) }))
                    }
                },
                onRow = { PlaybackHost.playFromQueue(ctx, it) },
                onMove = { from, to -> PlaybackHost.moveQueueItem(ctx, from, to) },
                onTab = { onSheet(it) },
                onLyricsSynced = { c.saveStaticLyrics(!it) },
                onLyricSeek = { PlaybackHost.seekTo(ctx, it) },
                // The desktop's related rows (`directQueue`, source "Related"): the related list becomes the queue from
                // that track. The playing track's row does nothing (the player is already open).
                onRelated = { i -> if (relatedQueue.getOrNull(i)?.key != key) PlaybackHost.playQueue(ctx, relatedQueue, i, QueueContext.related()) },
                // A queue row's menu offers "Kuyruktan çıkar" (not for the track playing).
                onRowMore = { i -> p.queue.items.getOrNull(i)?.let { menus.track(MenuTarget(it, queueIndex = if (i > p.queue.index) i else -1)) } },
                onRemove = { i ->
                    p.queue.items.getOrNull(i)?.let { item ->
                        PlaybackHost.removeQueueItem(ctx, i, item.queueKey()) { r ->
                            if (r != null) onSnackUndo("Kuyruktan çıkarıldı", SnackUndo({ PlaybackHost.restoreQueueItem(ctx, r) }))
                        }
                    }
                },
                onRelatedMore = { i -> relatedQueue.getOrNull(i)?.let { menus.track(MenuTarget(it)) } },
                onRowLink = { i -> p.queue.items.getOrNull(i)?.let { menus.link(LinkTarget.song(it)) } },
                onRelatedLink = { i -> relatedQueue.getOrNull(i)?.let { menus.link(LinkTarget.song(it)) } },
            ),
            tab = shownTab, lyrics = lyrics, related = related, clock = clock,
        )
    }
}

/**
 * "Dinleme geçmişi": rebuilt when the history, the lists, the links or what plays change, and every half minute (the day
 * headings follow the clock). A row plays that one track (the desktop's `historyPlay`), ⋮ opens the track menu, the link
 * button the link sheet; ⋮ in the top bar opens the history menu.
 */
@Composable
private fun HistoryRoute(c: AppContainer, signedIn: Boolean, onBack: () -> Unit, onMenu: () -> Unit) {
    val ctx = LocalContext.current
    val menus = LocalMenus.current
    val openPlayer = LocalOpenPlayer.current
    val historyVersion by c.historyVersion.collectAsState()
    val version by c.libraries.version.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    val now by PlaybackHost.core.collectAsState()
    var filter by rememberSaveable { mutableStateOf(HistoryMapping.ALL) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = searching) { searching = false; query = "" }
    var clock by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); clock = ZonedDateTime.now() } }
    val playingKey = now?.item?.key
    // Off the main thread; the search filters when the typing pauses. The field shows what is typed at once ([HistoryUi.query]
    // and `searching` are the immediate ones). The play in progress is part of a row's note, so a new track maps the page again.
    val searched = rememberDebounced(query)
    val built = rememberBuilt(historyVersion, version, linkVersion, playingKey, filter, searched, clock.toLocalDate(), signedIn) {
        HistoryMapping.build(c.engine.history(), filter, searched, false, ZonedDateTime.now(), c.engine.deviceName, c.libraries.list(), c.links, playingKey, signedIn)
    }?.value
    val ui = remember(built, query, searching) { built?.copy(query = query, searching = searching) }
    // A device chip whose device has no plays left (after clearing) falls back to every play.
    if (built != null && built.chips.none { it.key == filter }) filter = HistoryMapping.ALL
    val plays = remember(built) { built?.lines?.filterIsInstance<HistoryLine.Play>()?.map { it.item }.orEmpty() }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    com.muratkirazkaya.meiro.ui.screens.HistoryScreen(
        ui, playing = now?.playing == true,
        actions = com.muratkirazkaya.meiro.ui.screens.HistoryActions(
            onBack = onBack,
            onSearch = { searching = !searching; query = "" },
            onQuery = { query = it },
            onMenu = onMenu,
            onChip = { if (it != filter) { filter = it; scope.launch { state.scrollToItem(0) } } },
            onRow = { i -> plays.getOrNull(i)?.let { playRow(ctx, listOf(it), 0, QueueContext.history(), openPlayer) } },
            onMore = { i -> plays.getOrNull(i)?.let { menus.track(MenuTarget(it)) } },
            onLink = { i -> plays.getOrNull(i)?.let { menus.link(LinkTarget.song(it)) } },
        ),
        state = state,
    )
}

/**
 * "Özet": the month or the year, from the server signed in (every device) and from this device's history otherwise or
 * when the server cannot be reached. The local numbers show at once and the server's replace them when they come.
 */
@Composable
private fun StatsRoute(c: AppContainer, signedIn: Boolean, onBack: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(StatsPeriod.Month) }
    val historyVersion by c.historyVersion.collectAsState()
    val now = remember(period) { ZonedDateTime.now() }
    val history = remember(historyVersion) { c.engine.history() }
    val local = remember(history, period) { StatsMapping.local(history, period, now) }
    // A new period shows its own local numbers at once, not the last period's server numbers until the server answers.
    val shownPeriod = remember { arrayOfNulls<StatsPeriod>(1) }
    val summary by produceState(local, period, historyVersion) {
        if (shownPeriod[0] != period) { shownPeriod[0] = period; value = local }
        value = c.stats(period, now).first
    }
    val ui = remember(summary, history, period) {
        StatsMapping.ui(summary, StatsMapping.newArtists(history, period, now), period, now, signedIn, StatsMapping.coverIndex(history))
    }
    com.muratkirazkaya.meiro.ui.screens.StatsScreen(ui, com.muratkirazkaya.meiro.ui.screens.StatsActions(onBack = onBack, onPeriod = { period = it }))
}

/**
 * "Ayarlar": each row reads the setting or the store it shows (sizes again every few seconds) and changes it. The rows
 * whose feature the phone does not have (YouTube Music sign-in, Last.fm, the wallpaper colour and the swatches,
 * loudness, the source order, the quality on mobile data) show the mock's text and do nothing.
 */
@Composable
private fun SettingsRoute(
    c: AppContainer, email: String, signedIn: Boolean, onBack: () -> Unit, onHistory: () -> Unit, onExit: () -> Unit, onSnack: (String) -> Unit,
    onAskSignOut: (String) -> Unit,
    onYtmLogin: () -> Unit,
    onFeedback: () -> Unit,
    onEqualizer: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ytmSession by c.ytmAccount.session.collectAsState()
    val prefs by c.prefs.collectAsState()
    val mixBusy by c.mixBusy.collectAsState()
    val historyVersion by c.historyVersion.collectAsState()
    val libsVersion by c.libraries.version.collectAsState()
    val ytv by c.ytCache.version.collectAsState()
    val scv by c.scCache.version.collectAsState()
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(5_000); tick++ } }
    var explore by remember(prefs.explore) { mutableStateOf(prefs.explore / 100f) }
    var ytdlp by remember { mutableStateOf("") }
    var ytdlpBusy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ytdlp = c.ytdlpVersion().orEmpty() }
    val dlVersion by c.downloads.version.collectAsState()
    val dlUsage by produceState(0L to 0, dlVersion, tick) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.downloads.usage() } }
    val mixv by c.mixStore.version.collectAsState()
    val mixesKept by c.mixKeeper.state.collectAsState()
    val mixBytes by produceState(0L, mixv) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.mixStore.usage() } }
    val sizes by produceState(Triple("", "", "") to "", ytv, scv, tick) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val limit = com.muratkirazkaya.meiro.downloads.AudioCache.DEFAULT_LIMIT_BYTES
            val (covers, coverCount) = c.coverCacheUsage()
            Triple(
                "${com.muratkirazkaya.meiro.ui.components.sizeText(c.ytCache.usage())} / ${com.muratkirazkaya.meiro.ui.components.sizeText(limit)} · ${StatsMapping.number(c.ytCache.count())} şarkı",
                "${com.muratkirazkaya.meiro.ui.components.sizeText(c.scCache.usage())} / ${com.muratkirazkaya.meiro.ui.components.sizeText(limit)} · ${StatsMapping.number(c.scCache.count())} şarkı",
                "${com.muratkirazkaya.meiro.ui.components.sizeText(covers)} · ${StatsMapping.number(coverCount)} kapak",
            ) to "sanatçı 30 gün, şarkı 1 gün · ${com.muratkirazkaya.meiro.ui.components.sizeText(c.mbCacheUsage())}"
        }
    }
    val ui = remember(prefs, mixBusy, historyVersion, libsVersion, sizes, dlUsage, tick, explore, ytdlp, ytdlpBusy, email, signedIn, ytmSession) {
        val (ytmSub, ytmButton) = AccountMapping.ytmLine(ytmSession)
        val mix = HomeMapping.dailyMix(c.libraries.list(), c.engine.settings.dailyMixId)
        val history = c.engine.history()
        com.muratkirazkaya.meiro.ui.screens.SettingsUi(
            accountSub = AccountMapping.settingsLine(c, email, signedIn),
            accountButton = if (signedIn) "Çıkış" else "Giriş",
            server = AppContainer.displayServer(c.engine.settings.syncUrl),
            ytmSub = ytmSub, ytmButton = ytmButton,
            theme = prefs.theme, coverColor = prefs.coverColor, recommend = prefs.suggestions, explore = explore,
            wallpaper = prefs.wallpaper, swatch = if (prefs.wallpaper || prefs.coverApp) -1 else com.muratkirazkaya.meiro.ui.theme.SeedColors.SWATCHES.indexOf(prefs.seed),
            seed = prefs.seed, palette = prefs.palette, coverApp = prefs.coverApp,
            // With a Meiro account the server makes the Daily Mixes: the line says so and "Şimdi yap" has nothing to do.
            dailyMix = if (email.isNotEmpty()) AccountMapping.SERVER_MIXES_LINE else AccountMapping.dailyMixLine(
                mix?.items?.maxOfOrNull { it.updatedAt }, c.engine.settings.dailyMixDate, mixBusy, prefs.suggestions, java.time.Instant.now(), java.time.ZoneId.systemDefault(),
            ),
            dailyMixBusy = mixBusy || email.isNotEmpty(),
            wifiOnly = prefs.wifiOnly, keepMixes = prefs.keepMixes, mixes = AccountMapping.mixesLine(prefs.keepMixes, mixesKept, mixBytes),
            loudness = prefs.loudness,
            equalizer = if (prefs.eqOn) com.muratkirazkaya.meiro.playback.Equalizer.nameOf(prefs.eqBands) else "Kapalı",
            downloadsSub = AccountMapping.downloadsLine(dlUsage.first, dlUsage.second),
            quality = com.muratkirazkaya.meiro.ui.screens.SettingsText.quality(prefs.mobileLow),
            wallpaperAvailable = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S,
            ytCache = sizes.first.first, scCache = sizes.first.second, coverCache = sizes.first.third, mbCache = sizes.second,
            history = "${StatsMapping.number(history.size)} çalma · 30 sn ya da yarısı sayılır",
            version = "Meiro ${c.appVersion()}".trim(),
            ytdlp = (if (ytdlp.isEmpty()) "" else "$ytdlp · ") + "her şarkının sesini bulur",
            ytdlpBusy = ytdlpBusy,
        )
    }
    com.muratkirazkaya.meiro.ui.screens.SettingsScreen(
        ui,
        com.muratkirazkaya.meiro.ui.screens.SettingsActions(
            onBack = onBack,
            onAccount = { if (signedIn) onAskSignOut("meiro") else onExit() },
            onServer = { if (signedIn) onSnack("Sunucuyu değiştirmek için önce çıkış yap") else onExit() },
            // M6f: signed out the row and "Giriş" open the sign-in page; signed in "Çıkış" signs out at once (desktop `signOut`).
            onYtm = {
                if (ytmSession == null) onYtmLogin()
                else onAskSignOut("ytm")
            },
            onYtmRow = if (ytmSession == null) onYtmLogin else null,
            onTheme = { t -> c.updatePrefs { it.copy(theme = t) } },
            onCoverColor = { c.updatePrefs { it.copy(coverColor = !it.coverColor) } },
            // M6h: the wallpaper's colours need Android 12 (the row says so); below it the switch does nothing. A swatch
            // turns the wallpaper's off, as the desktop's swatch turns its artwork colour off.
            onWallpaper = { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) c.updatePrefs { it.copy(wallpaper = !it.wallpaper, coverApp = false) } },
            onSwatch = { i -> com.muratkirazkaya.meiro.ui.theme.SeedColors.SWATCHES.getOrNull(i)?.let { s -> c.updatePrefs { it.copy(seed = s, wallpaper = false, coverApp = false) } } },
            // Every third degree is a colour of its own: a drag over the bar redraws the app that often and no more.
            onHue = { h -> com.muratkirazkaya.meiro.ui.theme.SeedColors.fromHue(Math.round(h / 3) * 3f).let { s -> if (s != prefs.seed || prefs.wallpaper || prefs.coverApp) c.updatePrefs { it.copy(seed = s, wallpaper = false, coverApp = false) } } },
            onPalette = { p -> c.updatePrefs { it.copy(palette = p, wallpaper = false) } },
            onCoverApp = { c.updatePrefs { it.copy(coverApp = !it.coverApp, wallpaper = false) } },
            onRecommend = {
                val on = !prefs.suggestions
                c.updatePrefs { it.copy(suggestions = on) }
                // On again: the desktop's `recommendTick` right away.
                if (on) scope.launch { c.recommendTick("settings") }
            },
            onExplore = { explore = it },
            onExploreDone = { val v = Math.round(explore * 100); c.updatePrefs { it.copy(explore = v) } },
            onDailyMix = {
                if (prefs.suggestions && !mixBusy) scope.launch {
                    val wrote = c.recommendTick("settings: make it now", remake = true)
                    onSnack(if (wrote) "Daily mix yenilendi" else "Daily mix yapılamadı")
                }
            },
            onWifiOnly = { c.updatePrefs { it.copy(wifiOnly = !it.wifiOnly) } },
            onKeepMixes = { c.updatePrefs { it.copy(keepMixes = !it.keepMixes) } },
            onDeleteDownloads = { onAskSignOut("deldl") },
            // Turned on or off, the track playing takes it at once (YouTube's loudness for it turns it down).
            onLoudness = { c.updatePrefs { it.copy(loudness = !it.loudness) }; PlaybackHost.withEngine(ctx) { it.applyLoudness() } },
            // "Değiştir": mobile data plays the low format, or the best one (the next track that starts takes it).
            onQuality = { c.updatePrefs { it.copy(mobileLow = !it.mobileLow) } },
            // The snack comes when the work is done and says how much room it gave back (W8 item 9).
            onClearYt = { scope.launch { val b = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.ytCache.clear() }; onSnack(AccountMapping.cleared("YouTube Music önbelleği", b)) } },
            onClearSc = { scope.launch { val b = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.scCache.clear() }; onSnack(AccountMapping.cleared("SoundCloud önbelleği", b)) } },
            onClearCovers = { scope.launch { val b = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { val before = c.coverCacheUsage().first; c.clearCoverCache(); before - c.coverCacheUsage().first }; tick++; onSnack(AccountMapping.cleared("Kapak önbelleği", b)) } },
            onClearMb = { scope.launch { val b = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { val before = c.mbCacheUsage(); c.clearMbCache(); before - c.mbCacheUsage() }; tick++; onSnack(AccountMapping.cleared("MusicBrainz önbelleği", b)) } },
            onHistory = onHistory,
            onFeedback = onFeedback, onEqualizer = onEqualizer,
            onYtdlp = {
                if (!ytdlpBusy) {
                    ytdlpBusy = true
                    scope.launch {
                        val msg = c.updateYtdlp()
                        ytdlp = c.ytdlpVersion().orEmpty()
                        ytdlpBusy = false
                        onSnack(msg)
                    }
                }
            },
        ),
    )
}

/** "Geri bildirim": the draft the app keeps ([com.muratkirazkaya.meiro.feedback.Feedback]) on its page; without an account the page says to sign in. */
@Composable
private fun FeedbackRoute(c: AppContainer, signedIn: Boolean, onBack: () -> Unit, onSignIn: () -> Unit, onSnack: (String) -> Unit) {
    val now by c.feedback.state.collectAsState()
    // Once sent the draft is a new one, while this page is still sliding away: it goes on showing what was sent.
    val id = remember { now.id }
    val kept = remember { arrayOf(now) }
    if (now.id == id) kept[0] = now
    val s = kept[0]
    // What is typed is held here too: the field must have it in the same frame.
    var text by remember { mutableStateOf(s.text) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(com.muratkirazkaya.meiro.feedback.PickImages()) { c.feedback.add(it) }
    com.muratkirazkaya.meiro.ui.screens.FeedbackScreen(
        com.muratkirazkaya.meiro.ui.screens.FeedbackUi(
            text = text, images = s.images, adding = s.adding, sending = s.sending, canSend = s.canSend, error = s.error?.text, errorNeedsSignIn = s.error?.signIn == true, signedIn = signedIn,
        ),
        com.muratkirazkaya.meiro.ui.screens.FeedbackActions(
            onBack = onBack,
            onText = { text = c.feedback.write(it) },
            onAdd = {
                try { pick.launch(s.freePlaces) } catch (e: android.content.ActivityNotFoundException) { onSnack("Bu telefonda fotoğraf seçici yok") }
            },
            onRemove = { i -> s.images.getOrNull(i)?.let { c.feedback.remove(it) } },
            onSend = { c.feedback.send() },
            // The session the server refused is over for the whole app: the sign-in screen comes by itself.
            onSignIn = { if (s.error?.signIn == true) c.engine.sessionFailed(com.muratkirazkaya.meiro.sync.ApiException(401, "")) else onSignIn() },
        ),
    )
}

/**
 * M6f, "YouTube Music girişi": Google's sign-in page in a WebView whose cookies and storage are wiped before it opens and
 * again as soon as the session is read or the page is left (the desktop's throwaway browser profile). Once the page has
 * a SAPISID cookie for music.youtube.com for 3 s (`waitSignIn`), its `Cookie:` header is read, the WebView's cookies and
 * storage are wiped, YouTube Music is asked whom it signs in as, and a session it takes is kept in the encrypted store;
 * [onDone] goes back to Ayarlar with the snack. A session it does not take leaves a snack and a fresh page.
 */
@android.annotation.SuppressLint("SetJavaScriptEnabled") // Google's sign-in page needs JavaScript.
@Composable
private fun YtmLoginRoute(c: AppContainer, onBack: () -> Unit, onDone: (String) -> Unit, onSnack: (String) -> Unit) {
    val attempt = remember { c.ytmAccount.beginSignIn() }
    var host by remember { mutableStateOf(com.muratkirazkaya.meiro.youtube.YtmSignIn.host(com.muratkirazkaya.meiro.youtube.YtmSignIn.SIGN_IN_URL)) }
    // A new page (and a new wipe) after a sign-in YouTube Music did not take.
    var generation by remember { mutableStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { c.ytmAccount.dismissSignIn(attempt); wipeWebData {} }
    }
    LaunchedEffect(generation) {
        ready = false
        kotlinx.coroutines.suspendCancellableCoroutine<Unit> { k -> wipeWebData { if (k.isActive) k.resumeWith(Result.success(Unit)) } }
        ready = true
        val header = com.muratkirazkaya.meiro.youtube.YtmSignIn.waitForSession(
            read = { android.webkit.CookieManager.getInstance().getCookie(com.muratkirazkaya.meiro.youtube.YtmSignIn.COOKIE_URL) },
            now = { android.os.SystemClock.elapsedRealtime() }, sleep = { delay(it) },
        )
        com.muratkirazkaya.meiro.applog.Log.i(AppContainer.YTM_TAG, "ytm: the sign-in page is signed in; reading the session and wiping the page")
        ready = false
        wipeWebData {}
        try {
            val s = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.ytmAccount.completeSignIn(header, attempt).also { c.imports.signedIn() } }
            onDone(AccountMapping.ytmSignedIn(s))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.muratkirazkaya.meiro.applog.Log.i(AppContainer.YTM_TAG, "ytm: sign-in not taken (${e.javaClass.simpleName})")
            onSnack(
                "YouTube Music girişi olmadı: " +
                    if (e is com.muratkirazkaya.meiro.youtube.YtmSessionGone) "oturum tanınmadı." else "YouTube Music'e ulaşılamadı.",
            )
            generation++
        }
    }
    com.muratkirazkaya.meiro.ui.screens.YtmLoginScreen(host, onBack) {
        if (ready) androidx.compose.runtime.key(generation) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                com.muratkirazkaya.meiro.youtube.YtmSignIn.host(url).takeIf { it.isNotEmpty() }?.let { host = it }
                            }
                        }
                        loadUrl(com.muratkirazkaya.meiro.youtube.YtmSignIn.SIGN_IN_URL)
                    }
                },
                onRelease = { it.stopLoading(); it.destroy() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Wipes every cookie and all web storage of the app's WebViews (the phone's WebView is used for nothing else). */
private fun wipeWebData(done: () -> Unit) {
    android.webkit.WebStorage.getInstance().deleteAllData()
    val cm = android.webkit.CookieManager.getInstance()
    cm.removeAllCookies { cm.flush(); done() }
}
