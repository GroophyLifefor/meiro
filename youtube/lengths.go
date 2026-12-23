package youtube

import (
	"context"
	"fmt"
)

// MaxLengths is how many tracks one Lengths request may ask about.
const MaxLengths = 250

// Lengths asks for the lengths of tracks by their video IDs, all in one
// request, as "3:42". It is for tracks from the pages that leave the length
// out, as an artist's page does. A track YouTube Music does not know, or gives
// no length for, is not in the answer.
func (c *Client) Lengths(ctx context.Context, videoIDs []string) (map[string]string, error) {
	if len(videoIDs) == 0 {
		return map[string]string{}, nil
	}
	if len(videoIDs) > MaxLengths {
		return nil, fmt.Errorf("youtube: %d lengths asked for at once, the most is %d", len(videoIDs), MaxLengths)
	}
	// Not audio-only: a video would be answered as its song, another track.
	raw, err := c.executeAs(ctx, musicClient, false, "music/get_queue", map[string]any{"videoIds": videoIDs})
	if err != nil {
		return nil, err
	}
	items, _, _ := browseParts(decodeResponse(raw), false)
	lengths := make(map[string]string, len(items))
	for _, item := range items {
		if item.VideoID != "" && item.Duration != "" {
			lengths[item.VideoID] = item.Duration
		}
	}
	return lengths, nil
}
