package sync

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"log"
	"net/http"
	"os"
	"slices"
	"sync"
	"time"

	"github.com/elianiva/meiro/internal/fsutil"
)

// MaxBatch is how many records of one kind go in one request. It stays well
// inside the server's own limit of 1000 events.
const MaxBatch = 200

// MaxEvents caps the plays kept while the server is out of reach; the oldest
// go first once it fills.
const MaxEvents = 5000

// MaxRefused caps the refused batches kept for a look; the oldest go first once
// it fills.
const MaxRefused = 50

// Refused is a batch the server turned down as malformed, taken out of the
// queue so the batches behind it can go. It is kept, with why and when, rather
// than dropped without a trace.
type Refused struct {
	// Kind is what the batch held: "events", "libraries", "library items",
	// "downloads", "links" or "signals".
	Kind string `json:"kind"`
	// Status is the server's answer and Error its own message, or the text of
	// the failure when it gave none.
	Status int    `json:"status"`
	Error  string `json:"error"`
	// Count is how many records the batch held, and Batch the batch as it was
	// sent.
	Count int             `json:"count"`
	Batch json.RawMessage `json:"batch,omitempty"`
	At    time.Time       `json:"at"`
}

// outboxFile is what an outbox writes to disk.
type outboxFile struct {
	Events       []Event        `json:"events"`
	Libraries    []Library      `json:"libraries"`
	LibraryItems []LibraryItems `json:"libraryItems"`
	Downloads    []Download     `json:"downloads"`
	Links        Links          `json:"links"`
	Signals      []Signal       `json:"signals,omitempty"`
	Refused      []Refused      `json:"refused,omitempty"`
}

// clone copies the file so a write can marshal it without holding the lock,
// and without a change made meanwhile writing through the same arrays.
func (f outboxFile) clone() outboxFile {
	out := outboxFile{
		Events:    slices.Clone(f.Events),
		Libraries: slices.Clone(f.Libraries),
		Downloads: slices.Clone(f.Downloads),
		Signals:   slices.Clone(f.Signals),
		Refused:   slices.Clone(f.Refused),
		Links: Links{
			Songs:      slices.Clone(f.Links.Songs),
			Artists:    slices.Clone(f.Links.Artists),
			Alternates: slices.Clone(f.Links.Alternates),
		},
	}
	out.LibraryItems = make([]LibraryItems, len(f.LibraryItems))
	for i, group := range f.LibraryItems {
		out.LibraryItems[i] = LibraryItems{LibraryID: group.LibraryID, Items: slices.Clone(group.Items)}
	}
	return out
}

// Outbox keeps the records that have not been taken by the server yet, on
// disk, so that they survive a restart. A record stays until a push takes it,
// so a record is never lost to a network that is down.
//
// Changes are in memory at once and written by a goroutine of the outbox's
// own, so callers never wait on the disk. It is safe for concurrent use. The
// zero value keeps records in memory only.
type Outbox struct {
	path string

	mu      sync.Mutex
	file    outboxFile
	dirty   bool
	running bool
	done    chan struct{}
	// toldNoSignals says the log has it that the server takes no signals.
	toldNoSignals bool
}

// Open reads the outbox kept at path. A missing or unreadable file is an
// empty outbox. An empty path keeps the records in memory.
func Open(path string) *Outbox {
	o := &Outbox{path: path}
	if path == "" {
		return o
	}
	data, err := os.ReadFile(path)
	if err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			log.Printf("sync: reading the outbox: %v", err)
		}
		return o
	}
	if err := json.Unmarshal(data, &o.file); err != nil {
		log.Printf("sync: outbox in %s is not readable, starting empty: %v", path, err)
		o.file = outboxFile{}
	}
	return o
}

// AddEvent keeps one play to send.
func (o *Outbox) AddEvent(e Event) {
	o.mu.Lock()
	defer o.mu.Unlock()
	if i := slices.IndexFunc(o.file.Events, func(x Event) bool { return x.ClientEventID == e.ClientEventID }); i >= 0 {
		o.file.Events[i] = e
	} else {
		o.file.Events = append(o.file.Events, e)
	}
	if over := len(o.file.Events) - MaxEvents; over > 0 {
		o.file.Events = slices.Delete(o.file.Events, 0, over)
	}
	o.changedLocked()
}

