package main

import (
	"context"
	"time"
)

// pagePace is the turn the background readers of YouTube Music take: the mixes
// and the import of the lists. There is one for the app, so pages are asked for
// one at a time and pauseMixPage apart, whoever asks.
type pagePace struct {
	turn chan struct{}
}

func newPagePace() *pagePace { return &pagePace{turn: make(chan struct{}, 1)} }

// page waits for its turn and for the pause, and then runs read.
func (p *pagePace) page(ctx context.Context, sleep func(context.Context, time.Duration) error, read func() error) error {
	select {
	case p.turn <- struct{}{}:
	case <-ctx.Done():
		return ctx.Err()
	}
	defer func() { <-p.turn }()
	if err := sleep(ctx, pauseMixPage); err != nil {
		return err
	}
	return read()
}

// stopPagesToday keeps the mixes and the import from asking YouTube for more
// today, because it turned one of them away.
func (a *app) stopPagesToday() {
	a.settings.MixStoppedOn = today()
	a.saveSettings()
	a.mixes.work.stop()
	if a.imports.work.busy() {
		a.stopImport()
		a.imports.err = mixMessage(errMixTurnedAway)
	}
}
