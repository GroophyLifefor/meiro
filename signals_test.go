package main

import (
	"net/http"
	"path/filepath"
	"slices"
	"strings"
	"testing"

	"github.com/egoist/mygo/ui"

	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/youtube"
)

// signalKinds are the signals that wait, as "kind text/title".
func signalKinds(a *app) []string {
	var out []string
	for _, s := range a.sync.outbox.Signals() {
		line := s.Kind
		if s.Text != "" {
			line += " " + s.Text
		}
		if s.Track != nil {
			line += " " + s.Track.ProviderTrackID
		}
		if s.Artist != "" {
			line += " " + s.Artist
		}
		out = append(out, line)
	}
	return out
}

func TestWhatTheListenerDoesIsFiled(t *testing.T) {
	a, _ := playbackApp(t)
	song := credited("s")[0]
	a.runSearchFrom("duman")
	a.runSearch("duman", "filter") // the same search, narrowed
	a.retry()
	a.activate(song, []youtube.MusicItem{song})
	a.playQueueAt(0) // the queue, not the search again
	a.enqueueFrom(credited("later")[0], songOptions{}, false)
	a.enqueueFrom(credited("next")[0], songOptions{}, true)
	lib, _ := a.libraries.Create("Mine")
	a.addItemToLibrary(lib.ID, song)
	a.addItemToLibrary(lib.ID, song) // already there
	a.removeFromLibrary(lib.ID, "s")

	want := []string{"search duman", "search_pick duman s", "queue_add later", "queue_next next", "list_add s", "list_remove s"}
	if got := signalKinds(a); !slices.Equal(got, want) {
		t.Errorf("filed %q\nwant  %q", got, want)
	}
	for _, s := range a.sync.outbox.Signals() {
		if s.ClientSignalID == "" || s.Device != a.device || s.At.IsZero() {
			t.Errorf("incomplete: %+v", s)
		}
		if strings.HasPrefix(s.Kind, "list_") && s.LibraryID != meirosync.LibraryID(lib.ID) {
			t.Errorf("%s names list %q", s.Kind, s.LibraryID)
		}
	}
	a.clearHistory()
	if got := signalKinds(a); len(got) != 0 {
		t.Errorf("clearing the history left %q", got)
	}
}

// The menu takes a song and an artist out of the recommendations, and puts
// them back, from the menu or from the notice.
func TestTheSongMenuDislikesAndTakesItBack(t *testing.T) {
	a := newTestApp(t)
	a.dislikes.path = filepath.Join(t.TempDir(), "dislikes.json")
	a.router.Push("/album/MPREb_test")
	tt := ui.NewTester(a.view, 1000, 700)
	tt.Frame()
	press := func(label string) {
		t.Helper()
		openTrackMenu(t, tt, "Album Track One")
		if err := tt.Click(label); err != nil {
			t.Fatalf("%v: %q", err, tt.Texts())
		}
		tt.Frame()
		tt.Frame()
	}
	item := a.page.playable[0]
	press("Don't recommend this song")
	if !a.unwanted(item) || !tt.HasText("will not be recommended") {
		t.Fatalf("not disliked: %+v, %q", a.dislikes.set, tt.Texts())
	}
	if err := tt.Click("Undo"); err != nil {
		t.Fatal(err)
	}
	if a.unwanted(item) {
		t.Fatal("Undo did not take it back")
	}
	press("Don't recommend this artist")
	if !a.artistDisliked("Someone") {
		t.Fatalf("the artist is not disliked: %+v", a.dislikes.set)
	}
	// It is kept across a restart.
	b := newTestApp(t)
	b.openDislikes(a.dislikes.path)
	if !b.unwanted(item) {
		t.Error("a restart forgot the artist")
	}
	press("Recommend this artist again")
	if a.unwanted(item) {
		t.Error("the menu did not take the artist back")
	}
	want := []string{"dislike vid-3", "undislike vid-3", "dislike_artist Someone", "undislike_artist Someone"}
	if got := signalKinds(a); !slices.Equal(got, want) {
		t.Errorf("filed %q, want %q", got, want)
	}
}

// What one device does not want, the next does not recommend, and taking it
// back reaches the first. One given while the answer is on its way stays.
func TestDislikesAreSharedByTheDevices(t *testing.T) {
	server := newServerState()
	a := signedInToServer(t, server)
	b := signedInTo(t, a.settings.SyncURL)
	song := credited("s")[0]
	a.dislike(meirosync.Signal{Kind: meirosync.SignalDislike, Track: signalTrack(song)})
	a.dislike(meirosync.Signal{Kind: meirosync.SignalDislikeArtist, Artist: "Other"})
	syncBoth(t, a)
	syncBoth(t, b)
	if !b.unwanted(song) || !b.artistDisliked("other") {
		t.Fatalf("b has %+v", b.dislikes.set)
	}
	b.dislike(meirosync.Signal{Kind: meirosync.SignalUndislike, Track: signalTrack(song)})
	syncBoth(t, b)
	syncBoth(t, a)
	if a.unwanted(song) || !a.artistDisliked("Other") {
		t.Errorf("a has %+v", a.dislikes.set)
	}

	a.signal(meirosync.Signal{Kind: meirosync.SignalDislikeArtist, Artist: "Waiting"})
	a.pullDislikes()
	if !a.artistDisliked("Waiting") {
		t.Error("the server's word undid one still waiting to be sent")
	}
}

