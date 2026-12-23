package sync

import (
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/url"
	"strings"
)

// The playlists of an account's YouTube Music library come over as lists of
// the user's own. The server keeps what the devices of one account have to
// agree on: whose turn it is, and which songs of each list were brought over
// already, so a song the user took out does not come back.

// ImportProvider is the provider of the lists brought over from YouTube Music.
const ImportProvider = "ytm"

// LikedListID is the provider id of the list the liked songs become.
const LikedListID = "LM"

// ImportedListID is the server identity of the list a playlist becomes for one
// account: the same on each of its devices, and another for the next account
// that saved the same public playlist.
func ImportedListID(email, providerID string) string {
	return DeriveID(nameNamespace, "ytm-list|"+strings.ToLower(strings.TrimSpace(email))+"|"+providerID)
}

// ImportedList is what the account remembers of one list: the ids of the songs
// brought over so far, how many songs the playlist held then, and whether the
// user has deleted the list since.
type ImportedList struct {
	ProviderID string   `json:"provider_id"`
	Seen       []string `json:"seen"`
	Count      int      `json:"count"`
	Removed    bool     `json:"removed"`
}

// ImportLease is the answer to a device that wants to run the import. Lists is
// filled whether or not it is granted.
type ImportLease struct {
	Granted bool           `json:"granted"`
	Lists   []ImportedList `json:"lists"`
}

// LeaseImport asks for this device's turn to bring the lists over. force asks
// for it before the day has passed, as right after signing in to YouTube
// Music; it does not take another device's turn.
func (c *Client) LeaseImport(ctx context.Context, device string, force bool) (ImportLease, error) {
	body := map[string]any{"provider": ImportProvider, "device": device}
	if force {
		body["force"] = true
	}
	var out ImportLease
	err := c.post(ctx, "/api/v1/imports/lease", body, &out)
	return out, err
}

// PutImport tells the server which songs of a playlist have been brought over.
// It joins them to those it has.
func (c *Client) PutImport(ctx context.Context, providerID string, seen []string, count int) error {
	if seen == nil {
		seen = []string{}
	}
	data, err := json.Marshal(map[string]any{"seen": seen, "count": count})
	if err != nil {
		return err
	}
	return c.send(ctx, http.MethodPut, "/api/v1/imports/"+ImportProvider+"/"+url.PathEscape(providerID),
		bytes.NewReader(data), http.Header{"Content-Type": {"application/json"}}, nil)
}

// FinishImport ends this device's turn, and the day's import with it.
func (c *Client) FinishImport(ctx context.Context) error {
	return c.post(ctx, "/api/v1/imports/done", map[string]string{"provider": ImportProvider}, nil)
}
