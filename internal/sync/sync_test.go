package sync

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/elianiva/meiro/media"
)

// fakeServer is a Meiro server as the sync package sees it: it records what
// each push held and answers as the test sets it up to.
type fakeServer struct {
	mu       sync.Mutex
	status   int // 0 or 200 accepts; anything else is a refusal
	requests int
	eventIDs [][]string
	// links are the link pushes the server took, afterLinks runs while one is
	// being answered, and serverLinks is what a read of the links returns.
	links       []Links
	afterLinks  func()
	serverLinks Links
	// refuse, when set, picks the status of a request by its path and body;
	// zero lets the request through.
	refuse func(path string, body []byte) int
}

func (f *fakeServer) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	body, _ := io.ReadAll(r.Body)
	f.mu.Lock()
	f.requests++
	status, refuse := f.status, f.refuse
	f.mu.Unlock()
	if status == 0 && refuse != nil {
		status = refuse(r.URL.Path, body)
	}

	if status != 0 && status != http.StatusOK {
		w.WriteHeader(status)
		_, _ = w.Write([]byte(`{"error":"boom"}`))
		return
	}

	w.Header().Set("Content-Type", "application/json")
	switch {
	case strings.HasSuffix(r.URL.Path, "/sync/events"):
		var req struct {
			Events []Event `json:"events"`
		}
		_ = json.Unmarshal(body, &req)
		ids := make([]string, len(req.Events))
		for i, e := range req.Events {
			ids[i] = e.ClientEventID
		}
		f.mu.Lock()
		f.eventIDs = append(f.eventIDs, ids)
		f.mu.Unlock()
		_ = json.NewEncoder(w).Encode(map[string][]string{"accepted": ids, "duplicates": {}})
	case strings.HasSuffix(r.URL.Path, "/sync/links"):
		var links Links
		_ = json.Unmarshal(body, &links)
		f.mu.Lock()
		f.links = append(f.links, links)
		after := f.afterLinks
		f.mu.Unlock()
		if after != nil {
			after()
		}
		_, _ = w.Write([]byte(`{"accepted":` + strconv.Itoa(links.Len()) + `}`))
	case r.Method == http.MethodGet && strings.HasSuffix(r.URL.Path, "/api/v1/links"):
		f.mu.Lock()
		out := f.serverLinks
		f.mu.Unlock()
		_ = json.NewEncoder(w).Encode(out)
	case strings.HasSuffix(r.URL.Path, "/auth/login"):
		_, _ = w.Write([]byte(`{"token":"TOKEN"}`))
	default:
		_, _ = w.Write([]byte(`{"accepted":[]}`))
	}
}

func (f *fakeServer) client(t *testing.T) *Client {
	t.Helper()
	server := httptest.NewServer(f)
	t.Cleanup(server.Close)
	return &Client{BaseURL: server.URL, Token: "TOKEN"}
}

func (f *fakeServer) batches() [][]string {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([][]string{}, f.eventIDs...)
}

func sampleEvent(id string) Event {
	return Event{
		ClientEventID: id,
		Track:         TrackFor(media.SourceYTM, "vid-"+id, "", "Song "+id, "Artist", 180000),
		PlayedMS:      60000,
		DurationMS:    180000,
		PlayedAt:      time.Unix(1000, 0),
	}
}

// openOutbox opens the outbox at path and has the test wait for its background
// saves before its temp dir is removed, as one still writing would fail the
// removal.
func openOutbox(t *testing.T, path string) *Outbox {
	t.Helper()
	o := Open(path)
	t.Cleanup(o.Wait)
	return o
}

// A play kept in the outbox is still there after a restart.
func TestOutboxSurvivesARestart(t *testing.T) {
	path := filepath.Join(t.TempDir(), "outbox.json")
	o := openOutbox(t, path)
	o.AddEvent(sampleEvent("a"))
	o.Wait()
	if o.EventCount() != 1 {
		t.Fatalf("pending = %d, want 1", o.EventCount())
	}

	again := openOutbox(t, path)
	if again.EventCount() != 1 || again.snapshot().events[0].ClientEventID != "a" {
		t.Fatalf("after reopening: %+v", again.snapshot().events)
	}
}

