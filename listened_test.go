package main

import (
	"slices"
	"testing"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/history"
	"github.com/elianiva/meiro/internal/settings"
	"github.com/elianiva/meiro/youtube"
)

func queries(texts ...string) []settings.RecentSearch {
	out := make([]settings.RecentSearch, len(texts))
	for i, text := range texts {
		out[i].Query = text
	}
	return out
}

func TestListenedMatches(t *testing.T) {
	now := time.Now()
	entries := []history.Entry{
		heardPlay("1", "once", "Yaz Şarkısı", "", time.Minute, now),
		heardPlay("2", "often", "IŞIK Şarkı", "", time.Minute, now),
		heardPlay("3", "often", "IŞIK Şarkı", "", time.Minute, now),
		heardPlay("4", "skipped", "Kötü Şarkı", "", time.Second, now),
		heardPlay("5", "later", "Kış Şarkısı", "", time.Minute, now),
		heardPlay("6", "other", "Don't Stop", "", time.Minute, now),
	}
	for query, want := range map[string][]string{
		"sarki":     {"often", "later", "once"}, // most played, then the latest
		"şarkı yaz": {"once"},                   // every word, in any order
		"isik":      {"often"},
		"arki":      {}, // the middle of a word
		"dont":      {"other"},
		"band":      {"often", "other", "later"}, // the artist, up to the limit
		" - ":       {},
	} {
		got := ids(listenedMatches(entries, query, 3))
		if !slices.Equal(got, want) && len(got)+len(want) > 0 {
			t.Errorf("%q found %v, want %v", query, got, want)
		}
	}
}

// Pressing the empty field on any page lists the searches made before, to run
// again or to forget; typing puts the songs listened to over what YouTube
// Music offers.
func TestSearchBarOffersRecentSearchesAndListenedSongs(t *testing.T) {
	a := newTestApp(t)
	a.settings.Recent = queries("tarkan", "duman", "sezen")
	a.historyLoaded = true
	a.history = []history.Entry{
		heardPlay("1", "mine", "Yorgun Kalp", "", time.Minute, time.Now()),
		// The song YouTube Music offers as well is there once.
		heardPlay("2", "vid-suggest", "Yor Suggested Song", "", time.Minute, time.Now()),
	}
	a.router.Push("/explore")
	tt := ui.NewTester(a.view, 1000, 800)
	tt.Frame()
	if tt.HasText("Recent searches") {
		t.Fatal("the panel is open before the bar is pressed")
	}
	if err := tt.Click(searchPlaceholder); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	mustShow(t, tt, "Recent searches", "tarkan", "duman", "sezen")
	if err := tt.Click("Remove duman"); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	if !slices.Equal(a.settings.Recent, queries("tarkan", "sezen")) || tt.HasText("duman") || !tt.HasText("sezen") {
		t.Fatalf("after forgetting one: %v, %q", a.settings.Recent, tt.Texts())
	}

	if err := tt.Click(searchPlaceholder); err != nil {
		t.Fatal(err)
	}
	tt.Type("yor")
	tt.Frame()
	mustShow(t, tt, "You listened to", "Yorgun Kalp", "Yor Suggested Song", "Yorushika songs", "16M monthly audience")
	texts := tt.Texts()
	if slices.Contains(texts, "Recent searches") || slices.Contains(texts, "Suggested Song") {
		t.Errorf("the panel still lists the searches, or a song twice: %q", texts)
	}
	if indexOfText(texts, "Yorgun Kalp") > indexOfText(texts, "Yorushika songs") {
		t.Errorf("the songs listened to are not first: %q", texts)
	}
	if err := tt.Click("Yorgun Kalp"); err != nil {
		t.Fatal(err)
	}
	if a.current.VideoID != "mine" {
		t.Errorf("choosing a song listened to plays %q", a.current.VideoID)
	}
}

// A search chosen from the recent ones runs from whichever page it is chosen
// on. The search page lists them itself, so no panel covers it there.
func TestChoosingARecentSearchRunsIt(t *testing.T) {
	a := newTestApp(t)
	a.settings.Recent = queries("yorushika")
	a.router.Push("/explore")
	tt := ui.NewTester(a.view, 1000, 800)
	tt.Frame()
	if err := tt.Click(searchPlaceholder); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	if err := tt.Click("yorushika"); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	if r, _ := a.route(); r.id != routeSearch || !tt.HasText("Search Result Song") || a.search.suggestOpen {
		t.Fatalf("on %q, panel open %v: %q", a.path(), a.search.suggestOpen, tt.Texts())
	}

	b := newTestApp(t)
	b.settings.Recent = queries("yorushika")
	b.router.Push("/search")
	tb := ui.NewTester(b.view, 1000, 800)
	tb.Frame()
	if err := tb.Click(searchPlaceholder); err != nil {
		t.Fatal(err)
	}
	tb.Frame()
	if b.search.suggestOpen {
		t.Error("the panel covers the recent searches of the search page")
	}
}

