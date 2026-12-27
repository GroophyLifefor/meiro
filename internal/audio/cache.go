// Package audio gets the sound of a track to the player: it resolves the
// track's direct audio URL, remembers recent ones, and keeps the audio of
// recently played tracks on disk.
package audio

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"

	"github.com/elianiva/meiro/internal/fsutil"
	"github.com/elianiva/meiro/internal/proc"
)

// tempPrefix starts the name of the temporary directories downloads use.
const tempPrefix = ".audio-"

// DefaultLimit keeps a short run of recent songs for quick replay.
const DefaultLimit = 10

// cacheDir keeps cache files in an app-owned child directory, so choosing a
// parent folder does not change that folder's permissions.
func cacheDir(root string) string { return filepath.Join(root, "Meiro Audio Cache") }

// Limits bound how much a cache keeps. Count is a number of tracks; Bytes is
// a total file size in bytes, and 0 means no byte bound. Both are applied: the
// cache evicts the least-recently-used files until it is within each.
type Limits struct {
	Count int
	Bytes int64
}

// Open opens the cache inside the folder root, which must exist, keeping at
// most limit tracks. It returns the cache and root made absolute.
func Open(root string, limit int) (*Cache, string, error) {
	return OpenLimits(root, Limits{Count: limit})
}

// OpenLimits opens the cache inside the folder root with the given limits. It
// returns the cache and root made absolute.
func OpenLimits(root string, limits Limits) (*Cache, string, error) {
	if strings.TrimSpace(root) == "" {
		return nil, "", errors.New("cache directory is empty")
	}
	absolute, err := filepath.Abs(root)
	if err != nil {
		return nil, "", err
	}
	info, err := os.Stat(absolute)
	if err != nil {
		return nil, "", err
	}
	if !info.IsDir() {
		return nil, "", fmt.Errorf("%q is not a directory", absolute)
	}
	cache, err := openDir(cacheDir(absolute), limits)
	if err != nil {
		return nil, "", err
	}
	return cache, absolute, nil
}

// Cache keeps completed audio files for recently played tracks. It is a
// private app cache, not a user-facing download library. Its methods are safe
// for concurrent use, and do nothing on a nil Cache.
type Cache struct {
	mu         sync.Mutex
	dir        string
	metaPath   string
	limit      int
	limitBytes int64
	files      map[string]cachedFile
	// meta is what is known of the cached tracks, by their cache key, so a
	// search can find them without the network. It is kept beside the audio.
	meta    map[string]TrackMeta
	queue   []pendingDownload
	pending map[string]struct{}
	running bool
	closed  bool
	cancel  context.CancelFunc
	worker  sync.WaitGroup
	fetch   func(ctx context.Context, streamURL, dir string) (string, error)
}

// errForbidden is a stream URL the server no longer answers, or never did.
var errForbidden = errors.New("the audio URL is refused")

// pendingDownload is a track waiting to be cached, the direct audio URL the
// app already resolved for it, and what is known of it.
type pendingDownload struct {
	videoID   string
	streamURL string
	meta      TrackMeta
	renew     Renew
}

// Renew finds a new audio URL for a track whose URL was refused.
type Renew func(ctx context.Context) (string, error)

// openDir prepares a private directory and removes any files over the
// limits left by an earlier run.
func openDir(dir string, limits Limits) (*Cache, error) {
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil, err
	}
	if err := os.Chmod(dir, 0o700); err != nil {
		return nil, err
	}
	c := &Cache{
		dir:        dir,
		metaPath:   filepath.Join(dir, metaFileName),
		limit:      ValidLimit(limits.Count),
		limitBytes: max(limits.Bytes, 0),
		files:      make(map[string]cachedFile),
		meta:       make(map[string]TrackMeta),
		pending:    make(map[string]struct{}),
		fetch: func(ctx context.Context, streamURL, cacheDir string) (string, error) {
			return downloadURL(ctx, http.DefaultClient, streamURL, cacheDir)
		},
	}
	c.mu.Lock()
	c.scanLocked()
	evicted := c.trimLocked("")
	c.loadMetaLocked()
	c.pruneMetaLocked()
	c.mu.Unlock()
	c.removeFiles(evicted)
	return c, nil
}

// Dir is the directory the cache keeps its files in.
func (c *Cache) Dir() string { return c.dir }

