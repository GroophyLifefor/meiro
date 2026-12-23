package main

import (
	"context"
	"log"
	"time"

	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

const (
	// lengthsStartDelay leaves the app's opening to the pages it shows.
	lengthsStartDelay = 10 * time.Second
	lengthsTimeout    = 30 * time.Second
	// lengthsRetryAfter is how long a failed request keeps the next one away.
	lengthsRetryAfter = time.Hour
)

// lengthFill finds the lengths the tracks of the lists lack. Some pages of
// YouTube Music give none, the ones most songs of the mixes come from among
// them, so those tracks join a list without one.
type lengthFill struct {
	work    task
	retryAt time.Time
	// asked holds the tracks YouTube Music was asked about since the app
	// opened: one it gave no length for is not asked about again.
	asked map[string]bool
}

// fillLengths is run on a timer. It asks YouTube Music, in one request, for the
// lengths the lists lack, and does nothing when none is missing.
func (a *app) fillLengths() {
	f := &a.lengths
	if a.libraries == nil || f.work.busy() || time.Now().Before(f.retryAt) || a.settings.MixStoppedOn == today() {
		return
	}
	var ids []string
	for _, id := range a.libraries.WithoutLength(media.SourceYTM) {
		if !f.asked[id] && len(ids) < youtube.MaxLengths {
			ids = append(ids, id)
		}
	}
	if len(ids) == 0 {
		return
	}
	yt := a.ytClient()
	startTask(a, &f.work, lengthsTimeout, func(ctx context.Context) (map[string]string, error) {
		return yt.Lengths(ctx, ids)
	}, func(lengths map[string]string, err error) {
		if err != nil {
			log.Printf("lengths: asking for %d: %v", len(ids), err)
			f.retryAt = time.Now().Add(lengthsRetryAfter)
			if turnedAway(err) {
				a.stopPagesToday()
			}
			return
		}
		if f.asked == nil {
			f.asked = map[string]bool{}
		}
		for _, id := range ids {
			f.asked[id] = true
		}
		found := make(map[string]int64, len(lengths))
		for id, text := range lengths {
			found[id] = parseDuration(text).Milliseconds()
		}
		filled, err := a.libraries.FillLengths(media.SourceYTM, found)
		if err != nil {
			log.Printf("lengths: keeping them: %v", err)
		}
		log.Printf("lengths: %d of %d found, %d list entries filled", len(lengths), len(ids), filled)
		if filled > 0 {
			a.page.rowsDirty = true
		}
	})
}
