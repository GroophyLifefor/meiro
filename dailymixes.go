package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"os"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/elianiva/meiro/internal/library"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/internal/ytdlp"
	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

// With a Meiro account, the Daily Mixes are made by the server, so every device
// of the account shows the same ones. The server never asks YouTube itself: it
// gives this device the pages it needs as tasks, two at a time, the device
// fetches each with its own YouTube Music client, one every pauseMixPage,
// and sends the response back as it came. The mixes then
// arrive as lists through the sync, marked as the server's. A device without
// an account keeps making its own Daily mix (recommendations.go).
//
// A server that makes more than the Daily Mixes is asked with the device's
// time zone, and then makes a Daylist for the part of the day, a Discover
// Weekly and a Release Radar for the week, once the Daily Mixes are ready, by
// the same tasks. Each is one list, shown on Home on a shelf of its own,
// below the Daily Mixes.

const (
	// mixTimeout bounds one run of the worker. A first day's lists take about
	// 25 minutes of fetching, later days far less, as the server keeps the
	// pages for a week; a run cut off by it is taken up again later.
	mixTimeout = time.Hour
	// pauseMixPage is the wait before each page, of the mixes or of the import
	// of the lists (pagepace.go). YouTube turned this app
	// away once when a day's pages were asked for within minutes.
	pauseMixPage = 10 * time.Second
	// mixPollEvery is how long the worker waits before asking again when no
	// task is free: another device holds them, or the server is between
	// stages.
	mixPollEvery = 3 * time.Second
	// mixRetryAfter is how long the app leaves the server and YouTube alone
	// after a run stopped on an error.
	mixRetryAfter = 10 * time.Minute
	// mixFailuresInARow is how many YouTube requests may fail one after
	// another before the worker stops for a while, rather than keep asking a
	// service that is not answering.
	mixFailuresInARow = 3
	// mixCardPrefix marks a Home card that opens one of the server's mixes;
	// the rest of its ID is the list's local ID.
	mixCardPrefix = "meiro-mix:"
	// mixSignInCard is the card that says the account's session ended, and
	// opens Settings to sign in again.
	mixSignInCard = mixCardPrefix + "sign-in"
	// mixRecheckEvery is how often a device that has today's lists asks
	// again, for the Daylist of the next part of the day or a new week.
	mixRecheckEvery = 30 * time.Minute
	// mixFallbackTZ is the time zone sent when the device's cannot be named.
	mixFallbackTZ = "Europe/Istanbul"
)

// mixHomeLists are the server's lists other than the Daily Mixes, in the
// order Home shows them, with the name a card has while the list is made.
var mixHomeLists = []struct{ list, name string }{
	{meirosync.MixListDaylist, "Daylist"},
	{meirosync.MixListDiscover, "Haftalık Keşif"},
	{meirosync.MixListRadar, "Yeni Çıkanlar Radarı"},
}

// mixState is what the app knows of the day's server-made mixes.
type mixState struct {
	// day is the local date the rest is of. status, done and total are the
	// server's last word on it.
	day         string
	status      string
	done, total int
	// lists is where each of the server's lists stands, from a server that
	// makes more than the Daily Mixes; checkedAt is when it was last asked.
	lists     []meirosync.MixList
	checkedAt time.Time
	// err is why the last run stopped, in Turkish like the rest of the mix,
	// and retryAt is when the app may try again.
	err     string
	retryAt time.Time
	// work is the one worker: asking, fetching and answering.
	work task
}

// errMixYouTube stops a run whose YouTube requests keep failing.
var errMixYouTube = errors.New("YouTube Music did not answer the mix's requests")

// errMixTurnedAway stops the YouTube requests of the mixes and of the import for
// the day.
var errMixTurnedAway = errors.New("YouTube is turning the mix's requests away")

// turnedAway reports whether err is YouTube refusing this network address,
// rather than one page failing.
func turnedAway(err error) bool {
	return errors.Is(err, youtube.ErrTurnedAway) || ytdlp.IsBotCheck(err.Error())
}

// meiroAccount says a Meiro account is set up on this device, signed in now or
// waiting to be. The server makes the Daily Mixes for it.
func (a *app) meiroAccount() bool { return a.settings.SyncEmail != "" }

// openHome asks for the day's mixes as Home opens.
func (a *app) openHome() { a.refreshMixes() }

// mixTick is run on a timer: while Home is shown, it takes up a run that
// stopped, or a new day's mixes.
func (a *app) mixTick() {
	if r, _ := a.route(); r.id == routeHome {
		a.refreshMixes()
	}
}

