package sync

import (
	"context"
	"errors"
	"log"
	"net/http"
	"slices"
	"time"
)

// Signals are what the listener does besides playing: a search, a song put in
// the queue or a list, a song or an artist not to be recommended. They tell
// the server what to put in its lists.

// MaxSignals caps the signals kept while the server is out of reach; the
// oldest go first once it fills, and a dislike only when nothing else is left.
const MaxSignals = 2000

// The kinds of signal. The four dislike kinds are the listener's standing
// wishes; the rest are part of what was done and go with the history.
const (
	SignalSearch          = "search"
	SignalSearchPick      = "search_pick"
	SignalQueueAdd        = "queue_add"
	SignalQueueNext       = "queue_next"
	SignalListAdd         = "list_add"
	SignalListRemove      = "list_remove"
	SignalDislike         = "dislike"
	SignalUndislike       = "undislike"
	SignalDislikeArtist   = "dislike_artist"
	SignalUndislikeArtist = "undislike_artist"
)

// Signal is one thing the listener did. Which of the optional fields it has
// goes by its kind. Its track, unlike a play's, may name no artist.
type Signal struct {
	ClientSignalID string    `json:"client_signal_id"`
	Kind           string    `json:"kind"`
	Track          *Track    `json:"track,omitempty"`
	Artist         string    `json:"artist,omitempty"`
	Text           string    `json:"text,omitempty"`
	LibraryID      string    `json:"library_id,omitempty"`
	Origin         *Origin   `json:"origin,omitempty"`
	Device         string    `json:"device,omitempty"`
	At             time.Time `json:"at"`
}

// Dislike says the signal is one of the four dislike kinds, which clearing the
// history leaves alone.
func (s Signal) Dislike() bool {
	switch s.Kind {
	case SignalDislike, SignalUndislike, SignalDislikeArtist, SignalUndislikeArtist:
		return true
	}
	return false
}

// DislikedTrack is a song not to be recommended.
type DislikedTrack struct {
	Title  string `json:"title"`
	Artist string `json:"artist"`
}

// Dislikes are the songs and artists the account does not want recommended,
// on any of its devices.
type Dislikes struct {
	Tracks  []DislikedTrack `json:"tracks"`
	Artists []string        `json:"artists"`
}

// NotOffered says a server older than this app answered a path it does not
// have, so the feature behind it is left out rather than failed.
func NotOffered(err error) bool {
	var api *APIError
	return errors.As(err, &api) && api.Status == http.StatusNotFound
}

// PushSignals sends signals, and returns which the server took and which it
// had already.
func (c *Client) PushSignals(ctx context.Context, signals []Signal) (accepted, duplicates []string, err error) {
	var out struct {
		Accepted   []string `json:"accepted"`
		Duplicates []string `json:"duplicates"`
	}
	err = c.post(ctx, "/api/v1/sync/signals", map[string]any{"signals": signals}, &out)
	return out.Accepted, out.Duplicates, err
}

// FetchDislikes reads what the account does not want recommended.
func (c *Client) FetchDislikes(ctx context.Context) (Dislikes, error) {
	var out Dislikes
	err := c.get(ctx, "/api/v1/dislikes", &out)
	return out, err
}

// AddSignal keeps one signal to send.
func (o *Outbox) AddSignal(s Signal) {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.Signals = append(o.file.Signals, s)
	for len(o.file.Signals) > MaxSignals {
		oldest := max(slices.IndexFunc(o.file.Signals, func(x Signal) bool { return !x.Dislike() }), 0)
		o.file.Signals = slices.Delete(o.file.Signals, oldest, oldest+1)
	}
	o.changedLocked()
}

// Signals returns the signals that wait, oldest first.
func (o *Outbox) Signals() []Signal {
	o.mu.Lock()
	defer o.mu.Unlock()
	return slices.Clone(o.file.Signals)
}

// DropSignalsThrough forgets the waiting signals given at or before at, as the
// history they belong to has been cleared. The dislikes stay: they are wishes
// for what comes, not a record of what was.
func (o *Outbox) DropSignalsThrough(at time.Time) {
	o.mu.Lock()
	defer o.mu.Unlock()
	before := len(o.file.Signals)
	o.file.Signals = slices.DeleteFunc(o.file.Signals, func(s Signal) bool { return !s.Dislike() && !s.At.After(at) })
	if len(o.file.Signals) != before {
		o.changedLocked()
	}
}

func (o *Outbox) removeSignals(signals []Signal) {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.file.Signals = slices.DeleteFunc(o.file.Signals, func(s Signal) bool {
		return slices.ContainsFunc(signals, func(sent Signal) bool { return sent.ClientSignalID == s.ClientSignalID })
	})
	o.changedLocked()
}

// signalsNotOffered logs once that the server is too old for signals. They
// stay in the queue, up to its cap, for the day it is not.
func (o *Outbox) signalsNotOffered() {
	o.mu.Lock()
	told := o.toldNoSignals
	o.toldNoSignals = true
	o.mu.Unlock()
	if !told {
		log.Print("sync: the server does not take signals yet, keeping them")
	}
}

// pushSignals sends the signals given, and returns how many were taken. The
// server drops a signal it cannot use and still takes its batch, so a batch it
// answered 200 to is done with, whichever it named.
func (o *Outbox) pushSignals(ctx context.Context, c *Client, signals []Signal) (int, error) {
	sent := 0
	for _, batch := range chunks(signals, MaxBatch) {
		_, _, err := c.PushSignals(ctx, batch)
		if NotOffered(err) {
			o.signalsNotOffered()
			return sent, nil
		}
		if api, ok := refusedStatus(err); ok {
			o.refuse("signals", len(batch), batch, api)
			o.removeSignals(batch)
			continue
		}
		if err != nil {
			return sent, err
		}
		o.removeSignals(batch)
		sent += len(batch)
	}
	return sent, nil
}
