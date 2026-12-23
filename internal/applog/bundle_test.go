package applog

import (
	"bytes"
	"compress/gzip"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"math/rand/v2"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func writeLogs(t *testing.T, files map[string]string) string {
	t.Helper()
	dir := t.TempDir()
	for name, text := range files {
		if err := os.WriteFile(filepath.Join(dir, name), []byte(text), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	return dir
}

func unpack(t *testing.T, packed []byte) string {
	t.Helper()
	zr, err := gzip.NewReader(bytes.NewReader(packed))
	if err != nil {
		t.Fatal(err)
	}
	text, err := io.ReadAll(zr)
	if err != nil {
		t.Fatal(err)
	}
	return string(text)
}

func TestBundleJoinsTheFilesOldestFirstAndRedactsThem(t *testing.T) {
	dir := writeLogs(t, map[string]string{
		"meiro.log":   "newest signed in as me@example.com\n",
		"meiro.log.1": "newer, cut off", // no newline: the app was killed
		"meiro.log.3": "oldest\n",
		"other.txt":   "not a log\n",
	})
	packed, err := Bundle(dir)
	if err != nil {
		t.Fatal(err)
	}
	want := "oldest\nnewer, cut off\nnewest signed in as " + Redacted + "\n"
	if got := unpack(t, packed); got != want {
		t.Errorf("bundle = %q, want %q", got, want)
	}
}

func TestBundleDropsTheOldestLines(t *testing.T) {
	r := rand.New(rand.NewPCG(1, 2))
	var text strings.Builder
	for i := range 2000 {
		fmt.Fprintf(&text, "line %04d %016x\n", i, r.Uint64())
	}
	dir := writeLogs(t, map[string]string{"meiro.log": text.String()})
	for name, limit := range map[string]struct{ text, gzip int }{
		"as text":    {10_000, 1 << 20},
		"compressed": {1 << 20, 5_000},
	} {
		packed, err := bundle(dir, limit.text, limit.gzip)
		if err != nil {
			t.Fatal(err)
		}
		got := unpack(t, packed)
		if len(got) > limit.text || len(packed) > limit.gzip {
			t.Errorf("%s: %d bytes, %d compressed, over the limit", name, len(got), len(packed))
		}
		if len(got) < 4_000 || !strings.HasSuffix(text.String(), "\n"+got) {
			t.Errorf("%s: kept %d bytes, not whole lines of the end", name, len(got))
		}
	}
}

func TestBundleSaysWhenThereIsNoLog(t *testing.T) {
	if _, err := Bundle(t.TempDir()); !errors.Is(err, fs.ErrNotExist) {
		t.Errorf("err = %v", err)
	}
}
