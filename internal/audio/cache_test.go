package audio

import (
	"bytes"
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

// The cache downloads real bytes from a media server, keeps the most recent
// tracks within its limit, and survives a restart.
func TestCacheFromDownloadToRestart(t *testing.T) {
	long := make([]byte, 2*downloadRange+3)
	for i := range long {
		long[i] = byte(i % 251)
	}
	media := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/gone":
			http.Error(w, "expired", http.StatusForbidden)
		case "/long":
			// A track longer than one range. YouTube throttles a request
			// for the whole of it; this server refuses one.
			if ranged := r.Header.Get("Range"); ranged == "" || strings.HasSuffix(ranged, "-") {
				http.Error(w, "ask for a range", http.StatusTooManyRequests)
				return
			}
			http.ServeContent(w, r, "long.webm", time.Time{}, bytes.NewReader(long))
		default:
			w.Header().Set("Content-Type", "audio/mp4")
			_, _ = w.Write([]byte("audio for " + r.URL.Path))
		}
	}))
	defer media.Close()

	root := t.TempDir()
	cache, _, err := Open(root, 2)
	if err != nil {
		t.Fatal(err)
	}
	cached := func(id string) bool { _, ok := cache.Get(id); return ok }
	waitCached := func(id string) {
		t.Helper()
		deadline := time.Now().Add(5 * time.Second)
		for !cached(id) {
			if time.Now().After(deadline) {
				t.Fatalf("%s was never cached", id)
			}
			time.Sleep(5 * time.Millisecond)
		}
	}

	cache.Add("one", media.URL+"/one")
	waitCached("one")
	cache.Add("two", media.URL+"/two")
	waitCached("two")
	path, _ := cache.Get("two")
	if !strings.HasSuffix(path, ".m4a") {
		t.Errorf("a track served as audio/mp4 was kept as %q", path)
	}
	if data, _ := os.ReadFile(path); string(data) != "audio for /two" {
		t.Errorf("cached bytes = %q", data)
	}

	// A third track pushes out the least recently used one, which is "one"
	// now that "two" was just read.
	cache.Get("two")
	cache.Add("three", media.URL+"/three")
	waitCached("three")
	if cached("one") || !cached("two") {
		t.Errorf("eviction kept one=%v two=%v", cached("one"), cached("two"))
	}

	// An expired URL caches nothing and leaves nothing half written.
	cache.Add("gone", media.URL+"/gone")
	cache.Close()
	if cached("gone") {
		t.Error("a refused download was cached")
	}

	// A restart finds the files that were kept.
	again, _, err := Open(root, 2)
	if err != nil {
		t.Fatal(err)
	}
	defer again.Close()
	if _, ok := again.Get("three"); !ok {
		t.Error("the cache lost its files across a restart")
	}

	// A track longer than one range arrives whole, every range in its place.
	cache = again
	cache.Add("long", media.URL+"/long")
	waitCached("long")
	path, _ = cache.Get("long")
	if data, _ := os.ReadFile(path); !bytes.Equal(data, long) {
		t.Error("a track downloaded by ranges was not cached byte for byte")
	}
}

// The cache keeps what it knows of a cached track beside the audio, so a
// local search can find it without the network, and drops it with the file.
func TestCacheKeepsTrackMeta(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "audio/mp4")
		_, _ = w.Write([]byte("audio"))
	}))
	defer server.Close()

	root := t.TempDir()
	cache, _, err := Open(root, 2)
	if err != nil {
		t.Fatal(err)
	}
	cached := func(id string) bool { _, ok := cache.Get(id); return ok }
	waitCached := func(id string) {
		t.Helper()
		deadline := time.Now().Add(5 * time.Second)
		for !cached(id) {
			if time.Now().After(deadline) {
				t.Fatalf("%s was never cached", id)
			}
			time.Sleep(5 * time.Millisecond)
		}
	}
	meta := func(key, title string) TrackMeta {
		return TrackMeta{Key: key, Source: "ytm", Title: title, Artist: "Someone", Duration: "3:00"}
	}

	cache.Add("ytm:vid-1", server.URL+"/one", meta("vid-1", "One"))
	waitCached("ytm:vid-1")
	if metas := cache.Meta(); len(metas) != 1 || metas[0].Title != "One" || metas[0].Key != "vid-1" {
		t.Fatalf("metadata after a cache = %+v", metas)
	}

	// The metadata survives a restart, read back beside the file. The smaller
	// limit lets the next track evict this one.
	cache.Close()
	again, _, err := Open(root, 1)
	if err != nil {
		t.Fatal(err)
	}
	defer again.Close()
	if metas := again.Meta(); len(metas) != 1 || metas[0].Title != "One" {
		t.Fatalf("metadata after a restart = %+v", metas)
	}

	// A track that evicts vid-1 takes its metadata with it.
	again.Add("ytm:vid-2", server.URL+"/two", meta("vid-2", "Two"))
	deadline := time.Now().Add(5 * time.Second)
	for {
		if _, ok := again.Get("ytm:vid-2"); ok {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("ytm:vid-2 was never cached")
		}
		time.Sleep(5 * time.Millisecond)
	}
	if _, ok := again.Get("ytm:vid-1"); ok {
		t.Fatal("vid-1 was not evicted")
	}
	if metas := again.Meta(); len(metas) != 1 || metas[0].Key != "vid-2" {
		t.Fatalf("metadata after eviction = %+v", metas)
	}
}