// DropEventsThrough forgets the waiting plays that happened at or before at,
// as the history they belong to has been cleared, and returns how many went.
func (o *Outbox) DropEventsThrough(at time.Time) int {
	o.mu.Lock()
	defer o.mu.Unlock()
	before := len(o.file.Events)
	o.file.Events = slices.DeleteFunc(o.file.Events, func(e Event) bool { return !e.PlayedAt.After(at) })
	n := before - len(o.file.Events)
	if n > 0 {
		o.changedLocked()
	}
	return n
}

// AddLibraries keeps libraries to send, keyed by their ID, so pushing the same
// list again does not queue it twice. A list already waiting is replaced by the
// one given unless the waiting one is the later record, and one that waits for
// another reason, as the tombstone of a list this device never had, stays.
func (o *Outbox) AddLibraries(libraries []Library) {
	o.mu.Lock()
	defer o.mu.Unlock()
	for _, lib := range libraries {
		i := slices.IndexFunc(o.file.Libraries, func(x Library) bool { return x.ID == lib.ID })
		switch {
		case i < 0:
			o.file.Libraries = append(o.file.Libraries, lib)
		case !lib.UpdatedAt.Before(o.file.Libraries[i].UpdatedAt):
			o.file.Libraries[i] = lib
		}
	}
	o.changedLocked()
}

// AddLibraryItems keeps items of one library to send, keyed by their track, in
// the same way: the later record of a track waits, and a track waiting for
// another reason stays.
func (o *Outbox) AddLibraryItems(libraryID string, items []LibraryItem) {
	o.mu.Lock()
	defer o.mu.Unlock()
	i := slices.IndexFunc(o.file.LibraryItems, func(x LibraryItems) bool { return x.LibraryID == libraryID })
	if i < 0 {
		o.file.LibraryItems = append(o.file.LibraryItems, LibraryItems{LibraryID: libraryID})
		i = len(o.file.LibraryItems) - 1
	}
	group := &o.file.LibraryItems[i]
	for _, item := range items {
		j := slices.IndexFunc(group.Items, func(x LibraryItem) bool {
			return x.Track.Provider == item.Track.Provider && x.Track.ProviderTrackID == item.Track.ProviderTrackID
		})
		switch {
		case j < 0:
			group.Items = append(group.Items, item)
		case !item.UpdatedAt.Before(group.Items[j].UpdatedAt):
			group.Items[j] = item
		}
	}
	o.changedLocked()
}

// SetDownloads replaces the pending downloads, keyed by track and device.
func (o *Outbox) SetDownloads(downloads []Download) {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.Downloads = slices.Clone(downloads)
	o.changedLocked()
}

// EventCount is how many plays wait.
func (o *Outbox) EventCount() int {
	o.mu.Lock()
	defer o.mu.Unlock()
	return len(o.file.Events)
}

// Pending is how many records of every kind wait.
func (o *Outbox) Pending() int {
	o.mu.Lock()
	defer o.mu.Unlock()
	n := len(o.file.Events) + len(o.file.Libraries) + len(o.file.Downloads) + o.file.Links.Len() + len(o.file.Signals)
	for _, group := range o.file.LibraryItems {
		n += len(group.Items)
	}
	return n
}

// Config returns what a push works from, without the lock held during the
// network calls.
type config struct {
	events    []Event
	libraries []Library
	items     []LibraryItems
	downloads []Download
	links     Links
	signals   []Signal
}

func (o *Outbox) snapshot() config {
	o.mu.Lock()
	defer o.mu.Unlock()
	out := config{
		events:    slices.Clone(o.file.Events),
		libraries: slices.Clone(o.file.Libraries),
		downloads: slices.Clone(o.file.Downloads),
		signals:   slices.Clone(o.file.Signals),
		links: Links{
			Songs:      slices.Clone(o.file.Links.Songs),
			Artists:    slices.Clone(o.file.Links.Artists),
			Alternates: slices.Clone(o.file.Links.Alternates),
		},
	}
	out.items = make([]LibraryItems, len(o.file.LibraryItems))
	for i, group := range o.file.LibraryItems {
		out.items[i] = LibraryItems{LibraryID: group.LibraryID, Items: slices.Clone(group.Items)}
	}
	return out
}