// refreshMixes asks the server for today's mixes and, while it makes them,
// does the fetching it asks for. It does nothing without a session, while a
// run is on its way, once today's are ready, and for a while after a run
// stopped on an error.
func (a *app) refreshMixes() {
	m := &a.mixes
	if a.sync.token == "" || m.work.busy() || time.Now().Before(m.retryAt) {
		return
	}
	day := today()
	if m.day == day && m.status == meirosync.MixesReady && (len(m.lists) == 0 || time.Since(m.checkedAt) < mixRecheckEvery) {
		return
	}
	if m.day != day {
		m.day, m.status, m.done, m.total, m.lists = day, "", 0, 0, nil
	}
	m.checkedAt = time.Now()
	tz := localTZ()
	client := &meirosync.Client{BaseURL: a.settings.SyncURL, Token: a.sync.token}
	yt, pace, sleep := a.ytClient(), a.pace, a.sleep
	stopped := a.settings.MixStoppedOn == day
	show := func(s meirosync.Mixes) func() {
		return func() {
			if s.Status == meirosync.MixesReady && m.status == meirosync.MixesBuilding {
				// The Daily Mixes are ready while the other lists are
				// made: the sync brings them now.
				a.pullChanges()
			}
			m.status, m.done, m.total, m.lists = s.Status, s.Done, s.Total, s.Lists
			a.page.rowsDirty = true
		}
	}
	startProgress(a, &m.work, mixTimeout, func(ctx context.Context, progress func(func())) (meirosync.Mixes, error) {
		report := func(s meirosync.Mixes) { progress(show(s)) }
		return buildMixes(ctx, client, yt, day, tz, stopped, pace, sleep, report)
	}, func(state meirosync.Mixes, err error) {
		if err != nil {
			log.Printf("mixes: %v", err)
			if a.endSyncSession(err) {
				return
			}
			if errors.Is(err, errMixTurnedAway) && !stopped {
				a.stopPagesToday()
			}
			m.err, m.retryAt = mixMessage(err), time.Now().Add(mixRetryAfter)
			a.page.rowsDirty = true
			return
		}
		m.status, m.done, m.total, m.lists, m.err = state.Status, state.Done, state.Total, state.Lists, ""
		switch state.Status {
		case meirosync.MixesReady:
			// The mixes are lists on the server now: the sync brings them.
			a.pullChanges()
		case meirosync.MixesFailed:
			m.err, m.retryAt = "Bugünün mix'leri hazırlanamadı.", time.Now().Add(mixRetryAfter)
		}
		a.page.rowsDirty = true
	})
}

// stopMixes ends the worker and forgets what it knew, as the session ends.
func (a *app) stopMixes() {
	m := &a.mixes
	m.work.stop()
	m.day, m.status, m.done, m.total, m.err, m.retryAt = "", "", 0, 0, "", time.Time{}
	m.lists, m.checkedAt = nil, time.Time{}
}

// buildMixes is one run of the worker, off the main thread. It asks for the
// day's mixes in the time zone tz and, while the server makes them or any of
// its other lists, leases its tasks, fetches each page with yt, a pause before
// every request, and sends the answer back, until they are ready. report
// shows each new count. With stopped, YouTube turned the device away earlier
// in the day: the server is still asked, as another device may have made the
// mixes, but no page is fetched.
func buildMixes(ctx context.Context, client *meirosync.Client, yt *youtube.Client, day, tz string, stopped bool, pace *pagePace, sleep func(context.Context, time.Duration) error, report func(meirosync.Mixes)) (meirosync.Mixes, error) {
	state, err := client.FetchMixes(ctx, day, tz)
	if err != nil {
		return state, err
	}
	report(state)
	failures := 0
	for state.Building() {
		if stopped {
			return state, errMixTurnedAway
		}
		tasks, err := client.LeaseMixTasks(ctx, meirosync.MixLease)
		if err != nil {
			return state, err
		}
		if len(tasks) == 0 {
			if err := sleep(ctx, mixPollEvery); err != nil {
				return state, err
			}
			if state, err = client.FetchMixes(ctx, day, tz); err != nil {
				return state, err
			}
			report(state)
			continue
		}
		for _, t := range tasks {
			var raw json.RawMessage
			fetchErr := pace.page(ctx, sleep, func() (err error) {
				raw, err = fetchMixPage(ctx, yt, t)
				return err
			})
			if ctx.Err() != nil {
				return state, ctx.Err()
			}
			var p meirosync.MixProgress
			if fetchErr != nil {
				failures++
				log.Printf("mixes: %s %q: %v", t.Kind, t.Arg, fetchErr)
				p, err = client.FailMixTask(ctx, t.ID, firstLine(fetchErr.Error()))
			} else {
				failures = 0
				p, err = client.AnswerMixTask(ctx, t.ID, raw)
			}
			switch {
			case err == nil && len(state.Lists) == 0:
				state.Status, state.Stage, state.Done, state.Total = p.Status, p.Stage, p.Done, p.Total
				report(state)
			case err == nil:
				// The progress is of the task's own list, which the
				// answer does not name: the lists are read again after
				// the batch.
			case answerRefused(err):
				// The server took the answer as a failed try, or the task
				// had already closed: the run goes on.
				log.Printf("mixes: answering %s: %v", t.ID, err)
			default:
				return state, err
			}
			if fetchErr != nil && turnedAway(fetchErr) {
				return state, errMixTurnedAway
			}
			if failures >= mixFailuresInARow {
				return state, errMixYouTube
			}
		}
		if len(state.Lists) > 0 {
			if state, err = client.FetchMixes(ctx, day, tz); err != nil {
				return state, err
			}
			report(state)
		}
	}
	return state, nil
}

