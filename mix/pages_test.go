package mix

import (
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"

	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

func TestSongsOfReadsTheTracksOfAPage(t *testing.T) {
	page := &media.BrowseResult{
		Items: []media.Item{{Kind: media.KindTrack, VideoID: "v1", Title: "Bir", Artist: "Ada", Thumbnail: "https://covers/v1"}},
		Sections: []media.Section{
			{Title: "Bunları da beğenebilirsiniz", Items: []media.Item{
				{Kind: media.KindTrack, VideoID: "v2", Title: "İki", Subtitle: "Bora • 3:12"},
				{Kind: media.KindAlbum, BrowseID: "MPREb_x", Title: "Albüm"},
			}},
			{Title: "Benzer sanatçılar", Items: []media.Item{{Kind: media.KindArtist, BrowseID: "UCcem", Title: "Cem"}}},
		},
	}
	want := []Song{{ID: "v1", Title: "Bir", Artist: "Ada", Thumbnail: "https://covers/v1"}, {ID: "v2", Title: "İki", Artist: "Bora"}}
	if got := SongsOf(page); !reflect.DeepEqual(got, want) {
		t.Errorf("SongsOf = %+v, want %+v", got, want)
	}
	if got := SimilarArtists(page); !reflect.DeepEqual(got, []string{"Cem"}) {
		t.Errorf("SimilarArtists = %v, want [Cem]", got)
	}
	if SongsOf(nil) != nil || SimilarArtists(nil) != nil {
		t.Error("a missing page has songs or artists")
	}
}

func TestArtistIDFindsTheArtistNamedAsTheQuery(t *testing.T) {
	res := &media.SearchResult{
		TopResult: media.Item{Kind: media.KindAlbum, BrowseID: "MPREb_a", Title: "Ada"},
		Items: []media.Item{
			{Kind: media.KindArtist, BrowseID: "UCother", Title: "Ada Başka"},
			{Kind: media.KindArtist, BrowseID: "UCada", Title: "ADA"},
		},
	}
	if got := ArtistID(res, SearchQuery("Ada, Bora & Cem")); got != "UCada" {
		t.Errorf("ArtistID = %q, want UCada", got)
	}
	if got := ArtistID(res, "Deniz"); got != "" {
		t.Errorf("ArtistID for an artist not found = %q", got)
	}
	if got := SearchQuery("Siirbaz & Joker"); got != "Siirbaz" {
		t.Errorf("SearchQuery = %q", got)
	}
}

func browseFixture(t *testing.T, name string) *media.BrowseResult {
	t.Helper()
	raw, err := os.ReadFile(filepath.Join("testdata", name))
	if err != nil {
		t.Fatal(err)
	}
	page, err := youtube.ParseBrowse(raw)
	if err != nil {
		t.Fatal(err)
	}
	return page
}

// A recorded artist page in Turkish: its "Albümler" and "Single'lar ve
// EP'ler" shelves are read, newest first, and nothing of its videos, its
// playlists or its similar artists.
func TestReleasesOfReadsTheArtistPagesReleaseShelves(t *testing.T) {
	rels := ReleasesOf(browseFixture(t, "browse_artist_daft_punk_tr.json"))
	if len(rels) != 20 {
		t.Fatalf("ReleasesOf gave %d releases, want the 10 albums and 10 singles: %+v", len(rels), rels)
	}
	if want := (Release{ID: "MPREb_OgeEnoHTsCm", Title: "Random Access Memories (Drumless Edition)", Kind: "album", Year: 2023}); rels[0] != want {
		t.Errorf("first album = %+v, want %+v", rels[0], want)
	}
	if want := (Release{ID: "MPREb_ACdoDdB5hLk", Title: "Veridis Quo", Kind: "single", Year: 2024}); rels[10] != want {
		t.Errorf("first single = %+v, want %+v", rels[10], want)
	}
	for _, r := range rels {
		if !strings.HasPrefix(r.ID, "MPREb_") || r.Year < 1990 {
			t.Errorf("not a release of the shelves: %+v", r)
		}
	}
	if ReleasesOf(nil) != nil {
		t.Error("a page that could not be read has releases")
	}
	if got := ReleasesOf(&media.BrowseResult{}); got == nil || len(got) != 0 {
		t.Errorf("a page with no release shelf = %#v, want an empty list, not nil", got)
	}
}

func TestReleasesOfReadsEnglishShelvesAndEPs(t *testing.T) {
	page := &media.BrowseResult{Sections: []media.Section{
		{Title: "Albums", Items: []media.Item{{BrowseID: "MPREb_a", Title: "A", Subtitle: "2025"}}},
		{Title: "Singles & EPs", Items: []media.Item{
			{BrowseID: "MPREb_e", Title: "E", Subtitle: "EP • 2026"},
			{BrowseID: "MPREb_a", Title: "A", Subtitle: "Single • 2025"},
		}},
		{Title: "Videos", Items: []media.Item{{VideoID: "v", Title: "V", Subtitle: "Ada • 2026"}}},
	}}
	want := []Release{{ID: "MPREb_a", Title: "A", Kind: "album", Year: 2025}, {ID: "MPREb_e", Title: "E", Kind: "ep", Year: 2026}}
	if got := ReleasesOf(page); !reflect.DeepEqual(got, want) {
		t.Errorf("ReleasesOf = %+v, want %+v", got, want)
	}
}

// A recorded album page: the songs of its track list, not the albums of the
// shelves under it.
func TestAlbumSongsReadsTheTrackList(t *testing.T) {
	page := browseFixture(t, "browse_album_random_access_memories.json")
	// The recording holds no pictures; a live page has the album's.
	page.Thumbnail = "https://covers/album"
	songs := AlbumSongs(page)
	if len(songs) != 13 {
		t.Fatalf("AlbumSongs gave %d songs, want 13: %+v", len(songs), songs)
	}
	if want := (Song{ID: "IluRBvnYMoY", Title: "Give Life Back to Music", Artist: "Daft Punk", Thumbnail: page.Thumbnail}); songs[0] != want {
		t.Errorf("first song = %+v, want %+v", songs[0], want)
	}
	if AlbumSongs(nil) != nil {
		t.Error("a page that could not be read has songs")
	}
}
