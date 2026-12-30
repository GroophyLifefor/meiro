// Package settings is what the user chose, kept between runs.
package settings

import (
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"maps"
	"os"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/fsutil"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/m3"
)

// Settings is what the user chose. The zero value is not the defaults; use
// Defaults or Load.
type Settings struct {
	// Seed is the colour the theme grows from, as "#rrggbb".
	Seed string `json:"seed"`
	// Mode is "system", "light" or "dark".
	Mode string `json:"mode"`
	// Style is how the seed is spent: see m3.Style.
	Style int `json:"style"`
	// Dynamic takes the seed from the artwork of the track playing.
	Dynamic bool `json:"dynamic"`
	// RailExpanded keeps the navigation rail open, with labels beside icons.
	RailExpanded bool `json:"railExpanded"`
	// Zoom is how large the interface is, as a percentage: 100 shows it at
	// its own size.
	Zoom int `json:"zoom,omitempty"`
	// Volume is the player's, from 0 to 100.
	Volume float64 `json:"volume"`
	// AutoPlay adds YouTube Music's generated queue after the selected tracks.
	AutoPlay bool `json:"autoPlay"`
	// Suggestions turns on the songs Meiro recommends from what was played: the
	// Daily mix and the songs added to the queue. Explore is how many of every
	// hundred may be by artists new to the listener.
	Suggestions bool `json:"suggestions"`
	Explore     int  `json:"explore"`
	// DailyMixID is the playlist the Daily mix is kept in, and DailyMixDate the
	// day it was last made, as 2006-01-02 in local time.
	DailyMixID   string `json:"dailyMixId,omitempty"`
	DailyMixDate string `json:"dailyMixDate,omitempty"`
	// NormalizeLoudness applies YouTube's per-track loudness correction when signed in.
	NormalizeLoudness bool `json:"normalizeLoudness"`
	// YouTubeCacheMB bounds the YouTube Music audio cache in megabytes; zero
	// turns it off. It is measured like SoundCloudCacheMB, so the two caches
	// read alike.
	YouTubeCacheMB int `json:"youtubeCacheMB"`
	// CacheDirectory is the parent folder for the app-managed audio cache.
	CacheDirectory string `json:"cacheDirectory,omitempty"`
	// SoundCloudCacheMB bounds the SoundCloud audio cache in megabytes; zero
	// turns it off. The cache keeps a folder of its own, so it never mixes
	// with the YouTube Music cache.
	SoundCloudCacheMB int `json:"soundCloudCacheMB"`
	// Recent holds the searches submitted and the songs opened from a search,
	// newest first.
	Recent []RecentSearch `json:"recentSearches,omitempty"`
	// Channel is the signed-in account's channel to act as, or empty for the
	// account's default one.
	Channel string `json:"channel,omitempty"`
	// SignInSource is the browser the session was imported from, or empty for
	// one that was pasted. YouTube retires the cookie of a browser session as
	// the browser goes on using it, so this is where the session is read again
	// when YouTube stops accepting the saved one.
	SignInSource string `json:"signInSource,omitempty"`
	// StaticLyrics shows lyrics as plain text even when a track has them timed.
	StaticLyrics bool `json:"staticLyrics,omitempty"`
	// NotifyTrack shows a desktop notification when a new track starts.
	NotifyTrack bool `json:"notifyTrack"`
	// GlobalShortcut plays or pauses from anywhere with
	// CmdOrCtrl+Shift+Space.
	GlobalShortcut bool `json:"globalShortcut"`
	// ShowTray keeps an icon in the menu bar with transport controls.
	ShowTray bool `json:"showTray"`
	// TrayMark is the menu bar icon style on macOS and Linux.
	TrayMark TrayMark `json:"trayMark"`
	// DiscordPresence shares the current track with the running Discord client.
	DiscordPresence bool `json:"discordPresence,omitempty"`
	// CloseToTray hides the window instead of quitting when the user closes
	// it, while the tray icon is shown. Empty means the user has not chosen
	// yet, so closing asks.
	CloseToTray *bool `json:"closeToTray,omitempty"`
	// OpenAtLogin starts Meiro when the user logs in.
	OpenAtLogin bool `json:"openAtLogin"`
	// LastFMUser is the Last.fm account plays are scrobbled to, or empty when
	// none is connected. Its session key is not kept here: see
	// lastfm.SessionStore.
	LastFMUser string `json:"lastfmUser,omitempty"`
	// LastFMPaused keeps the account connected and stops scrobbling.
	LastFMPaused bool `json:"lastfmPaused,omitempty"`
	// Shortcuts holds the keyboard shortcuts the user changed, by action ID
	// (see package keymap), written as "Shift+Cmd+K". An action not listed
	// keeps its default.
	Shortcuts map[string]string `json:"shortcuts,omitempty"`
	// EQOn enables the equaliser's bands.
	EQOn bool `json:"eqOn"`
	// EQBands holds each band's gain in dB, low to high, one per the player's
	// equaliser frequencies.
	EQBands []float64 `json:"eqBands,omitempty"`
	// Provider is the music source older runs read, by its short name. It is
	// kept only to migrate a settings file written before ProviderOrder: it is
	// no longer read by the app.
	Provider string `json:"provider,omitempty"`
	// ProviderOrder is the preference order of the music sources Meiro
	// searches and plays, by short name. A recording found on more than one
	// source plays from the first one that holds it, and a failure falls
	// through to the next. Empty reads as DefaultProviderOrder.
	ProviderOrder []string `json:"providerOrder,omitempty"`
	// Games notes which game runs and when, to learn what is listened to
	// while playing it.
	Games bool `json:"games"`
	// SyncURL is the Meiro server this device syncs with.
	SyncURL string `json:"syncUrl,omitempty"`
	// SyncEnabled turns syncing on: while it is off nothing is sent, and the
	// plays that wait are kept.
	SyncEnabled bool `json:"syncEnabled,omitempty"`
	// SyncEmail is the account signed in for syncing, or empty when none is.
	// Its session token is not kept here: see sync.TokenStore.
	SyncEmail string `json:"syncEmail,omitempty"`
	// MixStoppedOn is the local date YouTube turned the requests of the mixes
	// or of the import of the lists away on: no more are made that day, however often the app is started.
	MixStoppedOn string `json:"mixStoppedOn,omitempty"`
	// SyncLastAt is when a sync last delivered everything it had.
	SyncLastAt time.Time `json:"syncLastAt,omitempty"`
	// SyncCursor is how far into the server's order of changes this device has
	// read, and SyncCursorURL and SyncCursorEmail are the server and account
	// it was read from. A cursor of another server or account is not this one's
	// and reads as zero.
	SyncCursor      int64  `json:"syncCursor,omitempty"`
	SyncCursorURL   string `json:"syncCursorUrl,omitempty"`
	SyncCursorEmail string `json:"syncCursorEmail,omitempty"`
	// EventCursor is the same for the plays of the account, which the server
	// orders apart from the changes to lists: how far into them this device has
	// read, and the server and account it was read from.
	EventCursor      int64  `json:"eventCursor,omitempty"`
	EventCursorURL   string `json:"eventCursorUrl,omitempty"`
	EventCursorEmail string `json:"eventCursorEmail,omitempty"`
	// HistoryClearedAt is the time of the newest clearing of the history, on
	// any device, that this device has applied to its own history.
	HistoryClearedAt time.Time `json:"historyClearedAt,omitempty"`
	// HistoryClearPending is when the history was cleared here while signed in
	// and the server has not been told yet; it is sent with the next sync. It
	// is empty when nothing waits.
	HistoryClearPending time.Time `json:"historyClearPending,omitempty"`
	// SyncTwoWay says this device has begun reading lists back from the server.
	// An install that synced before it could read has it unset, and its first
	// read takes this device's lists as the truth.
	SyncTwoWay bool `json:"syncTwoWay,omitempty"`
}

