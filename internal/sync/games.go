package sync

import (
	"context"
	"net/url"
	"time"
)

// GameSession is one stretch of time a game ran on this device. What was
// listened to meanwhile is found by the time, among the same person's plays.
type GameSession struct {
	ClientSessionID string `json:"client_session_id"`
	// Program is the program's file name, in lower case and without .exe, or
	// steam:<app ID>. Never a path or a window title.
	Program string `json:"program"`
	// Game is the game's name, or empty for a program that is only a potential
	// game: one Meiro does not know, which uses as much memory as a game does.
	Game      string    `json:"game,omitempty"`
	MemoryMB  int       `json:"memory_mb,omitempty"`
	Device    string    `json:"device,omitempty"`
	StartedAt time.Time `json:"started_at"`
	EndedAt   time.Time `json:"ended_at"`
}

// GameProgram is a program known to be a game.
type GameProgram struct {
	Program string `json:"program"`
	Name    string `json:"name"`
}

// GameList is what the server knows about programs: the games, and those that
// are none however much memory they use.
type GameList struct {
	Version string        `json:"version"`
	Games   []GameProgram `json:"games"`
	Ignore  []string      `json:"ignore"`
}

// PushGames sends sessions that are over. The server takes them all: one it
// cannot use it drops.
func (c *Client) PushGames(ctx context.Context, sessions []GameSession) error {
	var out struct{}
	return c.post(ctx, "/api/v1/sync/games", map[string]any{"sessions": sessions}, &out)
}

// FetchGameList reads the server's list, and reports false when the version
// given is still the current one.
func (c *Client) FetchGameList(ctx context.Context, version string) (GameList, bool, error) {
	var out struct {
		GameList
		Unchanged bool `json:"unchanged"`
	}
	err := c.get(ctx, "/api/v1/games?version="+url.QueryEscape(version), &out)
	return out.GameList, err == nil && !out.Unchanged, err
}