// The listening history and the stats are among the pages the side menu offers,
// with or without a YouTube Music account.
func TestSideMenuOffersTheHistoryAndStats(t *testing.T) {
	a := newTestApp(t)
	a.router.Push("/explore")
	tt := ui.NewTester(a.view, 1000, 800)
	tt.Frame()
	if err := tt.Click("History"); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	if a.path() != "/history" || !tt.HasText("Listening history") {
		t.Errorf("History opened %q: %q", a.path(), tt.Texts())
	}
	if err := tt.Click("Stats"); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	if r, _ := a.route(); r.id != routeStats || r.nav != routeStats || !tt.HasText("Listening stats") {
		t.Errorf("Stats opened %q: %q", a.path(), tt.Texts())
	}
}

// In a window too short for every page of the side menu, the pages scroll and
// Settings stays in reach.
func TestSideMenuFitsAShortWindow(t *testing.T) {
	a := signedInApp(t)
	a.router.Push("/history")
	tt := ui.NewTester(a.view, 1000, 560)
	tt.Frame()
	if r, ok := tt.Find("Settings"); !ok || r.H < 64 || r.Y+r.H > 560 {
		t.Fatalf("Settings is cut off: %v %v", r, ok)
	}
	if home, ok := tt.Find("Home"); !ok || home.H < 64 {
		t.Errorf("Home is squeezed: %v %v", home, ok)
	}
	if err := tt.Click("Settings"); err != nil {
		t.Fatal(err)
	}
	if a.path() != "/settings" {
		t.Errorf("Settings opened %q", a.path())
	}
}

// A song opened from a search is kept with the searches, whether it was chosen
// while typing or from the results, and one press plays it again.
func TestSongsOpenedFromASearchAreRecentToo(t *testing.T) {
	a, _ := playbackApp(t)
	a.settings.Recent = queries("duman")
	a.router.Push("/explore")
	tt := ui.NewTester(a.view, 1000, 800)
	tt.Frame()
	if err := tt.Click(searchPlaceholder); err != nil {
		t.Fatal(err)
	}
	tt.Type("yor")
	tt.Frame()
	if err := tt.Click("Suggested Song"); err != nil {
		t.Fatal(err)
	}
	if len(a.settings.Recent) != 2 || a.settings.Recent[0].Key != "vid-suggest" || a.settings.Recent[0].Title != "Suggested Song" {
		t.Fatalf("after opening a song: %+v", a.settings.Recent)
	}

	// From the results of a search: the query, then the song.
	a.runSearchFrom("yorushika")
	tt.Frame()
	a.playFrom(youtube.MusicItem{VideoID: "result", Kind: youtube.KindTrack, Title: "Search Result Song"}, nil, 0, youtube.UpNextOptions{}, "")
	if got := a.settings.Recent; len(got) != 4 || got[0].Key != "result" || got[1].Query != "yorushika" {
		t.Fatalf("after opening a result: %+v", got)
	}

	// Playing something that no search found leaves them alone.
	a.navigate(routeExplore)
	tt.Frame()
	a.playFrom(tracks("elsewhere")[0], nil, 0, youtube.UpNextOptions{}, "")
	if len(a.settings.Recent) != 4 {
		t.Fatalf("a song from another page was kept: %+v", a.settings.Recent)
	}

	a.search.query = ""
	tt.Frame()
	if err := tt.Click(searchPlaceholder); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	mustShow(t, tt, "Recent searches", "Search Result Song", "yorushika", "Suggested Song", "duman")
	if err := tt.Click("Remove Search Result Song"); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	if len(a.settings.Recent) != 3 || a.current.VideoID != "elsewhere" || !a.search.suggestOpen {
		t.Fatalf("removing a song: %+v, playing %q", a.settings.Recent, a.current.VideoID)
	}
	if err := tt.Click("Suggested Song"); err != nil {
		t.Fatal(err)
	}
	if a.current.VideoID != "vid-suggest" || a.settings.Recent[0].Key != "vid-suggest" || a.search.suggestOpen {
		t.Errorf("pressing a recent song plays %q, recent %+v", a.current.VideoID, a.settings.Recent)
	}
}