// TrayMark names one of the menu bar icon styles.
type TrayMark string

const (
	// TrayMarkWordmark uses the optically centered Meiro wordmark.
	TrayMarkWordmark TrayMark = "wordmark"
	// TrayMarkOMark uses the smaller standalone O mark.
	TrayMarkOMark TrayMark = "o"
)

// Defaults is what a first run starts with.
func Defaults() Settings {
	return Settings{
		Seed: "#6750a4", Mode: "system", Volume: 70, AutoPlay: true, Suggestions: true, Games: true, Explore: 30, YouTubeCacheMB: DefaultCacheMB, ShowTray: true, TrayMark: TrayMarkWordmark,
		Zoom: DefaultZoom, ProviderOrder: DefaultProviderOrder(), SoundCloudCacheMB: DefaultCacheMB,
		SyncURL: meirosync.DefaultURL,
	}
}

// legacyCaches are the cache settings older files wrote: the YouTube Music
// cache kept a number of songs, and the SoundCloud one had a switch beside its
// size.
type legacyCaches struct {
	CacheSongs      *int  `json:"cacheSongs"`
	SoundCloudCache *bool `json:"soundCloudCache"`
	YouTubeCacheMB  *int  `json:"youtubeCacheMB"`
}

// migrateCaches turns the cache settings of an older file into sizes. A count
// of songs has no size, so a cache that was on takes the default size and one
// that was off stays off; a SoundCloud cache that was switched off is a size
// of zero. A size below zero is the default.
func migrateCaches(data []byte, read *Settings, defaults Settings) {
	var old legacyCaches
	if err := json.Unmarshal(data, &old); err == nil {
		if old.YouTubeCacheMB == nil && old.CacheSongs != nil && *old.CacheSongs == 0 {
			read.YouTubeCacheMB = 0
		}
		if old.SoundCloudCache != nil && !*old.SoundCloudCache {
			read.SoundCloudCacheMB = 0
		}
	}
	if read.YouTubeCacheMB < 0 {
		read.YouTubeCacheMB = defaults.YouTubeCacheMB
	}
	if read.SoundCloudCacheMB < 0 {
		read.SoundCloudCacheMB = defaults.SoundCloudCacheMB
	}
}

