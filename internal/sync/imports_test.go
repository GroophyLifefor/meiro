package sync

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

// The id of an imported list is the contract's formula: SHA-1 over the
// namespace, a zero byte and "ytm-list|<e-mail>|<provider id>", as a version 5
// UUID. The values are computed apart from this code, so the server, the phone
// and the desktop can be held to the same ones.
func TestImportedListIDIsTheContractsFormula(t *testing.T) {
	for _, tc := range []struct{ email, id, want string }{
		{"listener@example.com", "LM", "a3687fe5-32c4-5f60-a356-a7f27d3e01f5"},
		{"  Listener@Example.com ", "LM", "a3687fe5-32c4-5f60-a356-a7f27d3e01f5"},
		{"listener@example.com", "PLabc", "8947be6d-c400-599b-8ff7-a140d7e4be1b"},
		{"other@example.com", "PLabc", "6055b26f-bc02-5f9f-b03d-71f1a0efa670"},
	} {
		if got := ImportedListID(tc.email, tc.id); got != tc.want {
			t.Errorf("ImportedListID(%q, %q) = %s, want %s", tc.email, tc.id, got, tc.want)
		}
	}
}

func TestImportCallsAreTheContracts(t *testing.T) {
	type call struct {
		method, path string
		body         map[string]any
	}
	var calls []call
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		c := call{method: r.Method, path: r.URL.Path}
		_ = json.NewDecoder(r.Body).Decode(&c.body)
		calls = append(calls, c)
		switch r.URL.Path {
		case "/api/v1/imports/lease":
			_, _ = w.Write([]byte(`{"granted":true,"lists":[{"provider_id":"LM","seen":["a"],"count":1,"removed":true}]}`))
		case "/api/v1/imports/done":
			w.WriteHeader(http.StatusNoContent)
		}
	}))
	t.Cleanup(server.Close)
	c := &Client{BaseURL: server.URL, Token: "TOKEN"}
	ctx := context.Background()

	lease, err := c.LeaseImport(ctx, "laptop", true)
	if err != nil || !lease.Granted || len(lease.Lists) != 1 || !lease.Lists[0].Removed || lease.Lists[0].Seen[0] != "a" {
		t.Fatalf("lease = %+v, %v", lease, err)
	}
	if err := c.PutImport(ctx, "PLabc", []string{"x"}, 7); err != nil {
		t.Fatal(err)
	}
	if err := c.PutImport(ctx, "PLempty", nil, 0); err != nil {
		t.Fatal(err)
	}
	if err := c.FinishImport(ctx); err != nil {
		t.Fatalf("a 204 is not a failure: %v", err)
	}
	got, _ := json.Marshal([]any{calls[0].body, calls[1].body, calls[2].body, calls[3].body})
	want := `[{"device":"laptop","force":true,"provider":"ytm"},{"count":7,"seen":["x"]},{"count":0,"seen":[]},{"provider":"ytm"}]`
	if string(got) != want {
		t.Errorf("sent %s\nwant %s", got, want)
	}
	if calls[1].method != http.MethodPut || calls[1].path != "/api/v1/imports/ytm/PLabc" || calls[3].method != http.MethodPost {
		t.Errorf("calls = %+v", calls)
	}
}
