package mix

import (
	"reflect"
	"testing"

	"github.com/elianiva/meiro/media"
)

func TestSongsOfReadsTheTracksOfAPage(t *testing.T) {
	page := &media.BrowseResult{
		Items: []media.Item{{Kind: media.KindTrack, VideoID: "v1", Title: "Bir", Artist: "Ada"}},
		Sections: []media.Section{
			{Title: "Bunları da beğenebilirsiniz", Items: []media.Item{
				{Kind: media.KindTrack, VideoID: "v2", Title: "İki", Subtitle: "Bora • 3:12"},
				{Kind: media.KindAlbum, BrowseID: "MPREb_x", Title: "Albüm"},
			}},
			{Title: "Benzer sanatçılar", Items: []media.Item{{Kind: media.KindArtist, BrowseID: "UCcem", Title: "Cem"}}},
		},
	}
	want := []Song{{ID: "v1", Title: "Bir", Artist: "Ada"}, {ID: "v2", Title: "İki", Artist: "Bora"}}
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