// DefaultProviderOrder is the order Meiro searches and plays sources in on a
// first run: YouTube Music first, then SoundCloud.
func DefaultProviderOrder() []string { return []string{"ytm", "soundcloud"} }

// migrateProviderOrder reads the provider an older settings file named and
// puts it first in the default order, so a user who had chosen SoundCloud
// keeps it preferred.
func migrateProviderOrder(provider string) []string {
	order := DefaultProviderOrder()
	if provider == "" || provider == order[0] {
		return order
	}
	moved := []string{provider}
	for _, name := range order {
		if name != provider {
			moved = append(moved, name)
		}
	}
	return moved
}

// DefaultCacheMB is how much audio each provider's cache keeps on disk on a
// first run.
const DefaultCacheMB = 512

// The interface zooms the app offers, as percentages, and the step between
// them.
const (
	// MinZoom is the smallest the interface gets, and MaxZoom the largest.
	MinZoom = 80
	MaxZoom = 200
	// ZoomStep is how much one shortcut or button moves the zoom.
	ZoomStep = 10
	// DefaultZoom is the interface at its own size.
	DefaultZoom = 100
)

// ClampZoom keeps a zoom between the ones the app offers, and reads the zero
// value of a settings file that has none as the default.
func ClampZoom(percent int) int {
	if percent == 0 {
		return DefaultZoom
	}
	return min(max(percent, MinZoom), MaxZoom)
}

// clone returns a copy that shares no memory with s, for work that outlives
// the caller's use of the settings.
func (s *Settings) clone() Settings {
	c := *s
	c.Recent = slices.Clone(s.Recent)
	c.Shortcuts = maps.Clone(s.Shortcuts)
	c.ProviderOrder = slices.Clone(s.ProviderOrder)
	return c
}

// Theme returns the theme configuration the settings describe, set in font.
func (s *Settings) Theme(font string) m3.Config {
	seed := m3.DefaultSeed
	if parsed, ok := ParseSeed(s.Seed); ok {
		seed = parsed
	}
	mode := m3.System
	switch s.Mode {
	case "light":
		mode = m3.Light
	case "dark":
		mode = m3.Dark
	}
	style := m3.Style(s.Style)
	if style < 0 || int(style) >= len(m3.Styles()) {
		style = m3.TonalSpot
	}
	return m3.Config{Seed: seed, Mode: mode, Style: style, Font: font}
}

// SetMode keeps a theme mode.
func (s *Settings) SetMode(mode m3.Mode) {
	s.Mode = strings.ToLower(mode.String())
}

// ParseSeed reads "#rrggbb", and says no to anything else a file may hold.
func ParseSeed(text string) (ui.Color, bool) {
	digits, ok := strings.CutPrefix(text, "#")
	if !ok || len(digits) != 6 {
		return ui.Color{}, false
	}
	rgb, err := strconv.ParseUint(digits, 16, 32)
	if err != nil {
		return ui.Color{}, false
	}
	return ui.RGB(uint8(rgb>>16), uint8(rgb>>8), uint8(rgb)), true
}

// SeedHex writes a colour as "#rrggbb".
func SeedHex(c ui.Color) string {
	return fmt.Sprintf("#%02x%02x%02x", c.R, c.G, c.B)
}

// RecentSearch is one thing looked for before: a query, or, when it has a Key,
// a song opened from a search.
type RecentSearch struct {
	Query string `json:"query,omitempty"`
	// Source is the song's music source and Key that provider's ID for it.
	Source     string `json:"source,omitempty"`
	Key        string `json:"key,omitempty"`
	Title      string `json:"title,omitempty"`
	Artist     string `json:"artist,omitempty"`
	Thumbnail  string `json:"thumbnail,omitempty"`
	DurationMS int64  `json:"durationMs,omitempty"`
}

// IsSong says the entry is a song rather than a query.
func (r RecentSearch) IsSong() bool { return r.Key != "" }

// same says two entries name one search, whatever its case, or one song.
func (r RecentSearch) same(o RecentSearch) bool {
	if r.IsSong() || o.IsSong() {
		return r.Key == o.Key && r.Source == o.Source
	}
	return strings.EqualFold(r.Query, o.Query)
}

