package youtube

import (
	"context"
	"reflect"
	"testing"
)

// relatedPageResponse is a track's related tab as YouTube Music answers one: a
// shelf of songs, each crediting its artist in the second column, and a shelf
// of artists.
const relatedPageResponse = `{"contents":{"sectionListRenderer":{"contents":[
	{"musicCarouselShelfRenderer":{
		"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Bunları da beğenebilirsiniz"}]}}},
		"contents":[
			{"musicResponsiveListItemRenderer":{
				"playlistItemData":{"videoId":"vid-a"},
				"flexColumns":[
					{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Gece"}]}}},
					{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Kuzey","navigationEndpoint":{"browseEndpoint":{"browseId":"UCkuzey","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}]}}}
				]}},
			{"musicResponsiveListItemRenderer":{
				"playlistItemData":{"videoId":"vid-b"},
				"flexColumns":[
					{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Sabah"}]}}},
					{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Güney","navigationEndpoint":{"browseEndpoint":{"browseId":"UCguney","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}]}}}
				]}}
		]
	}},
	{"musicCarouselShelfRenderer":{
		"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Benzer sanatçılar"}]}}},
		"contents":[
			{"musicTwoRowItemRenderer":{
				"title":{"runs":[{"text":"Batı"}]},
				"navigationEndpoint":{"browseEndpoint":{"browseId":"UCbati","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}
			}}
		]
	}}
]}}}`

// browseServer answers every request with body.
func browseServer(t *testing.T, body string) *Client {
	t.Helper()
	return searchServer(t, body, nil)
}

// A browse body fetched elsewhere reads the same as one the client fetched.
func TestParseBrowseReadsWhatTheClientReads(t *testing.T) {
	got, err := ParseBrowse([]byte(relatedPageResponse))
	if err != nil {
		t.Fatal(err)
	}
	fetched, err := browseServer(t, relatedPageResponse).GetArtist(context.Background(), "UCkuzey")
	if err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(got, fetched) {
		t.Fatalf("parsed %#v\nfetched %#v", got, fetched)
	}
	if len(got.Sections) != 2 {
		t.Fatalf("sections %#v, want 2", got.Sections)
	}
	songs := got.Sections[0].Items
	if len(songs) != 2 || songs[0].VideoID != "vid-a" || songs[0].Title != "Gece" || !songs[0].IsTrack() {
		t.Fatalf("songs %#v", songs)
	}
	similar := got.Sections[1]
	if similar.Title != "Benzer sanatçılar" || len(similar.Items) != 1 || similar.Items[0].Title != "Batı" || similar.Items[0].BrowseID != "UCbati" {
		t.Fatalf("similar artists %#v", similar)
	}
}

// A search body fetched elsewhere reads the same as one the client fetched.
func TestParseSearchReadsWhatTheClientReads(t *testing.T) {
	got, err := ParseSearch([]byte(searchPageResponse))
	if err != nil {
		t.Fatal(err)
	}
	fetched, err := searchServer(t, searchPageResponse, nil).Search(context.Background(), "ambient", SearchOptions{})
	if err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(got, fetched) {
		t.Fatalf("parsed %#v\nfetched %#v", got, fetched)
	}
	if got.TopResult.BrowseID != "UCambient" || len(got.Filters) == 0 {
		t.Fatalf("top result %#v, filters %#v", got.TopResult, got.Filters)
	}
}

func TestParseRefusesWhatIsNotJSON(t *testing.T) {
	for _, body := range []string{"", "<html>rate limited</html>", "{"} {
		if _, err := ParseBrowse([]byte(body)); err == nil {
			t.Errorf("ParseBrowse(%q) gave no error", body)
		}
		if _, err := ParseSearch([]byte(body)); err == nil {
			t.Errorf("ParseSearch(%q) gave no error", body)
		}
	}
}
