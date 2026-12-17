package sync

import (
	"compress/gzip"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"reflect"
	"testing"
)

// The mix calls reach the server's endpoints with the session token: the day
// and time zone go in the query, the lease asks for the number given and the
// kinds the device fetches, an answer is the
// provider's body compressed, and a failure is the server's error body.
func TestMixCallsSpeakTheServersEndpoints(t *testing.T) {
	type seen struct {
		method, path, query, auth, encoding, body string
	}
	var got []seen
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body io.Reader = r.Body
		if r.Header.Get("Content-Encoding") == "gzip" {
			zr, err := gzip.NewReader(r.Body)
			if err != nil {
				t.Errorf("answer is not gzip: %v", err)
				return
			}
			body = zr
		}
		data, _ := io.ReadAll(body)
		got = append(got, seen{r.Method, r.URL.Path, r.URL.RawQuery, r.Header.Get("Authorization"), r.Header.Get("Content-Encoding"), string(data)})
		switch r.URL.Path {
		case "/api/v1/mixes":
			_, _ = w.Write([]byte(`{"day":"2026-12-17","status":"ready","stage":"ready","done":40,"total":40,"mixes":[{"id":"m1","name":"Daily Mix 1","subtitle":"A, B ve C"}],
				"lists":[{"list":"daily","period":"2026-12-17","status":"ready","done":40,"total":40,"mixes":[]},{"list":"radar","period":"2026-W51","status":"building","stage":"releases","done":2,"total":9,"mixes":[]}]}`))
		case "/api/v1/mixes/tasks/lease":
			_, _ = w.Write([]byte(`[{"id":"t1","kind":"related","arg":"vid"},{"id":"t2","kind":"search","arg":"Artist"}]`))
		case "/api/v1/mixes/tasks/t1", "/api/v1/mixes/tasks/t2":
			_, _ = w.Write([]byte(`{"status":"building","stage":"seeds","done":3,"total":12}`))
		default:
			w.WriteHeader(http.StatusConflict)
			_, _ = w.Write([]byte(`{"error":"gorev zaten kapandi"}`))
		}
	}))
	defer server.Close()
	c := &Client{BaseURL: server.URL, Token: "tok"}
	ctx := context.Background()

	mixes, err := c.FetchMixes(ctx, "2026-12-17", "Europe/Istanbul")
	if err != nil {
		t.Fatal(err)
	}
	if mixes.Status != MixesReady || mixes.Done != 40 || len(mixes.Mixes) != 1 || mixes.Mixes[0].Subtitle != "A, B ve C" {
		t.Errorf("mixes = %+v", mixes)
	}
	if len(mixes.Lists) != 2 || !reflect.DeepEqual(mixes.Lists[1], MixList{List: MixListRadar, Period: "2026-W51", Status: MixesBuilding, Stage: "releases", Done: 2, Total: 9, Mixes: []Mix{}}) || !mixes.Building() {
		t.Errorf("lists = %+v", mixes.Lists)
	}
	tasks, err := c.LeaseMixTasks(ctx, MixLease)
	if err != nil {
		t.Fatal(err)
	}
	if len(tasks) != 2 || tasks[0] != (MixTask{ID: "t1", Kind: MixTaskRelated, Arg: "vid"}) {
		t.Errorf("tasks = %+v", tasks)
	}
	progress, err := c.AnswerMixTask(ctx, "t1", []byte(`{"contents":{}}`))
	if err != nil {
		t.Fatal(err)
	}
	if progress != (MixProgress{Status: MixesBuilding, Stage: "seeds", Done: 3, Total: 12}) {
		t.Errorf("progress = %+v", progress)
	}
	if _, err := c.FailMixTask(ctx, "t2", "could not reach YouTube Music"); err != nil {
		t.Fatal(err)
	}
	_, err = c.FailMixTask(ctx, "gone", "x")
	var api *APIError
	if !errors.As(err, &api) || api.Status != http.StatusConflict || api.Message != "gorev zaten kapandi" {
		t.Errorf("answer to a closed task = %v", err)
	}

	want := []seen{
		{"GET", "/api/v1/mixes", "day=2026-12-17&tz=Europe%2FIstanbul", "Bearer tok", "", ""},
		{"POST", "/api/v1/mixes/tasks/lease", "kinds=related%2Csearch%2Cartist%2Creleases%2Calbum&limit=2", "Bearer tok", "", ""},
		{"POST", "/api/v1/mixes/tasks/t1", "", "Bearer tok", "gzip", `{"contents":{}}`},
		{"POST", "/api/v1/mixes/tasks/t2", "", "Bearer tok", "", `{"error":"could not reach YouTube Music"}`},
		{"POST", "/api/v1/mixes/tasks/gone", "", "Bearer tok", "", `{"error":"x"}`},
	}
	if len(got) != len(want) {
		t.Fatalf("requests = %+v", got)
	}
	for i := range want {
		if got[i] != want[i] {
			t.Errorf("request %d = %+v, want %+v", i, got[i], want[i])
		}
	}
}

// A Daily Mix's list and tracks carry the server's subtitle and reasons, and a
// push of the device's own lists never sends either.
func TestServerMadeListFieldsReadButNeverSent(t *testing.T) {
	var changes Changes
	raw := `{"libraries":[{"id":"m1","kind":"custom","provider":"meiro","provider_id":"daily-mix-1","name":"Daily Mix 1","subtitle":"A, B ve C","updated_at":"2026-12-17T10:00:00Z","seq":4}],
		"items":[{"library_id":"m1","track":{"provider":"ytm","provider_track_id":"v1","title":"T","artist":"A"},"position":0,"reason":"dinlediğin sanatçıdan","updated_at":"2026-12-17T10:00:00Z","seq":5}],"next":5}`
	if err := json.Unmarshal([]byte(raw), &changes); err != nil {
		t.Fatal(err)
	}
	lib, item := changes.Libraries[0], changes.Items[0]
	if lib.Provider != MixProvider || lib.ProviderID != "daily-mix-1" || lib.Subtitle != "A, B ve C" || item.Reason != "dinlediğin sanatçıdan" {
		t.Errorf("read %+v and %+v", lib, item)
	}
	out, _ := json.Marshal(Library{ID: "x", Kind: "custom", Name: "Mine"})
	itemOut, _ := json.Marshal(LibraryItem{Position: 1})
	for _, b := range [][]byte{out, itemOut} {
		var fields map[string]any
		_ = json.Unmarshal(b, &fields)
		if _, ok := fields["subtitle"]; ok {
			t.Errorf("a push sends a subtitle: %s", b)
		}
		if _, ok := fields["reason"]; ok {
			t.Errorf("a push sends a reason: %s", b)
		}
	}
}
