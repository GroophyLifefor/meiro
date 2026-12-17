package sync

import (
	"bytes"
	"compress/gzip"
	"context"
	"net/http"
	"net/url"
	"strconv"
	"strings"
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
	// MixesWaiting is a list the server has not started yet: the lists
	// other than the Daily Mixes wait for those.
	MixesWaiting = "waiting"
)

// The lists the server makes, as the lists of Mixes name them. The Daily
// Mixes are several lists; each of the others is one, whose provider id is
// given by MixListProviderID.
const (
	MixListDaily    = "daily"
	MixListDaylist  = "daylist"
	MixListDiscover = "discover"
	MixListRadar    = "radar"
)

// MixListProviderID is the provider id of the one list a server list other
// than the Daily Mixes writes, or "" for the Daily Mixes.
func MixListProviderID(list string) string {
	switch list {
	case MixListDaylist:
		return "daylist"
	case MixListDiscover:
		return "discover-weekly"
	case MixListRadar:
		return "release-radar"
	}
	return ""
}

// The kinds of task a device is given: the related tab of a song, whose Arg
// is its video ID; a search, whose Arg is the query; and an artist's page,
// whose Arg is its browse ID. Releases is an artist's page too, read for its
// latest releases, and album an album's page, whose Arg is its browse ID.
const (
	MixTaskRelated  = "related"
	MixTaskSearch   = "search"
	MixTaskArtist   = "artist"
	MixTaskReleases = "releases"
	MixTaskAlbum    = "album"
)

// mixLeaseKinds are the kinds of task this device can fetch.
var mixLeaseKinds = strings.Join([]string{MixTaskRelated, MixTaskSearch, MixTaskArtist, MixTaskReleases, MixTaskAlbum}, ",")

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
// ready. Lists, from a server that makes more than the Daily Mixes and only
// when asked with a time zone, is where each of its lists stands.
type Mixes struct {
	Day    string    `json:"day"`
	Status string    `json:"status"`
	Stage  string    `json:"stage"`
	Done   int       `json:"done"`
	Total  int       `json:"total"`
	Mixes  []Mix     `json:"mixes"`
	Lists  []MixList `json:"lists"`
}

// MixList is where one of the server's lists stands for its period: the day,
// the part of the day for the Daylist, or the week.
type MixList struct {
	List   string `json:"list"`
	Period string `json:"period"`
	Status string `json:"status"`
	Stage  string `json:"stage"`
	Done   int    `json:"done"`
	Total  int    `json:"total"`
	Mixes  []Mix  `json:"mixes"`
}

// Building says the server is still making the Daily Mixes or any other of
// its lists.
func (m Mixes) Building() bool {
	if m.Status == MixesBuilding {
		return true
	}
	for _, l := range m.Lists {
		if l.Status == MixesBuilding {
			return true
		}
	}
	return false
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

// FetchMixes reads the mixes of day, the device's local date as YYYY-MM-DD,
// in the time zone tz, an IANA name. The first ask of a day starts making
// them; with tz the server makes its other lists too, once the Daily Mixes are
// ready.
func (c *Client) FetchMixes(ctx context.Context, day, tz string) (Mixes, error) {
	var out Mixes
	q := url.Values{"day": {day}}
	if tz != "" {
		q.Set("tz", tz)
	}
	err := c.get(ctx, "/api/v1/mixes?"+q.Encode(), &out)
	return out, err
}

// LeaseMixTasks leases up to limit of the tasks that wait, of the kinds this
// device can fetch. None is an empty
// answer: every task is leased or done.
func (c *Client) LeaseMixTasks(ctx context.Context, limit int) ([]MixTask, error) {
	var out []MixTask
	err := c.send(ctx, http.MethodPost, "/api/v1/mixes/tasks/lease?"+url.Values{"limit": {strconv.Itoa(limit)}, "kinds": {mixLeaseKinds}}.Encode(), nil, nil, &out)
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
