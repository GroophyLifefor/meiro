package main

import (
	"github.com/elianiva/meiro/internal/library"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/youtube"
)

// A play is sent to the server with where it was started from, whether it
// began by itself, and why it ended. The queue holds the first, as its songs
// stay in it long after the page they were chosen on is gone, and every way of
// moving from one song to the next names the last: moveOn is the one place
// they become part of a play.

// playOrigin is where the songs of a queue were started from: all is the page
// or list the queue was made of, and songs, by key, the ones that came from
// elsewhere, as those queued by hand.
type playOrigin struct {
	all   meirosync.Origin
	songs map[string]meirosync.Origin
}

// playStart is how the current track was started.
type playStart struct {
	origin meirosync.Origin
	// automatic says it began by itself after the one before.
	automatic bool
}

// queueChose says a play that follows one ended by end was chosen by the
// queue, rather than by the listener.
func queueChose(end string) bool { return end == meirosync.EndNext || beganByItself(end) }

// beganByItself says a play that follows one ended by end began without the
// listener doing anything.
func beganByItself(end string) bool {
	return end == meirosync.EndFinished || end == meirosync.EndError
}

// moveOn files the play in progress, ended by end, and takes note of how the
// one of item starts. The same track started again by the listener, as after a
// failure, goes on with the play it has.
func (a *app) moveOn(item youtube.MusicItem, end string) {
	if a.current.Key() != item.Key() || end != meirosync.EndPicked {
		a.finishPlayRecord(end)
	}
	a.begun = playStart{origin: a.queue.originOf(item.Key()), automatic: beganByItself(end)}
}

// originOf is where a song of the queue was started from. What auto-play added
// after the chosen songs is a radio.
func (q *queue) originOf(key string) meirosync.Origin {
	if origin, ok := q.origin.songs[key]; ok {
		return origin
	}
	if _, ok := q.generated[key]; ok {
		return meirosync.Origin{Kind: meirosync.OriginRadio}
	}
	return q.origin.all
}

// setOrigin gives a song of the queue an origin of its own.
func (q *queue) setOrigin(key string, origin meirosync.Origin) {
	if q.origin.songs == nil {
		q.origin.songs = map[string]meirosync.Origin{}
	}
	q.origin.songs[key] = origin
}

// origins is the queue's origin with that of each song that has another
// written down, for a queue made of this one's songs.
func (q *queue) origins() playOrigin {
	out := playOrigin{all: q.origin.all, songs: map[string]meirosync.Origin{}}
	for _, item := range q.items {
		if origin := q.originOf(item.Key()); origin != q.origin.all {
			out.songs[item.Key()] = origin
		}
	}
	return out
}

// pageOrigin is the page shown, as the origin of what is started from it.
func (a *app) pageOrigin() meirosync.Origin {
	r, id := a.route()
	name := a.page.detail.title
	switch r.id {
	case routeHome:
		return meirosync.Origin{Kind: meirosync.OriginHome}
	case routeSearch:
		return meirosync.Origin{Kind: meirosync.OriginSearch, Name: a.search.submitted}
	case routeAlbum:
		return meirosync.Origin{Kind: meirosync.OriginAlbum, ID: id, Name: name}
	case routePlaylist:
		return meirosync.Origin{Kind: meirosync.OriginPlaylist, ID: id, Name: name}
	case routeArtist:
		return meirosync.Origin{Kind: meirosync.OriginArtist, ID: id, Name: name}
	case routeMBArtist:
		return meirosync.Origin{Kind: meirosync.OriginArtist, ID: id}
	case routeDownloads:
		return meirosync.Origin{Kind: meirosync.OriginDownloads}
	case routeHistory:
		return meirosync.Origin{Kind: meirosync.OriginHistory}
	case routeLibraries:
		if lib, ok := a.libraries.Get(a.libSelected); ok {
			return a.listOrigin(lib)
		}
	// The contract has no kind for these pages. A kind the server does not
	// know is kept as it is sent, so each goes by its own name.
	case routeExplore:
		return meirosync.Origin{Kind: "explore"}
	case routeLibrary:
		return meirosync.Origin{Kind: "library"}
	case routeRecap:
		return meirosync.Origin{Kind: "recap"}
	case routePodcast:
		return meirosync.Origin{Kind: "podcast", ID: id, Name: name}
	case routeNotFound, routeSettings, routeStats, routeFeedback:
	}
	return meirosync.Origin{}
}