func libraryIDs(libraries []Library) []string {
	ids := make([]string, len(libraries))
	for i, l := range libraries {
		ids[i] = l.ID
	}
	return ids
}

// refusedStatus says the server turned down the batch itself, as malformed,
// and not the sender: a 400 or a 422. A 401 is not one, as the session ended
// and the batch is sound, and neither is any other answer, which stops the
// push and keeps the batch.
func refusedStatus(err error) (*APIError, bool) {
	var api *APIError
	if errors.As(err, &api) && (api.Status == http.StatusBadRequest || api.Status == http.StatusUnprocessableEntity) {
		return api, true
	}
	return nil, false
}

// Push sends everything that waits, in batches, oldest first. A batch the
// server answers 200 to is taken out of the queue. A batch it refuses as
// malformed (400 or 422) would be refused again every time and hold up all
// that follows it, so it is moved to the outbox's refused list and the push
// goes on. Any other failure, a 401 included, stops the push and everything
// stays, so the next try sends it again. It returns how many records were
// taken this time.
func Push(ctx context.Context, c *Client, o *Outbox) (int, error) {
	o.setIncompleteAside()
	snap := o.snapshot()
	sent := 0

	for _, batch := range chunks(snap.libraries, MaxBatch) {
		_, err := c.PushLibraries(ctx, batch)
		if api, ok := refusedStatus(err); ok {
			o.refuse("libraries", len(batch), batch, api)
			o.removeLibraries(libraryIDs(batch))
			continue
		}
		if err != nil {
			return sent, err
		}
		o.removeLibraries(libraryIDs(batch))
		sent += len(batch)
	}

	for _, group := range snap.items {
		for _, batch := range chunks(group.Items, MaxBatch) {
			payload := LibraryItems{LibraryID: group.LibraryID, Items: batch}
			_, err := c.PushLibraryItems(ctx, payload)
			var api *APIError
			if errors.As(err, &api) && api.Status == http.StatusNotFound {
				// The server does not know the library, or has it deleted,
				// as another device may have deleted it. It will never take
				// these items, so they are let go rather than failing every
				// push; the next read of what changed brings the deletion.
				log.Printf("sync: the server has no library %s, dropping its %d waiting tracks", group.LibraryID, len(group.Items))
				o.dropLibraryItems(group.LibraryID)
				break
			}
			if api, ok := refusedStatus(err); ok {
				o.refuse("library items", len(batch), payload, api)
				o.removeLibraryItems(group.LibraryID, batch)
				continue
			}
			if err != nil {
				return sent, err
			}
			o.removeLibraryItems(group.LibraryID, batch)
			sent += len(batch)
		}
	}

	for _, batch := range chunks(snap.downloads, MaxBatch) {
		_, err := c.PushDownloads(ctx, batch)
		if api, ok := refusedStatus(err); ok {
			o.refuse("downloads", len(batch), batch, api)
			o.removeDownloads(batch)
			continue
		}
		if err != nil {
			return sent, err
		}
		o.removeDownloads(batch)
		sent += len(batch)
	}

	for _, batch := range linkBatches(snap.links) {
		err := c.PushLinks(ctx, batch)
		if api, ok := refusedStatus(err); ok {
			o.refuse("links", batch.Len(), batch, api)
			o.removeLinks(batch)
			continue
		}
		if err != nil {
			return sent, err
		}
		o.removeLinks(batch)
		sent += batch.Len()
	}

	for _, batch := range chunks(snap.events, MaxBatch) {
		accepted, duplicates, err := c.PushEvents(ctx, batch)
		if api, ok := refusedStatus(err); ok {
			o.refuse("events", len(batch), batch, api)
			o.removeEvents(eventIDs(batch))
			continue
		}
		if err != nil {
			return sent, err
		}
		if len(accepted)+len(duplicates) == 0 {
			// The server took the request but named nothing: stop rather than
			// loop on the same batch forever.
			return sent, errors.New("sync: sunucu kabul edilen olay dondurmedi")
		}
		o.removeEvents(append(append([]string{}, accepted...), duplicates...))
		sent += len(batch)
	}

	n, err := o.pushSignals(ctx, c, snap.signals)
	return sent + n, err
}

