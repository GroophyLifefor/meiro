package main

import (
	"slices"
	"testing"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/history"
	meirosync "github.com/elianiva/meiro/internal/sync"
)

func heardPlay(id, video, title, device string, played time.Duration, at time.Time) history.Entry {
	return history.Entry{
		EventID: id, VideoID: video, Title: title, Artist: "Band", Source: "ytm", Device: device,
		PlayedMS: played.Milliseconds(), DurationMS: 180_000, PlayedAt: at,
	}
}

// playedApp plays c of a list a b c d e, after two songs of another list.
func playedApp(t *testing.T) *app {
	t.Helper()
	a, _ := playbackApp(t)
	a.device, a.historyLoaded = "laptop", true
	now := time.Now().Add(-time.Hour)
	a.history = []history.Entry{
		heardPlay("1", "p1", "Played One", "laptop", time.Minute, now),
		heardPlay("2", "x", "Phone Song", "phone", time.Minute, now.Add(time.Minute)),
		heardPlay("3", "n", "Never Heard", "laptop", 0, now.Add(2*time.Minute)),
		heardPlay("4", "p2", "Played Two", "", time.Minute, now.Add(3*time.Minute)),
		heardPlay("5", "p2", "Played Two", "laptop", time.Minute, now.Add(4*time.Minute)),
		heardPlay("6", "c", "Track c", "laptop", time.Minute, now.Add(5*time.Minute)),
	}
	list := tracks("a", "b", "c", "d", "e")
	a.queue.replace(list[2], list, 2, "Album")
	a.current = list[2]
	return a
}

// Above the current song are the songs this computer played, whichever list
// they came from, and not the earlier songs of a list started in its middle.
func TestQueueShowsWhatReallyPlayedAboveTheCurrentSong(t *testing.T) {
	a := playedApp(t)
	tt := ui.NewTester(a.view, 1280, 800)
	tt.Frame()
	a.openPlayer(tabQueue, false)
	tt.Frame()
	tt.Advance(time.Second)
	mustShow(t, tt, "Played One", "Played Two", "Track d", "Track e")
	for _, hidden := range []string{"Track a", "Track b", "Phone Song", "Never Heard"} {
		if tt.HasText(hidden) {
			t.Errorf("the queue shows %q: %q", hidden, tt.Texts())
		}
	}
	texts := tt.Texts()
	if one, two, next := indexOfText(texts, "Played One"), indexOfText(texts, "Played Two"), indexOfText(texts, "Track d"); one > two || two > next {
		t.Errorf("the rows are out of order: %q", texts)
	}

	// Another list keeps them, and the song it took over from joins them.
	list := tracks("k", "l")
	a.queue.replace(list[0], list, 0, "Other")
	a.current = list[0]
	tt.Frame()
	mustShow(t, tt, "Played Two", "Track c", "Track l")

	// Clearing the history clears them too.
	a.clearHistory()
	tt.Frame()
	if tt.HasText("Played Two") || !tt.HasText("Track l") {
		t.Errorf("after clearing the history: %q", tt.Texts())
	}
}

// Choosing a played song plays it, and the queue goes on as it would have.
func TestReplayingAPlayedSongKeepsTheQueue(t *testing.T) {
	a := playedApp(t)
	a.settings.AutoPlay = false
	a.queue.insert(tracks("n")[0], true, false)
	tt := ui.NewTester(a.view, 1280, 800)
	tt.Frame()
	a.openPlayer(tabQueue, false)
	tt.Frame()
	tt.Advance(time.Second)
	if err := tt.Click("Played One"); err != nil {
		t.Fatal(err)
	}
	if a.current.VideoID != "c" {
		t.Fatalf("a single press started %q", a.current.VideoID)
	}
	if err := tt.Click("Played One"); err != nil {
		t.Fatal(err)
	}
	if a.current.VideoID != "p1" || a.queue.current().VideoID != "p1" {
		t.Fatalf("a double press plays %q, the queue is at %q", a.current.VideoID, a.queue.current().VideoID)
	}
	if got := ids(a.queue.items); !slices.Equal(got, []string{"a", "b", "c", "p1", "n", "d", "e"}) {
		t.Errorf("the queue is %v", got)
	}
	if next, ok := a.queue.next(false, repeatOff); !ok || a.queue.at(next).VideoID != "n" || a.queue.playNext != "n" {
		t.Errorf("the song to play next was lost: %d %v %q", next, ok, a.queue.playNext)
	}
	if got := a.queue.originOf("p1").Kind; got != meirosync.OriginHistory {
		t.Errorf("the play came from %q", got)
	}
}

// Dragging works on the songs to come: the played ones and the current one
// stay, and nothing goes above them.
func TestDraggingLeavesPlayedSongsAlone(t *testing.T) {
	a := playedApp(t)
	rows := a.queueRows()
	if rows.played != 2 || rows.len() != 5 || rows.rowOf(2) != 2 || rows.rowOf(0) != -1 {
		t.Fatalf("played %d, %d rows, current on %d, hidden on %d", rows.played, rows.len(), rows.rowOf(2), rows.rowOf(0))
	}
	a.moveQueue([]int{0}, 4)
	a.moveQueue([]int{2}, 5)
	if got := ids(a.queue.items); !slices.Equal(got, []string{"a", "b", "c", "d", "e"}) || a.queue.index != 2 {
		t.Fatalf("a played song or the current one was dragged: %v at %d", got, a.queue.index)
	}
	a.moveQueue([]int{rows.rowOf(4)}, 0)
	if got := ids(a.queue.items); !slices.Equal(got, []string{"a", "b", "c", "e", "d"}) || a.queue.index != 2 {
		t.Errorf("a drag to the top gave %v at %d", got, a.queue.index)
	}
}

// A song can be in the queue twice, as one played again is: a drag must not
// take the earlier copy for the one playing.
func TestDraggingWithASongTwiceKeepsItsPlace(t *testing.T) {
	q := newQueue()
	list := tracks("a", "b", "a", "c", "d")
	q.replace(list[2], list, 2, "Album")
	if !q.moveRows([]int{4}, 3) || q.index != 2 || !slices.Equal(ids(q.items), []string{"a", "b", "a", "d", "c"}) {
		t.Errorf("after the drag: %v at %d", ids(q.items), q.index)
	}
}
