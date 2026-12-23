package main

import (
	"errors"
	"path/filepath"
	"testing"
	"time"

	"github.com/elianiva/meiro/internal/library"
	"github.com/elianiva/meiro/internal/playstate"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/youtube"
)

// filedPlays sends what the app has filed to a fake server, and returns every
// play the server has by now, oldest first.
func filedPlays(t *testing.T, a *app, server *serverState) []meirosync.PlayedEvent {
	t.Helper()
	syncBoth(t, a)
	server.mu.Lock()
	defer server.mu.Unlock()
	return append([]meirosync.PlayedEvent(nil), server.plays...)
}

// credited are tracks that name an artist, as a play needs to be sent.
func credited(ids ...string) []youtube.MusicItem {
	items := tracks(ids...)
	for i := range items {
		items[i].Artist, items[i].Kind = "Artist", youtube.KindTrack
	}
	return items
}

// Every way of leaving a song says so in its play, and the play after it says
// whether it began by itself.
func TestAPlaySaysWhyItEndedAndHowItBegan(t *testing.T) {
	server := newServerState()
	a := signedInToServer(t, server)
	r := &resolved{err: map[string]error{"broken": errors.New("Video unavailable")}}
	useStreams(t, a, r)
	a.router.Push("/home")

	q := credited("a", "b", "c", "d", "broken", "e", "f")
	a.playFrom(q[0], q, 0, youtube.UpNextOptions{}, "Home")
	a.trackEnded()                         // a ran out, b followed
	a.advance()                            // b skipped, c
	a.previous()                           // c left for b again
	a.start(a.queue.moveTo(3))             // d chosen from the queue
	a.advance()                            // d skipped; broken does not play, so e follows it
	a.failPlayback(a.current, "test", "x") // e broke off
	a.skipUnplayable(a.current)            // and f took over
	a.stopAtQueueEnd()                     // the system asked to stop
	a.togglePlay()                         // f again, from the start
	a.finishPlayRecord(meirosync.EndStopped)

	want := []struct {
		id, end   string
		automatic bool
	}{
		{"a", "finished", false},
		{"b", "next", true},
		{"c", "previous", false},
		{"b", "picked", false},
		{"d", "next", false},
		{"e", "error", true},
		{"f", "stopped", true},
		{"f", "stopped", false},
	}
	got := filedPlays(t, a, server)
	if len(got) != len(want) {
		t.Fatalf("%d plays, want %d: %+v", len(got), len(want), got)
	}
	for i, w := range want {
		e := got[i]
		if e.Track.ProviderTrackID != w.id || e.EndReason != w.end || e.Automatic == nil || *e.Automatic != w.automatic {
			t.Errorf("play %d = %s %s automatic %v, want %+v", i, e.Track.ProviderTrackID, e.EndReason, e.Automatic, w)
		}
		if e.Completed != (w.end == "finished") {
			t.Errorf("play %d of %s ended %s with completed %t", i, w.id, w.end, e.Completed)
		}
		if e.Origin == nil || e.Origin.Kind != "home" {
			t.Errorf("play %d came from %+v, want home", i, e.Origin)
		}
	}
}

// A song the player takes over with, without a pause, ends the one before it as
// finished, though no end of it is ever seen.
func TestAPlayFollowedWithoutAPauseIsFinished(t *testing.T) {
	a, _ := tonesApp(t, 1)
	q := credited("a", "b")
	a.play(q[0], q)
	followsWithoutPause(t, a, "b")
	if len(a.history) != 2 || !a.history[0].Completed {
		t.Fatalf("history = %+v, want a finished", a.history)
	}
	if !a.record.active || !a.record.start.automatic {
		t.Errorf("b's play = %+v, want one begun by itself", a.record)
	}
}

