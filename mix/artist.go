package mix

import (
	"regexp"
	"strings"

	"github.com/elianiva/meiro/taste"
)

// A card's byline read as the artist: "Video • 1.6M views" names the kind
// and the view count, no one. A client once stored such a line as a song's
// artist, so a play or a page can carry it.
var (
	kindLine  = regexp.MustCompile(`(?i)^(video|song|şarkı|single|ep|albüm|album|episode|bölüm)\s*•`)
	countLine = regexp.MustCompile(`(?i)\d[\d.,]*\s*(k|m|b|b\.|mn|milyon|bin|mr)?\s*(views|view|görüntüleme|izlenme)\s*$`)
)

// BadArtist reports whether artist is a card's byline rather than a name.
func BadArtist(artist string) bool {
	a := strings.TrimSpace(artist)
	return kindLine.MatchString(a) || countLine.MatchString(a)
}

// Dislikes are what the listener asked never to be given: songs, matched by
// title and artist so a recording at two providers is one, and whole artists.
type Dislikes struct {
	Songs   []Song
	Artists []string
}

// names splits a credit such as "A, B & C" into the artists it names.
var names = regexp.MustCompile(`\s*(?:,|&|\bfeat\.?|\bft\.?|\bve\b)\s+`)

// Match returns the test for a song that must not be recommended, for a caller
// that recommends songs of its own.
func (d Dislikes) Match() func(title, artist string) bool { return d.without() }

// without returns the test for a song no list may hold: its artist is a
// byline, or the listener disliked it or one of the artists it is credited to.
func (d Dislikes) without() func(title, artist string) bool {
	songs, artists := map[string]bool{}, map[string]bool{}
	for _, s := range d.Songs {
		songs[taste.TrackKey(s.Title, s.Artist)] = true
	}
	for _, a := range d.Artists {
		artists[taste.ArtistKey(a)] = true
	}
	delete(songs, "")
	delete(artists, "")
	return func(title, artist string) bool {
		if BadArtist(artist) || songs[taste.TrackKey(title, artist)] || artists[taste.ArtistKey(artist)] {
			return true
		}
		if len(artists) == 0 {
			return false
		}
		for _, name := range names.Split(artist, -1) {
			if artists[taste.ArtistKey(name)] {
				return true
			}
		}
		return false
	}
}

// withoutUnwanted leaves out every play, saved song and page song that no list
// may hold. A byline would be shown as the song's artist and made a seed
// artist, and a disliked song or artist must neither come back nor bring its
// like.
func withoutUnwanted(in Input) Input {
	bad := in.Dislikes.without()
	in.Plays = keep(in.Plays, func(p taste.Play) bool { return !bad(p.Title, p.Artist) })
	in.Saved = keep(in.Saved, func(s taste.Signal) bool { return !bad(s.Title, s.Artist) })
	good := func(s Song) bool { return !bad(s.Title, s.Artist) }
	in.Avoid = keep(in.Avoid, good)
	if in.Pages != nil {
		pages := make(map[string]Page, len(in.Pages))
		for id, p := range in.Pages {
			p.Songs = keep(p.Songs, good)
			pages[id] = p
		}
		in.Pages = pages
	}
	if in.Albums != nil {
		albums := make(map[string][]Song, len(in.Albums))
		for id, songs := range in.Albums {
			albums[id] = keep(songs, good)
		}
		in.Albums = albums
	}
	return in
}

// keep returns the items good holds for, in a new slice.
func keep[T any](items []T, good func(T) bool) []T {
	if items == nil {
		return nil
	}
	out := make([]T, 0, len(items))
	for _, it := range items {
		if good(it) {
			out = append(out, it)
		}
	}
	return out
}