// A push the server refuses keeps every record, and a push it takes clears
// them.
func TestARefusedPushKeepsTheQueueAndATakenOneClearsIt(t *testing.T) {
	f := &fakeServer{status: http.StatusInternalServerError}
	o := openOutbox(t, filepath.Join(t.TempDir(), "outbox.json"))
	o.AddEvent(sampleEvent("a"))
	o.AddEvent(sampleEvent("b"))

	if _, err := Push(context.Background(), f.client(t), o); err == nil {
		t.Fatal("a 500 was treated as delivered")
	}
	if o.EventCount() != 2 {
		t.Fatalf("a refused push dropped plays: %d left", o.EventCount())
	}

	f.mu.Lock()
	f.status = http.StatusOK
	f.mu.Unlock()
	if n, err := Push(context.Background(), f.client(t), o); err != nil || n != 2 {
		t.Fatalf("push = %d, %v", n, err)
	}
	if o.EventCount() != 0 {
		t.Errorf("the delivered plays are still pending: %d", o.EventCount())
	}
}

// A queue larger than the server's limit goes out in batches, none of them
// over the limit.
func TestALargeQueueGoesOutInBatches(t *testing.T) {
	f := &fakeServer{}
	o := openOutbox(t, filepath.Join(t.TempDir(), "outbox.json"))
	const total = MaxBatch*5 + 1
	for i := range total {
		o.AddEvent(sampleEvent(strconv.Itoa(i)))
	}

	if _, err := Push(context.Background(), f.client(t), o); err != nil {
		t.Fatal(err)
	}
	batches := f.batches()
	if len(batches) != 6 {
		t.Errorf("%d requests, want 6", len(batches))
	}
	sent := 0
	for _, batch := range batches {
		if len(batch) > 1000 {
			t.Errorf("a request held %d events, over the server's limit", len(batch))
		}
		sent += len(batch)
	}
	if sent != total || o.EventCount() != 0 {
		t.Errorf("sent %d, pending %d, want %d and 0", sent, o.EventCount(), total)
	}
}

func TestBackoffGrowsAndIsCapped(t *testing.T) {
	if Backoff(1) < time.Second || Backoff(2) <= Backoff(1) || Backoff(3) <= Backoff(2) {
		t.Errorf("backoff does not grow: %v %v %v", Backoff(1), Backoff(2), Backoff(3))
	}
	if Backoff(30) != 5*time.Minute {
		t.Errorf("backoff is not capped: %v", Backoff(30))
	}
}

// An ID is generated once and kept; two calls do not share one.
func TestIDsAreStableAndDistinct(t *testing.T) {
	first, second := NewID(), NewID()
	if first == second {
		t.Error("two records share an ID")
	}
	if len(first) != 36 {
		t.Errorf("an ID is not the hyphen form: %q", first)
	}
	local := LibraryID("local-1")
	if local != LibraryID("local-1") {
		t.Errorf("a library's server id changed: %q then %q", local, LibraryID("local-1"))
	}
	if local == LibraryID("local-2") {
		t.Error("two libraries share a server id")
	}
}

// A track's provider and provider id come from the source and the key
// playback uses.
func TestTrackForMapsTheProvider(t *testing.T) {
	for _, tc := range []struct {
		name        string
		source      media.Source
		key, url    string
		wantProv    string
		wantTrackID string
	}{
		{"ytm", media.SourceYTM, "dQw4w9WgXcQ", "", "ytm", "dQw4w9WgXcQ"},
		{"soundcloud", media.SourceSoundCloud, "https://soundcloud.com/x/y", "https://soundcloud.com/x/y", "soundcloud", "https://soundcloud.com/x/y"},
		{"empty source is ytm", "", "vid", "", "ytm", "vid"},
		{"key missing falls back to the url", media.SourceSoundCloud, "", "https://soundcloud.com/a/b", "soundcloud", "https://soundcloud.com/a/b"},
	} {
		got := TrackFor(tc.source, tc.key, tc.url, "T", "A", 1000)
		if got.Provider != tc.wantProv || got.ProviderTrackID != tc.wantTrackID {
			t.Errorf("%s: %+v, want provider %q id %q", tc.name, got, tc.wantProv, tc.wantTrackID)
		}
	}
}

func TestRetryable(t *testing.T) {
	if !Retryable(&APIError{Status: 503}) {
		t.Error("a 5xx should be retried")
	}
	if Retryable(&APIError{Status: 400}) {
		t.Error("a 400 should not be retried")
	}
	if !Retryable(context.DeadlineExceeded) {
		t.Error("a network error should be retried")
	}
}

