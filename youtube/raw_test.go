package youtube

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
)

// rawPages is a YouTube Music stand-in for the raw requests: a track's next
// names its related tab, and browse and search answer with fixed bodies. It
// counts the requests, so a test can see that the raw call makes the same
// requests the parsed one does and no more.
type rawPages struct {
	mu       sync.Mutex
	requests []string
}

const (
	rawNext    = `{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[{"tabRenderer":{"title":"Related","endpoint":{"browseEndpoint":{"browseId":"MPTRt_related","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_TRACK_RELATED"}}}}}}]}}}}}`
	rawRelated = `{"contents":{"sectionListRenderer":{"contents":[{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"You might also like"}]}}},"contents":[{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song A"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist A"}]}}}],"playlistItemData":{"videoId":"vidA"}}}]}}]}}}`
	rawArtist  = `{"header":{"musicImmersiveHeaderRenderer":{"title":{"runs":[{"text":"Artist A"}]}}},"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Fans might also like"}]}}},"contents":[{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Artist B"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"UCartistB","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}}]}}]}}}}]}}}`
	rawAlbum   = `{"header":{"musicResponsiveHeaderRenderer":{"title":{"runs":[{"text":"Album A"}]}}}}`
	rawSearch  = `{"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist A"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist"}]}}}],"navigationEndpoint":{"browseEndpoint":{"browseId":"UCartistA","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}}]}}]}}}}]}}}`
)

func (p *rawPages) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	var body map[string]any
	_ = json.NewDecoder(r.Body).Decode(&body)
	endpoint := strings.TrimPrefix(r.URL.Path, "/youtubei/v1/")
	p.mu.Lock()
	p.requests = append(p.requests, endpoint)
	p.mu.Unlock()
	switch {
	case endpoint == "next" && body["videoId"] == "seed":
		_, _ = w.Write([]byte(rawNext))
	case endpoint == "browse" && body["browseId"] == "MPTRt_related":
		_, _ = w.Write([]byte(rawRelated))
	case endpoint == "browse" && body["browseId"] == "UCartistA":
		_, _ = w.Write([]byte(rawArtist))
	case endpoint == "browse" && body["browseId"] == "MPREbalbumA":
		_, _ = w.Write([]byte(rawAlbum))
	case endpoint == "search" && body["query"] == "Artist A":
		_, _ = w.Write([]byte(rawSearch))
	default:
		http.Error(w, "unexpected request", http.StatusBadRequest)
	}
}

func (p *rawPages) take() []string {
	p.mu.Lock()
	defer p.mu.Unlock()
	out := p.requests
	p.requests = nil
	return out
}

// The raw calls make the requests the parsed ones make and return the body the
// parsed one reads, as it came, so another reader parsing it sees what the
// client saw.
func TestRawCallsReturnTheBodyTheParsedCallsRead(t *testing.T) {
	pages := &rawPages{}
	server := httptest.NewServer(pages)
	defer server.Close()
	client := NewClient(Options{BaseURL: server.URL})
	ctx := context.Background()

	raw, err := client.RelatedRaw(ctx, "seed")
	if err != nil {
		t.Fatal(err)
	}
	if string(raw) != rawRelated {
		t.Errorf("RelatedRaw = %s, want the related tab's browse body", raw)
	}
	if got := pages.take(); strings.Join(got, ",") != "next,browse" {
		t.Errorf("RelatedRaw requests = %v, want next then browse", got)
	}
	parsed, err := client.GetRelated(ctx, "seed")
	if err != nil {
		t.Fatal(err)
	}
	pages.take()
	fromRaw, err := ParseBrowse(raw)
	if err != nil {
		t.Fatal(err)
	}
	if len(relatedSongs(parsed)) == 0 || relatedSongs(parsed)[0] != "vidA" || strings.Join(relatedSongs(fromRaw), ",") != strings.Join(relatedSongs(parsed), ",") {
		t.Errorf("related songs: raw %v, parsed %v", relatedSongs(fromRaw), relatedSongs(parsed))
	}

	raw, err = client.ArtistRaw(ctx, "UCartistA")
	if err != nil {
		t.Fatal(err)
	}
	if string(raw) != rawArtist {
		t.Errorf("ArtistRaw = %s, want the artist page's body", raw)
	}
	page, err := ParseBrowse(raw)
	if err != nil {
		t.Fatal(err)
	}
	if len(page.Sections) != 1 || page.Sections[0].Title != "Fans might also like" {
		t.Errorf("artist page sections = %+v", page.Sections)
	}
	if _, err := client.ArtistRaw(ctx, "not-an-artist"); err == nil {
		t.Error("ArtistRaw took an id that is not an artist's")
	}

	raw, err = client.SearchRaw(ctx, "Artist A", SearchOptions{})
	if err != nil {
		t.Fatal(err)
	}
	if string(raw) != rawSearch {
		t.Errorf("SearchRaw = %s, want the search body", raw)
	}
	found, err := ParseSearch(raw)
	if err != nil {
		t.Fatal(err)
	}
	if len(found.Items) == 0 || found.Items[0].BrowseID != "UCartistA" {
		t.Errorf("search items = %+v", found.Items)
	}
	if got := pages.take(); strings.Join(got, ",") != "browse,search" {
		t.Errorf("requests = %v, want one browse and one search", got)
	}

	raw, err = client.AlbumRaw(ctx, "MPREbalbumA")
	if err != nil {
		t.Fatal(err)
	}
	if string(raw) != rawAlbum {
		t.Errorf("AlbumRaw = %s, want the album page's body", raw)
	}
	if got := pages.take(); strings.Join(got, ",") != "browse" {
		t.Errorf("AlbumRaw requests = %v, want one browse", got)
	}
	if _, err := client.AlbumRaw(ctx, "UCartistA"); err == nil {
		t.Error("AlbumRaw took an id that is not an album's")
	}

	// A failed request is an error, never a body.
	if raw, err := client.RelatedRaw(ctx, "missing"); err == nil || raw != nil {
		t.Errorf("RelatedRaw of a track YouTube refuses = %s, %v", raw, err)
	}
}

func relatedSongs(r *BrowseResult) []string {
	var out []string
	for _, s := range r.Sections {
		for _, it := range s.Items {
			if it.IsTrack() {
				out = append(out, it.VideoID)
			}
		}
	}
	for _, it := range r.Items {
		if it.IsTrack() {
			out = append(out, it.VideoID)
		}
	}
	return out
}
