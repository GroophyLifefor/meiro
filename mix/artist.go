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

// withoutBadArtists leaves out every play, saved song and page song whose
// artist is a byline: the song would show that line as its artist, and its
// plays would make a seed artist of it.
func withoutBadArtists(in Input) Input {
	in.Plays = keepGood(in.Plays, func(p taste.Play) string { return p.Artist })
	in.Saved = keepGood(in.Saved, func(s taste.Signal) string { return s.Artist })
	in.Avoid = keepGood(in.Avoid, func(s Song) string { return s.Artist })
	if in.Pages != nil {
		pages := make(map[string]Page, len(in.Pages))
		for id, p := range in.Pages {
			p.Songs = keepGood(p.Songs, func(s Song) string { return s.Artist })
			pages[id] = p
		}
		in.Pages = pages
	}
	if in.Albums != nil {
		albums := make(map[string][]Song, len(in.Albums))
		for id, songs := range in.Albums {
			albums[id] = keepGood(songs, func(s Song) string { return s.Artist })
		}
		in.Albums = albums
	}
	return in
}

func keepGood[T any](items []T, artist func(T) string) []T {
	bad := false
	for _, it := range items {
		if BadArtist(artist(it)) {
			bad = true
			break
		}
	}
	if !bad {
		return items
	}
	out := make([]T, 0, len(items))
	for _, it := range items {
		if !BadArtist(artist(it)) {
			out = append(out, it)
		}
	}
	return out
}
