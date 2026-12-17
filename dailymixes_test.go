package main

import (
	"compress/gzip"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/egoist/mygo/ui"

	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

// mixServer is a Meiro server that makes Daily Mixes as the real one does: the
// first ask of a day opens a run of tasks, a device leases them two at a time
// and answers each, and once all are answered the mixes are written as lists
// the changes carry. Everything else is the sync server of serverState.
type mixServer struct {
	*serverState
	mu sync.Mutex
	// tasks are the run's tasks in order, and answers what each was answered
	// with: the provider's body, unpacked, or the error body.
	tasks   []meirosync.MixTask
	answers map[string]string
	encoded map[string]string
	leased  map[string]bool
	asked   []string // the days the mixes were asked for
	leases  int
	// refuse answers every mix request with this status, when set.
	refuse int
}

func newMixServer(tasks ...meirosync.MixTask) *mixServer {
	return &mixServer{serverState: newServerState(), tasks: tasks, answers: map[string]string{}, encoded: map[string]string{}, leased: map[string]bool{}}
}

func (s *mixServer) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if !strings.HasPrefix(r.URL.Path, "/api/v1/mixes") {
		s.serverState.ServeHTTP(w, r)
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	w.Header().Set("Content-Type", "application/json")
	if s.refuse != 0 {
		w.WriteHeader(s.refuse)
		_, _ = w.Write([]byte(`{"error":"sunucu hatasi"}`))
		return
	}
	switch r.URL.Path {
	case "/api/v1/mixes":
		s.asked = append(s.asked, r.URL.Query().Get("day"))
		_ = json.NewEncoder(w).Encode(s.state())
	case "/api/v1/mixes/tasks/lease":
		s.leases++
		out := s.lease()
		if len(out) == 0 {
			// The leases of tasks never answered run out, here at once.
			for _, t := range s.tasks {
				if _, ok := s.answers[t.ID]; !ok {
					s.leased[t.ID] = false
				}
			}
			out = s.lease()
		}
		_ = json.NewEncoder(w).Encode(out)
	default:
		id := strings.TrimPrefix(r.URL.Path, "/api/v1/mixes/tasks/")
		var body io.Reader = r.Body
		if r.Header.Get("Content-Encoding") == "gzip" {
			zr, err := gzip.NewReader(r.Body)
			if err != nil {
				w.WriteHeader(http.StatusBadRequest)
				return
			}
			body = zr
		}
		data, _ := io.ReadAll(body)
		s.answers[id], s.encoded[id] = string(data), r.Header.Get("Content-Encoding")
		state := s.state()
		if state.Status == meirosync.MixesReady {
			s.writeMixes()
		}
		_ = json.NewEncoder(w).Encode(meirosync.MixProgress{Status: state.Status, Stage: state.Stage, Done: state.Done, Total: state.Total})
	}
}

func (s *mixServer) lease() []meirosync.MixTask {
	out := []meirosync.MixTask{}
	for _, t := range s.tasks {
		if len(out) == meirosync.MixLease {
			break
		}
		if !s.leased[t.ID] {
			s.leased[t.ID] = true
			out = append(out, t)
		}
	}
	return out
}

func (s *mixServer) state() meirosync.Mixes {
	out := meirosync.Mixes{Day: today(), Status: meirosync.MixesBuilding, Stage: "seeds", Done: len(s.answers), Total: len(s.tasks), Mixes: []meirosync.Mix{}}
	if out.Done == out.Total {
		out.Status, out.Stage = meirosync.MixesReady, "ready"
		out.Mixes = []meirosync.Mix{{ID: "mix-1", Name: "Daily Mix 1", Subtitle: "Pera, Vugar ve Mela Bedel"}, {ID: "mix-2", Name: "Daily Mix 2", Subtitle: "Related Artist"}}
	}
	return out
}

// writeMixes puts the two mixes in the lists the changes carry, with a reason
// for each track, as the server's own: provider meiro.
func (s *mixServer) writeMixes() {
	s.serverState.mu.Lock()
	defer s.serverState.mu.Unlock()
	now := time.Now().UTC()
	for slot, mix := range s.state().Mixes {
		s.seq++
		s.libs[mix.ID] = &serverRecord[meirosync.Library]{seq: s.seq, value: meirosync.Library{
			ID: mix.ID, Kind: "custom", Provider: meirosync.MixProvider, ProviderID: "daily-mix-" + string(rune('1'+slot)),
			Name: mix.Name, Subtitle: mix.Subtitle, UpdatedAt: now,
		}}
		for i, song := range []string{"mix-related-1", "mix-related-2"} {
			s.seq++
			track := meirosync.Track{Provider: "ytm", ProviderTrackID: song + "-" + mix.ID, Title: "Song " + song, Artist: "Related Artist"}
			s.items[mix.ID+"|ytm|"+track.ProviderTrackID] = &serverRecord[meirosync.ChangedItem]{seq: s.seq, value: meirosync.ChangedItem{
				LibraryID:   mix.ID,
				LibraryItem: meirosync.LibraryItem{Track: track, Position: i, Reason: "dinlediğin 2 şarkının yanında çıkıyor", UpdatedAt: now},
			}}
		}
	}
}

func (s *mixServer) answer(id string) (string, string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.answers[id], s.encoded[id]
}

func (s *mixServer) requests() (asked []string, leases int) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return append([]string(nil), s.asked...), s.leases
}

