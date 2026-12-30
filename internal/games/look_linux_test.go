package games

import (
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

func write(t *testing.T, path, text string) {
	t.Helper()
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte(text), 0o600); err != nil {
		t.Fatal(err)
	}
}

func TestLook(t *testing.T) {
	proc, steam, other := t.TempDir(), t.TempDir(), t.TempDir()
	process := func(pid, exe string, args ...string) {
		write(t, filepath.Join(proc, pid, "cmdline"), strings.Join(args, "\x00")+"\x00")
		write(t, filepath.Join(proc, pid, "statm"), "900000 524288 0 0 0 0 0")
		if err := os.Symlink(exe, filepath.Join(proc, pid, "exe")); err != nil {
			t.Fatal(err)
		}
	}
	process("10", "/opt/osu/osu!", "./osu!")
	process("11", "/usr/bin/wine64-preloader", `Z:\games\EldenRing.exe`, "-x")
	process("12", "/usr/bin/reaper", "reaper", "SteamLaunch", "AppId=570", "--", "dota2")
	process("13", "/usr/lib/jvm/bin/java", "java", "net.minecraft.client.main.Main")
	write(t, filepath.Join(proc, "2", "cmdline"), "")
	write(t, filepath.Join(proc, "version"), "x")
	write(t, filepath.Join(steam, "steamapps", "libraryfolders.vdf"), "\"libraryfolders\"\n{\n\t\"1\"\n\t{\n\t\t\"path\"\t\t\""+other+"\"\n\t}\n}\n")
	write(t, filepath.Join(other, "steamapps", "appmanifest_570.acf"), "\"AppState\"\n{\n\t\"appid\"\t\t\"570\"\n\t\"name\"\t\t\"Dota \\\"2\\\"\"\n}\n")

	snap := look(proc, steam)
	var names []string
	for _, p := range snap.Processes {
		names = append(names, p.Program)
	}
	if !slices.Equal(names, []string{"osu!", "eldenring", "minecraft"}) {
		t.Errorf("programs %q", names)
	}
	if mb := snap.Processes[0].MemoryMB; mb != 524288*os.Getpagesize()>>20 {
		t.Errorf("memory %d MB", mb)
	}
	if snap.Steam.Program != "steam:570" || snap.Steam.Name != `Dota "2"` {
		t.Errorf("Steam runs %+v", snap.Steam)
	}
}
