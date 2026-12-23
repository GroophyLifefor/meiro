package applog

import (
	"fmt"
	"log"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func read(t *testing.T, path string) string {
	t.Helper()
	data, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	return string(data)
}

func TestRollsOverKeepingTheNewestFiles(t *testing.T) {
	dir := t.TempDir()
	f, err := open(dir, 100, 2, func() string { return "HEADER" })
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	for i := range 8 {
		fmt.Fprintf(f, "line %d %s\n", i, strings.Repeat("x", 30))
	}
	entries, _ := os.ReadDir(dir)
	var names []string
	for _, e := range entries {
		names = append(names, e.Name())
	}
	if want := "meiro.log meiro.log.1 meiro.log.2"; strings.Join(names, " ") != want {
		t.Fatalf("files = %v, want %s", names, want)
	}
	if got := read(t, filepath.Join(dir, "meiro.log")); !strings.Contains(got, "line 7") {
		t.Errorf("newest line is not in the current file: %q", got)
	}
	for _, name := range names {
		path := filepath.Join(dir, name)
		got := read(t, path)
		if !strings.HasPrefix(got, "HEADER\n") {
			t.Errorf("%s does not start with the header: %q", name, got)
		}
		if info, _ := os.Stat(path); info.Size() > 100 {
			t.Errorf("%s is %d bytes, over the cap", name, info.Size())
		}
	}
	if old := read(t, filepath.Join(dir, "meiro.log.2")); strings.Contains(old, "line 0") {
		t.Errorf("the oldest line should have been dropped: %q", old)
	}
}

func TestRedactsSecrets(t *testing.T) {
	cases := []struct{ in, kept string }{
		{"request Cookie: SAPISID=abc123; HSID=zzz9 done", "request Cookie: " + Redacted},
		{"authorization=SAPISIDHASH 1_deadbeef", "authorization=" + Redacted},
		{"cookie file has __Secure-3PSID=g.a000secret; path=/", "__Secure-3PSID=" + Redacted},
		{"refresh_token=tok-123 ok", "refresh_token=" + Redacted + " ok"},
		{"playing track vid=abc, cookie jar empty", "playing track vid=abc, cookie jar empty"},
		{`body {"token":"tok-123","ok":true}`, `{"token":"` + Redacted + `","ok":true}`},
		{"sent Bearer tok-123", "sent Bearer " + Redacted},
		{"signed in as murat.k+x@mail.example.com.", "signed in as " + Redacted + "."},
		{"GET /users?email=murat.k%40example.com&x=1", "email=" + Redacted + "&x=1"},
		{
			`open https://rr3---sn-4g5e.googlevideo.com/videoplayback?expire=17&ip=1.2.3.4&sig=AJf-sig: 403 Forbidden`,
			"open https://rr3---sn-4g5e.googlevideo.com/" + Redacted + " 403 Forbidden",
		},
		{"hls https://manifest.googlevideo.com/api/manifest/ip/1.2.3.4/sig/AJf-sig/x.m3u8", "googlevideo.com/" + Redacted},
		{"url=https%3A%2F%2Frr1.googlevideo.com%2Fvideoplayback%3Fsig%3DAJf-sig end", "googlevideo.com%2F" + Redacted + " end"},
		// What a report is read for stays.
		{"lookup rr3---sn-4g5e.googlevideo.com: no such host", "lookup rr3---sn-4g5e.googlevideo.com: no such host"},
		{"/go/pkg/mod/github.com/egoist/mygo@v0.7.1/ui/window.go:751 +0x1c", "/egoist/mygo@v0.7.1/ui/window.go:751 +0x1c"},
		{"golang.org/x/exp@v0.0.0-20260101120000-abcdef123456/x.go:1", "exp@v0.0.0-20260101120000-abcdef123456/x.go:1"},
	}
	for _, c := range cases {
		got := Redact(c.in)
		if !strings.Contains(got, c.kept) {
			t.Errorf("Redact(%q) = %q, want it to contain %q", c.in, got, c.kept)
		}
		for _, secret := range []string{"abc123", "zzz9", "deadbeef", "a000secret", "tok-123", "murat.k", "1.2.3.4", "AJf-sig"} {
			if strings.Contains(got, secret) {
				t.Errorf("Redact(%q) = %q still has %q", c.in, got, secret)
			}
		}
	}
}

func TestWriteRedactsBeforeItReachesTheFile(t *testing.T) {
	dir := t.TempDir()
	f, err := Open(dir, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	fmt.Fprintln(f, "Cookie: SAPISID=hunter2")
	if got := read(t, f.Path()); strings.Contains(got, "hunter2") {
		t.Errorf("the log has the secret: %q", got)
	}
}

type brokenWriter struct{}

func (brokenWriter) Write([]byte) (int, error) { return 0, os.ErrClosed }

func TestInstallKeepsLoggingWhenStandardErrorIsBroken(t *testing.T) {
	log.SetOutput(brokenWriter{})
	defer log.SetOutput(os.Stderr)
	dir := t.TempDir()
	f, err := open(dir, MaxSize, Keep, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	Install(f)
	log.Print("yt-dlp failed")
	if got := read(t, f.Path()); !strings.Contains(got, "yt-dlp failed") {
		t.Fatalf("log file = %q, want the line", got)
	}
}
