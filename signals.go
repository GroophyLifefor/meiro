package main

import (
	"encoding/json"
	"errors"
	"log"
	"os"
	"slices"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/fsutil"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/m3"
	"github.com/elianiva/meiro/mix"
	"github.com/elianiva/meiro/taste"
	"github.com/elianiva/meiro/youtube"
)

// signal files one thing the listener did with the sync, which sends it with
// the plays.
func (a *app) signal(s meirosync.Signal) {
	if a.sync.outbox == nil {
		return
	}
	s.ClientSignalID, s.Device, s.At = meirosync.NewID(), a.device, time.Now()
	if s.Origin != nil && s.Origin.Kind == "" {
		s.Origin = nil
	}
	a.sync.outbox.AddSignal(s)
}

// signalTrack is a song as a signal names it. Its artist is empty when no list
// has named one.
func signalTrack(item youtube.MusicItem) *meirosync.Track {
	track := syncTrack(item, item.Title, creditedArtist(item), int64(parseDuration(item.Duration)/time.Millisecond))
	track.Thumbnail = item.Thumbnail
	return &track
}

// creditedArtist is the artist a song names, or "" when its byline names the
// kind and the views instead, as a video's does.
func creditedArtist(item youtube.MusicItem) string {
	artist := itemArtist(item)
	if item.Artist == "" && mix.BadArtist(item.Subtitle) || mix.BadArtist(artist) {
		return ""
	}
	return artist
}

// dislikeState is what the listener does not want recommended. It is kept on
// this device, in path, and with a Meiro account the server's word on it is
// taken over at each sync.
type dislikeState struct {
	path string
	set  meirosync.Dislikes
	// unwanted matches a song against set.
	unwanted func(title, artist string) bool
	load     task
	// told says the log has it that the server keeps no dislikes.
	told bool
}

// openDislikes reads the dislikes kept at path. A missing or unreadable file
// is none.
func (a *app) openDislikes(path string) {
	a.dislikes.path = path
	data, err := os.ReadFile(path)
	if err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			log.Printf("reading the dislikes: %v", err)
		}
		return
	}
	var set meirosync.Dislikes
	if err := json.Unmarshal(data, &set); err != nil {
		log.Printf("the dislikes are not readable, starting without: %v", err)
		return
	}
	a.dislikes.use(set)
}

// use makes set the dislikes.
func (d *dislikeState) use(set meirosync.Dislikes) {
	d.set = set
	out := mix.Dislikes{Artists: set.Artists}
	for _, t := range set.Tracks {
		out.Songs = append(out.Songs, mix.Song{Title: t.Title, Artist: t.Artist})
	}
	d.unwanted = out.Match()
}

// setDislikes makes set the dislikes, on disk too, and takes what it names out
// of what is about to be recommended.
func (a *app) setDislikes(set meirosync.Dislikes) {
	a.dislikes.use(set)
	if path := a.dislikes.path; path != "" {
		// A small file, written where it is changed, so two changes cannot
		// land in the wrong order.
		data, err := json.Marshal(set)
		if err == nil {
			err = fsutil.WriteFileAtomic(path, data, 0o600)
		}
		if err != nil {
			log.Printf("saving the dislikes: %v", err)
		}
	}
	a.recs.picks = slices.DeleteFunc(a.recs.picks, func(p recPick) bool { return a.unwanted(p.Item) })
	changed := false
	for i := a.queue.len() - 1; i > a.queue.index; i-- {
		item := a.queue.at(i)
		if _, generated := a.queue.generated[item.Key()]; generated && a.unwanted(item) && a.queue.remove(i) {
			changed = true
		}
	}
	if changed {
		a.queueChanged()
	}
}

// unwanted says a song is not to be recommended.
func (a *app) unwanted(item youtube.MusicItem) bool {
	return a.dislikes.unwanted != nil && a.dislikes.unwanted(item.Title, creditedArtist(item))
}

// recommendable leaves out of items the songs not to be recommended.
func (a *app) recommendable(items []youtube.MusicItem) []youtube.MusicItem {
	return slices.DeleteFunc(slices.Clone(items), a.unwanted)
}