// Remember puts a search, or a song opened from one, at the top of the recent
// ones.
func (s *Settings) Remember(r RecentSearch) {
	r.Query = strings.TrimSpace(r.Query)
	if r.Query == "" && !r.IsSong() {
		return
	}
	s.Forget(r)
	s.Recent = append([]RecentSearch{r}, s.Recent...)
	if len(s.Recent) > maxRecent {
		s.Recent = s.Recent[:maxRecent]
	}
}

// maxRecent is how many recent searches and songs the settings keep.
const maxRecent = 20

// Forget takes an entry out of the recent ones.
func (s *Settings) Forget(r RecentSearch) {
	s.Recent = slices.DeleteFunc(s.Recent, r.same)
}

// migrateRecent reads the recent searches of a file written when they were
// plain queries.
func migrateRecent(data []byte, read *Settings) {
	var old struct {
		Recent []string `json:"recent"`
	}
	if read.Recent != nil || json.Unmarshal(data, &old) != nil {
		return
	}
	for _, query := range slices.Backward(old.Recent) {
		read.Remember(RecentSearch{Query: query})
	}
}

// Load reads the settings file, and returns the defaults for one that is
// missing or unreadable.
func Load(path string) Settings {
	s := Defaults()
	if path == "" {
		return s
	}
	data, err := os.ReadFile(path)
	if err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			log.Printf("reading settings: %v", err)
		}
		return s
	}
	// Start from defaults so settings added later get their default when an
	// older settings file does not contain the new field yet.
	read := s
	if err := json.Unmarshal(data, &read); err != nil {
		// The next save replaces the file, so say what was lost.
		log.Printf("settings in %s are not readable, starting from the defaults: %v", path, err)
		return s
	}
	if len(read.Recent) > maxRecent {
		read.Recent = read.Recent[:maxRecent]
	}
	if read.Volume < 0 || read.Volume > 100 {
		read.Volume = s.Volume
	}
	migrateCaches(data, &read, s)
	migrateRecent(data, &read)
	read.Explore = min(max(read.Explore, 0), 100)
	if _, ok := ParseSeed(read.Seed); !ok {
		read.Seed = s.Seed
	}
	if read.Mode == "" {
		read.Mode = s.Mode
	}
	if read.TrayMark != TrayMarkWordmark && read.TrayMark != TrayMarkOMark {
		read.TrayMark = s.TrayMark
	}
	if read.ProviderOrder == nil {
		// A settings file written before the order existed names at most the
		// one source it read; that source goes first in the default order.
		read.ProviderOrder = migrateProviderOrder(read.Provider)
	}
	if strings.TrimSpace(read.SyncURL) == "" {
		read.SyncURL = s.SyncURL
	}
	read.Zoom = ClampZoom(read.Zoom)
	return read
}

// save writes the settings atomically.
func (s *Settings) save(path string) error {
	data, err := json.MarshalIndent(s, "", "  ")
	if err != nil {
		return err
	}
	return fsutil.WriteFileAtomic(path, data, 0o600)
}

// writeDelay gives a burst of settings changes time to settle before
// writing the final state to disk.
const writeDelay = 400 * time.Millisecond

// Writer saves settings off the main thread, one write at a time. A save
// asked for while another runs replaces any waiting one, and the writer waits
// for writeDelay before each write so a slider drag costs one write instead
// of one for each frame. The zero value writes nowhere; set Path.
type Writer struct {
	// Path is where the settings are written; empty keeps them in memory.
	Path string

	mu      sync.Mutex
	next    *Settings
	running bool
	done    chan struct{}
	flush   chan struct{}
}

// Save writes s soon. It keeps its own copy of s.
func (w *Writer) Save(s *Settings) {
	if w.Path == "" {
		return
	}
	c := s.clone()
	w.mu.Lock()
	w.next = &c
	if w.running {
		w.mu.Unlock()
		return
	}
	w.running = true
	w.done = make(chan struct{})
	w.flush = make(chan struct{}, 1)
	done := w.done
	w.mu.Unlock()
	go w.drain(done)
}

func (w *Writer) drain(done chan struct{}) {
	defer close(done)
	for {
		w.mu.Lock()
		if w.next == nil {
			w.running = false
			w.mu.Unlock()
			return
		}
		flush := w.flush
		w.mu.Unlock()
		select {
		case <-time.After(writeDelay):
		case <-flush:
		}

		w.mu.Lock()
		s := w.next
		w.next = nil
		w.mu.Unlock()
		if err := s.save(w.Path); err != nil {
			log.Printf("saving settings: %v", err)
		}
	}
}

// Wait flushes the latest pending settings state and returns once its write is
// complete.
func (w *Writer) Wait() {
	w.mu.Lock()
	if !w.running {
		w.mu.Unlock()
		return
	}
	done := w.done
	select {
	case w.flush <- struct{}{}:
	default:
	}
	w.mu.Unlock()
	<-done
}
