package main

import (
	"context"
	"net/http"
	"strconv"
	"sync"
	"time"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/artwork"
	"github.com/elianiva/meiro/internal/audio"
	"github.com/elianiva/meiro/internal/cookies"
	"github.com/elianiva/meiro/internal/discordrpc"
	"github.com/elianiva/meiro/internal/downloads"
	"github.com/elianiva/meiro/internal/history"
	"github.com/elianiva/meiro/internal/library"
	"github.com/elianiva/meiro/internal/lrclib"
	"github.com/elianiva/meiro/internal/lru"
	"github.com/elianiva/meiro/internal/mblinks"
	"github.com/elianiva/meiro/internal/proc"
	"github.com/elianiva/meiro/internal/report"
	"github.com/elianiva/meiro/internal/settings"
	"github.com/elianiva/meiro/internal/ytdlp"
	"github.com/elianiva/meiro/m3"
	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/musicbrainz"
	"github.com/elianiva/meiro/player"
	"github.com/elianiva/meiro/soundcloud"
	"github.com/elianiva/meiro/systemmedia"
	"github.com/elianiva/meiro/youtube"
)

// app is the state the window shows. It is owned by the main thread: the
// view reads and changes it there, and background work hands its results
// back through update, or through a task.
//
// The state is grouped by what owns it. A group with rules of its own, as
// the queue, the account session and the page shown, is a type of its own
// whose methods keep those rules.
type app struct {
	// desktop is the window and the system around it; nil in tests.
	desktop *desktop
	router  *ui.Router
	player  *player.Player
	media   systemmedia.Session
	discord *discordrpc.Session
	thumbs  *artwork.Cache

	// run runs work off the main thread. Tests replace it with a runner
	// that runs the work inline, so a frame sees its result at once.
	run func(work func())
	// sleep waits for a delay, or until ctx ends. Tests do not wait.
	sleep func(ctx context.Context, delay time.Duration) error
	// openURL opens a link in the default browser. Tests record it.
	openURL func(url string) error
	// bundled reports whether a helper program is the one inside the app.
	// Tests replace it.
	bundled func(name string) bool

	// What the user chose, and the writer that keeps it.
	settings settings.Settings
	saver    settings.Writer
	// playSave keeps the queue and position for the next run.
	playSave playbackSave

	account accountState
	// scrobble is the Last.fm connection and the plays waiting for it.
	scrobble scrobbler
	// sync is the Meiro server connection and the records waiting for it.
	sync syncer
	// dislikes is what the listener does not want recommended.
	dislikes dislikeState
	// feedback is what the user writes on the feedback page, and chooseImages
	// asks which pictures to add to it; tests replace it.
	feedback     feedbackState
	chooseImages func(parent *mygo.Window) ([]string, error)
	// device is the machine's name, which plays and downloads report as the
	// device they happened on.
	device string
	// keyboard is the shortcuts, and the recording of a new one.
	keyboard keyboardState
	// openPath shows a file or folder in the system; tests replace it.
	openPath func(path string) error
	// logsDir is the folder the log file is in; empty when there is none.
	logsDir string
	// notice is a message for the next frame to show as a toast.
	notice string
	// noticeHelp adds a Learn more button to the notice that opens the
	// explanation of an outdated yt-dlp.
	noticeHelp bool
	// noticeTimeout, when set, is how long the notice shows; zero keeps the
	// toast's own time.
	noticeTimeout time.Duration
	// noticeUndo, when set, adds an Undo button to the notice.
	noticeUndo func()

	theme themeState

	// page is the page shown. It moves between here and pages, the cache of
	// recent ones, so exactly one place holds each.
	page     *pageData
	location string
	routed   routed
	pageLoad task // the load of the page shown
	pageMore task // the next part of the page shown
	// pageSimilar reads what a playlist page has after its own songs: more of
	// the playlist, and what YouTube suggests under it.
	pageSimilar task
	pages       *lru.Cache[string, *pageData]
	details     *lru.Cache[string, detail]
	carousels   *lru.Cache[string, *m3.CarouselState]
	list        *ui.ListState
	listWidth   float32 // width the page's list had in the last frame
	search      searchState
	// searchField and detailSearchField move the keyboard to the top bar's
	// search and to the playlist page's, where Focus waits while one is hidden.
	searchField, detailSearchField ui.Handle
	// settingsSearch is the filter in the Settings top bar.
	settingsSearch settingsSearchState
	// writing holds the writes to a like, the library or a subscription that
	// are out, by what they change, so that one is not asked for twice.
	writing  map[string]bool
	menuOpen bool // the account menu
	// detailFilter narrows a playlist page to the songs that match. It is
	// part of the page's rows key, so a change asks for the rows again.
	// detailSearchOpen is whether the bar that types it is open.
	detailFilter         string
	detailSearchOpen     bool
	detailSearchHadFocus bool
	detailSort           playlistSort
	detailSortOpen       bool
	menu                 itemMenu

	// libraries are the user's own playlists, kept on this device. The store
	// is built in memory until setup gives it a file in the user data folder.
	libraries *library.Store
	// libSelected is the ID of the list the page shows open, or empty for the
	// row of lists.
	libSelected string
	// libName, libPicker and libDelete are the app's own dialogs, held while
	// one is open and nil otherwise.
	libName   *libNameState
	libPicker *libPickerState
	libDelete *libDeleteState
	// otherLooked says which songs were already looked for on the other
	// provider, by key, so each is looked up once.
	otherLooked map[string]bool
	// logo is the logo as a picture for the rail, and logoFailed says it could
	// not be read.
	logo       *ui.Bitmap
	logoFailed bool
	// lastPress is the playing track a press last landed on, for telling a
	// double press from two single ones.
	lastPress pressedTrack
	// recs is what the app recommends, and how it learns it.
	recs recState
	// mixes is the day's Daily Mixes the Meiro server makes, and the worker
	// that fetches the pages it asks for.
	mixes mixState
	// imports is the import of the YouTube Music lists, and pace the turn it
	// and the mixes take at asking YouTube Music for a page.
	imports ytmImport
	pace    *pagePace
	// lengths finds the lengths the lists' tracks lack.
	lengths lengthFill
	// links is what the app knows of which MusicBrainz record each song and
	// artist is, and which provider's copy of a song is another's.
	links *mblinks.Store
	// link is the dialog that ties a track or its artist to MusicBrainz, held
	// while it is open.
	link *linkState

	// Dialogs.
	crash          *crashState
	toolHelp       *toolHelpState
	newPlaylist    *newPlaylistState
	deletePlaylist *deletePlaylistState
	addToPlaylist  *addToPlaylistState
	// knownPlaylists are the playlists the library last showed, offered at
	// once by the playlist picker.
	knownPlaylists knownPlaylists

	playback
	// soundcloudStreams resolves SoundCloud tracks, which are keyed by page
	// URL rather than a video ID, so they keep a URL cache of their own.
	soundcloudStreams *audio.URLs
	// soundcloud reads SoundCloud's pages through yt-dlp, and is the client
	// the app uses while SoundCloud is the active provider. It is built in
	// newApp so its runner is ready before a page asks.
	soundcloud *soundcloud.Client
	// mb reads MusicBrainz and ListenBrainz: the artist section of a search
	// and an artist's page. It is nil until setup gives it a cache folder,
	// and nil in a build without one, so a page that needs it says so.
	mb metadataClient
	// artists is the MusicBrainz artist section of the search page, and
	// mbArtist the MusicBrainz artist page shown.
	artists    artistSection
	mbArtist   mbArtistState
	nowPlaying nowPlayingState

	// The local listening history and the stats page built from it.
	historyPath    string
	history        []history.Entry
	historyLoaded  bool
	historyLoading bool
	// historyDiscard drops the plays the read in flight brings: the user
	// cleared the history while it was being read.
	historyDiscard bool
	// historyDropThrough is the time the history was cleared at on another
	// device while it was being read: the read's plays up to it are dropped.
	historyDropThrough time.Time
	// confirmClearHistory is set once the user has asked to clear the history,
	// until they confirm or keep it.
	confirmClearHistory bool
	historyWriter       history.Writer
	// record follows the play being written to the history, to count how much
	// of it was heard and to file it for syncing when it ends.
	record     playRecord
	statsRange int // days the stats page covers: 7, 14 or 30
	stats      statsMemo
	// historyFilter and historyPlays are what the listening history page
	// shows: which plays, and the rows built from them.
	historyFilter string
	historyPlays  historyMemo

	// audioCache is the cache playback uses now; the settings page swaps it
	// from the main thread while background work holds on to the one it
	// started with.
	audioCacheMu       sync.RWMutex
	audioCache         *audio.Cache
	soundcloudCache    *audio.Cache
	retiredAudioCaches []*audio.Cache
	cacheDirectoryText string
	cacheDirError      string
	// youtubeCacheMBText and soundcloudCacheMBText are the size bounds shown
	// in the settings, and the Error fields are why a value they held was not
	// accepted.
	youtubeCacheMBText    string
	youtubeCacheError     string
	soundcloudCacheMBText string
	soundcloudCacheError  string
	// downloads are the tracks the user chose to keep, and downloadStates is
	// the state of each download shown, by its source-qualified audio key.
	downloads      *downloads.Store
	downloadStates map[string]downloadState
	// downloadQueue holds the downloads waiting for a place, and
	// downloadsRunning counts the ones in flight, which stay at or under
	// maxDownloads. downloadAudio fetches one track's audio; tests replace it.
	downloadQueue    []queuedDownload
	downloadsRunning int
	downloadAudio    func(ctx context.Context, streams *audio.URLs, key, base string) (ext string, size int64, err error)
	// networkOnline reports whether the network can be reached; tests replace
	// it so an offline path can be driven without one.
	networkOnline func() bool
	// tools are the versions of the bundled programs, shown in Settings once
	// toolsLookup has read them.
	tools       report.Info
	toolsLoaded bool
	toolsLookup task
	// mbEntries are the answers the MusicBrainz cache holds, read when
	// Settings opens and after one is forgotten, and mbEntriesLoaded says they
	// were read.
	mbEntries       []musicbrainz.CacheEntry
	mbEntriesLoaded bool
	mbEntriesLoad   task

	// eqApplied is the band table the player last received, so slider changes
	// update the live filter only when a gain actually changes.
	eqApplied [player.EQBandCount]float64
	// eqDebounce waits out a quiet moment after slider changes before saving
	// settings.
	eqDebounce task

	// lyricsSource finds a track's lyrics on LRCLIB; tests replace it.
	lyricsSource lyricsSource
	// collectInfo reads the versions of the helper programs, which runs
	// them; tests replace it.
	collectInfo func(ctx context.Context, app string) report.Info

	// stop ends the periodic work; stopOnce closes it once.
	stop     chan struct{}
	stopOnce sync.Once
}