// applyDislike is set after one signal of the listener's.
func applyDislike(set meirosync.Dislikes, s meirosync.Signal) meirosync.Dislikes {
	set.Tracks, set.Artists = slices.Clone(set.Tracks), slices.Clone(set.Artists)
	switch s.Kind {
	case meirosync.SignalDislike, meirosync.SignalUndislike:
		if s.Track == nil {
			break
		}
		key := taste.TrackKey(s.Track.Title, s.Track.Artist)
		set.Tracks = slices.DeleteFunc(set.Tracks, func(t meirosync.DislikedTrack) bool { return taste.TrackKey(t.Title, t.Artist) == key })
		if s.Kind == meirosync.SignalDislike {
			set.Tracks = append(set.Tracks, meirosync.DislikedTrack{Title: s.Track.Title, Artist: s.Track.Artist})
		}
	case meirosync.SignalDislikeArtist, meirosync.SignalUndislikeArtist:
		key := taste.ArtistKey(s.Artist)
		set.Artists = slices.DeleteFunc(set.Artists, func(name string) bool { return taste.ArtistKey(name) == key })
		if s.Kind == meirosync.SignalDislikeArtist {
			set.Artists = append(set.Artists, s.Artist)
		}
	}
	return set
}

// dislike carries out one of the four dislike kinds: here at once, and on the
// account's other devices with the next sync.
func (a *app) dislike(s meirosync.Signal) {
	a.signal(s)
	// An answer on its way may be from before this one was sent.
	a.dislikes.load.stop()
	a.setDislikes(applyDislike(a.dislikes.set, s))
	a.syncNow()
}

// songDisliked and artistDisliked say what the menu offers to undo.
func (a *app) songDisliked(item youtube.MusicItem) bool {
	key := taste.TrackKey(item.Title, creditedArtist(item))
	return slices.ContainsFunc(a.dislikes.set.Tracks, func(t meirosync.DislikedTrack) bool { return taste.TrackKey(t.Title, t.Artist) == key })
}

func (a *app) artistDisliked(artist string) bool {
	key := taste.ArtistKey(artist)
	return slices.ContainsFunc(a.dislikes.set.Artists, func(name string) bool { return taste.ArtistKey(name) == key })
}

// dislikeMenuItems are the song menu's say on recommendations: the song, and
// its artist when it names one. Each turns into its undoing once chosen, and
// the notice offers that too.
func (a *app) dislikeMenuItems(c *ui.Context, item youtube.MusicItem, o songOptions, done func()) {
	if !item.IsTrack() || item.Title == "" || item.IsEpisode() {
		return
	}
	origin := a.rowOrigin(item, o)
	offer := func(disliked bool, dislike, undo meirosync.Signal, what, name string) {
		dislike.Origin, undo.Origin = &origin, &origin
		if disliked {
			if m3.MenuItem(c, "Recommend this "+what+" again", m3.IconCheckCircle).Clicked() {
				a.dislike(undo)
				a.notice = "“" + name + "” can be recommended again"
				done()
			}
			return
		}
		if m3.MenuItem(c, "Don't recommend this "+what, m3.IconBlock).Clicked() {
			a.dislike(dislike)
			a.notice = "“" + name + "” will not be recommended"
			a.noticeUndo = func() { a.dislike(undo) }
			done()
		}
	}
	track := signalTrack(item)
	offer(a.songDisliked(item),
		meirosync.Signal{Kind: meirosync.SignalDislike, Track: track},
		meirosync.Signal{Kind: meirosync.SignalUndislike, Track: track}, "song", item.Title)
	if artist := creditedArtist(item); artist != "" {
		offer(a.artistDisliked(artist),
			meirosync.Signal{Kind: meirosync.SignalDislikeArtist, Artist: artist},
			meirosync.Signal{Kind: meirosync.SignalUndislikeArtist, Artist: artist}, "artist", artist)
	}
}

// pullDislikes takes over the account's dislikes, which the signals sent from
// this device are part of by now. One given since then still waits, and is put
// on top. A server too old to keep them leaves this device's own in place.
func (a *app) pullDislikes() {
	d := &a.dislikes
	if a.sync.token == "" || d.load.busy() {
		return
	}
	client := &meirosync.Client{BaseURL: a.settings.SyncURL, Token: a.sync.token}
	startTask(a, &d.load, syncCallTimeout, client.FetchDislikes, func(set meirosync.Dislikes, err error) {
		if err != nil {
			if !meirosync.NotOffered(err) {
				log.Printf("sync: reading the dislikes: %v", err)
				a.endSyncSession(err)
			} else if !d.told {
				d.told = true
				log.Print("sync: the server does not keep dislikes yet, using this device's")
			}
			return
		}
		for _, s := range a.sync.outbox.Signals() {
			set = applyDislike(set, s)
		}
		if !slices.Equal(set.Tracks, d.set.Tracks) || !slices.Equal(set.Artists, d.set.Artists) {
			a.setDislikes(set)
		}
	})
}
