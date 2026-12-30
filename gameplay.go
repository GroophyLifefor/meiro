package main

import (
	"context"
	"log"
	"slices"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/games"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/m3"
)

// gameListEvery is how often the server is asked whether its list of games
// changed.
const gameListEvery = 24 * time.Hour

// gameplay notes which game runs and when, so that what each person listens to
// while playing it can be learned. It only gathers: nothing is recommended by
// it yet.
type gameplay struct {
	recorder *games.Recorder
	// look reads what runs, which a test sets.
	look func() games.Snapshot
	load task
	// listAt is when the server's list was last read.
	listAt time.Time
}

func newGameplay() gameplay {
	return gameplay{recorder: games.Open("", ""), look: games.Look}
}

// noteGames looks at what runs now.
func (a *app) noteGames() {
	if !a.settings.Games {
		return
	}
	recorder, look := a.games.recorder, a.games.look
	a.run(func() { recorder.Observe(time.Now(), look()) })
}

// setGames turns the noting on or off. A game under way ends with it.
func (a *app) setGames(on bool) {
	a.settings.Games = on
	a.saveSettings()
	if !on {
		recorder := a.games.recorder
		a.run(recorder.Stop)
	}
}

// syncGames is sendGames, unless the user turned sending by itself off.
func (a *app) syncGames() {
	if a.settings.SyncEnabled {
		a.sendGames()
	}
}

// sendGames sends the sessions that are over and, once a day, reads the list of
// games. An older server has neither, which is nothing to report.
func (a *app) sendGames() {
	g := &a.games
	if !a.settings.Games || a.sync.token == "" || g.load.busy() {
		return
	}
	client := &meirosync.Client{BaseURL: a.settings.SyncURL, Token: a.sync.token}
	recorder, now := g.recorder, time.Now()
	readList := now.Sub(g.listAt) >= gameListEvery
	startTask(a, &g.load, noTimeout, func(ctx context.Context) (struct{}, error) {
		if readList {
			list, changed, err := client.FetchGameList(ctx, recorder.ListVersion())
			if err != nil {
				return struct{}{}, err
			}
			if changed {
				recorder.SetList(list)
			}
		}
		for batch := range slices.Chunk(recorder.Unsent(), meirosync.MaxBatch) {
			if err := client.PushGames(ctx, batch); err != nil {
				return struct{}{}, err
			}
			recorder.MarkSent(batch)
		}
		return struct{}{}, nil
	}, func(_ struct{}, err error) {
		if err != nil {
			if !meirosync.NotOffered(err) {
				log.Printf("sync: games: %v", err)
				a.endSyncSession(err)
			}
			return
		}
		if readList {
			g.listAt = now
		}
	})
}

// gamesSetting is the switch for noting the games.
func (a *app) gamesSetting(c *ui.Context) {
	ui.Row(c).Gap(16).AlignItems(ui.Center).Children(func() {
		settingLabel(c, "Games you play", "While a game runs, Meiro notes its name and the time, to learn what you listen to in each game. "+
			"A program that may be a game is noted by its name too. Both go to your Meiro account, where the server's administrator sees them.").Grow(1)
		on := a.settings.Games
		if m3.Switch(c, &on, "Note the games you play").Changed() {
			a.setGames(on)
		}
	})
}