// A server from before signals: everything else syncs, and the dislikes hold on
// this device.
func TestAnOlderServerKeepsWorking(t *testing.T) {
	server := newServerState()
	server.old = true
	a := signedInToServer(t, server)
	lib, _ := a.libraries.Create("Mine")
	addSong(t, a, lib.ID, "x")
	song := credited("s")[0]
	a.dislike(meirosync.Signal{Kind: meirosync.SignalDislike, Track: signalTrack(song)})
	syncBoth(t, a)
	if a.sync.err != "" || a.settings.SyncLastAt.IsZero() {
		t.Errorf("the sync failed: %q", a.sync.err)
	}
	if _, ok := server.library(meirosync.LibraryID(lib.ID)); !ok {
		t.Error("the list was not sent")
	}
	if !a.unwanted(song) || len(a.sync.outbox.Signals()) != 1 {
		t.Errorf("unwanted %t, %d signals waiting", a.unwanted(song), len(a.sync.outbox.Signals()))
	}
}

// A disliked song and artist leave the ranking, the queue auto-play made and
// what it takes from YouTube.
func TestDislikedSongsAreNotRecommended(t *testing.T) {
	a, _ := playbackApp(t)
	pick := func(id, artist string) youtube.MusicItem {
		return youtube.MusicItem{VideoID: id, Title: "Song " + id, Artist: artist, Kind: youtube.KindTrack}
	}
	playing := pick("now", "Bad")
	a.play(playing, []youtube.MusicItem{playing, pick("chosen", "Bad")})
	a.queue.appendGenerated([]youtube.MusicItem{pick("r1", "Bad"), pick("r2", "Good")})
	a.recs.picks = []recPick{{Item: pick("p1", "Good, Bad")}, {Item: pick("p2", "Good")}}
	a.dislike(meirosync.Signal{Kind: meirosync.SignalDislikeArtist, Artist: "bad"})
	if got := ids(a.queue.items); !slices.Equal(got, []string{"now", "chosen", "r2"}) {
		t.Errorf("queue = %v: what the listener chose stays, what was recommended goes", got)
	}
	if len(a.recs.picks) != 1 || a.recs.picks[0].Item.VideoID != "p2" {
		t.Errorf("picks = %+v", a.recs.picks)
	}
	if got := ids(a.recommendable([]youtube.MusicItem{pick("x", "Bad"), pick("y", "Good")})); !slices.Equal(got, []string{"y"}) {
		t.Errorf("recommendable = %v", got)
	}
}

func TestDislikedArtistsAreNoSeedAndNotRanked(t *testing.T) {
	a := recsApp(t)
	before := a.recSeedTracks(a.tasteProfile())
	if len(before) == 0 {
		t.Fatal("no seeds to begin with")
	}
	a.dislike(meirosync.Signal{Kind: meirosync.SignalDislikeArtist, Artist: before[0].Name})
	for _, seed := range a.recSeedTracks(a.tasteProfile()) {
		if seed.Name == before[0].Name {
			t.Errorf("%s still seeds the recommendations", seed.Name)
		}
	}
	a.refreshRecommendations()
	if len(a.recs.picks) == 0 {
		t.Fatal("nothing was recommended")
	}
	gone := a.recs.picks[0].Item
	a.dislike(meirosync.Signal{Kind: meirosync.SignalDislike, Track: signalTrack(gone)})
	a.refreshRecommendations()
	for _, p := range a.recs.picks {
		if p.Item.Key() == gone.Key() {
			t.Errorf("%q was recommended again", gone.Title)
		}
	}
}

func TestSignInSaysWhyItWasTurnedDown(t *testing.T) {
	for status, want := range map[int]string{
		http.StatusForbidden:       "Hesabın devre dışı. Murat'tan iste.",
		http.StatusTooManyRequests: "Çok fazla deneme. Biraz sonra yeniden dene.",
		http.StatusUnauthorized:    "The server did not accept the email and password.",
	} {
		a := signedInToServer(t, http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
			w.Header().Set("Retry-After", "60")
			w.WriteHeader(status)
			_, _ = w.Write([]byte(`{"error":"no"}`))
		}))
		a.signOutSync()
		a.sync.email, a.sync.password = "listener@example.com", "wrong password"
		a.signInSync()
		pollUntil(t, a, "the sign in", func() bool { return !a.sync.login.busy() })
		if a.sync.err != want {
			t.Errorf("%d: the card says %q, want %q", status, a.sync.err, want)
		}
	}
}
