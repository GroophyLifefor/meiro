package main

import (
	"strconv"
	"time"

	"github.com/egoist/mygo/ui"
	"github.com/egoist/mygo/ui/chart"

	"github.com/elianiva/meiro/internal/history"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/m3"
	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

// recordHistory remembers a track once playback starts. It runs on the main
// thread; the write goes off it. The play is given a stable event ID at once,
// so the same play is one event however often it is sent to the server.
func (a *app) recordHistory(item youtube.MusicItem) string {
	if item.Key() == "" {
		return ""
	}
	a.loadHistory()
	artist := item.Artist
	if artist == "" {
		artist = item.Subtitle
	}
	entry := history.Entry{
		VideoID:    streamKey(item),
		Title:      item.Title,
		Artist:     artist,
		Source:     string(resolveSource(item)),
		DurationMS: int64(parseDuration(item.Duration) / time.Millisecond),
		Thumbnail:  item.Thumbnail,
		Device:     a.device,
		EventID:    meirosync.NewID(),
		PlayedAt:   time.Now(),
	}
	a.history = history.Append(a.history, entry)
	a.saveHistory()
	return entry.EventID
}

// playRecord follows the play being written to the history, to measure how
// much of it was heard and to file it for syncing once it ends. One playRecord
// is one play; the zero value follows nothing.
type playRecord struct {
	active  bool
	eventID string
	watch   history.Watch
	// start is how the play began.
	start playStart
}

// beginPlayRecord starts a play: one still in progress is filed as left for
// it, the new one is added to the history, and the clock on it starts.
func (a *app) beginPlayRecord(item youtube.MusicItem) {
	a.finishPlayRecord(meirosync.EndPicked)
	if id := a.recordHistory(item); id != "" {
		a.record = playRecord{active: true, eventID: id, start: a.begun}
	}
}

// observeRecord adds a sample of the playing track to the play in progress.
func (a *app) observeRecord(at time.Time, position time.Duration) {
	if !a.record.active {
		return
	}
	a.record.watch.Observe(at, position)
	if i := a.entryIndex(a.record.eventID); i >= 0 {
		a.history[i].PlayedMS = int64(a.record.watch.Listened() / time.Millisecond)
	}
}

// breakRecord says the sound stopped flowing between samples: a pause or a
// stall is not listening.
func (a *app) breakRecord() {
	if a.record.active {
		a.record.watch.Break()
	}
}

// finishPlayRecord files the play in progress: how much of it was heard, why
// it ended, and the event the sync sends. A track that broke off ended by that
// error, whatever is done after it.
func (a *app) finishPlayRecord(end string) {
	if !a.record.active {
		return
	}
	if a.playErr != "" && end != meirosync.EndFinished {
		end = meirosync.EndError
	}
	a.record.active = false
	i := a.entryIndex(a.record.eventID)
	if i < 0 {
		return
	}
	a.history[i].PlayedMS = int64(a.record.watch.Listened() / time.Millisecond)
	a.history[i].Completed = end == meirosync.EndFinished
	a.saveHistory()
	event := playEvent(a.history[i])
	automatic := a.record.start.automatic
	event.EndReason, event.Automatic = end, &automatic
	if origin := a.record.start.origin; origin.Kind != "" {
		event.Origin = &origin
	}
	a.fileEvent(event)
}

// entryIndex is the place of a history entry by its event ID, newest first.
func (a *app) entryIndex(id string) int {
	for i := len(a.history) - 1; i >= 0; i-- {
		if a.history[i].EventID == id {
			return i
		}
	}
	return -1
}

// queueEvent files a play of the history with the sync.
func (a *app) queueEvent(e history.Entry) { a.fileEvent(playEvent(e)) }

// fileEvent hands a finished play to the sync, which sends it when the server
// is reachable. A play with no event ID was recorded before plays were synced,
// and is left out.
func (a *app) fileEvent(e meirosync.Event) {
	if a.sync.outbox != nil && e.ClientEventID != "" {
		a.sync.outbox.AddEvent(e)
	}
}

// playEvent is a play of the history as the server takes it.
func playEvent(e history.Entry) meirosync.Event {
	track := meirosync.TrackFor(media.Source(e.Source), e.VideoID, "", e.Title, e.Artist, e.DurationMS)
	track.Thumbnail = e.Thumbnail
	return meirosync.Event{
		ClientEventID: e.EventID,
		Track:         track,
		PlayedMS:      e.PlayedMS,
		DurationMS:    e.DurationMS,
		Completed:     e.Completed,
		Device:        e.Device,
		PlayedAt:      e.PlayedAt,
	}
}

// loadHistory starts reading the history once, off the main thread: the file
// holds thousands of entries. Plays recorded before the read finishes are
// kept behind what it brings, and written with it.
func (a *app) loadHistory() {
	if a.historyLoaded || a.historyLoading {
		return
	}
	a.historyLoading = true
	path := a.historyPath
	spawn(a, func() []history.Entry { return history.Read(path) }, func(entries []history.Entry) {
		pending := len(a.history) > 0
		if a.historyDiscard {
			entries, pending, a.historyDiscard = nil, true, false
		}
		a.history, _ = history.Merge(entries, a.history)
		if !a.historyDropThrough.IsZero() {
			// The history was cleared, on another device, while this read
			// was on its way: what it brought from before is gone.
			var dropped int
			a.history, dropped = history.DropThrough(a.history, a.historyDropThrough)
			a.historyDropThrough = time.Time{}
			pending = pending || dropped > 0
		}
		a.historyLoaded, a.historyLoading = true, false
		if pending {
			a.saveHistory()
		}
	})
}

// saveHistory hands the history to the writer, which writes it off the main
// thread, in order, and keeps its own copy.
func (a *app) saveHistory() {
	if a.historyPath == "" || !a.historyLoaded {
		return
	}
	a.historyWriter.Save(a.historyPath, a.history)
}

// clearHistory forgets every play, on disk too. When an account is signed in
// it is the account's history that is cleared, on every device: the plays that
// wait to be sent are let go, and the server is told, now or, when it cannot
// be reached, with the next sync.
func (a *app) clearHistory() {
	clearedAt := time.Now()
	a.history = nil
	a.stats.valid, a.historyPlays.valid = false, false
	if a.sync.outbox != nil {
		a.sync.outbox.DropEventsThrough(clearedAt)
		a.sync.outbox.DropSignalsThrough(clearedAt)
	}
	if a.settings.SyncEmail != "" {
		a.settings.HistoryClearPending = clearedAt
		a.saveSettings()
		a.syncNow()
	}
	if !a.historyLoaded {
		// The read that is on its way would bring the old plays back: it
		// drops them and writes the empty history instead.
		a.historyDiscard = true
		a.loadHistory()
		return
	}
	a.saveHistory()
}

// dropHistoryThrough removes the plays that happened at or before at, the time
// the account's history was cleared at from some device, and says whether any
// went. A history still being read is trimmed when the read ends.
func (a *app) dropHistoryThrough(at time.Time) bool {
	if !a.historyLoaded {
		if at.After(a.historyDropThrough) {
			a.historyDropThrough = at
		}
	}
	var n int
	a.history, n = history.DropThrough(a.history, at)
	a.stats.valid, a.historyPlays.valid = false, false
	if n == 0 {
		return false
	}
	a.saveHistory()
	return true
}

// statsMemo holds the summary the stats page last built, and what it was built
// from. The page rebuilds on every frame of an animation, but the history only
// changes when a track starts.
type statsMemo struct {
	summary history.Summary
	entries int
	last    time.Time
	days    int
	today   int
	valid   bool
}

// statsSummary returns the summary of the history over days days ending
// today, folding the history again only when it has changed.
func (a *app) statsSummary(now time.Time, days int) history.Summary {
	var last time.Time
	if n := len(a.history); n > 0 {
		last = a.history[n-1].PlayedAt
	}
	memo := &a.stats
	today := history.CalendarDay(now)
	if memo.valid && memo.entries == len(a.history) && memo.last.Equal(last) && memo.days == days && memo.today == today {
		return memo.summary
	}
	*memo = statsMemo{
		summary: history.Summarize(a.history, now, days),
		entries: len(a.history), last: last, days: days, today: today, valid: true,
	}
	return memo.summary
}

// statsRanges are the day counts the stats page offers.
var statsRanges = []int{7, 14, 30}

// statsPage shows listening totals, a chart of plays per day, and the most
// played tracks and artists, all from the local history.
func (a *app) statsPage(c *ui.Context) {
	summary := a.statsSummary(c.Now(), a.statsRange)
	ui.Scroll(c).Grow(1).Padding(0, pageGutter, a.clearance()).Children(func() {
		ui.Column(c).MaxWidth(780).Gap(16).Children(func() {
			ui.Row(c).Gap(16).AlignItems(ui.Center).Children(func() {
				m3.Text(c, m3.BodyMedium, "From the plays in your listening history.").Grow(1).MinWidth(0).TextColor(m3.Of(c).Scheme.OnSurfaceVariant)
				if m3.Button(c, m3.ButtonSpec{Label: "History", Kind: m3.Tonal, Key: "stats-history"}).Clicked() {
					a.navigate(routeHistory)
				}
				labels := []string{"7 days", "14 days", "30 days"}
				picked := 1
				for i, days := range statsRanges {
					if a.statsRange == days {
						picked = i
					}
				}
				if m3.ButtonGroup(c, "stats-range", &picked, labels, nil) {
					a.statsRange = statsRanges[picked]
				}
			})
			if summary.Plays == 0 && a.historyLoaded {
				// Nothing to retry: the history is read from this device, and
				// only listening fills it.
				a.message(c, m3.IconTrending, "No plays yet", "Songs you listen to in Meiro are counted here, for the last "+strconv.Itoa(a.statsRange)+" days.", "", nil)
				return
			}
			a.statsTotals(c, summary)
			a.playsChart(c, summary)
			a.topList(c, "Most played", summary.TopTracks, true)
			a.topList(c, "Top artists", summary.TopArtists, false)
		})
	})
}

// statsTotals shows the headline numbers.
func (a *app) statsTotals(c *ui.Context, summary history.Summary) {
	sc := m3.Of(c).Scheme
	ui.Row(c).Gap(16).Children(func() {
		for _, total := range []struct{ value, label string }{
			{strconv.Itoa(summary.Plays), "plays"},
			{strconv.Itoa(summary.Artists), "artists"},
		} {
			ui.Column(c).Grow(1).Basis(0).MinWidth(0).Padding(20).Gap(4).Radius(m3.ExtraLarge).
				Background(sc.SurfaceContainerLow).Children(func() {
				m3.EmphasizedText(c, m3.DisplaySmall, total.value)
				m3.Text(c, m3.BodyMedium, total.label).TextColor(sc.OnSurfaceVariant)
			})
		}
	})
}

// playsChart draws the plays of each day as bars, using ui/chart scales.
func (a *app) playsChart(c *ui.Context, summary history.Summary) {
	sc := m3.Of(c).Scheme
	a.settingsCard(c, "Plays per day", m3.IconTrending, func() {
		most := 1
		labels := make([]string, len(summary.ByDay))
		for i, d := range summary.ByDay {
			most = max(most, d.Plays)
			labels[i] = d.Day.Format("Jan 2")
		}
		x := chart.NewBand(labels...).Padding(0.35, 0.2)
		y := chart.NewLinear(0, float64(most)).Nice(4)
		chart.Plot(c, chart.Axes{Left: y.Ticks(4)}, func(area ui.Element) {
			area.Height(180)
			for i, d := range summary.ByDay {
				span := x.Band(i)
				height := y.Span(0, float64(d.Plays))
				bar := chart.Rect(c, span, height)
				fill := sc.Primary
				if d.Plays == 0 {
					fill = sc.SurfaceContainerHighest
				}
				bar.Background(fill).Radius(m3.Small)
			}
		}).Label("Plays per day").Gap(8)
	})
}

// topList names the most played tracks or artists with their counts.
func (a *app) topList(c *ui.Context, title string, counts []history.Count, showArtist bool) {
	if len(counts) == 0 {
		return
	}
	a.settingsCard(c, title, m3.IconMusicNote, func() {
		ui.Column(c).Gap(4).Children(func() {
			for i, tc := range counts {
				ui.Row(c).Gap(12).AlignItems(ui.Center).Padding(8, 4).Children(func() {
					m3.Text(c, m3.TitleMedium, strconv.Itoa(i+1)+".").Width(28).Shrink(0).TextColor(m3.Of(c).Scheme.OnSurfaceVariant)
					ui.Column(c).Grow(1).MinWidth(0).Children(func() {
						name := tc.Title
						if name == "" {
							name = "Unknown track"
						}
						m3.EmphasizedText(c, m3.BodyLarge, name).SingleLine().Tooltip(name)
						if showArtist && tc.Artist != "" {
							m3.Text(c, m3.BodySmall, tc.Artist).SingleLine().Tooltip(tc.Artist).TextColor(m3.Of(c).Scheme.OnSurfaceVariant)
						}
					})
					m3.Text(c, m3.LabelLarge, pluralPlays(tc.Plays)).TextColor(m3.Of(c).Scheme.OnSurfaceVariant)
				})
			}
		})
	})
}

// pluralPlays names a play count.
func pluralPlays(n int) string {
	if n == 1 {
		return "1 play"
	}
	return strconv.Itoa(n) + " plays"
}