// incompleteReason is the Error of the one refused entry that keeps the plays
// never sent because their track is incomplete.
const incompleteReason = "the track has no title or artist"

// setIncompleteAside takes the records with an incomplete track out of the
// queue, so they do not have the sound records beside them refused. Plays are
// kept in one refused entry; list items and downloads are only passed over, as
// the list and the file they are of stay on this device. Batches refused for
// such a record before are taken apart the same way, and their sound records
// are queued again.
func (o *Outbox) setIncompleteAside() {
	o.mu.Lock()
	var aside, events []Event
	var items []LibraryItems
	var refused []Refused
	passed := 0
	for _, r := range o.file.Refused {
		switch r.Kind {
		case "events":
			var batch []Event
			if json.Unmarshal(r.Batch, &batch) == nil {
				if whole, broken := split(batch, func(e Event) bool { return e.Track.Complete() }); len(broken) > 0 {
					aside, events = append(aside, broken...), append(events, whole...)
					continue
				}
			}
		case "library items":
			var batch LibraryItems
			if json.Unmarshal(r.Batch, &batch) == nil {
				if whole, broken := split(batch.Items, func(i LibraryItem) bool { return i.Track.Complete() }); len(broken) > 0 {
					items = append(items, LibraryItems{LibraryID: batch.LibraryID, Items: whole})
					continue
				}
			}
		case "downloads":
			// Every sync queues all the downloads afresh.
			var batch []Download
			if json.Unmarshal(r.Batch, &batch) == nil && slices.ContainsFunc(batch, func(d Download) bool { return !d.Track.Complete() }) {
				continue
			}
		}
		refused = append(refused, r)
	}
	whole, broken := split(o.file.Events, func(e Event) bool { return e.Track.Complete() })
	o.file.Events, aside = whole, append(aside, broken...)
	for i := range o.file.LibraryItems {
		group := &o.file.LibraryItems[i]
		whole, broken := split(group.Items, func(i LibraryItem) bool { return i.Track.Complete() })
		group.Items, passed = whole, passed+len(broken)
	}
	sound, incomplete := split(o.file.Downloads, func(d Download) bool { return d.Track.Complete() })
	o.file.Downloads, passed = sound, passed+len(incomplete)

	if len(aside) > 0 {
		seen := map[string]bool{}
		aside = slices.DeleteFunc(aside, func(e Event) bool {
			again := seen[e.ClientEventID]
			seen[e.ClientEventID] = true
			return again
		})
		if data, err := json.Marshal(aside); err == nil {
			refused = append(refused, Refused{Kind: "events", Error: incompleteReason, Count: len(aside), Batch: data, At: time.Now()})
		}
	}
	changed := passed > 0 || len(broken) > 0 || len(events) > 0 || len(items) > 0 || len(refused) != len(o.file.Refused)
	if changed {
		o.file.Refused = refused
		o.changedLocked()
	}
	o.mu.Unlock()

	for _, e := range events {
		o.AddEvent(e)
	}
	for _, group := range items {
		o.AddLibraryItems(group.LibraryID, group.Items)
	}
	if changed {
		log.Printf("sync: %d plays set aside and %d other records passed over, their tracks have no title or artist; %d plays queued again", len(aside), passed, len(events))
	}
}

// split parts items into those keep holds for and the rest, in order.
func split[T any](items []T, keep func(T) bool) (kept, rest []T) {
	for _, item := range items {
		if keep(item) {
			kept = append(kept, item)
		} else {
			rest = append(rest, item)
		}
	}
	return kept, rest
}

func eventIDs(events []Event) []string {
	ids := make([]string, len(events))
	for i, e := range events {
		ids[i] = e.ClientEventID
	}
	return ids
}

// refuse keeps a batch the server turned down, with its answer and the time,
// and logs it. The same batch refused again replaces its earlier entry, so a
// list that is queued afresh on every sync does not fill the list with one
// refusal; the oldest entries go once MaxRefused is passed.
func (o *Outbox) refuse(kind string, count int, batch any, api *APIError) {
	data, err := json.Marshal(batch)
	if err != nil {
		data = nil
	}
	reason := api.Message
	if reason == "" {
		reason = api.Error()
	}
	log.Printf("sync: the server refused %d %s (%d), set aside: %s", count, kind, api.Status, reason)
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.Refused = slices.DeleteFunc(o.file.Refused, func(r Refused) bool {
		return r.Kind == kind && data != nil && bytes.Equal(r.Batch, data)
	})
	o.file.Refused = append(o.file.Refused, Refused{
		Kind: kind, Status: api.Status, Error: reason, Count: count, Batch: data, At: time.Now(),
	})
	if over := len(o.file.Refused) - MaxRefused; over > 0 {
		o.file.Refused = slices.Delete(o.file.Refused, 0, over)
	}
	o.changedLocked()
}

