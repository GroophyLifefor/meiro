package youtube

import (
	"encoding/json"
	"errors"
)

// errNotJSON is what the parsers give for a body that is not a JSON response.
var errNotJSON = errors.New("youtube: response is not JSON")

// ParseBrowse reads a raw InnerTube browse response, such as a track's related
// tab or an artist's page, as the client reads one it fetched itself. It needs
// no client: whoever fetched the page (another device, a recording) hands over
// the body as it came.
func ParseBrowse(raw []byte) (*BrowseResult, error) {
	root := decodeResponse(json.RawMessage(raw))
	if root == nil {
		return nil, errNotJSON
	}
	return browseResult(root), nil
}

// ParseSearch reads a raw InnerTube search response, as Search reads the one
// it fetched itself.
func ParseSearch(raw []byte) (*SearchResult, error) {
	root := decodeResponse(json.RawMessage(raw))
	if root == nil {
		return nil, errNotJSON
	}
	return searchResult(root), nil
}