// Links wait in the outbox like any other record, go out in batches, leave the
// queue when the server takes them, and a link changed again while it was on
// its way stays for the next push.
func TestLinksGoOutAndANewerChangeStays(t *testing.T) {
	f := &fakeServer{}
	o := openOutbox(t, filepath.Join(t.TempDir(), "outbox.json"))
	t0 := time.Unix(1_700_000_000, 0)
	var songs []SongLink
	for i := range MaxBatch + 5 {
		songs = append(songs, SongLink{Provider: "ytm", ProviderTrackID: "v" + strconv.Itoa(i), State: "matched", MBID: "r", UpdatedAt: t0})
	}
	o.AddLinks(Links{
		Songs:      songs,
		Artists:    []ArtistLink{{ArtistKey: "hidra", Name: "Hidra", State: "matched", MBID: "a", UpdatedAt: t0}},
		Alternates: []AltLink{{Provider: "ytm", ProviderTrackID: "v0", OtherProvider: "soundcloud", OtherTrackID: "u", CheckedAt: t0, UpdatedAt: t0}},
	})
	if got := o.Pending(); got != MaxBatch+5+2 {
		t.Fatalf("pending = %d, want %d", got, MaxBatch+5+2)
	}
	// While the first batch is answered the same song changes again.
	var once sync.Once
	f.afterLinks = func() {
		once.Do(func() {
			o.AddLinks(Links{Songs: []SongLink{{Provider: "ytm", ProviderTrackID: "v0", State: "other", UpdatedAt: t0.Add(time.Hour)}}})
		})
	}
	if _, err := Push(context.Background(), f.client(t), o); err != nil {
		t.Fatal(err)
	}
	for _, batch := range f.links {
		if len(batch.Songs) > MaxBatch || len(batch.Artists) > MaxBatch {
			t.Fatalf("a batch was over the limit: %d songs", len(batch.Songs))
		}
	}
	left := o.snapshot().links
	if len(left.Songs) != 1 || left.Songs[0].ProviderTrackID != "v0" || left.Songs[0].State != "other" {
		t.Fatalf("what is left = %+v, want only the newer change of v0", left)
	}
	if len(left.Artists) != 0 || len(left.Alternates) != 0 {
		t.Errorf("sent links are still pending: %+v", left)
	}
}

// A pending link is replaced by a newer one of the same name and not by an
// older one.
func TestAPendingLinkKeepsTheNewerRecord(t *testing.T) {
	o := Open("")
	t0 := time.Unix(1_700_000_000, 0)
	o.AddLinks(Links{Songs: []SongLink{{Provider: "ytm", ProviderTrackID: "v", State: "matched", MBID: "new", UpdatedAt: t0.Add(time.Hour)}}})
	o.AddLinks(Links{Songs: []SongLink{{Provider: "ytm", ProviderTrackID: "v", State: "other", UpdatedAt: t0}}})
	got := o.snapshot().links.Songs
	if len(got) != 1 || got[0].MBID != "new" {
		t.Errorf("pending = %+v, want the newer record only", got)
	}
}

