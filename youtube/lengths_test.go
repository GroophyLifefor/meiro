package youtube

import (
	"context"
	"encoding/json"
	"errors"
	"maps"
	"net/http"
	"net/http/httptest"
	"testing"
)

// The rows have the shape music/get_queue answers with, one per asked track.
const lengthsResponse = `{"queueDatas":[
	{"content":{"playlistPanelVideoRenderer":{"videoId":"song","title":{"runs":[{"text":"Song"}]},"longBylineText":{"runs":[{"text":"Band"}]},"lengthText":{"runs":[{"text":"3:04"}],"accessibility":{"accessibilityData":{"label":"3 minutes, 4 seconds"}}}}}},
	{"content":{"playlistPanelVideoWrapperRenderer":{
		"primaryRenderer":{"playlistPanelVideoRenderer":{"videoId":"clip","title":{"runs":[{"text":"Clip"}]},"lengthText":{"runs":[{"text":"1:02:03"}]}}},
		"counterpart":[{"counterpartRenderer":{"playlistPanelVideoRenderer":{"videoId":"clip-song","title":{"runs":[{"text":"Clip"}]},"lengthText":{"runs":[{"text":"3:30"}]}}}}]}}},
	{"content":{"playlistPanelVideoRenderer":{"videoId":"bare","title":{"runs":[{"text":"Bare"}]}}}}
]}`

func TestLengths(t *testing.T) {
	var asked struct {
		VideoIDs    []string `json:"videoIds"`
		IsAudioOnly bool     `json:"isAudioOnly"`
	}
	requests, status := 0, http.StatusOK
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		requests++
		if r.URL.Path != "/youtubei/v1/music/get_queue" {
			t.Errorf("asked %s", r.URL.Path)
		}
		if err := json.NewDecoder(r.Body).Decode(&asked); err != nil {
			t.Error(err)
		}
		w.WriteHeader(status)
		_, _ = w.Write([]byte(lengthsResponse))
	}))
	defer server.Close()
	c := NewClient(Options{BaseURL: server.URL, HTTPClient: server.Client()})

	got, err := c.Lengths(context.Background(), []string{"song", "clip", "bare", "gone"})
	if err != nil {
		t.Fatal(err)
	}
	if got["song"] != "3:04" || got["clip"] != "1:02:03" {
		t.Errorf("lengths are %v", maps.Clone(got))
	}
	if _, ok := got["bare"]; ok {
		t.Error("a track without a length has one")
	}
	if requests != 1 || len(asked.VideoIDs) != 4 || asked.IsAudioOnly {
		t.Errorf("%d requests, the last for %v, audio only %v", requests, asked.VideoIDs, asked.IsAudioOnly)
	}
	if _, err := c.Lengths(context.Background(), nil); err != nil || requests != 1 {
		t.Errorf("no tracks: %v after %d requests", err, requests)
	}
	if _, err := c.Lengths(context.Background(), make([]string, MaxLengths+1)); err == nil || requests != 1 {
		t.Errorf("too many tracks: %v after %d requests", err, requests)
	}
	status = http.StatusTooManyRequests
	if _, err := c.Lengths(context.Background(), []string{"song"}); !errors.Is(err, ErrTurnedAway) {
		t.Errorf("turned away: %v", err)
	}
}