func TestAPlaySaysWhereItWasStarted(t *testing.T) {
	a, _ := playbackApp(t)
	song := credited("s")[0]
	from := func() meirosync.Origin { return a.record.start.origin }
	reset := func() { a.advanceAfter(meirosync.EndPicked); a.current = youtube.MusicItem{} }
	origin := func(kind, id, name string) meirosync.Origin {
		return meirosync.Origin{Kind: kind, ID: id, Name: name}
	}

	own, _ := a.libraries.Create("Mine")
	addSong(t, a, own.ID, "s")
	mix, _ := a.libraries.AddRemote("11111111-1111-4111-8111-111111111111", library.RemoteList{Name: "Daylist", Provider: meirosync.MixProvider, ProviderID: "daylist"}, time.Now())
	addSong(t, a, mix.ID, "s")

	for _, tc := range []struct {
		name string
		do   func()
		want meirosync.Origin
	}{
		{"a list's play button", func() { a.playLibrary(own.ID) }, origin("list", meirosync.LibraryID(own.ID), "Mine")},
		{"a row of a list", func() {
			a.navigate(routeLibraries)
			a.libSelected = own.ID
			a.activate(song, []youtube.MusicItem{song})
		}, origin("list", meirosync.LibraryID(own.ID), "Mine")},
		{"a mix of the server's", func() { a.playLibrary(mix.ID) }, origin("mix", "daylist", "Daylist")},
		{"a radio", func() { a.startRadio(song, "k") }, origin("radio", "", song.Title)},
		{"a link", func() { a.playVideoID("other") }, origin("link", "", "")},
		{"the queue of an idle app", func() { a.enqueue(song, false) }, origin("queue", "", "")},
		{"the downloads", func() {
			a.navigate(routeDownloads)
			a.playFrom(song, nil, 0, youtube.UpNextOptions{}, "Downloads")
		}, origin("downloads", "", "")},
		{"the history", func() {
			a.navigate(routeHistory)
			a.activate(song, []youtube.MusicItem{song})
		}, origin("history", "", "")},
		{"a search", func() {
			a.runSearchFrom("duman")
			a.activate(song, []youtube.MusicItem{song})
		}, origin("search", "", "duman")},
	} {
		tc.do()
		if got := from(); got != tc.want {
			t.Errorf("%s: origin = %+v, want %+v", tc.name, got, tc.want)
		}
		reset()
	}
}

// A song queued by hand came from the queue and one auto-play added from a
// radio, whatever the queue was started from; both hold after a restart.
func TestSongsOfAQueueKeepTheirOwnOrigin(t *testing.T) {
	a, _ := playbackApp(t)
	path := filepath.Join(t.TempDir(), "playback.json")
	a.playSave.writer.Path = path
	a.router.Push("/home")
	q := credited("a", "b")
	a.playFrom(q[0], q, 0, youtube.UpNextOptions{}, "Home")
	a.enqueue(credited("byhand")[0], true)
	a.queue.appendGenerated(credited("radio"))
	check := func(q *queue, when string) {
		t.Helper()
		for id, want := range map[string]string{"a": "home", "b": "home", "byhand": "queue", "radio": "radio"} {
			if got := q.originOf(id).Kind; got != want {
				t.Errorf("%s: %s came from %q, want %q", when, id, got, want)
			}
		}
	}
	check(&a.queue, "at first")
	a.savePlayback(0)
	a.playSave.writer.Wait()
	b, _ := playbackApp(t)
	b.restorePlayback(path)
	check(&b.queue, "after a restart")
	b.playQueueAt(b.queue.find("byhand"))
	check(&b.queue, "after a row of the queue was chosen")
	if b.record.start.origin.Kind != "queue" {
		t.Errorf("the row chosen came from %+v", b.record.start.origin)
	}

	// A queue saved before origins were kept has none, and its plays none.
	var old queue
	old.restore(playstate.State{Items: q, RecStart: -1})
	if got := old.originOf("a"); got != (meirosync.Origin{}) {
		t.Errorf("an old queue's origin = %+v", got)
	}
}