// deferredWork makes the app's background work wait until the test runs it,
// as it would wait for its own thread, so frames can be drawn while it runs.
func deferredWork(a *app) func() {
	var queue []func()
	a.run = func(work func()) { queue = append(queue, work) }
	return func() {
		for len(queue) > 0 {
			work := queue[0]
			queue = queue[1:]
			work()
		}
	}
}

// Signed in to Meiro, Home asks the server for today's mixes and does the
// fetching the server asks for: each task's YouTube page goes back as it came,
// compressed, a page YouTube does not give goes back as an error, and the card
// counts up "Hazırlanıyor" from the server's numbers. When they are ready the
// mixes come through the sync and Home shows them as cards with their artists;
// a card opens the mix with the reason for each song, and the mix is the
// server's: it cannot be renamed, deleted, added to or have a song removed,
// it is never sent back, and it is not a taste signal.
func TestServerDailyMixesAreFetchedShownAndOpened(t *testing.T) {
	resetFakes()
	server := newMixServer(
		meirosync.MixTask{ID: "t-related", Kind: meirosync.MixTaskRelated, Arg: "mix-seed"},
		meirosync.MixTask{ID: "t-search", Kind: meirosync.MixTaskSearch, Arg: "Seed Artist"},
		meirosync.MixTask{ID: "t-artist", Kind: meirosync.MixTaskArtist, Arg: fakeArtist},
		meirosync.MixTask{ID: "t-missing", Kind: meirosync.MixTaskRelated, Arg: "no-such-song"},
	)
	srv := httptest.NewServer(server)
	t.Cleanup(srv.Close)
	a := signedInTo(t, srv.URL)
	// The session is read from its file once the app is up, as on a start.
	a.sync.token = ""
	a.sync.tokens.Path = filepath.Join(t.TempDir(), "token")
	if err := a.sync.tokens.Save("TOKEN"); err != nil {
		t.Fatal(err)
	}
	runWork := deferredWork(a)
	tt := ui.NewTester(a.view, 1000, 700)

	// Between requests the worker pauses; each pause is a moment the window
	// is drawn, which is where the card's count is read.
	var seen []string
	a.sleep = func(ctx context.Context, _ time.Duration) error {
		tt.Frame()
		for _, text := range tt.Texts() {
			if strings.HasPrefix(text, "Hazırlanıyor") {
				seen = append(seen, text)
			}
		}
		return ctx.Err()
	}
	a.router.Push("/home")
	tt.Frame()
	runWork()
	tt.Frame()
	a.loadSyncToken()
	runWork()
	tt.Frame()

	if asked, _ := server.requests(); len(asked) == 0 || asked[0] != today() {
		t.Fatalf("the mixes were asked for the days %v, want today %s", asked, today())
	}
	want := []string{"Hazırlanıyor · 0/4", "Hazırlanıyor · 1/4", "Hazırlanıyor · 2/4", "Hazırlanıyor · 3/4"}
	if strings.Join(seen, "|") != strings.Join(want, "|") {
		t.Errorf("the card counted %q, want %q", seen, want)
	}
	if body, encoding := server.answer("t-related"); body != mixRelatedResponse || encoding != "gzip" {
		t.Errorf("the related task was answered %q (%s), want the related tab's browse body, compressed", body, encoding)
	}
	if body, _ := server.answer("t-search"); body != searchResponse {
		t.Errorf("the search task was answered %q, want the search body", body)
	}
	if body, _ := server.answer("t-artist"); body != artistPage() {
		t.Errorf("the artist task was answered %q, want the artist page", body)
	}
	if body, encoding := server.answer("t-missing"); !strings.HasPrefix(body, `{"error":`) || encoding != "" {
		t.Errorf("the task YouTube had no page for was answered %q (%s), want an error", body, encoding)
	}
	if a.mixes.status != meirosync.MixesReady || a.mixes.err != "" {
		t.Fatalf("mixes: status %q err %q", a.mixes.status, a.mixes.err)
	}

	// Home leads with the two mixes, with their artists under their names.
	for _, text := range []string{"Daily Mix", "Daily Mix 1", "Pera, Vugar ve Mela Bedel", "Daily Mix 2"} {
		if !tt.HasText(text) {
			t.Errorf("Home does not show %q: %q", text, tt.Texts())
		}
	}
	if tt.HasText("Hazırlanıyor · 4/4") {
		t.Error("Home still says the mixes are being made")
	}
	if err := tt.Click("Daily Mix 1"); err != nil {
		t.Fatalf("no Daily Mix 1 card to click: %v", err)
	}
	tt.Frame()
	tt.Frame()
	for _, text := range []string{"DAILY MIX", "Daily Mix 1", "Pera, Vugar ve Mela Bedel", "Related Artist · dinlediğin 2 şarkının yanında çıkıyor"} {
		if !tt.HasText(text) {
			t.Errorf("the mix page does not show %q: %q", text, tt.Texts())
		}
	}
	if tt.HasText("Rename") || tt.HasText("Delete playlist") {
		t.Error("the mix page offers to edit the server's mix")
	}
	// A song of the mix offers no removal from it.
	tt.Advance(time.Second)
	row, ok := tt.Find("Song mix-related-1")
	if !ok {
		t.Fatalf("no row for the mix's first song: %q", tt.Texts())
	}
	tt.Move(row.X+row.W/2, row.Y+row.H/2)
	tt.Frame()
	if err := tt.Click("More options for Song mix-related-1"); err != nil {
		t.Fatalf("no menu on the mix's song: %v", err)
	}
	tt.Frame()
	if !tt.HasText("Add to playlist") && !tt.HasText("Play next") {
		t.Errorf("the song's menu did not open: %q", tt.Texts())
	}
	if tt.HasText("Remove from playlist") {
		t.Error("a song of the server's mix offers to be removed from it")
	}
	tt.Key(0, ui.KeyEscape)
	tt.Frame()

	// The mix is not one of the listener's own lists.
	mixes := a.serverMixes()
	if len(mixes) != 2 || mixes[0].Name != "Daily Mix 1" || mixes[0].Items[0].Why == "" {
		t.Fatalf("server mixes = %+v", mixes)
	}
	if len(a.ownLists()) != 0 {
		t.Errorf("own lists = %+v, want none: the mixes are the server's", a.ownLists())
	}
	for _, lib := range a.syncSnapshot().libraries {
		if lib.ID == "mix-1" || lib.ID == "mix-2" {
			t.Errorf("the push would send the server's mix back: %+v", lib)
		}
	}
	for _, s := range a.tasteSignals() {
		if strings.HasPrefix(s.ID, "mix-related") {
			t.Errorf("a mix's song counted as a taste signal: %+v", s)
		}
	}
	a.openLibraryPicker(youtube.MusicItem{VideoID: "any", Title: "Any song", Kind: media.KindTrack})
	tt.Frame()
	if tt.HasText("Add to Daily Mix 1") {
		t.Error("the playlist picker offers the server's mix")
	}
	a.libPicker = nil

	// Asking again the same day, once they are ready, asks nothing.
	before, leases := server.requests()
	a.refreshMixes()
	runWork()
	if asked, again := server.requests(); len(asked) != len(before) || again != leases {
		t.Errorf("a second ask the same day went to the server: days %v, leases %d -> %d", asked, leases, again)
	}
}