// newApp builds the app with no window. setup gives it one.
func newApp() *app {
	a := &app{
		router:        ui.NewRouter(routeByID(routeHome).path("")),
		player:        player.New(playerOptions()...),
		settings:      settings.Defaults(),
		openURL:       mygo.Shell.OpenExternal,
		bundled:       proc.Bundled,
		nowPlaying:    nowPlayingState{queueSelectionAnchor: -1, queueSelectionCursor: -1},
		page:          &pageData{},
		list:          &ui.ListState{},
		pages:         lru.New[string, *pageData](pageCacheLimit),
		details:       lru.New[string, detail](pageCacheLimit),
		carousels:     lru.New[string, *m3.CarouselState](pageCacheLimit * 4),
		writing:       make(map[string]bool),
		stop:          make(chan struct{}),
		pace:          newPagePace(),
		statsRange:    14,
		keyboard:      keyboardState{hintDelay: hintDelay},
		libraries:     library.New(""),
		links:         mblinks.Open(""),
		downloads:     downloads.New("", ""),
		networkOnline: networkOnline,

		downloadAudio: fetchTrackAudio,
	}
	a.scrobble = newScrobbler()
	a.sync = newSyncer()
	a.device = hostname()
	a.downloadStates = make(map[string]downloadState)
	a.playback = newPlayback(audio.NewURLs(ytdlp.Resolve), a.settings.Volume)
	a.soundcloudStreams = audio.NewURLs(audio.SoundCloudResolver)
	a.soundcloud = soundcloud.New(soundcloud.Options{})
	a.youtubeCacheMBText = strconv.Itoa(a.settings.YouTubeCacheMB)
	a.soundcloudCacheMBText = strconv.Itoa(a.settings.SoundCloudCacheMB)
	a.run = func(work func()) {
		go func() {
			defer a.recoverBackground("background work")
			work()
		}()
	}
	a.sleep = sleep
	a.chooseImages = openImageDialog
	a.openPath = func(path string) error { return a.desktop.openPath(path) }
	a.account = newAccountState(func(auth *youtube.CookieAuth) *youtube.Client {
		return youtube.NewClient(youtube.Options{CookieAuth: auth})
	}, cookies.Sources)
	a.thumbs = artwork.New(&http.Client{Timeout: 30 * time.Second}, a.refresh)
	a.lyricsSource = new(lrclib.Client).Get
	a.collectInfo = report.Collect
	return a
}

