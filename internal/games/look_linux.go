package games

import (
	"os"
	"path/filepath"
	"strconv"
	"strings"

	meirosync "github.com/elianiva/meiro/internal/sync"
)

// Look reads what runs now. Which window is in front is not told to an app on
// Linux, so every program counts as being played.
func Look() Snapshot {
	home, _ := os.UserHomeDir()
	return look("/proc", filepath.Join(home, ".steam", "steam"))
}

func look(proc, steam string) Snapshot {
	var snap Snapshot
	entries, err := os.ReadDir(proc)
	if err != nil {
		return snap
	}
	for _, entry := range entries {
		if _, err := strconv.Atoi(entry.Name()); err != nil {
			continue
		}
		dir := filepath.Join(proc, entry.Name())
		data, err := os.ReadFile(filepath.Join(dir, "cmdline"))
		if err != nil || len(data) == 0 {
			continue // gone meanwhile, or a thread of the kernel
		}
		args := strings.Split(strings.TrimRight(string(data), "\x00"), "\x00")
		// Steam runs each game under a program of its own that names it.
		if id, ok := steamLaunch(args); ok {
			snap.Steam = meirosync.GameProgram{Program: "steam:" + id, Name: steamName(steam, id)}
			continue
		}
		path := args[0]
		// A Windows game runs in Wine, whose own program is the one that runs;
		// the game is the first argument.
		if !strings.HasSuffix(strings.ToLower(path), ".exe") {
			exe, err := os.Readlink(filepath.Join(dir, "exe"))
			if err != nil {
				continue // another user's
			}
			path = strings.TrimSuffix(exe, " (deleted)")
		}
		snap.Processes = append(snap.Processes, Process{
			Program: minecraftKey(Key(path), strings.Join(args, " ")), MemoryMB: residentMB(dir), Playing: true,
		})
	}
	return snap
}

// steamLaunch reads the command line of Steam's reaper, as in
// "reaper SteamLaunch AppId=570 -- ...".
func steamLaunch(args []string) (string, bool) {
	if len(args) < 3 || args[1] != "SteamLaunch" {
		return "", false
	}
	return strings.CutPrefix(args[2], "AppId=")
}

func residentMB(dir string) int {
	data, err := os.ReadFile(filepath.Join(dir, "statm"))
	if err != nil {
		return 0
	}
	fields := strings.Fields(string(data))
	if len(fields) < 2 {
		return 0
	}
	pages, _ := strconv.Atoi(fields[1])
	return pages * os.Getpagesize() >> 20
}