// When YouTube keeps failing, the worker tells the server, stops after a few
// failures in a row instead of asking on, says so in Turkish where the mixes
// go, and leaves YouTube and the server alone for a while.
func TestMixWorkerStopsPolitelyWhenYouTubeFails(t *testing.T) {
	resetFakes()
	var tasks []meirosync.MixTask
	for _, id := range []string{"a", "b", "c", "d", "e", "f"} {
		tasks = append(tasks, meirosync.MixTask{ID: "t-" + id, Kind: meirosync.MixTaskRelated, Arg: "missing-" + id})
	}
	server := newMixServer(tasks...)
	srv := httptest.NewServer(server)
	t.Cleanup(srv.Close)
	a := signedInTo(t, srv.URL)
	tt := ui.NewTester(a.view, 1000, 700)
	a.router.Push("/home")
	tt.Frame()
	tt.Frame()

	answered := 0
	for _, task := range tasks {
		if body, _ := server.answer(task.ID); body != "" {
			answered++
		}
	}
	if answered != mixFailuresInARow {
		t.Errorf("%d tasks were tried, want the worker to stop after %d failures", answered, mixFailuresInARow)
	}
	if a.mixes.work.busy() || a.mixes.retryAt.IsZero() {
		t.Fatalf("the worker did not stop for a while: busy %t retry %v", a.mixes.work.busy(), a.mixes.retryAt)
	}
	if !tt.HasText("YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek.") {
		t.Errorf("Home does not say why the mixes stopped: %q", tt.Texts())
	}
	asked, leases := server.requests()
	a.refreshMixes()
	a.mixTick()
	if again, more := server.requests(); len(again) != len(asked) || more != leases {
		t.Error("the app asked again before its pause was over")
	}
	// Once the pause is over, it takes up the run.
	a.mixes.retryAt = time.Now().Add(-time.Second)
	a.refreshMixes()
	if again, _ := server.requests(); len(again) != len(asked)+1 {
		t.Error("the app did not take up the run after its pause")
	}
}

