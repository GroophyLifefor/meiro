package main

import (
	"compress/gzip"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"slices"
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
	// listTasks are the tasks of the Release Radar, which a server asked
	// with a time zone makes once the Daily Mixes are ready, with a
	// Daylist, when lists is set, as the new server does. tz and kinds
	// are what the device last sent; askedTZ is tz even from an old server.
	lists              bool
	listTasks          []meirosync.MixTask
	tz, askedTZ, kinds string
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
		s.askedTZ = r.URL.Query().Get("tz")
		if s.lists {
			s.tz = s.askedTZ
		}
		_ = json.NewEncoder(w).Encode(s.state())
	case "/api/v1/mixes/tasks/lease":
		s.leases++
		s.kinds = r.URL.Query().Get("kinds")
		out := s.lease()
		if len(out) == 0 {
			// The leases of tasks never answered run out, here at once.
			for _, t := range append(s.tasks, s.listTasks...) {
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
		if !s.isListTask(id) {
			if state.Status == meirosync.MixesReady {
				s.writeMixes()
			}
			_ = json.NewEncoder(w).Encode(meirosync.MixProgress{Status: state.Status, Stage: state.Stage, Done: state.Done, Total: state.Total})
			return
		}
		radar := state.Lists[3]
		if radar.Status == meirosync.MixesReady {
			s.writeList("radar-lib", "release-radar", "Yeni Çıkanlar Radarı", "radar-song")
		}
		_ = json.NewEncoder(w).Encode(meirosync.MixProgress{Status: radar.Status, Stage: radar.Stage, Done: radar.Done, Total: radar.Total})
	}
}

func (s *mixServer) lease() []meirosync.MixTask {
	out := []meirosync.MixTask{}
	tasks := s.tasks
	if s.tz != "" && s.dailyReady() {
		tasks = append(tasks, s.listTasks...)
	}
	for _, t := range tasks {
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
	out := meirosync.Mixes{Day: today(), Status: meirosync.MixesBuilding, Stage: "seeds", Done: s.answered(s.tasks), Total: len(s.tasks), Mixes: []meirosync.Mix{}}
	if out.Done == out.Total {
		out.Status, out.Stage = meirosync.MixesReady, "ready"
		out.Mixes = []meirosync.Mix{{ID: "mix-1", Name: "Daily Mix 1", Subtitle: "Pera, Vugar ve Mela Bedel"}, {ID: "mix-2", Name: "Daily Mix 2", Subtitle: "Related Artist"}}
	}
	if s.tz == "" {
		return out
	}
	waiting := meirosync.MixList{Status: meirosync.MixesWaiting, Mixes: []meirosync.Mix{}}
	daily, daylist, discover, radar := waiting, waiting, waiting, waiting
	daily.List, daylist.List, discover.List, radar.List = meirosync.MixListDaily, meirosync.MixListDaylist, meirosync.MixListDiscover, meirosync.MixListRadar
	daily.Status, daily.Done, daily.Total, daily.Mixes = out.Status, out.Done, out.Total, out.Mixes
	if out.Status == meirosync.MixesReady {
		daylist.Status, daylist.Mixes = meirosync.MixesReady, []meirosync.Mix{{ID: "daylist-lib", Name: "Daylist · Gece"}}
		radar.Status, radar.Stage, radar.Done, radar.Total = meirosync.MixesBuilding, "releases", s.answered(s.listTasks), len(s.listTasks)
		if radar.Done == radar.Total {
			radar.Status, radar.Stage = meirosync.MixesReady, "ready"
		}
	}
	out.Lists = []meirosync.MixList{daily, daylist, discover, radar}
	return out
}

// answered is how many of tasks have an answer.
func (s *mixServer) answered(tasks []meirosync.MixTask) int {
	n := 0
	for _, t := range tasks {
		if _, ok := s.answers[t.ID]; ok {
			n++
		}
	}
	return n
}

func (s *mixServer) dailyReady() bool { return s.answered(s.tasks) == len(s.tasks) }

func (s *mixServer) isListTask(id string) bool {
	for _, t := range s.listTasks {
		if t.ID == id {
			return true
		}
	}
	return false
}

// writeList puts one of the server's single lists, with one song, in the
// lists the changes carry.
func (s *mixServer) writeList(id, providerID, name, song string) {
	s.serverState.mu.Lock()
	defer s.serverState.mu.Unlock()
	now := time.Now().UTC()
	s.seq++
	s.libs[id] = &serverRecord[meirosync.Library]{seq: s.seq, value: meirosync.Library{
		ID: id, Kind: "custom", Provider: meirosync.MixProvider, ProviderID: providerID, Name: name, UpdatedAt: now,
	}}
	s.seq++
	track := meirosync.Track{Provider: "ytm", ProviderTrackID: song, Title: "Song " + song, Artist: "Related Artist"}
	s.items[id+"|ytm|"+song] = &serverRecord[meirosync.ChangedItem]{seq: s.seq, value: meirosync.ChangedItem{
		LibraryID: id, LibraryItem: meirosync.LibraryItem{Track: track, Reason: "yeni çıktı", UpdatedAt: now},
	}}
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
	if s.tz != "" {
		s.serverState.mu.Unlock()
		s.writeList("daylist-lib", "daylist", "Daylist · Gece", "daylist-song")
		s.serverState.mu.Lock()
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

// When YouTube turns the requests away as a robot's, one refusal is enough: no
// page is fetched again that day, also after a restart, while the server is
// still asked whether another device made the mixes. The next day goes on.
func TestMixWorkerStopsForTheDayWhenYouTubeTurnsItAway(t *testing.T) {
	resetFakes()
	var tasks []meirosync.MixTask
	for _, id := range []string{"a", "b", "c", "d"} {
		tasks = append(tasks, meirosync.MixTask{ID: "t-" + id, Kind: meirosync.MixTaskRelated, Arg: "turned-away-" + id})
	}
	server := newMixServer(tasks...)
	srv := httptest.NewServer(server)
	t.Cleanup(srv.Close)
	a := signedInTo(t, srv.URL)
	var waits []time.Duration
	a.sleep = func(ctx context.Context, d time.Duration) error {
		waits = append(waits, d)
		return ctx.Err()
	}
	answered := func() int {
		n := 0
		for _, task := range tasks {
			if body, _ := server.answer(task.ID); body != "" {
				n++
			}
		}
		return n
	}
	a.refreshMixes()
	if n := answered(); n != 1 {
		t.Fatalf("%d pages were asked for, want the first refusal to stop the mixes", n)
	}
	if len(waits) != 1 || waits[0] != 10*time.Second {
		t.Errorf("waits before the page = %v, want 10 s", waits)
	}
	if a.settings.MixStoppedOn != today() {
		t.Fatalf("the day was not kept: %q", a.settings.MixStoppedOn)
	}
	want := "YouTube bugünlük istekleri durdurdu, yarın yeniden denenecek."
	if a.mixes.err != want {
		t.Errorf("message = %q", a.mixes.err)
	}

	asked, leases := server.requests()
	a.stopMixes() // what a restart forgets
	a.refreshMixes()
	again, more := server.requests()
	if len(again) != len(asked)+1 || more != leases || answered() != 1 {
		t.Errorf("later that day: %d asks, %d leases, %d pages; want one more ask of the server and nothing else", len(again)-len(asked), more-leases, answered())
	}
	if a.mixes.err != want {
		t.Errorf("message later that day = %q", a.mixes.err)
	}

	a.settings.MixStoppedOn = "2000-01-01"
	a.stopMixes()
	a.refreshMixes()
	if n := answered(); n != 2 {
		t.Errorf("%d pages asked for once the day is over, want the mixes taken up again", n)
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
	sections := a.homeMixSections()
	if got, want := shelfCards(sections), []string{"Daily Mix: Daily Mix"}; !slices.Equal(got, want) {
		t.Fatalf("a guest's Home leads with %q, want one card for the device's own Daily mix", got)
	}
	card := sections[0].Items[0]
	if card.Subtitle == "" || card.Kind != media.KindPlaylist {
		t.Errorf("the card is %+v, want a playlist that names its artists", card)
	}
	a.openMix(card)
	if r, _ := a.route(); r.id != routeLibraries || a.libSelected != a.settings.DailyMixID {
		t.Errorf("the card opened %v %q, want the Daily mix %q", r.id, a.libSelected, a.settings.DailyMixID)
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

// A server that makes more than the Daily Mixes is asked with the device's
// time zone and given the new kinds of task: once the Daily Mixes are ready,
// the device fetches the artist's page for the Release Radar's releases and
// the album's page, each as it came. Home shows below the Daily Mixes a
// "Senin için" shelf with the Daylist by the server's name, the Release Radar counting up while it is made and then by its name,
// and nothing for the Discover Weekly the server has not started. Like the
// Daily Mixes, the new lists are the server's: not own lists, never pushed,
// never offered to add to, no taste signal.
func TestServerListsBesideTheDailyMixes(t *testing.T) {
	resetFakes()
	t.Setenv("TZ", "America/New_York")
	server := newMixServer(meirosync.MixTask{ID: "t-related", Kind: meirosync.MixTaskRelated, Arg: "mix-seed"})
	server.lists = true
	server.listTasks = []meirosync.MixTask{
		{ID: "t-releases", Kind: meirosync.MixTaskReleases, Arg: fakeArtist},
		{ID: "t-album", Kind: meirosync.MixTaskAlbum, Arg: "MPREb_test"},
	}
	srv := httptest.NewServer(server)
	t.Cleanup(srv.Close)
	a := signedInTo(t, srv.URL)
	// The session comes once the window is up and drawing, as on a start.
	a.sync.token = ""
	tt := ui.NewTester(a.view, 1000, 700)
	var radarBuilding bool
	a.sleep = func(ctx context.Context, _ time.Duration) error {
		tt.Frame()
		if tt.HasText("Yeni Çıkanlar Radarı") && tt.HasText("Hazırlanıyor · 0/2") {
			radarBuilding = true
		}
		return ctx.Err()
	}
	a.sync.token = "TOKEN"
	a.router.Push("/home")
	tt.Frame()
	a.mixTick() // the timer, while Home is shown
	tt.Frame()

	server.mu.Lock()
	tz, kinds := server.askedTZ, server.kinds
	server.mu.Unlock()
	if tz != "America/New_York" {
		t.Errorf("the mixes were asked in time zone %q, want the device's", tz)
	}
	if kinds != "related,search,artist,releases,album" {
		t.Errorf("the lease asked for kinds %q", kinds)
	}
	if body, _ := server.answer("t-releases"); body != artistPage() {
		t.Errorf("the releases task was answered %q, want the artist page", body)
	}
	if body, encoding := server.answer("t-album"); body != albumPage() || encoding != "gzip" {
		t.Errorf("the album task was answered %q (%s), want the album page, compressed", body, encoding)
	}
	if !radarBuilding {
		t.Error("Home never showed the Release Radar being made")
	}
	if a.mixes.work.busy() || a.mixes.err != "" {
		t.Fatalf("the worker did not finish: busy %t err %q", a.mixes.work.busy(), a.mixes.err)
	}
	tt.Frame()
	for _, text := range []string{"Daily Mix 1", "Daily Mix 2", "Daylist · Gece", "Yeni Çıkanlar Radarı"} {
		if !tt.HasText(text) {
			t.Errorf("Home does not show %q: %q", text, tt.Texts())
		}
	}
	if tt.HasText("Haftalık Keşif") || tt.HasText("Hazırlanıyor · 2/2") {
		t.Errorf("Home shows a list that waits, or one still being made: %q", tt.Texts())
	}
	texts := tt.Texts()
	if daily, own := slices.Index(texts, "Daily Mix"), slices.Index(texts, "Senin için"); daily < 0 || own < daily {
		t.Errorf("Home does not show the \"Senin için\" shelf below the Daily Mix shelf: %q", texts)
	}
	want := []string{"Daily Mix: Daily Mix 1, Daily Mix 2", "Senin için: Daylist · Gece, Yeni Çıkanlar Radarı"}
	if got := shelfCards(a.homeMixSections()); !slices.Equal(got, want) {
		t.Errorf("Home's shelves = %q, want %q", got, want)
	}
	if err := tt.Click("Daylist · Gece"); err != nil {
		t.Fatalf("no Daylist card to click: %v", err)
	}
	tt.Frame()
	tt.Frame()
	if !tt.HasText("Song daylist-song") {
		t.Errorf("the Daylist did not open: %q", tt.Texts())
	}

	if mixes := a.serverMixes(); len(mixes) != 2 {
		t.Errorf("the Daily Mixes are %d lists, want the two without the others", len(mixes))
	}
	if len(a.ownLists()) != 0 {
		t.Errorf("own lists = %+v, want none: the lists are the server's", a.ownLists())
	}
	for _, lib := range a.syncSnapshot().libraries {
		if lib.ID == "daylist-lib" || lib.ID == "radar-lib" {
			t.Errorf("the push would send the server's list back: %+v", lib)
		}
	}
	for _, s := range a.tasteSignals() {
		if s.ID == "daylist-song" || s.ID == "radar-song" {
			t.Errorf("a server list's song counted as a taste signal: %+v", s)
		}
	}
	a.openLibraryPicker(youtube.MusicItem{VideoID: "any", Title: "Any song", Kind: media.KindTrack})
	tt.Frame()
	if tt.HasText("Add to Daylist · Gece") || tt.HasText("Add to Yeni Çıkanlar Radarı") {
		t.Error("the playlist picker offers a server list")
	}
	a.libPicker = nil
}

// shelfCards writes each shelf as its title and its cards' titles.
func shelfCards(sections []youtube.MusicSection) []string {
	var out []string
	for _, section := range sections {
		var titles []string
		for _, item := range section.Items {
			titles = append(titles, item.Title)
		}
		out = append(out, section.Title+": "+strings.Join(titles, ", "))
	}
	return out
}

// A shelf of Home with no card is not shown: "Senin için" without a list to
// show, the Daily Mix shelf without a mix.
func TestShelvesWithoutCardsAreHidden(t *testing.T) {
	a := recsApp(t)
	a.settings.SyncEmail = "me@example.com"
	if got := shelfCards(a.homeMixSections()); len(got) != 0 {
		t.Errorf("with nothing from the server Home leads with %q", got)
	}
	a.mixes.day, a.mixes.status = today(), meirosync.MixesBuilding
	a.mixes.lists = []meirosync.MixList{{List: meirosync.MixListRadar, Status: "waiting"}}
	if got, want := shelfCards(a.homeMixSections()), []string{"Daily Mix: Daily Mix"}; !slices.Equal(got, want) {
		t.Errorf("with every list waiting the shelves = %q, want %q", got, want)
	}
	a.mixes.status = meirosync.MixesReady
	a.mixes.lists = []meirosync.MixList{{List: meirosync.MixListRadar, Status: meirosync.MixesBuilding, Total: 2}}
	if got, want := shelfCards(a.homeMixSections()), []string{"Senin için: Yeni Çıkanlar Radarı"}; !slices.Equal(got, want) {
		t.Errorf("with only a list being made the shelves = %q, want %q", got, want)
	}
}

// When the account's session has ended, Home says so before anything else, with
// the mixes it still has beside it, and the card leads to signing in.
func TestHomeSaysTheSessionEnded(t *testing.T) {
	a := recsApp(t)
	a.settings.SyncEmail = "me@example.com"
	a.markSessionEnded()
	a.router.Push("/home")
	tt := ui.NewTester(a.view, 1000, 700)
	tt.Frame()
	if got, want := shelfCards(a.homeMixSections()), []string{"Daily Mix: Oturumun kapandı"}; !slices.Equal(got, want) {
		t.Fatalf("Home's shelves = %q, want %q", got, want)
	}
	if !tt.HasText("Giriş yapmak için bas") {
		t.Errorf("the card does not say what to do: %q", tt.Texts())
	}
	if err := tt.Click("Oturumun kapandı"); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	tt.Frame()
	if r, _ := a.route(); r.id != routeSettings {
		t.Errorf("the card opened route %v, want Settings", r.id)
	}
	if !tt.HasText(sessionEndedMessage) {
		t.Errorf("Settings does not show the sign in: %q", tt.Texts())
	}
	a.sync.expired = false
	if got := shelfCards(a.homeMixSections()); len(got) != 0 {
		t.Errorf("signed in again, Home still shows %q", got)
	}
}

// The device names its time zone by IANA name: from TZ, else the zone
// /etc/localtime links to, else Istanbul, never "Local".
func TestLocalTimeZoneName(t *testing.T) {
	t.Setenv("TZ", "Asia/Tokyo")
	if got := localTZ(); got != "Asia/Tokyo" {
		t.Errorf("TZ=Asia/Tokyo gave %q", got)
	}
	t.Setenv("TZ", "Not/AZone")
	if got := localTZ(); got == "" || got == "Local" || !validTZ(got) {
		t.Errorf("a bad TZ gave %q, want a valid name", got)
	}
}
