package mix

import (
	"strings"

	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/taste"
)

// SongsOf reads the songs of a related page, as youtube.ParseBrowse gives it.
func SongsOf(r *media.BrowseResult) []Song {
	if r == nil {
		return nil
	}
	var out []Song
	add := func(items []media.Item) {
		for _, it := range items {
			if it.IsTrack() {
				out = append(out, Song{ID: it.VideoID, Title: it.Title, Artist: itemArtist(it)})
			}
		}
	}
	add(r.Items)
	for _, s := range r.Sections {
		add(s.Items)
	}
	return out
}

func itemArtist(it media.Item) string {
	if it.Artist != "" {
		return it.Artist
	}
	a, _, _ := strings.Cut(it.Subtitle, " • ")
	return strings.TrimSpace(a)
}

// SearchQuery is what to search for to find an artist's page: the first name
// of a credit such as "A, B" or "A & B".
func SearchQuery(artist string) string {
	parts := strings.FieldsFunc(artist, func(r rune) bool { return r == ',' || r == '&' })
	if len(parts) == 0 {
		return strings.TrimSpace(artist)
	}
	return strings.TrimSpace(parts[0])
}

// ArtistID is the browse ID of the artist page a search for query found: the
// first artist result named as the query is, or "".
func ArtistID(r *media.SearchResult, query string) string {
	if r == nil {
		return ""
	}
	for _, it := range append([]media.Item{r.TopResult}, r.Items...) {
		if strings.HasPrefix(it.BrowseID, "UC") && taste.ArtistKey(it.Title) == taste.ArtistKey(query) && (it.Kind == media.KindArtist || it.Kind == media.KindMusicItem) {
			return it.BrowseID
		}
	}
	return ""
}

// SimilarArtists are the artists an artist's page names on its "Benzer
// sanatçılar" ("Fans might also like") shelf.
func SimilarArtists(r *media.BrowseResult) []string {
	if r == nil {
		return nil
	}
	var names []string
	for _, sec := range r.Sections {
		t := strings.ToLower(sec.Title)
		if strings.Contains(t, "benzer sanatçı") || strings.Contains(t, "fans") {
			for _, it := range sec.Items {
				names = append(names, it.Title)
			}
		}
	}
	return names
}
