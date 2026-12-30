package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/games"
	meirosync "github.com/elianiva/meiro/internal/sync"
)

// gameServer keeps the sessions sent to it, and knows one game the app does
// not come with.
type gameServer struct {
	sessions []meirosync.GameSession
	lists    int
	// pushes counts the lists of songs sent.
	pushes int
}

func (s *gameServer) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	switch r.URL.Path {
	case "/api/v1/games":
		if r.URL.Query().Get("version") == "v1" {
			_, _ = w.Write([]byte(`{"version":"v1","unchanged":true}`))
			return
		}
		s.lists++
		_, _ = w.Write([]byte(`{"version":"v1","games":[{"program":"newgame","name":"New Game"}],"ignore":["tool"]}`))
	case "/api/v1/sync/games":
		var body struct {
			Sessions []meirosync.GameSession `json:"sessions"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		s.sessions = append(s.sessions, body.Sessions...)
		_, _ = w.Write([]byte(`{"accepted":[]}`))
	case "/api/v1/sync/libraries":
		s.pushes++
		_, _ = w.Write([]byte(`{}`))
	default:
		http.NotFound(w, r)
	}
}

func TestGamesReachTheServerOnce(t *testing.T) {
	server := &gameServer{}
	ts := httptest.NewServer(server)
	defer ts.Close()
	a := signedInTo(t, ts.URL)
	a.syncGames()
	snap := games.Snapshot{Processes: []games.Process{{Program: "newgame"}}}
	at := time.Now().Add(-time.Hour)
	for i := range 5 {
		a.games.recorder.Observe(at.Add(time.Duration(i)*time.Minute), snap)
	}
	a.syncGames()
	if len(server.sessions) != 0 {
		t.Fatalf("a game still running was sent: %+v", server.sessions)
	}
	a.games.recorder.Stop()
	a.syncGames()
	a.syncGames()
	a.games.listAt = time.Time{}
	a.syncGames()
	if len(server.sessions) != 1 || server.sessions[0].Game != "New Game" || server.sessions[0].Program != "newgame" {
		t.Errorf("sent %+v", server.sessions)
	}
	if server.lists != 1 {
		t.Errorf("the list was downloaded %d times", server.lists)
	}
}

func TestGamesCanBeTurnedOff(t *testing.T) {
	a := newTestApp(t)
	looks := 0
	a.games.look = func() games.Snapshot {
		looks++
		return games.Snapshot{}
	}
	if !a.settings.Games {
		t.Fatal("games are not noted from the start")
	}
	a.noteGames()
	a.router.Push("/settings")
	tt := ui.NewTester(a.view, 1000, 9000)
	tt.Frame()
	if err := tt.Click("Note the games you play"); err != nil {
		t.Fatal(err)
	}
	a.noteGames()
	if a.settings.Games || looks != 1 {
		t.Errorf("turned off, Games is %v and it looked %d times", a.settings.Games, looks)
	}
}

// With sending by itself off nothing goes until the user presses Sync now.
func TestSyncNowSendsWithAutomaticOff(t *testing.T) {
	server := &gameServer{}
	ts := httptest.NewServer(server)
	defer ts.Close()
	a := signedInTo(t, ts.URL)
	a.settings.SyncEnabled = false
	at := time.Now().Add(-time.Hour)
	for i := range 5 {
		a.games.recorder.Observe(at.Add(time.Duration(i)*time.Minute), games.Snapshot{Processes: []games.Process{{Program: "osu!"}}})
	}
	a.games.recorder.Stop()
	a.syncNow()
	a.syncGames()
	if server.pushes != 0 || len(server.sessions) != 0 {
		t.Fatalf("sent by itself: %d deliveries, %d games", server.pushes, len(server.sessions))
	}
	if _, err := a.libraries.Create("Mine"); err != nil {
		t.Fatal(err)
	}
	a.router.Push("/settings")
	tt := ui.NewTester(a.view, 1000, 9000)
	tt.Frame()
	if err := tt.Click("Sync now"); err != nil {
		t.Fatal(err)
	}
	if server.pushes == 0 || len(server.sessions) != 1 {
		t.Errorf("Sync now sent %d deliveries and %d games", server.pushes, len(server.sessions))
	}
	if a.settings.SyncEnabled {
		t.Error("Sync now turned sending by itself on")
	}
}
