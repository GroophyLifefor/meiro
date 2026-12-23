package ytdlp

import (
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"testing"
)

// A track that fails is asked for once more, with the solver, unless YouTube
// took the first request for a robot's: then nothing more is asked.
func TestResolveAsksOnceOnTheRobotCheck(t *testing.T) {
	if runtime.GOOS == "windows" {
		t.Skip("the stand-in for yt-dlp is a shell script")
	}
	for reason, want := range map[string]int{
		"Sign in to confirm you\u2019re not a bot": 1,
		"HTTP Error 429: Too Many Requests":        1,
		"Requested format is not available":        2,
		"Sign in to confirm your age":              2,
	} {
		dir := t.TempDir()
		runs := filepath.Join(dir, "runs")
		script := "#!/bin/sh\necho run >> '" + runs + "'\necho 'ERROR: [youtube] x: " + reason + "' >&2\nexit 1\n"
		if err := os.WriteFile(filepath.Join(dir, "yt-dlp"), []byte(script), 0o700); err != nil {
			t.Fatal(err)
		}
		t.Setenv("PATH", dir)
		if _, _, err := Resolve(t.Context(), "x"); err == nil || !strings.Contains(err.Error(), reason) {
			t.Errorf("%q: err = %v", reason, err)
		}
		data, err := os.ReadFile(runs)
		if err != nil {
			t.Fatal(err)
		}
		if got := strings.Count(string(data), "run"); got != want {
			t.Errorf("%q: yt-dlp ran %d times, want %d", reason, got, want)
		}
	}
}
