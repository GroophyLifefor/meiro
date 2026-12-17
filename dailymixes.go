package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/elianiva/meiro/internal/library"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

// With a Meiro account, the Daily Mixes are made by the server, so every device
// of the account shows the same ones. The server never asks YouTube itself: it
// gives this device the pages it needs as tasks, two at a time, the device
// fetches each with its own YouTube Music client, spaced like every other
// request it makes, and sends the response back as it came. The mixes then
// arrive as lists through the sync, marked as the server's. A device without
// an account keeps making its own Daily mix (recommendations.go).

const (
	// mixTimeout bounds one run of the worker. A day's mixes take a few
	// minutes of fetching; a run cut off by it is taken up again later.
	mixTimeout = 30 * time.Minute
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
)

// mixState is what the app knows of the day's server-made mixes.
type mixState struct {
	// day is the local date the rest is of. status, done and total are the
	// server's last word on it.
	day         string
	status      string
	done, total int
	// err is why the last run stopped, in Turkish like the rest of the mix,
	// and retryAt is when the app may try again.
	err     string
	retryAt time.Time
	// work is the one worker: asking, fetching and answering.
	work task
}

// errMixYouTube stops a run whose YouTube requests keep failing.
var errMixYouTube = errors.New("YouTube Music did not answer the mix's requests")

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
	if m.day == day && m.status == meirosync.MixesReady {
		return
	}
	if m.day != day {
		m.day, m.status, m.done, m.total = day, "", 0, 0
	}
	client := &meirosync.Client{BaseURL: a.settings.SyncURL, Token: a.sync.token}
	yt, sleep := a.ytClient(), a.sleep
	startProgress(a, &m.work, mixTimeout, func(ctx context.Context, progress func(func())) (meirosync.Mixes, error) {
		report := func(s meirosync.Mixes) {
			progress(func() {
				m.status, m.done, m.total = s.Status, s.Done, s.Total
				a.page.rowsDirty = true
			})
		}
		return buildMixes(ctx, client, yt, day, sleep, report)
	}, func(state meirosync.Mixes, err error) {
		if err != nil {
			log.Printf("mixes: %v", err)
			if a.endSyncSession(err) {
				return
			}
			m.err, m.retryAt = mixMessage(err), time.Now().Add(mixRetryAfter)
			a.page.rowsDirty = true
			return
		}
		m.status, m.done, m.total, m.err = state.Status, state.Done, state.Total, ""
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
}

// buildMixes is one run of the worker, off the main thread. It asks for the
// day's mixes and, while the server makes them, leases its tasks, fetches each
// page with yt, a pause before every request, and sends the answer back,
// until they are ready. report shows each new count.
func buildMixes(ctx context.Context, client *meirosync.Client, yt *youtube.Client, day string, sleep func(context.Context, time.Duration) error, report func(meirosync.Mixes)) (meirosync.Mixes, error) {
	state, err := client.FetchMixes(ctx, day)
	if err != nil {
		return state, err
	}
	report(state)
	failures := 0
	for state.Status == meirosync.MixesBuilding {
		tasks, err := client.LeaseMixTasks(ctx, meirosync.MixLease)
		if err != nil {
			return state, err
		}
		if len(tasks) == 0 {
			if err := sleep(ctx, mixPollEvery); err != nil {
				return state, err
			}
			if state, err = client.FetchMixes(ctx, day); err != nil {
				return state, err
			}
			report(state)
			continue
		}
		for _, t := range tasks {
			if err := sleep(ctx, pauseYouTube); err != nil {
				return state, err
			}
			raw, fetchErr := fetchMixPage(ctx, yt, t)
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
			case err == nil:
				state.Status, state.Stage, state.Done, state.Total = p.Status, p.Stage, p.Done, p.Total
				report(state)
			case answerRefused(err):
				// The server took the answer as a failed try, or the task
				// had already closed: the run goes on.
				log.Printf("mixes: answering %s: %v", t.ID, err)
			default:
				return state, err
			}
			if failures >= mixFailuresInARow {
				return state, errMixYouTube
			}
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
	case meirosync.MixTaskArtist:
		return yt.ArtistRaw(ctx, t.Arg)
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
		if lib.Provider == meirosync.MixProvider {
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

// homeMixSection is what Home leads with: the server's Daily Mixes for an
// account, or the device's own Daily mix without one. While the server makes
// today's, a card says how far it is.
func (a *app) homeMixSection() (youtube.MusicSection, bool) {
	if !a.meiroAccount() {
		return a.dailyMixSection()
	}
	m := &a.mixes
	section := youtube.MusicSection{Title: "Daily Mix"}
	if m.day == today() && m.status == meirosync.MixesBuilding {
		status := "Hazırlanıyor · " + strconv.Itoa(m.done) + "/" + strconv.Itoa(m.total)
		if m.err != "" {
			status = m.err
		}
		section.Items = append(section.Items, youtube.MusicItem{ID: mixCardPrefix, Kind: media.KindPlaylist, Title: "Daily Mix", Subtitle: status})
		return section, true
	}
	for _, lib := range a.serverMixes() {
		section.Items = append(section.Items, youtube.MusicItem{
			ID: mixCardPrefix + lib.ID, Kind: media.KindPlaylist, Title: lib.Name, Subtitle: lib.Subtitle, Thumbnail: lib.Picture(),
		})
	}
	if len(section.Items) == 0 && m.err != "" {
		section.Items = append(section.Items, youtube.MusicItem{ID: mixCardPrefix, Kind: media.KindPlaylist, Title: "Daily Mix", Subtitle: m.err})
	}
	return section, len(section.Items) > 0
}

// isMixCard says whether a card is one of the Daily Mix cards of Home.
func isMixCard(item youtube.MusicItem) bool { return strings.HasPrefix(item.ID, mixCardPrefix) }

// openMix opens the mix a card names, among the playlists. The card that
// stands for mixes still being made opens nothing.
func (a *app) openMix(item youtube.MusicItem) {
	id := strings.TrimPrefix(item.ID, mixCardPrefix)
	if _, ok := a.libraries.Get(id); !ok {
		return
	}
	a.navigate(routeLibraries)
	a.libSelected = id
	a.page.rowsDirty = true
}
