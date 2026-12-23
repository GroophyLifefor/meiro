package applog

import (
	"bytes"
	"compress/gzip"
	"errors"
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"slices"
)

// The most of the log a bundle holds, as text and compressed.
const (
	bundleText = 20_000_000
	bundleGzip = 2_000_000
)

// Bundle joins the log files in dir, oldest first, into one gzipped text to
// send with a user's feedback. The oldest lines are left out of a log that is
// too long. Everything is redacted again: a line may have been written by a
// version that knew fewer secrets.
func Bundle(dir string) ([]byte, error) { return bundle(dir, bundleText, bundleGzip) }

func bundle(dir string, maxText, maxGzip int) ([]byte, error) {
	path := filepath.Join(dir, FileName)
	var parts [][]byte
	// Newest first: if the files roll over meanwhile, one is read twice
	// rather than not at all.
	for i := range Keep + 1 {
		name := path
		if i > 0 {
			name = fmt.Sprintf("%s.%d", path, i)
		}
		data, err := os.ReadFile(name)
		if errors.Is(err, fs.ErrNotExist) {
			continue
		}
		if err != nil {
			return nil, err
		}
		if n := len(data); n > 0 && data[n-1] != '\n' {
			data = append(data, '\n')
		}
		parts = append(parts, redactBytes(data))
	}
	if len(parts) == 0 {
		return nil, fs.ErrNotExist
	}
	slices.Reverse(parts)
	text := newest(bytes.Join(parts, nil), maxText)
	for {
		packed, err := compress(text)
		if err != nil {
			return nil, err
		}
		if len(packed) <= maxGzip {
			return packed, nil
		}
		// Keep the share that fits, and a little less, since the lines do
		// not all compress alike.
		text = newest(text, int(float64(len(text))*float64(maxGzip)/float64(len(packed))*0.95))
	}
}

// newest is the end of text, from the start of a line, in at most limit bytes.
func newest(text []byte, limit int) []byte {
	if len(text) <= limit {
		return text
	}
	cut := len(text) - limit
	if text[cut-1] == '\n' {
		return text[cut:]
	}
	_, rest, _ := bytes.Cut(text[cut:], []byte("\n"))
	return rest
}

func compress(text []byte) ([]byte, error) {
	var out bytes.Buffer
	zw := gzip.NewWriter(&out)
	if _, err := zw.Write(text); err != nil {
		return nil, err
	}
	if err := zw.Close(); err != nil {
		return nil, err
	}
	return out.Bytes(), nil
}
