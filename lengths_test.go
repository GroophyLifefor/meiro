package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/elianiva/meiro/internal/library"
	"github.com/elianiva/meiro/media"
	"github.com/elianiva/meiro/youtube"
)

// lengthsMusic answers music/get_queue with 3:20 for every asked track but
// "bare", and keeps what was asked.
type lengthsMusic struct {
	status int
	asked  [][]string
}

func (m *lengthsMusic) RoundTrip(r *http.Request) (*http.Response, error) {
	var body struct {
		VideoIDs []string `json:"videoIds"`
	}
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
		return nil, err
	}
	m.asked = append(m.asked, body.VideoIDs)
	var rows []string
	for _, id := range body.VideoIDs {
		length := `,"lengthText":{"runs":[{"text":"3:20"}]}`
		if id == "bare" {
			length = ""
		}
		rows = append(rows, fmt.Sprintf(`{"content":{"playlistPanelVideoRenderer":{"videoId":%q,"title":{"runs":[{"text":"T"}]}%s}}}`, id, length))
	}
	return &http.Response{
		StatusCode: m.status, Header: make(http.Header), Request: r,
		Body: io.NopCloser(strings.NewReader(`{"queueDatas":[` + strings.Join(rows, ",") + `]}`)),
	}, nil
}

func lengthsApp(t *testing.T) (*app, *lengthsMusic, string) {
	t.Helper()
	a := newTestApp(t)
	music := &lengthsMusic{status: http.StatusOK}
	client := func(auth *youtube.CookieAuth) *youtube.Client {
		return youtube.NewClient(youtube.Options{APIKey: "test", HTTPClient: &http.Client{Transport: music}, CookieAuth: auth})
	}
	a.account.newClient, a.account.public = client, client(nil)
	a.libraries = library.New(filepath.Join(t.TempDir(), "libraries.json"))
	lib, err := a.libraries.Create("Road trip")
	if err != nil {
		t.Fatal(err)
	}
	for _, item := range []library.Item{
		{Source: media.SourceYTM, Key: "long", Title: "Long", DurationMS: 60_000},
		{Source: media.SourceYTM, Key: "one", Title: "One"},
		{Source: media.SourceYTM, Key: "bare", Title: "Bare"},
		{Source: media.SourceSoundCloud, Key: "https://soundcloud.com/a/b", URL: "https://soundcloud.com/a/b", Title: "Cloud"},
	} {
		if _, err := a.libraries.AddItem(lib.ID, item); err != nil {
			t.Fatal(err)
		}
	}
	return a, music, lib.ID
}

func TestFillLengths(t *testing.T) {
	a, music, id := lengthsApp(t)
	before, _ := a.libraries.Get(id)
	stamps := map[string]time.Time{}
	for _, item := range before.Items {
		stamps[item.Key] = item.UpdatedAt
	}
	a.fillLengths()
	a.fillLengths() // "bare" has no length to give: it is not asked about again
	if len(music.asked) != 1 || !slices.Equal(music.asked[0], []string{"one", "bare"}) {
		t.Fatalf("asked for %v", music.asked)
	}
	lib, _ := a.libraries.Get(id)
	want := map[string]int64{"long": 60_000, "one": 200_000, "bare": 0, "https://soundcloud.com/a/b": 0}
	for _, item := range lib.Items {
		if item.DurationMS != want[item.Key] {
			t.Errorf("%s lasts %d ms, want %d", item.Key, item.DurationMS, want[item.Key])
		}
		if !item.UpdatedAt.Equal(stamps[item.Key]) {
			t.Errorf("%s was stamped as changed", item.Key)
		}
	}

	// A song that joins later is asked about alone.
	if _, err := a.libraries.AddItem(id, library.Item{Source: media.SourceYTM, Key: "two", Title: "Two"}); err != nil {
		t.Fatal(err)
	}
	a.fillLengths()
	if len(music.asked) != 2 || !slices.Equal(music.asked[1], []string{"two"}) {
		t.Errorf("asked for %v", music.asked)
	}
}

func TestFillLengthsStopsWhenTurnedAway(t *testing.T) {
	a, music, _ := lengthsApp(t)
	music.status = http.StatusTooManyRequests
	a.fillLengths()
	a.lengths.retryAt = time.Time{}
	a.fillLengths()
	if len(music.asked) != 1 || a.settings.MixStoppedOn != today() {
		t.Errorf("asked %d times, stopped on %q", len(music.asked), a.settings.MixStoppedOn)
	}

	a, music, _ = lengthsApp(t)
	music.status = http.StatusInternalServerError
	a.fillLengths()
	a.fillLengths()
	if len(music.asked) != 1 || a.settings.MixStoppedOn != "" {
		t.Errorf("after an error: asked %d times, stopped on %q", len(music.asked), a.settings.MixStoppedOn)
	}
}

func TestFillLengthsAsksForSoManyAtOnce(t *testing.T) {
	a, music, id := lengthsApp(t)
	var items []library.Item
	for i := range youtube.MaxLengths {
		items = append(items, library.Item{Source: media.SourceYTM, Key: fmt.Sprintf("v%d", i), Title: fmt.Sprintf("Song %d", i)})
	}
	if _, err := a.libraries.AddItems(id, items); err != nil {
		t.Fatal(err)
	}
	a.fillLengths()
	a.fillLengths()
	a.fillLengths()
	if len(music.asked) != 2 || len(music.asked[0]) != youtube.MaxLengths || len(music.asked[1]) != 2 {
		t.Errorf("asked %d times", len(music.asked))
	}
}
