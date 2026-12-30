package games

import (
	"path/filepath"
	"testing"
	"time"

	meirosync "github.com/elianiva/meiro/internal/sync"
)

var start = time.Date(2026, 12, 30, 20, 0, 0, 0, time.UTC)

// play observes snap every half minute from the minutes given to the others.
func play(r *Recorder, from, to int, snap Snapshot) {
	for at := start.Add(time.Duration(from) * time.Minute); !at.After(start.Add(time.Duration(to) * time.Minute)); at = at.Add(Every) {
		r.Observe(at, snap)
	}
}

func running(programs ...Process) Snapshot { return Snapshot{Processes: programs} }

func TestKey(t *testing.T) {
	for path, want := range map[string]string{
		`C:\Riot Games\League of Legends\Game\League of Legends.exe`: "league of legends",
		"/opt/osu/osu!": "osu!",
		"Chrome.EXE":    "chrome",
	} {
		if got := Key(path); got != want {
			t.Errorf("Key(%q) = %q, want %q", path, got, want)
		}
	}
	if minecraftKey("javaw", `javaw.exe -cp x net.minecraft.client.main.Main`) != "minecraft" || minecraftKey("java", "java -jar tool.jar") != "java" {
		t.Error("Minecraft is not told from other Java programs")
	}
}

func TestKnownGameIsOneSession(t *testing.T) {
	path := filepath.Join(t.TempDir(), "games.json")
	r := Open(path, "pc")
	lol := Process{Program: "league of legends"}
	// The client alone is no game, and a big program beside a game is no
	// potential one.
	play(r, 0, 5, running(Process{Program: "leagueclientux"}))
	play(r, 6, 40, running(lol, Process{Program: "unknown", MemoryMB: 4000, Playing: true}))
	play(r, 41, 41, running())
	got := r.Unsent()
	if len(got) != 1 || got[0].Game != "League of Legends" || got[0].Device != "pc" || !got[0].StartedAt.Equal(start.Add(6*time.Minute)) || !got[0].EndedAt.Equal(start.Add(40*time.Minute)) {
		t.Fatalf("sessions %+v", got)
	}
	r.MarkSent(got)
	if again := Open(path, "pc"); len(again.Unsent()) != 0 || len(again.file.Sessions) != 1 {
		t.Errorf("after sending, unsent %d and kept %d", len(again.Unsent()), len(again.file.Sessions))
	}
}

func TestPotentialGame(t *testing.T) {
	r := Open("", "pc")
	play(r, 0, 5, running(
		Process{Program: "small", MemoryMB: 900, Playing: true},
		Process{Program: "behind", MemoryMB: 4000},
		Process{Program: "chrome", MemoryMB: 4000, Playing: true},
	))
	if len(r.file.Open) != 0 {
		t.Fatalf("noted %+v", r.file.Open)
	}
	play(r, 6, 10, running(Process{Program: "newgame", MemoryMB: 3000, Playing: true}))
	// Leaving its window does not end it.
	play(r, 11, 20, running(Process{Program: "newgame"}))
	r.Stop()
	got := r.Unsent()
	if len(got) != 1 || got[0].Program != "newgame" || got[0].Game != "" || got[0].MemoryMB != 3000 || got[0].EndedAt.Sub(got[0].StartedAt) != 14*time.Minute {
		t.Fatalf("sessions %+v", got)
	}
	// The administrator said what it is.
	r.SetList(meirosync.GameList{Version: "2", Games: []meirosync.GameProgram{{Program: "newgame", Name: "New Game"}}})
	if got := r.Unsent(); r.ListVersion() != "2" || got[0].Game != "New Game" {
		t.Errorf("after the list, %+v", got)
	}
}

func TestIgnoredProgramIsDropped(t *testing.T) {
	r := Open("", "pc")
	snap := running(Process{Program: "tool", MemoryMB: 3000, Playing: true})
	play(r, 0, 10, snap)
	r.Stop()
	r.SetList(meirosync.GameList{Version: "2", Ignore: []string{"tool"}})
	play(r, 20, 30, snap)
	r.Stop()
	if got := r.Unsent(); len(got) != 0 {
		t.Errorf("sessions %+v", got)
	}
}

func TestSteamGame(t *testing.T) {
	r := Open("", "pc")
	snap := Snapshot{Steam: meirosync.GameProgram{Program: "steam:570", Name: "Dota 2"}, Processes: []Process{{Program: "dota2", MemoryMB: 5000, Playing: true}}}
	play(r, 0, 10, snap)
	r.Stop()
	if got := r.Unsent(); len(got) != 1 || got[0].Program != "steam:570" || got[0].Game != "Dota 2" {
		t.Errorf("sessions %+v", got)
	}
}

func TestSleepSplitsAndCrashKeeps(t *testing.T) {
	path := filepath.Join(t.TempDir(), "games.json")
	r := Open(path, "pc")
	osu := running(Process{Program: "osu!"})
	play(r, 0, 10, osu)
	play(r, 120, 130, osu)
	if got := r.Unsent(); len(got) != 1 || !got[0].EndedAt.Equal(start.Add(10*time.Minute)) {
		t.Fatalf("after sleep, %+v", got)
	}
	// The app dies here: what was saved while the game ran is kept.
	got := Open(path, "pc").Unsent()
	if len(got) != 2 || got[1].EndedAt.Before(start.Add(125*time.Minute)) {
		t.Errorf("after a crash, %+v", got)
	}
}