// Refused returns the batches the server refused, oldest first.
func (o *Outbox) Refused() []Refused {
	o.mu.Lock()
	defer o.mu.Unlock()
	return slices.Clone(o.file.Refused)
}

func chunks[T any](items []T, size int) [][]T {
	if len(items) == 0 {
		return nil
	}
	var out [][]T
	for i := 0; i < len(items); i += size {
		out = append(out, items[i:min(i+size, len(items))])
	}
	return out
}

func (o *Outbox) removeEvents(ids []string) {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.Events = slices.DeleteFunc(o.file.Events, func(e Event) bool { return slices.Contains(ids, e.ClientEventID) })
	o.changedLocked()
}

func (o *Outbox) removeLibraries(ids []string) {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.Libraries = slices.DeleteFunc(o.file.Libraries, func(l Library) bool { return slices.Contains(ids, l.ID) })
	o.changedLocked()
}

func (o *Outbox) removeLibraryItems(libraryID string, items []LibraryItem) {
	o.mu.Lock()
	defer o.mu.Unlock()
	for i := range o.file.LibraryItems {
		if o.file.LibraryItems[i].LibraryID != libraryID {
			continue
		}
		sent := o.file.LibraryItems[i].Items
		o.file.LibraryItems[i].Items = slices.DeleteFunc(sent, func(item LibraryItem) bool {
			for _, s := range items {
				if item.Track.Provider == s.Track.Provider && item.Track.ProviderTrackID == s.Track.ProviderTrackID {
					return true
				}
			}
			return false
		})
		break
	}
	o.changedLocked()
}

// dropLibraryItems forgets every waiting track of a library.
func (o *Outbox) dropLibraryItems(libraryID string) {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.LibraryItems = slices.DeleteFunc(o.file.LibraryItems, func(g LibraryItems) bool { return g.LibraryID == libraryID })
	o.changedLocked()
}

func (o *Outbox) removeDownloads(sent []Download) {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.Downloads = slices.DeleteFunc(o.file.Downloads, func(d Download) bool {
		for _, s := range sent {
			if d.Device == s.Device && d.Track.Provider == s.Track.Provider && d.Track.ProviderTrackID == s.Track.ProviderTrackID {
				return true
			}
		}
		return false
	})
	o.changedLocked()
}

// changedLocked schedules a write. o.mu is held.
func (o *Outbox) changedLocked() {
	if o.path == "" {
		return
	}
	o.dirty = true
	if o.running {
		return
	}
	o.running, o.done = true, make(chan struct{})
	go o.drain(o.done)
}

func (o *Outbox) drain(done chan struct{}) {
	defer close(done)
	for {
		o.mu.Lock()
		if !o.dirty {
			o.running = false
			o.mu.Unlock()
			return
		}
		file := o.file.clone()
		o.dirty = false
		o.mu.Unlock()
		data, err := json.Marshal(file)
		if err == nil {
			err = fsutil.WriteFileAtomic(o.path, data, 0o600)
		}
		if err != nil {
			log.Printf("sync: saving the outbox: %v", err)
		}
	}
}

// Wait returns once what changed so far is on disk.
func (o *Outbox) Wait() {
	o.mu.Lock()
	done, running := o.done, o.running
	o.mu.Unlock()
	if running {
		<-done
	}
}

// Backoff is how long to wait before the attempt after the given number of
// failures, which doubles each time up to a cap. It is what keeps a server
// that is down from being hammered.
func Backoff(attempt int) time.Duration {
	const base, cap = 2 * time.Second, 5 * time.Minute
	if attempt < 1 {
		attempt = 1
	}
	d := base << min(attempt-1, 20)
	if d > cap || d <= 0 {
		return cap
	}
	return d
}
