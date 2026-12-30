package main

import (
	"strconv"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/history"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/youtube"
)

// The queue's panel shows, from the top: the songs this computer really
// played, faded, then the song playing, then what follows it. The songs a list
// holds before the one playing are not shown: a list started from its middle
// never played them.

// playedLimit bounds the played songs above the current one. The rest are on
// the history page.
const playedLimit = 50

// playedSong is one song played before the current one, and its place in the
// history.
type playedSong struct {
	item  youtube.MusicItem
	place int
}

// playedMemo holds the played songs the panel last showed and what they were
// read from: the panel builds on every frame, and they change only when a
// song starts or the history does.
type playedMemo struct {
	songs   []playedSong
	entries int
	last    time.Time
	device  string
	current string
	valid   bool
}

// playedSongs are the songs played on this computer before the current one,
// oldest first. A song played several times in a row is there once, and the
// play of the current song is not there.
func (a *app) playedSongs() []playedSong {
	var last time.Time
	if n := len(a.history); n > 0 {
		last = a.history[n-1].PlayedAt
	}
	memo := &a.nowPlaying.played
	current := a.current.Key()
	if memo.valid && memo.entries == len(a.history) && memo.last.Equal(last) && memo.device == a.device && memo.current == current {
		return memo.songs
	}
	*memo = playedMemo{entries: len(a.history), last: last, device: a.device, current: current, valid: true}
	after := current
	for i := len(a.history) - 1; i >= 0 && len(memo.songs) < playedLimit; i-- {
		e := a.history[i]
		if a.deviceName(e) != thisComputer || neverHeard(e) {
			continue
		}
		item := historyItem(e)
		if item.Key() == "" || item.Key() == after {
			continue
		}
		after = item.Key()
		memo.songs = append(memo.songs, playedSong{item: item, place: i})
	}
	for i, j := 0, len(memo.songs)-1; i < j; i, j = i+1, j-1 {
		memo.songs[i], memo.songs[j] = memo.songs[j], memo.songs[i]
	}
	return memo.songs
}

// neverHeard says a play ended before any of it was heard. How much was heard
// of a play from before plays were timed is not known.
func neverHeard(e history.Entry) bool { return e.EventID != "" && e.PlayedMS == 0 }

// replay plays a song played before again, now. The queue goes on after it as
// it would have.
func (a *app) replay(item youtube.MusicItem) {
	item = a.withDefaultSource(item)
	a.clearQueueSelection()
	a.queue.insertNow(item, a.settings.AutoPlay)
	a.queue.setOrigin(item.Key(), meirosync.Origin{Kind: meirosync.OriginHistory})
	a.learnCredits(item)
	a.start(item)
}

// queueRows are the rows of the queue's panel: played songs, then the queue
// from its current track on, with the divider before the generated tracks. It
// translates between those rows and the places in the queue.
type queueRows struct {
	q      *queue
	played int
}

func (a *app) queueRows() queueRows { return queueRows{q: &a.queue, played: len(a.playedSongs())} }

// hidden is how many rows of the queue's own list, its earlier tracks, the
// panel leaves out.
func (r queueRows) hidden() int { return r.q.rowOf(r.q.index) }

// len is how many rows the panel shows.
func (r queueRows) len() int { return r.played + r.q.rows() - r.hidden() }

// isDivider reports whether a row is the divider.
func (r queueRows) isDivider(row int) bool {
	return row >= r.played && r.q.isDivider(row-r.played+r.hidden())
}

// trackAt is the place in the queue a row shows, and false for a played song,
// the divider, or a row past the end.
func (r queueRows) trackAt(row int) (int, bool) {
	if row < r.played {
		return 0, false
	}
	return r.q.trackAt(row - r.played + r.hidden())
}

// rowOf is the row that shows a place in the queue, or -1 for a track before
// the current one.
func (r queueRows) rowOf(index int) int {
	if index < r.q.index {
		return -1
	}
	return r.played + r.q.rowOf(index) - r.hidden()
}

// key is the identity of a row that shows a track of the queue or the divider,
// including repeated occurrences of the same track.
func (r queueRows) key(row int) string {
	if r.isDivider(row) {
		return "queue-recommendations"
	}
	if index, ok := r.trackAt(row); ok {
		return itemKey("queue", r.q.at(index)) + "#" + strconv.Itoa(index)
	}
	return ""
}

// move carries out a drag of rows to before the row to. The played songs and
// the current track stay where they are, and nothing goes above them.
func (r queueRows) move(rows []int, to int) bool {
	first := r.played + 1
	moving := make([]int, 0, len(rows))
	for _, row := range rows {
		if row >= first {
			moving = append(moving, row-r.played+r.hidden())
		}
	}
	return r.q.moveRows(moving, max(to, first)-r.played+r.hidden())
}

// playedRow is a song played before the current one, in the queue's panel.
func (a *app) playedRow(c *ui.Context, song playedSong, compact bool) {
	a.songRow(c, song.item, nil, songOptions{
		list: "played", position: song.place, track: -1, compact: compact, doublePress: true, dim: true, played: true,
	})
}