// update runs fn where the view can see its result, on the main thread, and
// draws a frame. Without a desktop, as in tests, it runs fn at once.
func (a *app) update(fn func()) {
	if a.desktop != nil {
		inner := fn
		fn = func() {
			defer a.recoverMain("updating the window")
			inner()
		}
	}
	a.desktop.update(fn)
}

// refresh draws a frame with what background work produced.
func (a *app) refresh() { a.desktop.invalidate() }

// saveSettings keeps the settings, off the main thread.
func (a *app) saveSettings() { a.saver.Save(&a.settings) }

// client returns the client the pages that read a provider's own catalogue
// use. After the provider model changed, those pages are all YouTube Music's:
// search reads both sources directly, through ytClient and soundcloudClient.
func (a *app) client() media.Client {
	return a.ytClient()
}

// ytClient returns the YouTube Music client behind the interface, for the
// calls that are still specific to it.
func (a *app) ytClient() *youtube.Client {
	if s := a.account.session; s != nil {
		return s.client
	}
	return a.account.public
}

// soundcloudClient returns the client that reads SoundCloud through yt-dlp.
func (a *app) soundcloudClient() *soundcloud.Client { return a.soundcloud }

// signedIn reports whether an account is in use.
func (a *app) signedIn() bool { return a.account.session != nil }