// Requests for one track share a single resolve, and a failed resolve is
// asked again.
func TestURLsShareOneResolve(t *testing.T) {
	var calls atomic.Int32
	release := make(chan struct{})
	urls := NewURLs(func(_ context.Context, videoID string) (string, time.Duration, error) {
		calls.Add(1)
		<-release
		if videoID == "bad" {
			return "", 0, context.DeadlineExceeded
		}
		return "https://media.test/" + videoID, time.Minute, nil
	})
	done := make(chan string, 2)
	for range 2 {
		go func() {
			url, _, _ := urls.Get(context.Background(), "a")
			done <- url
		}()
	}
	time.Sleep(20 * time.Millisecond)
	close(release)
	if first, second := <-done, <-done; first != "https://media.test/a" || first != second {
		t.Fatalf("got %q and %q", first, second)
	}
	if calls.Load() != 1 {
		t.Errorf("two requests resolved %d times", calls.Load())
	}
	_, _, _ = urls.Get(context.Background(), "bad")
	_, _, _ = urls.Get(context.Background(), "bad")
	if calls.Load() != 3 {
		t.Errorf("a failed resolve was remembered: %d resolves", calls.Load())
	}
}

// Save keeps a stream in the container it arrives in, needs no ffmpeg, and
// refuses an HLS playlist without leaving a file behind.
func TestSaveKeepsTheContainerAndRefusesPlaylists(t *testing.T) {
	media := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/playlist":
			w.Header().Set("Content-Type", "application/x-mpegURL")
			_, _ = w.Write([]byte("#EXTM3U\n"))
		default:
			w.Header().Set("Content-Type", "audio/webm; codecs=opus")
			_, _ = w.Write([]byte("opus in webm"))
		}
	}))
	defer media.Close()
	dir := t.TempDir()

	ext, err := Save(context.Background(), media.Client(), media.URL+"/song", filepath.Join(dir, "song"))
	if err != nil || ext != ".webm" {
		t.Fatalf("Save = %q, %v; want .webm", ext, err)
	}
	if data, _ := os.ReadFile(filepath.Join(dir, "song.webm")); string(data) != "opus in webm" {
		t.Errorf("saved bytes = %q", data)
	}

	for _, url := range []string{media.URL + "/playlist", media.URL + "/hls/index.m3u8?sig=1"} {
		if _, err := Save(context.Background(), media.Client(), url, filepath.Join(dir, "hls")); !errors.Is(err, ErrPlaylistStream) {
			t.Errorf("Save(%s) error = %v, want ErrPlaylistStream", url, err)
		}
	}
	entries, _ := os.ReadDir(dir)
	if len(entries) != 1 {
		t.Errorf("the folder holds %d entries after the refusals, want only song.webm", len(entries))
	}
}

// A URL the server refuses is replaced once, and the track is cached from the
// new one. A second refusal ends it.
func TestCacheRenewsARefusedURL(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/refused") {
			http.Error(w, "no", http.StatusForbidden)
			return
		}
		w.Header().Set("Content-Type", "audio/mp4")
		_, _ = w.Write([]byte("audio"))
	}))
	defer server.Close()
	cache, _, err := Open(t.TempDir(), 5)
	if err != nil {
		t.Fatal(err)
	}
	defer cache.Close()
	var mu sync.Mutex
	resolves := map[string]int{}
	count := func(id string) int {
		mu.Lock()
		defer mu.Unlock()
		return resolves[id]
	}
	urls := NewURLs(func(_ context.Context, id string) (string, time.Duration, error) {
		mu.Lock()
		defer mu.Unlock()
		resolves[id]++
		if id != "bad" && resolves[id] > 1 {
			return server.URL + "/fine", 0, nil
		}
		return server.URL + "/refused/" + id, 0, nil
	})
	// They are cached in this order, so the last one's arrival ends all three.
	for _, id := range []string{"bad", "good", "last"} {
		first, _, err := urls.Get(context.Background(), id)
		if err != nil {
			t.Fatal(err)
		}
		cache.AddRenewable(id, first, TrackMeta{}, func(ctx context.Context) (string, error) {
			return urls.Replace(ctx, id, first)
		})
	}
	deadline := time.Now().Add(5 * time.Second)
	for !cache.Has("last") {
		if time.Now().After(deadline) {
			t.Fatal("a refused track was never cached from its new URL")
		}
		time.Sleep(5 * time.Millisecond)
	}
	if !cache.Has("good") || cache.Has("bad") {
		t.Errorf("good cached=%v, bad cached=%v", cache.Has("good"), cache.Has("bad"))
	}
	if count("good") != 2 || count("bad") != 2 {
		t.Errorf("resolved good %d and bad %d times, want 2 each", count("good"), count("bad"))
	}
	// Someone else found a new URL meanwhile: it is used, not resolved again.
	got, err := urls.Replace(context.Background(), "good", server.URL+"/refused/good")
	if err != nil || got != server.URL+"/fine" || count("good") != 2 {
		t.Errorf("Replace = %q, %v after %d resolves", got, err, count("good"))
	}
}
