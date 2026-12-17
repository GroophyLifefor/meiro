package youtube

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
)

// Search searches YouTube Music. Params narrows the search to one of the
// categories YouTube offers for it, as SearchResult.Filters gives them; without
// any, every category is searched.
func (c *Client) Search(ctx context.Context, query string, options SearchOptions) (*SearchResult, error) {
	raw, err := c.SearchRaw(ctx, query, options)
	if err != nil {
		return nil, err
	}
	return c.newSearchResult(raw), nil
}

// SearchRaw makes the request Search makes and returns the response as it
// came, for whoever reads it elsewhere with ParseSearch.
func (c *Client) SearchRaw(ctx context.Context, query string, options SearchOptions) (json.RawMessage, error) {
	if strings.TrimSpace(query) == "" {
		return nil, errors.New("youtube: search query is required")
	}
	payload := map[string]any{"query": query}
	if options.Params != "" {
		// The parameters are a filter's own, as YouTube gave them with an
		// earlier search of the same kind: they go back the way they came.
		payload["params"] = options.Params
	}
	return c.execute(ctx, "search", payload)
}

// ContinueSearch requests the next page from SearchResult.ContinuationToken.
func (c *Client) ContinueSearch(ctx context.Context, token string) (*SearchResult, error) {
	if strings.TrimSpace(token) == "" {
		return nil, errors.New("youtube: search continuation token is required")
	}
	raw, err := c.execute(ctx, "search", map[string]any{"continuation": token})
	if err != nil {
		return nil, err
	}
	return c.newSearchResult(raw), nil
}

// GetSearchSuggestions returns what YouTube Music offers for a query being
// typed: the query completions, in the order it offers them, and the items the
// partial query already matches.
func (c *Client) GetSearchSuggestions(ctx context.Context, input string) (*SearchSuggestions, error) {
	if strings.TrimSpace(input) == "" {
		return nil, errors.New("youtube: suggestion input is required")
	}
	raw, err := c.execute(ctx, "music/get_search_suggestions", map[string]any{"input": input})
	if err != nil {
		return nil, err
	}
	root := decodeResponse(raw)
	items, _, _ := browseParts(root, false)
	return &SearchSuggestions{Queries: searchSuggestions(root), Items: items}, nil
}

// searchSuggestions reads the completed text of every suggestion renderer in a
// suggestion response, in order and without repeats.
func searchSuggestions(root any) []string {
	var suggestions []string
	seen := make(map[string]struct{})
	var walk func(any)
	walk = func(value any) {
		switch node := value.(type) {
		case []any:
			for _, child := range node {
				walk(child)
			}
		case *jsonObject:
			if renderer, ok := node.get("searchSuggestionRenderer").(*jsonObject); ok {
				if text := rendererText(renderer.get("suggestion")); text != "" {
					if _, exists := seen[text]; !exists {
						seen[text] = struct{}{}
						suggestions = append(suggestions, text)
					}
				}
			}
			for _, member := range node.members {
				walk(member.value)
			}
		}
	}
	walk(root)
	return suggestions
}

// newSearchResult reads a search response, as newBrowseResult does a browse.
func (c *Client) newSearchResult(raw json.RawMessage) *SearchResult {
	return searchResult(decodeResponse(raw))
}

// searchResult reads a decoded search response.
func searchResult(root any) *SearchResult {
	items, _, top := browseParts(root, true)
	return &SearchResult{
		Items: items, TopResult: top, Filters: searchFilters(root),
		ContinuationToken: continuationToken(root),
	}
}

// searchFilters reads the filters a search response offers, in the order
// YouTube Music shows them. The chip that clears them all has no parameters.
func searchFilters(root any) []SearchFilter {
	cloud := findRenderer(root, "chipCloudRenderer")
	if cloud == nil {
		return nil
	}
	chips, _ := cloud.get("chips").([]any)
	filters := make([]SearchFilter, 0, len(chips))
	for _, value := range chips {
		chip, ok := value.(*jsonObject)
		if !ok {
			continue
		}
		renderer, ok := chip.get("chipCloudChipRenderer").(*jsonObject)
		if !ok {
			continue
		}
		filters = append(filters, SearchFilter{
			Label:  rendererText(renderer.get("text")),
			Params: searchEndpointParams(renderer),
		})
	}
	return filters
}

// searchEndpointParams reads the parameters a chip searches with, which the
// chip that clears the filters does without.
func searchEndpointParams(renderer *jsonObject) string {
	endpoint, ok := renderer.get("navigationEndpoint").(*jsonObject)
	if !ok {
		return ""
	}
	search, ok := endpoint.get("searchEndpoint").(*jsonObject)
	if !ok {
		return ""
	}
	params, _ := search.get("params").(string)
	return params
}
