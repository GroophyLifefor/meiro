package main

import (
	"errors"
	"slices"
	"testing"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

// soundCloudTrack is a track only SoundCloud has.
func soundCloudTrack(title, artist string) youtube.MusicItem {
	return youtube.MusicItem{Source: media.SourceSoundCloud, Kind: media.KindTrack, URL: "https://soundcloud.test/" + title, Title: title, Artist: artist, Subtitle: artist, Duration: "2:00"}
}

// titles are the titles of a list of results.
func titles(items []youtube.MusicItem) []string {
	names := make([]string, 0, len(items))
	for _, item := range items {
		names = append(names, item.Title)
	}
	return names
}

// mixedAnswer is what YouTube Music finds for "ceg": songs, then whatever else
// carries the word.
var mixedAnswer = []youtube.MusicItem{
	{VideoID: "a", Kind: media.KindTrack, Title: "Bu Gece", Subtitle: "Song • Ceg"},
	{BrowseID: "MPREb_b", Kind: media.KindTrack, Title: "Bipolar", Subtitle: "Album • Ceg • 2025"},
	{BrowseID: "UCother", Kind: media.KindTrack, Title: "Patron", Subtitle: "Artist • 1.9M monthly audience"},
	{BrowseID: "UCperson", Kind: media.KindTrack, Title: "C.E. G.", Subtitle: "Profile • @ceg"},
	{VideoID: "e", Kind: media.KindEpisode, Title: "CEG Stocks", Subtitle: "Episode • Oct 6 • 42 Port"},
	{BrowseID: "MPSPPLredwalls", Kind: media.KindTrack, Title: "Beyond Redwalls of CEG", Subtitle: "Podcast • Hari"},
}

// A search of everything shows music: no profiles, episodes or podcasts, and
// from SoundCloud only the tracks the query names, below the rest and the
// artist's own first.
func TestSearchOfEverythingShowsMusic(t *testing.T) {
	sc := []youtube.MusicItem{
		soundCloudTrack("SLUT TRUCK (P. CEG)", "ascension"),
		soundCloudTrack("Legend [Prod.WhyCeg]", "Point 5ive"),
		soundCloudTrack("Bafi", "Ceg"),
	}
	want := []string{"Bu Gece", "Bipolar", "Patron", "Bafi", "SLUT TRUCK (P. CEG)"}
	if got := titles(mixedResults(mixedAnswer, sc, "ceg", false)); !slices.Equal(got, want) {
		t.Errorf("results = %q, want %q", got, want)
	}
}

// The words of a query may name the artist and the song together, without the
// letters a keyboard may not have.
func TestSoundCloudTracksAreNamedByTitleAndArtist(t *testing.T) {
	tracks := []youtube.MusicItem{soundCloudTrack("Şımarık", "Tarkan"), soundCloudTrack("Kuzu Kuzu", "Tarkan"), soundCloudTrack("Tarkan - Simarik cover", "someone")}
	want := []string{"Şımarık", "Tarkan - Simarik cover"}
	if got := titles(namedTracks(tracks, "tarkan simarik")); !slices.Equal(got, want) {
		t.Errorf("tracks = %q, want %q", got, want)
	}
}

// When a search finds nothing but podcasts, or only SoundCloud has an answer,
// that is shown rather than nothing.
func TestSearchShowsTheOnlyAnswerThereIs(t *testing.T) {
	podcasts := mixedAnswer[4:]
	if got := mixedResults(podcasts, nil, "ceg", false); len(got) != len(podcasts) {
		t.Errorf("podcasts alone = %q", titles(got))
	}
	sc := []youtube.MusicItem{soundCloudTrack("Something Else", "Someone")}
	if got := mixedResults(nil, sc, "ceg", false); len(got) != 1 {
		t.Errorf("SoundCloud alone = %q", titles(got))
	}
	if got := mixedResults(nil, sc, "ceg", true); len(got) != 0 {
		t.Errorf("SoundCloud while YouTube Music is out = %q", titles(got))
	}
}

// A search waits, rather than says it found nothing, while the only answer in
// has nothing worth showing.
func TestSearchWaitsForTheOtherSource(t *testing.T) {
	a := newTestApp(t)
	s := &a.search
	s.submitted, s.loading = "ceg", true
	s.sc = providerSearch{done: true, items: []youtube.MusicItem{soundCloudTrack("Something Else", "Someone")}}
	a.applySearchResults()
	if !s.loading {
		t.Fatal("the search stopped loading with nothing to show")
	}
	s.ytm = providerSearch{done: true, items: mixedAnswer}
	a.applySearchResults()
	if s.loading || len(s.items) != 3 {
		t.Fatalf("loading = %v, results = %q", s.loading, titles(s.items))
	}
}

// The next page of a search goes above SoundCloud's tracks, and a list with no
// more to show ends without a word, unless the network was out of reach.
func TestMoreResultsOfASearch(t *testing.T) {
	a := newTestApp(t)
	s := &a.search
	start := func() {
		s.submitted, s.more, s.moreErr = "ceg", "", ""
		s.ytm = providerSearch{done: true, items: slices.Clone(mixedAnswer[:1])}
		s.sc = providerSearch{done: true, items: []youtube.MusicItem{soundCloudTrack("Bafi", "Ceg")}}
		a.applySearchResults()
	}
	song := youtube.MusicItem{VideoID: "z", Kind: media.KindTrack, Title: "Anormal", Subtitle: "Song • Ceg"}
	for _, tc := range []struct {
		name  string
		more  moreItems
		err   error
		want  []string
		next  string
		offer bool
	}{
		{"a page", moreItems{items: []youtube.MusicItem{song}, next: "two"}, nil, []string{"Bu Gece", "Anormal", "Bafi"}, "two", false},
		{"nothing", moreItems{next: "two"}, nil, []string{"Bu Gece", "Bafi"}, "", false},
		{"only podcasts", moreItems{items: mixedAnswer[3:], next: "two"}, nil, []string{"Bu Gece", "Bafi"}, "", false},
		{"refused", moreItems{}, errors.New("HTTP 400"), []string{"Bu Gece", "Bafi"}, "", false},
		{"offline", moreItems{}, youtube.ErrUnreachable, []string{"Bu Gece", "Bafi"}, "one", true},
	} {
		start()
		a.moreResults(tc.more, "one", tc.err)
		if got := titles(s.items); !slices.Equal(got, tc.want) || s.more != tc.next || (s.moreErr != "") != tc.offer {
			t.Errorf("%s: results = %q, next = %q, error = %q", tc.name, got, s.more, s.moreErr)
		}
	}
}

// Every part of a song's row that lights up under the pointer plays it: the
// corners and the edges, not only the artwork and the text.
func TestAWholeSongRowPlays(t *testing.T) {
	for _, at := range []struct {
		name string
		x, y func(row ui.Rect) float32
	}{
		{"left edge", func(r ui.Rect) float32 { return r.X + 2 }, func(r ui.Rect) float32 { return r.Y + r.H/2 }},
		{"right edge", func(r ui.Rect) float32 { return r.X + r.W - 2 }, func(r ui.Rect) float32 { return r.Y + r.H/2 }},
		{"top edge", func(r ui.Rect) float32 { return r.X + r.W/2 }, func(r ui.Rect) float32 { return r.Y + 2 }},
		{"bottom edge", func(r ui.Rect) float32 { return r.X + r.W/2 }, func(r ui.Rect) float32 { return r.Y + r.H - 2 }},
	} {
		a := newTestApp(t)
		var row ui.Rect
		song := youtube.MusicItem{VideoID: "edge", Kind: media.KindTrack, Title: "Edge Song", Subtitle: "Someone"}
		tt := ui.NewTester(func(c *ui.Context) {
			box := ui.Column(c).Width(600)
			box.Children(func() { a.songRow(c, song, []youtube.MusicItem{song}, songOptions{}) })
			row = box.Bounds()
			a.poll()
		}, 800, 300)
		tt.Frame()
		tt.Frame()
		if row.H != rowHeight {
			t.Fatalf("the row is %v high, want %d", row.H, rowHeight)
		}
		tt.ClickAt(at.x(row), at.y(row))
		tt.Frame()
		if a.current.VideoID != "edge" {
			t.Errorf("a click on the %s played %q", at.name, a.current.VideoID)
		}
	}
}