// fetchMixPage makes the YouTube Music request a task asks for and returns the
// response as it came.
func fetchMixPage(ctx context.Context, yt *youtube.Client, t meirosync.MixTask) (json.RawMessage, error) {
	switch t.Kind {
	case meirosync.MixTaskRelated:
		return yt.RelatedRaw(ctx, t.Arg)
	case meirosync.MixTaskSearch:
		return yt.SearchRaw(ctx, t.Arg, youtube.SearchOptions{})
	case meirosync.MixTaskArtist, meirosync.MixTaskReleases:
		// Both are the artist's page: the server reads the latest releases
		// from the same response.
		return yt.ArtistRaw(ctx, t.Arg)
	case meirosync.MixTaskAlbum:
		return yt.AlbumRaw(ctx, t.Arg)
	}
	return nil, fmt.Errorf("unknown task kind %q", t.Kind)
}

// answerRefused says the server turned down one answer without the run being
// wrong: it could not read it, the task closed meanwhile, or it is gone. The
// session ending is not one of them.
func answerRefused(err error) bool {
	var api *meirosync.APIError
	return errors.As(err, &api) && api.Status >= 400 && api.Status < 500 && api.Status != http.StatusUnauthorized
}

// mixMessage says in one Turkish line why the mixes stopped.
func mixMessage(err error) string {
	switch {
	case errors.Is(err, errMixTurnedAway):
		return "YouTube bugünlük istekleri durdurdu, yarın yeniden denenecek."
	case errors.Is(err, errMixYouTube):
		return "YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek."
	case meirosync.Retryable(err):
		return "Sunucuya ulaşılamadı, biraz sonra yeniden denenecek."
	}
	return "Mix'ler şu an hazırlanamıyor, biraz sonra yeniden denenecek."
}

// serverMixes are the Daily Mixes the server made, in their order.
func (a *app) serverMixes() []library.Library {
	var out []library.Library
	for _, lib := range a.libraries.List() {
		if lib.Provider == meirosync.MixProvider && strings.HasPrefix(lib.ProviderID, "daily-mix-") {
			out = append(out, lib)
		}
	}
	slices.SortFunc(out, func(x, y library.Library) int { return mixSlot(x) - mixSlot(y) })
	return out
}

// mixSlot is the place a mix's provider id gives it, "daily-mix-3" being 3.
func mixSlot(lib library.Library) int {
	n, err := strconv.Atoi(strings.TrimPrefix(lib.ProviderID, "daily-mix-"))
	if err != nil {
		return 1 << 30
	}
	return n
}