// listOrigin is one of the app's lists as an origin: a mix, when the server or
// the app made it, or a list of the user's.
func (a *app) listOrigin(lib library.Library) meirosync.Origin {
	id := a.libraryServerID(lib)
	switch {
	case lib.ServerMade():
		return meirosync.Origin{Kind: meirosync.OriginMix, ID: lib.ProviderID, Name: lib.Name}
	case lib.ID == a.settings.DailyMixID || id == meirosync.DailyMixID():
		return meirosync.Origin{Kind: meirosync.OriginMix, ID: "daily-mix", Name: lib.Name}
	}
	return meirosync.Origin{Kind: meirosync.OriginList, ID: id, Name: lib.Name}
}

// collectionOrigin is the album, playlist or artist an item names as an
// origin, for one played from its card without opening its page.
func collectionOrigin(item youtube.MusicItem) meirosync.Origin {
	target := item.Target()
	origin := meirosync.Origin{ID: target.ID, Name: item.Title}
	switch target.Kind {
	case youtube.TargetAlbum:
		origin.Kind = meirosync.OriginAlbum
	case youtube.TargetPlaylist:
		origin.Kind = meirosync.OriginPlaylist
	case youtube.TargetArtist:
		origin.Kind = meirosync.OriginArtist
	case youtube.TargetPodcast:
		origin.Kind = "podcast"
	case youtube.TargetTrack, youtube.TargetNone:
		return meirosync.Origin{}
	}
	return origin
}

// playAs starts an item as playFrom does, from an origin other than the page
// shown. A song chosen from a search is also what the search was for.
func (a *app) playAs(origin meirosync.Origin, item youtube.MusicItem, tracks []youtube.MusicItem, index int, options youtube.UpNextOptions, source string) {
	if origin.Kind == meirosync.OriginSearch && item.Key() != "" && item.IsTrack() {
		a.rememberSong(item)
	}
	if origin.Kind == meirosync.OriginSearch && item.Key() != "" && origin.Name != "" {
		a.signal(meirosync.Signal{Kind: meirosync.SignalSearchPick, Text: origin.Name, Track: signalTrack(item)})
	}
	a.playQueue(playOrigin{all: origin}, item, tracks, index, options, source)
}

// playQueueAt starts the song at a place of the queue, which keeps its songs
// and where they came from.
func (a *app) playQueueAt(index int) {
	q := &a.queue
	if index < 0 || index >= q.len() {
		return
	}
	a.playQueue(q.origins(), q.at(index), q.items, index, youtube.UpNextOptions{}, q.source)
}

// rowOrigin is where the song of a row was found: the related songs, the
// queue, or the page the row is on.
func (a *app) rowOrigin(item youtube.MusicItem, o songOptions) meirosync.Origin {
	switch {
	case o.related:
		return meirosync.Origin{Kind: meirosync.OriginRelated}
	case o.played:
		return meirosync.Origin{Kind: meirosync.OriginHistory}
	case o.list == "queue":
		return a.queue.originOf(item.Key())
	}
	return a.pageOrigin()
}

// enqueueFrom adds a song to the queue from the menu of a row.
func (a *app) enqueueFrom(item youtube.MusicItem, o songOptions, playNext bool) {
	kind := meirosync.SignalQueueAdd
	if playNext {
		kind = meirosync.SignalQueueNext
	}
	origin := a.rowOrigin(item, o)
	a.signal(meirosync.Signal{Kind: kind, Track: signalTrack(item), Origin: &origin})
	a.enqueue(item, playNext)
}
