package sync

import (
	"bytes"
	"compress/gzip"
	"context"
	"net/http"
	"net/url"
	"strconv"
)

// The server makes the Daily Mixes, from pages the devices of the account
// fetch for it: it never asks a music provider itself. A device asks for the
// day's mixes; while they are being made it leases the server's tasks a few at
// a time, makes each request with its own provider client, and sends the
// response back as it came. The mixes arrive as lists through the changes,
// like any other list, marked as the server's own.

// MixProvider is the provider the server names the lists it makes itself with,
// the Daily Mixes, whose provider ids are "daily-mix-1" and on.
const MixProvider = "meiro"

// The states of the day's mixes.
const (
	MixesBuilding = "building"
	MixesReady    = "ready"
	MixesFailed   = "failed"
)

// The kinds of task a device is given: the related tab of a song, whose Arg
// is its video ID; a search, whose Arg is the query; and an artist's page,
// whose Arg is its browse ID.
const (
	MixTaskRelated = "related"
	MixTaskSearch  = "search"
	MixTaskArtist  = "artist"
)

// MixLease is how many tasks a device leases at a time.
const MixLease = 2

// Mix is one of the day's mixes: its list's server identity, its name and the
// line under it, such as "A, B ve C".
type Mix struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	Subtitle string `json:"subtitle"`
}

// Mixes is the state of a day's mixes. Done of Total tasks are finished, and
// Total grows as each stage adds its tasks. Mixes is filled once they are
// ready.
type Mixes struct {
	Day    string `json:"day"`
	Status string `json:"status"`
	Stage  string `json:"stage"`
	Done   int    `json:"done"`
	Total  int    `json:"total"`
	Mixes  []Mix  `json:"mixes"`
}

// MixTask is a page the server asks this device to fetch.
type MixTask struct {
	ID   string `json:"id"`
	Kind string `json:"kind"`
	Arg  string `json:"arg"`
}

// MixProgress is where the day's mixes stand after an answer.
type MixProgress struct {
	Status string `json:"status"`
	Stage  string `json:"stage"`
	Done   int    `json:"done"`
	Total  int    `json:"total"`
}

// FetchMixes reads the mixes of day, the device's local date as YYYY-MM-DD.
// The first ask of a day starts making them.
func (c *Client) FetchMixes(ctx context.Context, day string) (Mixes, error) {
	var out Mixes
	err := c.get(ctx, "/api/v1/mixes?"+url.Values{"day": {day}}.Encode(), &out)
	return out, err
}

// LeaseMixTasks leases up to limit of the tasks that wait. None is an empty
// answer: every task is leased or done.
func (c *Client) LeaseMixTasks(ctx context.Context, limit int) ([]MixTask, error) {
	var out []MixTask
	err := c.send(ctx, http.MethodPost, "/api/v1/mixes/tasks/lease?limit="+strconv.Itoa(limit), nil, nil, &out)
	return out, err
}

// AnswerMixTask sends the provider's response to a task as it came,
// compressed.
func (c *Client) AnswerMixTask(ctx context.Context, id string, raw []byte) (MixProgress, error) {
	var body bytes.Buffer
	zw := gzip.NewWriter(&body)
	if _, err := zw.Write(raw); err != nil {
		return MixProgress{}, err
	}
	if err := zw.Close(); err != nil {
		return MixProgress{}, err
	}
	var out MixProgress
	err := c.send(ctx, http.MethodPost, mixTaskPath(id), &body, http.Header{
		"Content-Type":     {"application/json"},
		"Content-Encoding": {"gzip"},
	}, &out)
	return out, err
}

// FailMixTask tells the server the provider's request for a task failed, and
// why. The server counts it as a failed try.
func (c *Client) FailMixTask(ctx context.Context, id, reason string) (MixProgress, error) {
	var out MixProgress
	err := c.post(ctx, mixTaskPath(id), map[string]string{"error": reason}, &out)
	return out, err
}

func mixTaskPath(id string) string { return "/api/v1/mixes/tasks/" + url.PathEscape(id) }