// The links the server holds are read back as they were stored.
func TestFetchLinks(t *testing.T) {
	f := &fakeServer{serverLinks: Links{
		Songs:      []SongLink{{Provider: "ytm", ProviderTrackID: "v", State: "matched", MBID: "r", UpdatedAt: time.Unix(1_700_000_000, 0).UTC()}},
		Alternates: []AltLink{{Provider: "ytm", ProviderTrackID: "v", OtherProvider: "soundcloud", OtherTrackID: "u"}},
	}}
	got, err := f.client(t).FetchLinks(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if len(got.Songs) != 1 || got.Songs[0].MBID != "r" || len(got.Alternates) != 1 || got.Alternates[0].OtherTrackID != "u" {
		t.Errorf("links read back = %+v", got)
	}
	refused := &fakeServer{status: http.StatusUnauthorized}
	if _, err := refused.client(t).FetchLinks(context.Background()); err == nil {
		t.Error("a refused read did not fail")
	}
}

// queueOneOfEach files a record of every kind the outbox carries, all of them
// sound.
func queueOneOfEach(o *Outbox) {
	t0 := time.Unix(1_700_000_000, 0)
	o.AddLibraries([]Library{{ID: "l1", Kind: "custom", Name: "Road trip", UpdatedAt: t0}})
	o.AddLibraryItems("l1", []LibraryItem{{Track: TrackFor(media.SourceYTM, "v1", "", "One", "A", 0), UpdatedAt: t0}})
	o.SetDownloads([]Download{{Track: TrackFor(media.SourceYTM, "v1", "", "One", "A", 0), Device: "laptop", UpdatedAt: t0}})
	o.AddLinks(Links{Songs: []SongLink{{Provider: "ytm", ProviderTrackID: "v1", State: "matched", MBID: "r", UpdatedAt: t0}}})
	o.AddEvent(sampleEvent("a"))
}

// A batch the server refuses as malformed is set aside with its answer, and the
// batches behind it still go, whichever kind it is and whether the server
// says 400 or 422.
func TestARefusedBatchIsSetAsideAndTheRestGoesOut(t *testing.T) {
	for _, tc := range []struct {
		kind, suffix string
		status       int
	}{
		{"libraries", "/sync/libraries", http.StatusBadRequest},
		{"library items", "/sync/library_items", http.StatusUnprocessableEntity},
		{"downloads", "/sync/downloads", http.StatusBadRequest},
		{"links", "/sync/links", http.StatusUnprocessableEntity},
		{"events", "/sync/events", http.StatusBadRequest},
	} {
		t.Run(tc.kind, func(t *testing.T) {
			f := &fakeServer{refuse: func(path string, _ []byte) int {
				if strings.HasSuffix(path, tc.suffix) {
					return tc.status
				}
				return 0
			}}
			path := filepath.Join(t.TempDir(), "outbox.json")
			o := openOutbox(t, path)
			queueOneOfEach(o)

			n, err := Push(context.Background(), f.client(t), o)
			if err != nil {
				t.Fatalf("a refused batch stopped the push: %v", err)
			}
			if n != 4 {
				t.Errorf("sent %d records, want the 4 that were not refused", n)
			}
			if o.Pending() != 0 {
				t.Errorf("%d records still pending: the refused batch holds up the queue", o.Pending())
			}
			refused := o.Refused()
			if len(refused) != 1 {
				t.Fatalf("refused = %+v, want the one batch", refused)
			}
			got := refused[0]
			if got.Kind != tc.kind || got.Status != tc.status || got.Error != "boom" || got.Count != 1 || got.At.IsZero() || len(got.Batch) == 0 {
				t.Errorf("refused entry = %+v", got)
			}

			// It is kept in the file with the rest of the outbox.
			o.Wait()
			if again := Open(path).Refused(); len(again) != 1 || again[0].Kind != tc.kind {
				t.Errorf("after reopening: %+v", again)
			}
		})
	}
}

// A track without an artist does not take the records beside it down with it:
// they are sent, the play is kept aside once, and batches refused for such a
// track by an earlier version are taken apart and their sound plays sent.
func TestAnIncompleteTrackHoldsNothingBack(t *testing.T) {
	f := &fakeServer{refuse: func(_ string, body []byte) int {
		if strings.Contains(string(body), `"artist":""`) {
			return http.StatusBadRequest
		}
		return 0
	}}
	path := filepath.Join(t.TempDir(), "outbox.json")
	o := openOutbox(t, path)
	bad := func(id string) Event {
		e := sampleEvent(id)
		e.Track.Artist = ""
		return e
	}
	whole := sampleEvent("x").Track
	broken := bad("x").Track
	other := whole
	other.ProviderTrackID = "other"
	old := func(kind string, batch any) {
		data, err := json.Marshal(batch)
		if err != nil {
			t.Fatal(err)
		}
		o.file.Refused = append(o.file.Refused, Refused{Kind: kind, Status: http.StatusBadRequest, Count: 2, Batch: data})
	}
	old("events", []Event{sampleEvent("old-1"), bad("old-2"), sampleEvent("old-3")})
	old("downloads", []Download{{Track: whole}, {Track: broken}})
	old("library items", LibraryItems{LibraryID: "lib", Items: []LibraryItem{{Track: other}, {Track: broken}}})
	old("events", []Event{sampleEvent("sound-but-refused")}) // for another reason: stays
	o.AddEvent(sampleEvent("new-1"))
	o.AddEvent(bad("new-2"))
	o.SetDownloads([]Download{{Track: whole}, {Track: broken}})

	n, err := Push(context.Background(), f.client(t), o)
	if err != nil || n != 5 {
		t.Fatalf("push = %d, %v; want 3 plays, 1 list item and 1 download", n, err)
	}
	var got []string
	for _, batch := range f.batches() {
		got = append(got, batch...)
	}
	slices.Sort(got)
	if want := []string{"new-1", "old-1", "old-3"}; !slices.Equal(got, want) {
		t.Errorf("plays sent = %q, want %q", got, want)
	}
	check := func(count int) {
		t.Helper()
		refused := o.Refused()
		if o.Pending() != 0 || len(refused) != 2 || refused[1].Error != incompleteReason || refused[1].Count != count {
			t.Fatalf("pending %d, refused %+v; want the other refusal and one entry of %d plays", o.Pending(), refused, count)
		}
	}
	check(2)
	requests := f.requests
	if _, err := Push(context.Background(), f.client(t), o); err != nil || f.requests != requests {
		t.Errorf("a second push sent %d requests, %v; want none", f.requests-requests, err)
	}
	o.AddEvent(bad("later"))
	if _, err := Push(context.Background(), f.client(t), o); err != nil {
		t.Fatal(err)
	}
	check(3)
}

// A refused batch among many is the only one lost: the batches before and after
// it go out, and the next push has nothing left to resend.
func TestARefusedBatchDoesNotHoldBackTheBatchesAfterIt(t *testing.T) {
	f := &fakeServer{refuse: func(path string, body []byte) int {
		if strings.HasSuffix(path, "/sync/events") && strings.Contains(string(body), `"client_event_id":"bad"`) {
			return http.StatusBadRequest
		}
		return 0
	}}
	o := openOutbox(t, filepath.Join(t.TempDir(), "outbox.json"))
	o.AddEvent(sampleEvent("bad"))
	for i := range MaxBatch*2 + 1 {
		o.AddEvent(sampleEvent("ok" + strconv.Itoa(i)))
	}
	n, err := Push(context.Background(), f.client(t), o)
	if err != nil || n != MaxBatch+2 {
		t.Fatalf("push = %d, %v, want %d and no error", n, err, MaxBatch+2)
	}
	if o.EventCount() != 0 || len(o.Refused()) != 1 || o.Refused()[0].Count != MaxBatch {
		t.Errorf("pending %d, refused %+v", o.EventCount(), o.Refused())
	}
	f.mu.Lock()
	before := f.requests
	f.mu.Unlock()
	if n, err := Push(context.Background(), f.client(t), o); err != nil || n != 0 {
		t.Errorf("second push = %d, %v", n, err)
	}
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.requests != before {
		t.Errorf("the refused batch was sent again: %d requests", f.requests-before)
	}
}

// A 401 says the session ended, not that the batch is wrong: the push stops and
// every record stays, with nothing set aside. So does any other answer that is
// not a 400 or 422.
func TestAnExpiredSessionKeepsEverythingAndSetsNothingAside(t *testing.T) {
	for _, status := range []int{http.StatusUnauthorized, http.StatusForbidden, http.StatusInternalServerError} {
		f := &fakeServer{status: status}
		o := openOutbox(t, filepath.Join(t.TempDir(), "outbox.json"))
		queueOneOfEach(o)
		before := o.Pending()

		_, err := Push(context.Background(), f.client(t), o)
		var api *APIError
		if !errors.As(err, &api) || api.Status != status {
			t.Fatalf("status %d: push error = %v", status, err)
		}
		if o.Pending() != before || len(o.Refused()) != 0 {
			t.Errorf("status %d: pending %d of %d, refused %+v", status, o.Pending(), before, o.Refused())
		}
	}
}

// The refused list keeps the latest MaxRefused batches, and a batch refused
// again takes the place of its earlier entry instead of adding one.
func TestTheRefusedListIsCappedAndDoesNotRepeat(t *testing.T) {
	f := &fakeServer{status: 0, refuse: func(string, []byte) int { return http.StatusBadRequest }}
	o := openOutbox(t, filepath.Join(t.TempDir(), "outbox.json"))
	client := f.client(t)
	for i := range MaxRefused + 10 {
		o.AddEvent(sampleEvent("e" + strconv.Itoa(i)))
		if _, err := Push(context.Background(), client, o); err != nil {
			t.Fatal(err)
		}
	}
	refused := o.Refused()
	if len(refused) != MaxRefused {
		t.Fatalf("%d refused batches kept, want %d", len(refused), MaxRefused)
	}
	if !strings.Contains(string(refused[0].Batch), `"e10"`) || !strings.Contains(string(refused[len(refused)-1].Batch), `"e59"`) {
		t.Errorf("the list does not hold the latest batches: first %s", refused[0].Batch)
	}

	o.AddEvent(sampleEvent("e59"))
	if _, err := Push(context.Background(), client, o); err != nil {
		t.Fatal(err)
	}
	if got := o.Refused(); len(got) != MaxRefused {
		t.Errorf("the same batch refused again was added a second time: %d", len(got))
	}
}