// A server that is out of reach is said in Turkish too, and the session
// ending stops the worker as it stops the sync.
func TestMixWorkerOnServerTrouble(t *testing.T) {
	resetFakes()
	server := newMixServer(meirosync.MixTask{ID: "t", Kind: meirosync.MixTaskRelated, Arg: "mix-seed"})
	server.refuse = http.StatusServiceUnavailable
	srv := httptest.NewServer(server)
	t.Cleanup(srv.Close)
	a := signedInTo(t, srv.URL)
	a.refreshMixes()
	if a.mixes.err != "Sunucuya ulaşılamadı, biraz sonra yeniden denenecek." {
		t.Errorf("message = %q", a.mixes.err)
	}

	server.mu.Lock()
	server.refuse = http.StatusUnauthorized
	server.mu.Unlock()
	a.mixes.retryAt = time.Time{}
	a.refreshMixes()
	if a.sync.token != "" || !a.sync.expired {
		t.Errorf("a refused session did not end the sync: token %q expired %t", a.sync.token, a.sync.expired)
	}
}

// Without a Meiro account nothing is asked of a server, Home keeps the
// device's own Daily mix, and with one the device makes no Daily mix of its
// own: the server makes them.
func TestOnlyAGuestMakesItsOwnDailyMix(t *testing.T) {
	a := recsApp(t)
	a.refreshMixes()
	if a.mixes.work.busy() || a.mixes.status != "" {
		t.Errorf("a guest asked for the server's mixes: status %q", a.mixes.status)
	}
	a.refreshRecommendations()
	pollUntil(t, a, "the guest's Daily mix", func() bool { return a.settings.DailyMixDate == today() })
	if section, ok := a.homeMixSection(); !ok || section.Title != "Daily mix" {
		t.Errorf("a guest's Home leads with %+v, want the device's own Daily mix", section)
	}

	b := recsApp(t)
	b.settings.SyncEmail = "me@example.com"
	b.refreshRecommendations()
	pollUntil(t, b, "the picks", func() bool { return len(b.recs.picks) > 0 })
	if b.settings.DailyMixDate != "" || len(b.libraries.List()) != 0 {
		t.Errorf("a device with an account made its own Daily mix: %q %+v", b.settings.DailyMixDate, b.libraries.List())
	}
}

// The first read of a device that synced before deletes on the server what it
// lacks, but never a Daily Mix the server made: that one it takes in.
func TestFirstReadLeavesTheServersMixes(t *testing.T) {
	a := newTestApp(t)
	changes := meirosync.Changes{Libraries: []meirosync.ChangedLibrary{
		{Library: meirosync.Library{ID: "mix-1", Kind: "custom", Provider: meirosync.MixProvider, ProviderID: "daily-mix-1", Name: "Daily Mix 1", UpdatedAt: time.Now()}},
		{Library: meirosync.Library{ID: "11111111-1111-4111-8111-111111111111", Kind: "custom", Name: "Stale", UpdatedAt: time.Now()}},
	}}
	changes.Items = []meirosync.ChangedItem{{LibraryID: "mix-1", LibraryItem: meirosync.LibraryItem{
		Track: meirosync.Track{Provider: "ytm", ProviderTrackID: "v1", Title: "T", Artist: "A"}, Reason: "dinlediğin sanatçıdan", UpdatedAt: time.Now(),
	}}}
	_, queued := a.mergeChanges(changes, true)
	if !queued {
		t.Fatal("the stale list was not queued for deletion")
	}
	if mixes := a.serverMixes(); len(mixes) != 1 || len(mixes[0].Items) != 1 || mixes[0].Items[0].Why != "dinlediğin sanatçıdan" {
		t.Errorf("the first read did not take in the server's mix: %+v", mixes)
	}
	if n := a.sync.outbox.Pending(); n != 1 {
		t.Errorf("the first read queued %d lists for deletion, want only the stale one, not the server's mix", n)
	}
}