// homeMixSections are the shelves Home leads with: for an account, the
// server's Daily Mixes and below them its other lists, else the device's own
// Daily mix. While the server makes today's mixes, a card says how far it is,
// and once the account's session ended, a card says so.
// A shelf with no card is left out.
func (a *app) homeMixSections() []youtube.MusicSection {
	if !a.meiroAccount() {
		if section, ok := a.dailyMixSection(); ok {
			return []youtube.MusicSection{section}
		}
		return nil
	}
	m := &a.mixes
	daily := youtube.MusicSection{Title: "Daily Mix"}
	if m.day == today() && m.status == meirosync.MixesBuilding {
		status := buildingLine(m.done, m.total)
		if m.err != "" {
			status = m.err
		}
		daily.Items = append(daily.Items, youtube.MusicItem{ID: mixCardPrefix, Kind: media.KindPlaylist, Title: "Daily Mix", Subtitle: status})
	} else {
		for _, lib := range a.serverMixes() {
			daily.Items = append(daily.Items, mixCard(lib))
		}
		if len(daily.Items) == 0 && m.err != "" {
			daily.Items = append(daily.Items, youtube.MusicItem{ID: mixCardPrefix, Kind: media.KindPlaylist, Title: "Daily Mix", Subtitle: m.err})
		}
	}
	if a.sync.expired {
		// Nothing new is made or synced until the account signs in again.
		signIn := youtube.MusicItem{ID: mixSignInCard, Kind: media.KindPlaylist, Title: "Oturumun kapandı", Subtitle: "Giriş yapmak için bas"}
		daily.Items = slices.Insert(daily.Items, 0, signIn)
	}
	lists := youtube.MusicSection{Title: "Senin için", Items: a.homeListCards()}
	return slices.DeleteFunc([]youtube.MusicSection{daily, lists}, func(s youtube.MusicSection) bool { return len(s.Items) == 0 })
}

// homeListCards are the cards of the server's lists other than the Daily
// Mixes: the list as the sync brought it, or while the server makes the
// period's, how far it is. A list the server has not started and that has no
// earlier period to show has no card.
func (a *app) homeListCards() []youtube.MusicItem {
	m := &a.mixes
	var out []youtube.MusicItem
	for _, l := range mixHomeLists {
		var state meirosync.MixList
		if m.day == today() {
			for _, s := range m.lists {
				if s.List == l.list {
					state = s
				}
			}
		}
		if state.Status == meirosync.MixesBuilding {
			status := buildingLine(state.Done, state.Total)
			if m.err != "" {
				status = m.err
			}
			out = append(out, youtube.MusicItem{ID: mixCardPrefix + "building:" + l.list, Kind: media.KindPlaylist, Title: l.name, Subtitle: status})
			continue
		}
		if lib, ok := a.serverList(meirosync.MixListProviderID(l.list)); ok {
			out = append(out, mixCard(lib))
		}
	}
	return out
}

// serverList is the one list the server made with the provider id given.
func (a *app) serverList(providerID string) (library.Library, bool) {
	for _, lib := range a.libraries.List() {
		if lib.Provider == meirosync.MixProvider && lib.ProviderID == providerID {
			return lib, true
		}
	}
	return library.Library{}, false
}

// mixCard is the Home card that opens one of the server's lists.
func mixCard(lib library.Library) youtube.MusicItem {
	return youtube.MusicItem{ID: mixCardPrefix + lib.ID, Kind: media.KindPlaylist, Title: lib.Name, Subtitle: lib.Subtitle, Thumbnail: lib.Picture()}
}

// buildingLine is what a card says while the server makes its list.
func buildingLine(done, total int) string {
	return "Hazırlanıyor · " + strconv.Itoa(done) + "/" + strconv.Itoa(total)
}

// localTZ is the IANA name of the device's time zone, which the server's
// Daylist and weeks go by: TZ when it names one, else the name Go gave the
// local zone, else the zone /etc/localtime links to, else mixFallbackTZ.
func localTZ() string {
	if name := strings.TrimPrefix(os.Getenv("TZ"), ":"); validTZ(name) {
		return name
	}
	if name := time.Local.String(); validTZ(name) {
		return name
	}
	if target, err := os.Readlink("/etc/localtime"); err == nil {
		if _, name, ok := strings.Cut(target, "zoneinfo/"); ok && validTZ(name) {
			return name
		}
	}
	return mixFallbackTZ
}

// validTZ says name is an IANA time zone name.
func validTZ(name string) bool {
	if name == "" || name == "Local" || strings.HasPrefix(name, "/") {
		return false
	}
	_, err := time.LoadLocation(name)
	return err == nil
}

// isMixCard says whether a card is one of Home's mix or server list cards.
func isMixCard(item youtube.MusicItem) bool { return strings.HasPrefix(item.ID, mixCardPrefix) }

// openMix opens the mix a card names, among the playlists. The card that
// stands for mixes still being made opens nothing, and the one that says the
// session ended opens Settings.
func (a *app) openMix(item youtube.MusicItem) {
	if item.ID == mixSignInCard {
		a.navigate(routeSettings)
		return
	}
	id := strings.TrimPrefix(item.ID, mixCardPrefix)
	if _, ok := a.libraries.Get(id); !ok {
		return
	}
	a.navigate(routeLibraries)
	a.libSelected = id
	a.page.rowsDirty = true
}
