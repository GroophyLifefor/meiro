package settings

import (
	"fmt"
	"os"
	"path/filepath"
	"slices"
	"testing"
)

func TestWriterKeepsTheLastStateAndLoadRepairsIt(t *testing.T) {
	path := filepath.Join(t.TempDir(), "settings.json")
	w := &Writer{Path: path}
	s := Defaults()
	s.Mode = "dark"
	s.DiscordPresence = true
	s.TrayMark = TrayMarkOMark
	w.Save(&s)
	s.Seed = "#d81b78"
	w.Save(&s)
	s.Seed = "not a colour" // a change after the last save is not written
	w.Wait()

	got := Load(path)
	if got.Mode != "dark" || got.Seed != "#d81b78" || !got.DiscordPresence || got.TrayMark != TrayMarkOMark {
		t.Errorf("loaded %+v", got)
	}

	// A file with values out of range comes back with the defaults for them,
	// and a field it lacks takes its default.
	if err := os.WriteFile(path, []byte(`{"volume":500,"seed":"red","youtubeCacheMB":-1}`), 0o600); err != nil {
		t.Fatal(err)
	}
	got, want := Load(path), Defaults()
	if got.Volume != want.Volume || got.Seed != want.Seed || got.YouTubeCacheMB != want.YouTubeCacheMB || got.TrayMark != want.TrayMark || !got.AutoPlay {
		t.Errorf("repaired %+v", got)
	}
	if err := os.WriteFile(path, []byte(`{"trayMark":"unexpected"}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if got := Load(path).TrayMark; got != want.TrayMark {
		t.Errorf("invalid tray mark = %q, want default %q", got, want.TrayMark)
	}
}

func TestClampZoomKeepsTheInterfaceReadable(t *testing.T) {
	for _, tc := range []struct{ in, want int }{
		{0, DefaultZoom}, // a settings file from before the field
		{50, MinZoom},
		{120, 120},
		{500, MaxZoom},
	} {
		if got := ClampZoom(tc.in); got != tc.want {
			t.Errorf("ClampZoom(%d) = %d, want %d", tc.in, got, tc.want)
		}
	}

	// A file's zoom comes back within the range, and one without the field
	// takes the default.
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(`{"zoom":900}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if got := Load(path).Zoom; got != MaxZoom {
		t.Errorf("loaded zoom = %d, want %d", got, MaxZoom)
	}
	if err := os.WriteFile(path, []byte(`{}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if got := Load(path).Zoom; got != DefaultZoom {
		t.Errorf("zoom of a file without one = %d, want %d", got, DefaultZoom)
	}
}

func TestRememberKeepsRecentSearchesUniqueAndBounded(t *testing.T) {
	var s Settings
	song := RecentSearch{Source: "ytm", Key: "one", Title: "One"}
	s.Remember(RecentSearch{Query: "old"})
	for i := range maxRecent - 2 {
		s.Remember(RecentSearch{Query: fmt.Sprint("q", i)})
	}
	s.Remember(song)
	s.Remember(RecentSearch{Query: " Q3 "}) // q3 again, moved to the top
	s.Remember(RecentSearch{Query: " "})
	if len(s.Recent) != maxRecent || s.Recent[0].Query != "Q3" || s.Recent[1] != song || s.Recent[maxRecent-1].Query != "old" {
		t.Fatalf("recent = %v", s.Recent)
	}
	// A song and a query that share a name are two entries, and a song is one
	// whatever else is known of it.
	s.Remember(RecentSearch{Query: "one"})
	s.Remember(RecentSearch{Source: "ytm", Key: "one", Title: "One", Artist: "Band"})
	if len(s.Recent) != maxRecent || s.Recent[0].Artist != "Band" || s.Recent[1].Query != "one" || slices.Contains(s.Recent, song) {
		t.Fatalf("recent = %v", s.Recent)
	}
	s.Forget(song)
	if s.Recent[0].Query != "one" || len(s.Recent) != maxRecent-1 {
		t.Errorf("forget left %v", s.Recent)
	}
}

// The searches of a file that kept plain queries are still there, in order.
func TestOlderRecentSearchesAreKept(t *testing.T) {
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(`{"recent":["tarkan","duman"]}`), 0o600); err != nil {
		t.Fatal(err)
	}
	s := Load(path)
	if want := []RecentSearch{{Query: "tarkan"}, {Query: "duman"}}; !slices.Equal(s.Recent, want) {
		t.Fatalf("recent = %v", s.Recent)
	}
	// Once forgotten they do not come back.
	s.Recent = nil
	if err := s.save(path); err != nil {
		t.Fatal(err)
	}
	if s = Load(path); len(s.Recent) != 0 {
		t.Errorf("forgotten searches came back: %v", s.Recent)
	}
}

// A file from before the caches shared a measure becomes sizes: a YouTube Music
// cache that kept songs takes the default size, one that was off stays off,
// and a SoundCloud cache switched off is a size of zero.
func TestOlderCacheSettingsBecomeSizes(t *testing.T) {
	path := filepath.Join(t.TempDir(), "settings.json")
	for _, tc := range []struct {
		name, file     string
		wantYT, wantSC int
	}{
		{"songs on", `{"cacheSongs":25,"soundCloudCache":true,"soundCloudCacheMB":256}`, DefaultCacheMB, 256},
		{"songs off", `{"cacheSongs":0}`, 0, DefaultCacheMB},
		{"soundcloud off", `{"soundCloudCache":false,"soundCloudCacheMB":256}`, DefaultCacheMB, 0},
		{"new sizes win", `{"cacheSongs":0,"youtubeCacheMB":300,"soundCloudCacheMB":0}`, 300, 0},
		{"nothing written", `{}`, DefaultCacheMB, DefaultCacheMB},
	} {
		if err := os.WriteFile(path, []byte(tc.file), 0o600); err != nil {
			t.Fatal(err)
		}
		got := Load(path)
		if got.YouTubeCacheMB != tc.wantYT || got.SoundCloudCacheMB != tc.wantSC {
			t.Errorf("%s: youtube %d MB, soundcloud %d MB; want %d and %d", tc.name, got.YouTubeCacheMB, got.SoundCloudCacheMB, tc.wantYT, tc.wantSC)
		}
	}
}
