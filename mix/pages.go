package mix

import (
	"cmp"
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
				out = append(out, Song{ID: it.VideoID, Title: it.Title, Artist: itemArtist(it), Thumbnail: it.Thumbnail})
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

// Release is one release on an artist's page. An artist's page gives only
// the year a release came out, no date.
type Release struct {
	// ID is the release's browse ID (MPREb_...), the Arg of a KindAlbum task.
	ID    string `json:"id"`
	Title string `json:"title"`
	// Kind is "album", "single" or "ep".
	Kind string `json:"kind"`
	// Year is 0 when the page gives none.
	Year int `json:"year"`
}

// ReleasesOf reads the releases of an artist's page: its "Albümler"
// ("Albums") and "Single'lar ve EP'ler" ("Singles & EPs") shelves, in the
// page's order, newest first. A release on both shelves is listed once.
func ReleasesOf(r *media.BrowseResult) []Release {
	if r == nil {
		return nil
	}
	out := []Release{}
	seen := map[string]bool{}
	for _, sec := range r.Sections {
		shelf := releaseShelf(sec.Title)
		if shelf == "" {
			continue
		}
		for _, it := range sec.Items {
			if !media.IsAlbumID(it.BrowseID) || seen[it.BrowseID] {
				continue
			}
			seen[it.BrowseID] = true
			kind := shelf
			if kind == "single" && strings.HasPrefix(strings.ToUpper(strings.TrimSpace(it.Subtitle)), "EP") {
				kind = "ep"
			}
			out = append(out, Release{ID: it.BrowseID, Title: it.Title, Kind: kind, Year: lastYear(it.Subtitle)})
		}
	}
	return out
}

// releaseShelf is the kind of release a shelf of an artist's page holds, by
// its title in Turkish or English, or "" for another shelf.
func releaseShelf(title string) string {
	t := strings.ToLower(title)
	switch {
	case strings.Contains(t, "single") || strings.Contains(t, "ep'ler") || t == "eps":
		return "single"
	case strings.HasPrefix(t, "albüm") || strings.HasPrefix(t, "album"):
		return "album"
	}
	return ""
}

// lastYear is the last four-digit year in a subtitle such as "Single • 2024".
func lastYear(s string) int {
	year := 0
	for _, f := range strings.FieldsFunc(s, func(r rune) bool { return r < '0' || r > '9' }) {
		if len(f) == 4 && (f[0] == '1' || f[0] == '2') {
			year = int(f[0]-'0')*1000 + int(f[1]-'0')*100 + int(f[2]-'0')*10 + int(f[3]-'0')
		}
	}
	return year
}

// AlbumSongs reads the songs of a release's page: the tracks of its track
// list, not of the shelves under it ("Other versions", "Releases for you").
// A track whose byline names no artist is left with an empty Artist; the
// caller knows whose release it is. A track without a cover of its own has the
// release's.
func AlbumSongs(r *media.BrowseResult) []Song {
	if r == nil {
		return nil
	}
	out := []Song{}
	for _, sec := range r.Sections {
		if sec.Kind != "musicShelfRenderer" && sec.Kind != "musicPlaylistShelfRenderer" {
			continue
		}
		for _, it := range sec.Items {
			if it.IsTrack() && it.VideoID != "" {
				out = append(out, Song{ID: it.VideoID, Title: it.Title, Artist: it.Artist, Thumbnail: cmp.Or(it.Thumbnail, r.Thumbnail)})
			}
		}
	}
	return out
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