// currentAudioCache is the audio cache playback uses now. Background work
// keeps the one it was handed, which stays usable until shutdown.
func (a *app) currentAudioCache() *audio.Cache {
	a.audioCacheMu.RLock()
	defer a.audioCacheMu.RUnlock()
	return a.audioCache
}

// currentSoundCloudCache is the SoundCloud audio cache, or nil while SoundCloud
// caching is off.
func (a *app) currentSoundCloudCache() *audio.Cache {
	a.audioCacheMu.RLock()
	defer a.audioCacheMu.RUnlock()
	return a.soundcloudCache
}

// cacheFor is the audio cache a provider's tracks are cached in. SoundCloud
// keeps a cache of its own, so the two never mix.
func (a *app) cacheFor(source media.Source) *audio.Cache {
	if source == media.SourceSoundCloud {
		return a.currentSoundCloudCache()
	}
	return a.currentAudioCache()
}

// replaceAudioCache makes cache the one playback uses, and returns the one it
// replaces, which is closed at shutdown.
func (a *app) replaceAudioCache(cache *audio.Cache) *audio.Cache {
	a.audioCacheMu.Lock()
	defer a.audioCacheMu.Unlock()
	previous := a.audioCache
	if previous != nil && previous != cache {
		a.retiredAudioCaches = append(a.retiredAudioCaches, previous)
	}
	a.audioCache = cache
	return previous
}

// replaceSoundCloudCache makes cache the SoundCloud cache, or turns it off
// when cache is nil, and returns the one it replaced.
func (a *app) replaceSoundCloudCache(cache *audio.Cache) *audio.Cache {
	a.audioCacheMu.Lock()
	defer a.audioCacheMu.Unlock()
	previous := a.soundcloudCache
	if previous != nil && previous != cache {
		a.retiredAudioCaches = append(a.retiredAudioCaches, previous)
	}
	a.soundcloudCache = cache
	return previous
}

// closeAudioCaches stops every cache's downloads and waits for them.
func (a *app) closeAudioCaches() {
	a.audioCacheMu.Lock()
	caches := a.retiredAudioCaches
	caches = append(caches, a.audioCache, a.soundcloudCache)
	a.retiredAudioCaches, a.audioCache, a.soundcloudCache = nil, nil, nil
	a.audioCacheMu.Unlock()
	for _, cache := range caches {
		cache.Close()
	}
}

// sleep waits for delay, or until ctx ends, and reports why it stopped.
func sleep(ctx context.Context, delay time.Duration) error {
	timer := time.NewTimer(delay)
	defer timer.Stop()
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-timer.C:
		return nil
	}
}
