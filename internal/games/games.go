// Package games notes which game runs on this computer and when, so that what
// is listened to while playing it can be found by the time.
//
// A game is recognised by Steam, which says what it started, or by a list of
// program names the server keeps. A program neither knows, but which uses as
// much memory as a game does, is noted apart as a potential game, by its file
// name alone, for the server's administrator to say what it is.
package games

import (
	"encoding/json"
	"errors"
	"log"
	"os"
	"slices"
	"strings"
	"sync"
	"time"

	"github.com/elianiva/meiro/internal/fsutil"
	meirosync "github.com/elianiva/meiro/internal/sync"
)

const (
	// Every is how often to look at what runs.
	Every = 30 * time.Second
	// maxGap is the longest time between two looks that one session spans. A
	// longer one means the computer slept.
	maxGap = 3 * time.Minute
	// minLength is the shortest session worth keeping.
	minLength = time.Minute
	// saveEvery is how often a session still open is written to disk, which
	// is what a crash can lose.
	saveEvery = 5 * time.Minute
	// maxSessions caps the sessions kept; the oldest go first.
	maxSessions = 5000
	// potentialMB is the memory from which an unknown program may be a game.
	potentialMB = 1536
)

// Process is a program that runs.
type Process struct {
	// Program is its name as Key writes it.
	Program  string
	MemoryMB int
	// Playing says it fills the screen in front, or that this system does not
	// tell.
	Playing bool
}

// Snapshot is what runs at one moment.
type Snapshot struct {
	Processes []Process
	// Steam is the game Steam started, or the zero value.
	Steam meirosync.GameProgram
}

