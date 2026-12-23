package sync

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"testing"
	"time"
)

// signalServer takes every push, and the signals with the status given.
func signalServer(t *testing.T, status int) (*Client, *[]Signal, *int) {
	t.Helper()
	var took []Signal
	events := 0
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Signals []Signal `json:"signals"`
			Events  []Event  `json:"events"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		out := map[string][]string{"accepted": {}, "duplicates": {}}
		if r.URL.Path == "/api/v1/sync/signals" {
			if status != http.StatusOK {
				w.WriteHeader(status)
				return
			}
			took = append(took, body.Signals...)
		}
		events += len(body.Events)
		for _, e := range body.Events {
			out["accepted"] = append(out["accepted"], e.ClientEventID)
		}
		_ = json.NewEncoder(w).Encode(out)
	}))
	t.Cleanup(server.Close)
	return &Client{BaseURL: server.URL, Token: "TOKEN"}, &took, &events
}

func TestSignalsSurviveARestartAndAreSent(t *testing.T) {
	path := filepath.Join(t.TempDir(), "outbox.json")
	o := Open(path)
	at := time.Date(2026, 12, 23, 10, 0, 0, 0, time.UTC)
	o.AddSignal(Signal{ClientSignalID: "s1", Kind: SignalSearch, Text: "duman", At: at})
	// A song without an artist is a sound signal, unlike a play.
	o.AddSignal(Signal{ClientSignalID: "s2", Kind: SignalDislike, Track: &Track{Provider: "ytm", ProviderTrackID: "v", Title: "T"}, At: at})
	o.Wait()

	o = Open(path)
	c, took, _ := signalServer(t, http.StatusOK)
	if n, err := Push(context.Background(), c, o); err != nil || n != 2 {
		t.Fatalf("pushed %d, %v", n, err)
	}
	if len(*took) != 2 || (*took)[0].Text != "duman" || (*took)[1].Track.Title != "T" || !(*took)[1].At.Equal(at) {
		t.Errorf("the server took %+v", *took)
	}
	// The server names only what it stored, and still is done with the batch.
	if o.Pending() != 0 {
		t.Errorf("%d still wait", o.Pending())
	}
}

func TestAnOutboxFromBeforeSignalsLoads(t *testing.T) {
	path := filepath.Join(t.TempDir(), "outbox.json")
	old := `{"events":[{"client_event_id":"e","track":{"provider":"ytm","provider_track_id":"v","title":"T","artist":"A"},"played_ms":1,"completed":false,"played_at":"2026-12-01T00:00:00Z"}],"libraries":null,"libraryItems":null,"downloads":null,"links":{}}`
	if err := os.WriteFile(path, []byte(old), 0o600); err != nil {
		t.Fatal(err)
	}
	o := Open(path)
	if o.EventCount() != 1 || len(o.Signals()) != 0 {
		t.Fatalf("events %d, signals %d", o.EventCount(), len(o.Signals()))
	}
	// A play from before is sent without the new fields rather than with
	// guesses.
	data, err := json.Marshal(o.snapshot().events[0])
	if err != nil {
		t.Fatal(err)
	}
	var fields map[string]any
	_ = json.Unmarshal(data, &fields)
	for _, name := range []string{"end_reason", "origin", "automatic"} {
		if _, ok := fields[name]; ok {
			t.Errorf("an old play is sent with %s: %s", name, data)
		}
	}
}

func TestSignalsAreCappedAndDislikesGoLast(t *testing.T) {
	o := Open("")
	o.AddSignal(Signal{ClientSignalID: "dislike", Kind: SignalDislikeArtist, Artist: "A"})
	for i := range MaxSignals + 5 {
		o.AddSignal(Signal{ClientSignalID: strconv.Itoa(i), Kind: SignalSearch})
	}
	got := o.Signals()
	if len(got) != MaxSignals || got[0].ClientSignalID != "dislike" || got[1].ClientSignalID != "6" {
		t.Errorf("%d kept, starting %q, %q", len(got), got[0].ClientSignalID, got[1].ClientSignalID)
	}
}

func TestClearingTheHistoryKeepsTheDislikes(t *testing.T) {
	o := Open("")
	now := time.Now()
	o.AddSignal(Signal{ClientSignalID: "old", Kind: SignalSearch, At: now.Add(-time.Minute)})
	o.AddSignal(Signal{ClientSignalID: "dislike", Kind: SignalUndislike, At: now.Add(-time.Minute)})
	o.AddSignal(Signal{ClientSignalID: "new", Kind: SignalSearch, At: now.Add(time.Minute)})
	o.DropSignalsThrough(now)
	if got := o.Signals(); len(got) != 2 || got[0].ClientSignalID != "dislike" || got[1].ClientSignalID != "new" {
		t.Errorf("left %+v", got)
	}
}

// A server from before signals answers 404: everything else is still sent, the
// push succeeds, and the signals wait. One that refuses a batch gets past it.
func TestSignalsNeverHoldThePush(t *testing.T) {
	for _, tc := range []struct{ status, left, refused int }{
		{http.StatusNotFound, 1, 0},
		{http.StatusBadRequest, 0, 1},
	} {
		o := Open("")
		o.AddSignal(Signal{ClientSignalID: "s", Kind: SignalSearch})
		o.AddEvent(Event{ClientEventID: "e", Track: Track{Provider: "ytm", ProviderTrackID: "v", Title: "T", Artist: "A"}})
		c, _, events := signalServer(t, tc.status)
		if _, err := Push(context.Background(), c, o); err != nil {
			t.Fatalf("status %d: %v", tc.status, err)
		}
		if *events != 1 || len(o.Signals()) != tc.left || len(o.Refused()) != tc.refused {
			t.Errorf("status %d: %d events sent, %d signals left, %d refused", tc.status, *events, len(o.Signals()), len(o.Refused()))
		}
	}
}