// ValidLimit rejects negative cache sizes. The user may choose any
// non-negative count; zero disables the cache.
func ValidLimit(limit int) int {
	if limit < 0 {
		return DefaultLimit
	}
	return limit
}

// SetLimit applies a new cache size and evicts old files immediately.
func (c *Cache) SetLimit(limit int) {
	if c == nil {
		return
	}
	c.mu.Lock()
	if c.closed {
		c.mu.Unlock()
		return
	}
	c.limit = ValidLimit(limit)
	if c.limit == 0 && c.cancel != nil {
		c.cancel()
	}
	evicted := c.trimLocked("")
	c.mu.Unlock()
	c.removeFiles(evicted)
}

// SetBytesLimit applies a new total-size bound, in bytes, and evicts old
// files immediately. Zero means no byte bound.
func (c *Cache) SetBytesLimit(bytes int64) {
	if c == nil {
		return
	}
	c.mu.Lock()
	if c.closed {
		c.mu.Unlock()
		return
	}
	c.limitBytes = max(bytes, 0)
	evicted := c.trimLocked("")
	c.mu.Unlock()
	c.removeFiles(evicted)
}

// Usage reports how many bytes the cache's files take and how many tracks they
// are. A nil cache holds nothing.
func (c *Cache) Usage() (bytes int64, tracks int) {
	if c == nil {
		return 0, 0
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	for _, file := range c.files {
		bytes += file.size
	}
	return bytes, len(c.files)
}

// Clear deletes every file this cache holds and empties its index, leaving
// anything else in the directory alone. It does not touch a track the caller
// names as keep, so clearing while a track plays never removes its audio. It
// affects only this cache: downloaded tracks live elsewhere.
func (c *Cache) Clear(keep string) {
	if c == nil {
		return
	}
	c.mu.Lock()
	paths := make([]string, 0, len(c.files))
	for key, file := range c.files {
		if key == keep {
			continue
		}
		delete(c.files, key)
		delete(c.meta, key)
		paths = append(paths, file.path)
	}
	c.saveMetaLocked()
	c.mu.Unlock()
	c.removeFiles(paths)
}

// Warmable reports whether the cache keeps enough tracks for one downloaded
// ahead of time to survive until it plays. At a limit of one, the warmed
// track evicts the track that is playing, so nothing is gained.
func (c *Cache) Warmable() bool {
	if c == nil {
		return false
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	return !c.closed && c.limit > 1
}

// Has reports whether a track is cached, without counting as a use of it.
func (c *Cache) Has(videoID string) bool {
	if c == nil || videoID == "" {
		return false
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	_, ok := c.findLocked(videoID)
	return ok && c.limit > 0
}

// Get returns a cached file and moves it to the most-recently-used end.
func (c *Cache) Get(videoID string) (string, bool) {
	if c == nil || videoID == "" {
		return "", false
	}
	c.mu.Lock()
	if c.limit == 0 {
		c.mu.Unlock()
		return "", false
	}
	file, ok := c.findLocked(videoID)
	if !ok {
		c.mu.Unlock()
		return "", false
	}
	now := time.Now()
	file.used = now
	c.files[file.key] = file
	c.mu.Unlock()
	// Touching the file keeps its least-recently-used order across restarts.
	_ = os.Chtimes(file.path, now, now)
	return file.path, true
}

// Add caches a track from the direct audio URL the app resolved for it, in
// the background, unless the track is already cached or on its way. The URL
// is downloaded as it is, so caching never resolves a track a second time.
// meta, when given, is kept with the audio so a local search can find the
// track without the network.
func (c *Cache) Add(videoID, streamURL string, meta ...TrackMeta) {
	next := pendingDownload{videoID: videoID, streamURL: streamURL}
	if len(meta) > 0 {
		next.meta = meta[0]
	}
	c.add(next)
}

// AddRenewable is Add for a track whose URL can be found again: when the
// server refuses streamURL, renew is asked for another, once.
func (c *Cache) AddRenewable(videoID, streamURL string, meta TrackMeta, renew Renew) {
	c.add(pendingDownload{videoID: videoID, streamURL: streamURL, meta: meta, renew: renew})
}

func (c *Cache) add(next pendingDownload) {
	videoID := next.videoID
	if c == nil || videoID == "" || next.streamURL == "" {
		return
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.closed || c.limit == 0 {
		return
	}
	if _, cached := c.findLocked(videoID); cached {
		return
	}
	if _, exists := c.pending[videoID]; exists {
		return
	}
	c.pending[videoID] = struct{}{}
	c.queue = append(c.queue, next)
	if c.running {
		return
	}
	c.running = true
	c.worker.Add(1)
	go func() {
		defer c.worker.Done()
		c.drain()
	}()
}

// Close cancels the active download and waits for the worker to exit before
// the app process shuts down.
func (c *Cache) Close() {
	if c == nil {
		return
	}
	c.mu.Lock()
	c.closed = true
	c.queue = nil
	c.pending = make(map[string]struct{})
	if c.cancel != nil {
		c.cancel()
	}
	c.mu.Unlock()
	c.worker.Wait()
}

func (c *Cache) drain() {
	for {
		c.mu.Lock()
		if len(c.queue) == 0 {
			c.running = false
			c.mu.Unlock()
			return
		}
		download := c.queue[0]
		c.queue[0] = pendingDownload{}
		c.queue = c.queue[1:]
		limit := c.limit
		var ctx context.Context
		var cancel context.CancelFunc
		if limit > 0 {
			ctx, cancel = context.WithTimeout(context.Background(), 30*time.Minute)
			c.cancel = cancel
		}
		c.mu.Unlock()

		if limit > 0 {
			temp, err := c.fetch(ctx, download.streamURL, c.dir)
			if errors.Is(err, errForbidden) && download.renew != nil {
				var fresh string
				if fresh, err = download.renew(ctx); err == nil {
					temp, err = c.fetch(ctx, fresh, c.dir)
				}
			}
			cancelled := ctx.Err() != nil
			cancel()
			c.mu.Lock()
			c.cancel = nil
			var evicted []string
			if err == nil && c.limit > 0 {
				var installErr error
				evicted, installErr = c.installLocked(download.videoID, download.meta, temp)
				if installErr != nil {
					log.Printf("caching audio video_id=%s: %v", download.videoID, installErr)
				}
			} else if err != nil && !cancelled {
				log.Printf("caching audio video_id=%s: %v", download.videoID, err)
			}
			c.mu.Unlock()
			c.removeFiles(evicted)
			if temp != "" {
				_ = os.RemoveAll(filepath.Dir(temp))
			}
		}

		c.mu.Lock()
		delete(c.pending, download.videoID)
		c.mu.Unlock()
	}
}

// installLocked moves a completed temporary download into the cache and drops
// the entries over the limit from the index. It returns the paths to delete;
// the caller releases c.mu before deleting them. meta, when its Key is set, is
// kept with the audio. The caller holds c.mu.
func (c *Cache) installLocked(videoID string, meta TrackMeta, temp string) ([]string, error) {
	if temp == "" {
		return nil, errors.New("the download left no audio file")
	}
	key := audioCacheKey(videoID)
	if _, cached := c.files[key]; cached {
		return nil, nil
	}
	ext := strings.ToLower(filepath.Ext(temp))
	if !audioCacheExtension(ext) {
		return nil, fmt.Errorf("the download left an unsupported audio file %q", ext)
	}
	if err := os.Chmod(temp, 0o600); err != nil {
		return nil, fmt.Errorf("secure audio file: %w", err)
	}
	now := time.Now()
	if err := os.Chtimes(temp, now, now); err != nil {
		return nil, fmt.Errorf("mark audio as recently used: %w", err)
	}
	var size int64
	if info, err := os.Stat(temp); err == nil {
		size = info.Size()
	}
	final := filepath.Join(c.dir, key+ext)
	if err := os.Rename(temp, final); err != nil {
		return nil, fmt.Errorf("store audio file: %w", err)
	}
	c.files[key] = cachedFile{key: key, path: final, used: now, size: size}
	if meta.Key != "" {
		c.meta[key] = meta
	}
	evicted := c.trimLocked(key)
	c.saveMetaLocked()
	return evicted, nil
}

// findLocked returns the cache entry for videoID from the in-memory index. The
// caller holds c.mu.
func (c *Cache) findLocked(videoID string) (cachedFile, bool) {
	file, cached := c.files[audioCacheKey(videoID)]
	return file, cached
}

// trimLocked drops the least-recently-used entries from the index until the
// cache is within its count and size limits, except for keep, and returns
// their paths. It updates only the index, so the caller can delete the paths
// after releasing c.mu. The caller holds c.mu.
func (c *Cache) trimLocked(keep string) []string {
	excessCount := len(c.files) - c.limit
	excessBytes := int64(0)
	if c.limitBytes > 0 {
		var total int64
		for _, file := range c.files {
			total += file.size
		}
		excessBytes = total - c.limitBytes
	}
	if excessCount <= 0 && excessBytes <= 0 {
		return nil
	}
	candidates := make([]cachedFile, 0, len(c.files))
	for _, file := range c.files {
		if file.key != keep {
			candidates = append(candidates, file)
		}
	}
	if len(candidates) == 0 {
		return nil
	}
	slices.SortFunc(candidates, func(a, b cachedFile) int {
		return a.used.Compare(b.used)
	})
	evicted := make([]string, 0, len(candidates))
	for _, file := range candidates {
		if excessCount <= 0 && excessBytes <= 0 {
			break
		}
		delete(c.files, file.key)
		delete(c.meta, file.key)
		evicted = append(evicted, file.path)
		excessCount--
		excessBytes -= file.size
	}
	return evicted
}

// removeFiles deletes evicted files. It runs without c.mu held, so a large
// eviction never blocks lookups or the UI's warmable check, and one file that
// cannot be removed does not stop the rest.
func (c *Cache) removeFiles(paths []string) {
	for _, path := range paths {
		if err := os.Remove(path); err != nil && !errors.Is(err, os.ErrNotExist) {
			log.Printf("evicting cached audio %s: %v", path, err)
		}
	}
}

// Purge deletes the files this cache owns, and then its directory when
// nothing else is in it: downloaded audio named by key, and abandoned
// temporary download folders. Anything else in the directory is left alone.
// It is for a cache that has been replaced by one in another location, and
// must run after close so no download is still writing.
func (c *Cache) Purge() {
	if c == nil {
		return
	}
	entries, err := os.ReadDir(c.dir)
	if err != nil {
		return
	}
	for _, entry := range entries {
		path := filepath.Join(c.dir, entry.Name())
		switch {
		case entry.IsDir() && strings.HasPrefix(entry.Name(), tempPrefix):
			fsutil.RemoveAll(path)
		case !entry.IsDir() && entry.Name() == metaFileName:
			if err := os.Remove(path); err != nil && !errors.Is(err, os.ErrNotExist) {
				log.Printf("removing old audio cache metadata %s: %v", path, err)
			}
		case !entry.IsDir() && isAudioCacheFile(entry.Name()):
			if err := os.Remove(path); err != nil && !errors.Is(err, os.ErrNotExist) {
				log.Printf("removing old cached audio %s: %v", path, err)
			}
		}
	}
	// Remove fails on a directory that still holds the user's files.
	_ = os.Remove(c.dir)
}

// isAudioCacheFile reports whether name is a file the cache itself writes: a
// SHA-256 key followed by an audio extension.
func isAudioCacheFile(name string) bool {
	key, _, ok := strings.Cut(name, ".")
	if !ok || len(key) != sha256.Size*2 || !audioCacheExtension(filepath.Ext(name)) {
		return false
	}
	_, err := hex.DecodeString(key)
	return err == nil
}

type cachedFile struct {
	key  string
	path string
	used time.Time
	size int64
}

// scanLocked builds the in-memory index from the cache directory. It runs once
// when the cache is created, so later lookups and evictions need no directory
// scan. The caller holds c.mu.
func (c *Cache) scanLocked() {
	proc.SweepStale(c.dir, nil, tempPrefix)
	entries, err := os.ReadDir(c.dir)
	if err != nil {
		return
	}
	for _, entry := range entries {
		if entry.IsDir() || !isAudioCacheFile(entry.Name()) {
			continue
		}
		key, _, _ := strings.Cut(entry.Name(), ".")
		info, err := entry.Info()
		if err != nil {
			continue
		}
		c.files[key] = cachedFile{key: key, path: filepath.Join(c.dir, entry.Name()), used: info.ModTime(), size: info.Size()}
	}
}

func audioCacheKey(videoID string) string {
	sum := sha256.Sum256([]byte(videoID))
	return hex.EncodeToString(sum[:])
}

// audioCacheExtension accepts the containers yt-dlp saves an audio-only
// format in: WebM audio arrives as .webm or .weba, MP4 audio as .m4a or .mp4.
func audioCacheExtension(ext string) bool {
	switch strings.ToLower(ext) {
	case ".aac", ".flac", ".m4a", ".mkv", ".mp3", ".mp4", ".ogg", ".opus", ".wav", ".weba", ".webm":
		return true
	default:
		return false
	}
}

// userAgent is what the cache sends when it fetches an audio
// stream. YouTube's media servers answer some requests without a browser
// User-Agent with an error, the same reason the player tells ffmpeg to send
// one. The URL itself is already signed, so no cookie is needed.
const userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

// downloadURL saves an audio stream the app already resolved for
// playback into a temporary directory inside the cache. The direct URL
// carries its own authentication and expiry, so no second yt-dlp run is
// needed. A download that ends early, or an expired URL that no longer
// answers, is discarded: only a complete file is returned, so an interrupted
// stream never becomes a cache hit. The caller atomically installs the file.
func downloadURL(ctx context.Context, client *http.Client, streamURL, cacheDir string) (string, error) {
	if strings.TrimSpace(streamURL) == "" {
		return "", errors.New("no resolved audio URL to cache")
	}
	tempDir, err := os.MkdirTemp(cacheDir, tempPrefix+"*")
	if err != nil {
		return "", fmt.Errorf("prepare audio cache: %w", err)
	}
	path, err := downloadRanges(ctx, client, streamURL, filepath.Join(tempDir, "audio"))
	if err != nil {
		_ = os.RemoveAll(tempDir)
		return "", err
	}
	return path, nil
}

// ErrPlaylistStream is what a stream that arrives as an HLS playlist of
// segments reports. Copying it into one file takes a muxer, which the ffmpeg
// the app ships does not have, so it is refused instead of saved as a manifest
// nothing can play.
var ErrPlaylistStream = errors.New("this stream is delivered in segments and cannot be saved as a download")

// isPlaylistStream reports whether streamURL or the media type it was served
// as names an HLS playlist.
func isPlaylistStream(streamURL, contentType string) bool {
	if parsed, err := url.Parse(streamURL); err == nil && strings.HasSuffix(strings.ToLower(parsed.Path), ".m3u8") {
		return true
	}
	mediaType, _, _ := strings.Cut(contentType, ";")
	switch strings.ToLower(strings.TrimSpace(mediaType)) {
	case "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl":
		return true
	}
	return false
}

// Save copies the audio stream at streamURL into a file named base plus the
// extension its media type calls for, and returns that extension. The stream
// is kept in the container it arrives in, with no ffmpeg and no muxer, the way
// the cache keeps it; the player reads it back by its contents. The file
// appears only when every byte has arrived. A stream that arrives as an HLS
// playlist fails with ErrPlaylistStream.
func Save(ctx context.Context, client *http.Client, streamURL, base string) (string, error) {
	if strings.TrimSpace(streamURL) == "" {
		return "", errors.New("no resolved audio URL to download")
	}
	if strings.TrimSpace(base) == "" {
		return "", errors.New("no place to keep the download")
	}
	if isPlaylistStream(streamURL, "") {
		return "", ErrPlaylistStream
	}
	dir := filepath.Dir(base)
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", err
	}
	tempDir, err := os.MkdirTemp(dir, ".download-*")
	if err != nil {
		return "", err
	}
	defer func() { _ = os.RemoveAll(tempDir) }()
	temp, err := downloadRanges(ctx, client, streamURL, filepath.Join(tempDir, "audio"))
	if err != nil {
		return "", err
	}
	ext := filepath.Ext(temp)
	if err := os.Rename(temp, base+ext); err != nil {
		return "", err
	}
	return ext, nil
}

// downloadRange is how many bytes of a stream one request asks for. YouTube
// serves one request for a whole long file, such as a podcast episode, at
// about twice the speed it plays, and bounded ranges at full speed.
const downloadRange = 10 << 20

// downloadRanges writes the stream at streamURL to base, a range at a time,
// and names the file with the extension its media type calls for. It returns
// the file's path.
func downloadRanges(ctx context.Context, client *http.Client, streamURL, base string) (string, error) {
	file, err := os.OpenFile(base, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0o600)
	if err != nil {
		return "", fmt.Errorf("prepare audio cache: %w", err)
	}
	var written int64
	total := int64(-1)
	var contentType string
	for total < 0 || written < total {
		n, size, kind, err := appendRange(ctx, client, streamURL, written, file)
		if err != nil {
			_ = file.Close()
			return "", err
		}
		if written == 0 {
			contentType = kind
		}
		written, total = written+n, size
	}
	if err := file.Close(); err != nil {
		return "", fmt.Errorf("download audio: %w", err)
	}
	if isPlaylistStream(streamURL, contentType) {
		return "", ErrPlaylistStream
	}
	path := base + audioURLExtension(contentType)
	if err := os.Rename(base, path); err != nil {
		return "", fmt.Errorf("prepare audio cache: %w", err)
	}
	return path, nil
}

// appendRange writes the bytes of streamURL from offset to file, at most
// downloadRange of them. It returns how many it wrote, the length of the
// whole stream and its media type. A server that ignores the range sends the
// whole stream instead, which ends the download in one request.
func appendRange(ctx context.Context, client *http.Client, streamURL string, offset int64, file io.Writer) (written, total int64, contentType string, err error) {
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, streamURL, nil)
	if err != nil {
		return 0, 0, "", fmt.Errorf("prepare audio download: %w", err)
	}
	request.Header.Set("User-Agent", userAgent)
	request.Header.Set("Range", fmt.Sprintf("bytes=%d-%d", offset, offset+downloadRange-1))
	response, err := client.Do(request)
	if err != nil {
		return 0, 0, "", fmt.Errorf("download audio: %w", err)
	}
	defer func() { _ = response.Body.Close() }()
	switch {
	case response.StatusCode == http.StatusPartialContent:
		var first, last int64
		contentRange := response.Header.Get("Content-Range")
		if _, err := fmt.Sscanf(contentRange, "bytes %d-%d/%d", &first, &last, &total); err != nil || first != offset {
			return 0, 0, "", fmt.Errorf("download audio: unexpected range %q", contentRange)
		}
	case response.StatusCode == http.StatusOK && offset == 0:
	case response.StatusCode == http.StatusForbidden:
		return 0, 0, "", fmt.Errorf("download audio: unexpected status %s: %w", response.Status, errForbidden)
	default:
		return 0, 0, "", fmt.Errorf("download audio: unexpected status %s", response.Status)
	}
	written, err = io.Copy(file, response.Body)
	if err != nil {
		return 0, 0, "", fmt.Errorf("download audio: %w", err)
	}
	// A stream cut short can end without an error, so the declared length is
	// the only proof that every byte arrived.
	if response.ContentLength >= 0 && written != response.ContentLength {
		return 0, 0, "", fmt.Errorf("download audio: got %d of %d bytes", written, response.ContentLength)
	}
	if written == 0 {
		return 0, 0, "", errors.New("download audio: the response was empty")
	}
	if response.StatusCode == http.StatusOK {
		total = written
	}
	return written, total, response.Header.Get("Content-Type"), nil
}

// audioURLExtension picks the file extension for a downloaded audio stream
// from the media type YouTube reports for it. ffmpeg reads a file by its
// contents, so the extension only has to name a container the cache keeps.
func audioURLExtension(contentType string) string {
	mediaType, _, _ := strings.Cut(contentType, ";")
	switch strings.ToLower(strings.TrimSpace(mediaType)) {
	case "audio/webm", "video/webm":
		return ".webm"
	case "audio/mp4", "video/mp4":
		return ".m4a"
	case "audio/ogg", "application/ogg":
		return ".ogg"
	case "audio/opus":
		return ".opus"
	case "audio/aac", "audio/aacp":
		return ".aac"
	case "audio/flac", "audio/x-flac":
		return ".flac"
	case "audio/wav", "audio/x-wav", "audio/wave":
		return ".wav"
	case "audio/mpeg":
		return ".mp3"
	default:
		// YouTube Music serves most audio as Opus in WebM, which is the safe
		// fallback when a media server reports no useful type.
		return ".webm"
	}
}