// Key is how a program is named here and on the server: its file name, in
// lower case and without .exe.
func Key(path string) string {
	name := path[strings.LastIndexAny(path, `/\`)+1:]
	return strings.TrimSuffix(strings.ToLower(strings.TrimSpace(name)), ".exe")
}

// minecraftKey tells Minecraft, which runs in Java, from other Java programs
// by its command line, which is read here and goes nowhere.
func minecraftKey(program, commandLine string) string {
	if (program == "java" || program == "javaw") && strings.Contains(strings.ToLower(commandLine), "minecraft") {
		return "minecraft"
	}
	return program
}

// session is one kept on disk: the record, and whether the server has it.
type session struct {
	meirosync.GameSession
	Sent bool `json:"sent,omitempty"`
}

type file struct {
	List     meirosync.GameList `json:"list"`
	Open     []session          `json:"open,omitempty"`
	Sessions []session          `json:"sessions"`
}

// Recorder turns what runs into sessions, and keeps them on disk. It is safe
// for concurrent use.
type Recorder struct {
	mu     sync.Mutex
	path   string
	device string
	file   file
	saved  time.Time
}

// Open reads the sessions kept at path. A session a crash left open ends when
// its program was last seen. An empty path keeps everything in memory.
func Open(path, device string) *Recorder {
	r := &Recorder{path: path, device: device, file: file{List: builtin()}}
	if path == "" {
		return r
	}
	data, err := os.ReadFile(path)
	if err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			log.Printf("reading the games: %v", err)
		}
		return r
	}
	var kept file
	if err := json.Unmarshal(data, &kept); err != nil {
		log.Printf("the games kept are not readable, starting without: %v", err)
		return r
	}
	if kept.List.Version == "" {
		kept.List = builtin()
	}
	r.file = kept
	r.closeLocked(func(session) bool { return true })
	return r
}

// builtin is the list of an install that has not read the server's yet.
func builtin() meirosync.GameList {
	return meirosync.GameList{
		Games: []meirosync.GameProgram{
			{Program: "league of legends", Name: "League of Legends"},
			{Program: "osu!", Name: "osu!"},
			{Program: "valorant-win64-shipping", Name: "VALORANT"},
			{Program: "minecraft", Name: "Minecraft"},
			{Program: "fortniteclient-win64-shipping", Name: "Fortnite"},
			{Program: "robloxplayerbeta", Name: "Roblox"},
			{Program: "genshinimpact", Name: "Genshin Impact"},
		},
		Ignore: []string{
			"brave", "chrome", "chromium", "firefox", "msedge", "opera", "explorer", "java", "javaw",
			"code", "discord", "electron", "meiro", "steam", "steamwebhelper",
		},
	}
}

// Observe takes what runs at now: sessions begin, go on or end with it.
func (r *Recorder) Observe(now time.Time, snap Snapshot) {
	r.mu.Lock()
	defer r.mu.Unlock()
	now = now.UTC().Truncate(time.Second)
	changed := r.closeLocked(func(s session) bool { return now.Sub(s.EndedAt) > maxGap || now.Before(s.EndedAt) })
	found := r.recognise(snap)
	changed = r.closeLocked(func(s session) bool {
		return !slices.ContainsFunc(found, func(f meirosync.GameSession) bool { return f.Program == s.Program })
	}) || changed
	for _, f := range found {
		i := slices.IndexFunc(r.file.Open, func(s session) bool { return s.Program == f.Program })
		if i < 0 {
			f.ClientSessionID, f.Device, f.StartedAt, f.EndedAt = meirosync.NewID(), r.device, now, now
			r.file.Open = append(r.file.Open, session{GameSession: f})
			continue
		}
		s := &r.file.Open[i]
		s.Game, s.EndedAt, s.MemoryMB = f.Game, now, max(s.MemoryMB, f.MemoryMB)
	}
	if changed || len(r.file.Open) > 0 && now.Sub(r.saved) >= saveEvery {
		r.saved = now
		r.saveLocked()
	}
}

// recognise names the games that run or, when there is none, the programs that
// may be one. A game under way explains the memory in use, and its own program
// would otherwise be noted beside it.
func (r *Recorder) recognise(snap Snapshot) []meirosync.GameSession {
	var found []meirosync.GameSession
	add := func(s meirosync.GameSession) {
		if !slices.ContainsFunc(found, func(f meirosync.GameSession) bool { return f.Program == s.Program }) {
			found = append(found, s)
		}
	}
	if steam := snap.Steam; steam.Program != "" && !slices.Contains(r.file.List.Ignore, steam.Program) {
		if name := r.name(steam.Program); name != "" {
			steam.Name = name
		}
		if steam.Name != "" {
			// The name on the list goes before Steam's, so a game counts as
			// one however it was started.
			add(meirosync.GameSession{Program: steam.Program, Game: steam.Name})
		}
	}
	for _, p := range snap.Processes {
		name := r.name(p.Program)
		known := slices.ContainsFunc(found, func(f meirosync.GameSession) bool { return f.Game == name })
		if name != "" && !known {
			add(meirosync.GameSession{Program: p.Program, Game: name, MemoryMB: p.MemoryMB})
		}
	}
	if len(found) > 0 {
		return found
	}
	for _, p := range snap.Processes {
		// One already noted stays so while it runs: leaving its window for a
		// moment does not end the game.
		noted := slices.ContainsFunc(r.file.Open, func(s session) bool { return s.Program == p.Program })
		if p.Program == "" || slices.Contains(r.file.List.Ignore, p.Program) || !noted && (!p.Playing || p.MemoryMB < potentialMB) {
			continue
		}
		add(meirosync.GameSession{Program: p.Program, MemoryMB: p.MemoryMB})
	}
	return found
}

func (r *Recorder) name(program string) string {
	for _, g := range r.file.List.Games {
		if g.Program == program {
			return g.Name
		}
	}
	return ""
}

// closeLocked ends the open sessions that match, and reports whether any did.
func (r *Recorder) closeLocked(match func(session) bool) bool {
	n := len(r.file.Open)
	r.file.Open = slices.DeleteFunc(r.file.Open, func(s session) bool {
		if !match(s) {
			return false
		}
		if s.EndedAt.Sub(s.StartedAt) >= minLength {
			r.file.Sessions = append(r.file.Sessions, s)
		}
		return true
	})
	if over := len(r.file.Sessions) - maxSessions; over > 0 {
		r.file.Sessions = slices.Delete(r.file.Sessions, 0, over)
	}
	return len(r.file.Open) != n
}

// Stop ends the sessions still open, as when the app quits or the user turns
// this off.
func (r *Recorder) Stop() {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.closeLocked(func(session) bool { return true }) {
		r.saveLocked()
	}
}

// Unsent are the sessions the server does not have.
func (r *Recorder) Unsent() []meirosync.GameSession {
	r.mu.Lock()
	defer r.mu.Unlock()
	var out []meirosync.GameSession
	for _, s := range r.file.Sessions {
		if !s.Sent {
			out = append(out, s.GameSession)
		}
	}
	return out
}

// MarkSent notes that the server has sessions. They stay on disk.
func (r *Recorder) MarkSent(sessions []meirosync.GameSession) {
	r.mu.Lock()
	defer r.mu.Unlock()
	sent := make(map[string]bool, len(sessions))
	for _, s := range sessions {
		sent[s.ClientSessionID] = true
	}
	for i := range r.file.Sessions {
		if sent[r.file.Sessions[i].ClientSessionID] {
			r.file.Sessions[i].Sent = true
		}
	}
	r.saveLocked()
}

// ListVersion is the version of the list in use, or empty for the one that
// came with the app.
func (r *Recorder) ListVersion() string {
	r.mu.Lock()
	defer r.mu.Unlock()
	return r.file.List.Version
}

// SetList takes over the server's list. What was a potential game and is a
// game by now is named so in the sessions kept, and what is none is dropped.
func (r *Recorder) SetList(list meirosync.GameList) {
	r.mu.Lock()
	defer r.mu.Unlock()
	r.file.List = list
	r.file.Sessions = slices.DeleteFunc(r.file.Sessions, func(s session) bool {
		return s.Game == "" && slices.Contains(list.Ignore, s.Program)
	})
	for i := range r.file.Sessions {
		if name := r.name(r.file.Sessions[i].Program); name != "" {
			r.file.Sessions[i].Game = name
		}
	}
	r.saveLocked()
}

func (r *Recorder) saveLocked() {
	if r.path == "" {
		return
	}
	data, err := json.Marshal(r.file)
	if err == nil {
		err = fsutil.WriteFileAtomic(r.path, data, 0o600)
	}
	if err != nil {
		log.Printf("saving the games: %v", err)
	}
}
