package main

import (
	"context"
	"strconv"

	"github.com/elianiva/meiro/musicbrainz"
)

// metadataClient is the artist and recording data the app reads: MusicBrainz
// for what an artist is and where a recording plays, and ListenBrainz for how
// much it was listened to. It is an interface so a test can answer without a
// network.
type metadataClient interface {
	SearchArtists(ctx context.Context, query string) ([]musicbrainz.Artist, error)
	ArtistPopularity(ctx context.Context, mbids []string) (map[string]musicbrainz.Popularity, error)
	LookupURL(ctx context.Context, resource string) ([]musicbrainz.RecordingRef, error)
	LookupISRC(ctx context.Context, isrc string) ([]musicbrainz.RecordingRef, error)
	SearchRecordings(ctx context.Context, title, artist string) ([]musicbrainz.RecordingMatch, error)
	// CacheEntries lists the answers kept on disk, and the other two forget
	// them, for the settings card that shows the cache.
	SimilarArtists(ctx context.Context, artistMBID string) ([]musicbrainz.SimilarArtist, error)
	CacheEntries() []musicbrainz.CacheEntry
	RemoveCacheEntry(id string) error
	ClearCache() error
}

// artistIDs is the IDs of a list of artists, for a popularity lookup.
func artistIDs(artists []musicbrainz.Artist) []string {
	ids := make([]string, 0, len(artists))
	for _, artist := range artists {
		if artist.ID != "" {
			ids = append(ids, artist.ID)
		}
	}
	return ids
}

// formatMilliseconds writes a length in milliseconds as "3:42" or "1:02:03",
// and an unknown one as "".
func formatMilliseconds(ms int) string {
	if ms <= 0 {
		return ""
	}
	total := ms / 1000
	hours, minutes, seconds := total/3600, (total%3600)/60, total%60
	if hours > 0 {
		return strconv.Itoa(hours) + ":" + twoDigits(minutes) + ":" + twoDigits(seconds)
	}
	return strconv.Itoa(minutes) + ":" + twoDigits(seconds)
}

func twoDigits(value int) string {
	if value < 10 {
		return "0" + strconv.Itoa(value)
	}
	return strconv.Itoa(value)
}
