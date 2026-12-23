package main

import (
	"context"
	"encoding/json"
	"errors"
	"log"
	"os"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/elianiva/meiro/internal/fsutil"
	"github.com/elianiva/meiro/internal/library"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/youtube"
)

// Once an account of YouTube Music is signed in, the playlists of its library
// and its liked songs come over by themselves as playlists of the app's own, and
// once a day the songs added to them since. It only ever adds: a song YouTube
// Music lost stays, a song or a list the user took away here does not come back,
// and a new name given here stays. What makes that hold is the memory of which
// songs were brought over already, kept on this device and, with a Meiro
// account, on the server, where the devices of the account share it and take
// turns.

const (
	// importEvery is how long after a finished import the next one is due.
	importEvery = 20 * time.Hour
	// importTimeout bounds one run. What a run cut off by it brought over
	// stays, and the next one goes on from there.
	importTimeout = 3 * time.Hour
	// importAskAgain is how long the app waits before asking for its turn
	// again when the server said it is not due.
	importAskAgain = time.Hour
	// importRenewAfter is when a run asks for its turn again, well before the
	// half hour the server holds it for is over.
	importRenewAfter = 10 * time.Minute
	// importLibraryPages is the most pages of the library a run reads.
	importLibraryPages = 50
	// likedListName is the name the liked songs come over under.
	likedListName = "Beğenilenler"
)

var (
	errImportNotDue     = errors.New("the import is not due, or another device has it")
	errImportNotOffered = errors.New("the server keeps no imports")
)

// ytmImport is the import of the YouTube Music lists as the app sees it.
type ytmImport struct {
	// path is the file memory is kept in, or empty in a test.
	path   string
	memory importMemory
	work   task
	// done and total count the lists of the run on its way.
	done, total int
	// err is why the last run stopped, when the user should know.
	err string
	// notBefore is when the app may try again, and force makes the next try
	// ask for its turn though the day has not passed.
	notBefore time.Time
	force     bool
}

// importMemory is what this device remembers of the lists it brought over, by
// the playlist's id.
type importMemory struct {
	// DoneAt is when a run last finished, for a device with no Meiro account.
	DoneAt time.Time                `json:"doneAt,omitzero"`
	Lists  map[string]importedSongs `json:"lists,omitempty"`
}

// importedSongs are the songs of one playlist that were brought over, and how
// many it held then.
type importedSongs struct {
	Seen  []string `json:"seen"`
	Count int      `json:"count"`
}

// openImport reads what this device remembers from path and keeps it there.
func (a *app) openImport(path string) {
	a.imports.path = path
	data, err := os.ReadFile(path)
	if err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			log.Printf("reading what was imported: %v", err)
		}
		return
	}
	if err := json.Unmarshal(data, &a.imports.memory); err != nil {
		log.Printf("what was imported is not readable, starting without: %v", err)
	}
}

func (a *app) saveImport() {
	if a.imports.path == "" {
		return
	}
	data, err := json.Marshal(a.imports.memory)
	if err == nil {
		err = fsutil.WriteFileAtomic(a.imports.path, data, 0o600)
	}
	if err != nil {
		log.Printf("saving what was imported: %v", err)
	}
}

// importNow starts an import that does not wait for the day to pass, for the
// moment an account signs in to YouTube Music.
func (a *app) importNow() {
	a.imports.force, a.imports.notBefore = true, time.Time{}
	a.importLists()
}

// importLists starts an import if one is due and nothing stands in its way. It
// is called whenever that may have changed, and on a timer.
func (a *app) importLists() {
	im := &a.imports
	now := time.Now()
	switch {
	case !a.signedIn(), im.work.busy(), now.Before(im.notBefore), a.settings.MixStoppedOn == today():
		return
	case a.meiroAccount() && a.sync.token == "":
		// The account's other devices take turns with this one, so it waits
		// until the session is there to ask with.
		return
	}
	run := &importRun{
		app: a, yt: a.ytClient(), pace: a.pace, sleep: a.sleep, outbox: a.sync.outbox, device: a.device, force: im.force,
		here: make(map[string]importedSongs, len(im.memory.Lists)),
	}
	for id, songs := range im.memory.Lists {
		run.here[id] = songs
	}
	if a.linksSyncing() && a.sync.token != "" {
		run.server = &meirosync.Client{BaseURL: a.settings.SyncURL, Token: a.sync.token}
	} else if !im.force && now.Sub(im.memory.DoneAt) < importEvery {
		return
	}
	im.done, im.total, im.err = 0, 0, ""
	startProgress(a, &im.work, importTimeout, func(ctx context.Context, progress func(func())) (struct{}, error) {
		run.onMain = progress
		return struct{}{}, run.do(ctx)
	}, func(_ struct{}, err error) {
		im.done, im.total = 0, 0
		if run.brought {
			a.syncNow()
		}
		switch {
		case err == nil:
			im.force, im.notBefore = false, time.Now().Add(importAskAgain)
			im.memory.DoneAt = time.Now()
			a.saveImport()
		case errors.Is(err, errImportNotDue):
			im.notBefore = time.Now().Add(importAskAgain)
		case errors.Is(err, errImportNotOffered):
			log.Print("import: the server is older than the import of YouTube Music lists, going on without it")
			im.notBefore = time.Now().Add(24 * time.Hour)
		default:
			log.Printf("import: %v", err)
			im.notBefore = time.Now().Add(mixRetryAfter)
			switch {
			case a.endSyncSession(err):
			case errors.Is(err, errMixTurnedAway):
				a.stopPagesToday()
				im.err = mixMessage(err)
			case errors.Is(err, youtube.ErrUnauthorized):
				a.checkSession()
			}
		}
	})
}

// stopImport ends the run on its way, as an account is left. What it brought
// over stays.
func (a *app) stopImport() {
	a.imports.work.stop()
	a.imports.done, a.imports.total, a.imports.err, a.imports.notBefore = 0, 0, "", time.Time{}
}

// importLine is what the playlists page says about the import, or nothing.
func (a *app) importLine() string {
	switch im := &a.imports; {
	case im.total > 0:
		return "Listeler aktarılıyor · " + strconv.Itoa(im.done) + "/" + strconv.Itoa(im.total)
	default:
		return im.err
	}
}

// importRun is one run of the import, off the main thread.
type importRun struct {
	app *app
	yt  *youtube.Client
	// server is nil without a Meiro account, and what the device remembers is
	// all there is.
	server *meirosync.Client
	outbox *meirosync.Outbox
	pace   *pagePace
	sleep  func(context.Context, time.Duration) error
	device string
	force  bool
	// onMain runs something on the main thread, unless the run was stopped.
	onMain func(func())

	// here is what this device remembers, and there what the server does.
	here     map[string]importedSongs
	there    map[string]meirosync.ImportedList
	leasedAt time.Time
	// brought says the run added something the sync has to send.
	brought bool
}

// playlistRef is one playlist to bring over. count is how many songs its card
// says it holds, or 0 when it does not say.
type playlistRef struct {
	id, name, cover string
	count           int
}

func (r *importRun) do(ctx context.Context) error {
	if err := r.lease(ctx); err != nil {
		return err
	}
	lists, err := r.playlists(ctx)
	if err != nil {
		return err
	}
	r.onMain(func() { r.app.imports.total = len(lists) })
	failures := 0
	for i, list := range lists {
		if r.server != nil && time.Since(r.leasedAt) > importRenewAfter {
			if err := r.lease(ctx); err != nil {
				return err
			}
		}
		err := r.bring(ctx, list)
		var page *pageError
		switch {
		case ctx.Err() != nil:
			return ctx.Err()
		case err == nil:
			failures = 0
		case !errors.As(err, &page), turnedAway(err), errors.Is(err, youtube.ErrUnauthorized):
			return err
		default:
			// One playlist that cannot be read does not hold up the others.
			log.Printf("import: %s: %v", list.id, err)
			if failures++; failures >= mixFailuresInARow {
				return errMixYouTube
			}
		}
		r.onMain(func() { r.app.imports.done = i + 1 })
	}
	if r.server == nil {
		return nil
	}
	return r.server.FinishImport(ctx)
}

// lease asks the server for this device's turn, and takes what it remembers.
func (r *importRun) lease(ctx context.Context) error {
	if r.server == nil {
		return nil
	}
	lease, err := r.server.LeaseImport(ctx, r.device, r.force)
	switch {
	case meirosync.NotOffered(err):
		return errImportNotOffered
	case err != nil:
		return err
	case !lease.Granted:
		return errImportNotDue
	}
	r.leasedAt = time.Now()
	r.there = make(map[string]meirosync.ImportedList, len(lease.Lists))
	for _, list := range lease.Lists {
		r.there[list.ProviderID] = list
	}
	return nil
}

// pageError is a page of YouTube Music that could not be read.
type pageError struct{ err error }

func (e *pageError) Error() string { return e.err.Error() }
func (e *pageError) Unwrap() error { return e.err }

// page reads one page of YouTube Music when it is its turn.
func (r *importRun) page(ctx context.Context, read func(context.Context) (*youtube.BrowseResult, error)) (*youtube.BrowseResult, error) {
	var result *youtube.BrowseResult
	err := r.pace.page(ctx, r.sleep, func() (err error) {
		result, err = read(ctx)
		return err
	})
	if err != nil {
		if turnedAway(err) {
			err = errors.Join(errMixTurnedAway, err)
		}
		return nil, &pageError{err}
	}
	return result, nil
}

// next reads the page a continuation names.
func (r *importRun) next(ctx context.Context, token string) (*youtube.BrowseResult, error) {
	return r.page(ctx, func(ctx context.Context) (*youtube.BrowseResult, error) { return r.yt.ContinueBrowse(ctx, token) })
}

// playlists reads the account's library a page at a time and returns its
// playlists, the liked songs first.
func (r *importRun) playlists(ctx context.Context) ([]playlistRef, error) {
	lists := []playlistRef{{id: meirosync.LikedListID, name: likedListName}}
	result, err := r.page(ctx, r.yt.GetLibrary)
	if err != nil {
		return nil, err
	}
	var tokens []string
	for pages := 1; ; pages++ {
		for _, item := range libraryPlaylists(result) {
			id := strings.TrimPrefix(item.Target().ID, "VL")
			if episodeLists[id] || slices.ContainsFunc(lists, func(l playlistRef) bool { return l.id == id }) {
				continue
			}
			lists = append(lists, playlistRef{id: id, name: item.Title, cover: item.Thumbnail, count: cardCount(item.Subtitle)})
		}
		more := []string{result.ContinuationToken}
		for _, section := range result.Sections {
			more = append(more, section.ContinuationToken)
		}
		for _, token := range more {
			if token != "" && !slices.Contains(tokens, token) {
				tokens = append(tokens, token)
			}
		}
		// tokens holds every page after the first, read or not, so page n is
		// the one at n-1.
		if pages > len(tokens) || pages >= importLibraryPages {
			return lists, nil
		}
		if result, err = r.next(ctx, tokens[pages-1]); err != nil {
			return nil, err
		}
	}
}

// episodeLists are the playlists YouTube Music makes of podcast episodes, which
// are not songs.
var episodeLists = map[string]bool{"SE": true, "RDPN": true}

var cardCountPattern = regexp.MustCompile(`(\d[\d.,]*)\s*(?:tracks?|songs?)\b`)

// cardCount reads "37 tracks" out of the line under a playlist's name.
func cardCount(subtitle string) int {
	found := cardCountPattern.FindStringSubmatch(subtitle)
	if found == nil {
		return 0
	}
	n, err := strconv.Atoi(strings.NewReplacer(",", "", ".", "").Replace(found[1]))
	if err != nil {
		return 0
	}
	return n
}

// bring brings one playlist over: it reads the playlist, adds the songs that
// were never brought over to its list, and has the server remember them.
func (r *importRun) bring(ctx context.Context, list playlistRef) error {
	here, there := r.here[list.id], r.there[list.id]
	if there.Removed {
		return nil
	}
	known := make(map[string]bool, len(here.Seen)+len(there.Seen))
	var seen []string
	learn := func(id string) bool {
		if known[id] {
			return false
		}
		known[id] = true
		seen = append(seen, id)
		return true
	}
	for _, id := range slices.Concat(here.Seen, there.Seen) {
		learn(id)
	}
	wanted, err := ask(ctx, r.onMain, func() bool { return r.app.importWanted(list.id, len(known) > 0) })
	if err != nil || !wanted {
		return err
	}

	songs, all, err := r.songs(ctx, list, known, max(here.Count, there.Count))
	if err != nil {
		return err
	}
	var fresh []youtube.MusicItem
	for _, song := range songs {
		if learn(song.Key()) {
			fresh = append(fresh, song)
		}
	}
	if len(seen) == 0 {
		return nil // an empty playlist makes no list until it has a song
	}
	count := list.count
	if count == 0 {
		count = max(here.Count, there.Count)
		if all {
			count = len(songs)
		}
	}
	type added struct {
		taken bool
		list  meirosync.Library
		items meirosync.LibraryItems
		err   error
	}
	out, err := ask(ctx, r.onMain, func() (out added) {
		var lib library.Library
		if lib, out.taken, out.err = r.app.takeImported(list, fresh, importedSongs{Seen: seen, Count: count}); out.taken && r.server != nil {
			out.list, out.items = r.app.listRecords(lib)
		}
		return out
	})
	if err = errors.Join(err, out.err); err != nil || !out.taken || r.server == nil {
		return err
	}
	r.brought = r.brought || len(fresh) > 0
	// The server is told what it does not know yet, which after a run that
	// was cut off is more than what this one brought.
	missing := make([]string, 0, len(fresh))
	knownThere := make(map[string]bool, len(there.Seen))
	for _, id := range there.Seen {
		knownThere[id] = true
	}
	for _, id := range seen {
		if !knownThere[id] {
			missing = append(missing, id)
		}
	}
	if len(missing) == 0 && count == there.Count {
		return nil
	}
	// The songs wait to be sent before the server hears they were brought over:
	// a device that stopped between the two would leave songs that no other
	// device has and none would add.
	r.outbox.AddLibraries([]meirosync.Library{out.list})
	r.outbox.AddLibraryItems(out.items.LibraryID, out.items.Items)
	return r.server.PutImport(ctx, list.id, missing, count)
}

// songs reads a playlist's songs, and says whether it read all of them. It
// stops after the first page when that shows nothing new.
func (r *importRun) songs(ctx context.Context, list playlistRef, known map[string]bool, before int) (songs []youtube.MusicItem, all bool, err error) {
	first, err := r.page(ctx, func(ctx context.Context) (*youtube.BrowseResult, error) { return r.yt.GetPlaylist(ctx, list.id) })
	if err != nil {
		return nil, false, err
	}
	liked := list.id == meirosync.LikedListID
	old := func(songs []youtube.MusicItem) bool {
		return len(songs) > 0 && !slices.ContainsFunc(songs, func(song youtube.MusicItem) bool { return !known[song.Key()] })
	}
	songs = tracksOf(first, "")
	token := first.ContinuationToken
	if token == "" {
		return songs, true, nil
	}
	// The newest liked song comes first, so what follows an old page is older.
	// Other playlists grow at their end, where only the count tells, and one
	// whose card gives no count is read through.
	if old(songs) && (liked || (list.count > 0 && list.count <= before)) {
		return songs, false, nil
	}
	all = true
	rest, err := readPlaylistRest(ctx, token, func(ctx context.Context, token string) (*youtube.BrowseResult, error) {
		page, err := r.next(ctx, token)
		if err == nil && liked && old(tracksOf(page, "")) {
			all = false
			page.ContinuationToken = ""
			for i := range page.Sections {
				page.Sections[i].ContinuationToken = ""
			}
		}
		return page, err
	})
	if err != nil {
		return nil, false, err
	}
	for _, song := range rest.items {
		if song.IsTrack() {
			songs = append(songs, song)
		}
	}
	return songs, all, nil
}

// ask runs fn on the main thread and waits for what it returns.
func ask[T any](ctx context.Context, onMain func(func()), fn func() T) (T, error) {
	answer := make(chan T, 1)
	onMain(func() { answer <- fn() })
	select {
	case out := <-answer:
		return out, nil
	case <-ctx.Done():
		var none T
		return none, ctx.Err()
	}
}

// importedList is the list a playlist came over as, if it is here.
func (a *app) importedList(providerID string) (library.Library, bool) {
	for _, lib := range a.libraries.List() {
		if lib.Imported() && lib.ProviderID == providerID {
			return lib, true
		}
	}
	return library.Library{}, false
}

// importWanted says whether a playlist has a list to go in or may get one. One
// that was brought over before and has no list here was deleted, or is on its
// way from the device that brought it: either way it is not made again.
func (a *app) importWanted(providerID string, before bool) bool {
	if _, ok := a.importedList(providerID); ok {
		return true
	}
	return !before && !slices.ContainsFunc(a.libraries.Deleted(), func(gone library.DeletedList) bool {
		return gone.Provider == meirosync.ImportProvider && gone.ProviderID == providerID
	})
}

// takeImported adds songs to the list of a playlist, which it makes first if
// need be, and remembers what has been brought over. It takes nothing when the
// list was deleted while its songs were read.
func (a *app) takeImported(list playlistRef, songs []youtube.MusicItem, memory importedSongs) (lib library.Library, taken bool, err error) {
	lib, ok := a.importedList(list.id)
	if !ok {
		if !a.importWanted(list.id, len(songs) < len(memory.Seen)) {
			return lib, false, nil
		}
		if lib, err = a.libraries.AddImported(list.id, firstNonEmpty(strings.TrimSpace(list.name), "YouTube Music"), list.cover); err != nil {
			return lib, false, err
		}
	}
	items := make([]library.Item, 0, len(songs))
	for _, song := range songs {
		items = append(items, libraryItem(song, list.cover))
	}
	add := a.libraries.AddItems
	if list.id == meirosync.LikedListID {
		add = a.libraries.AddItemsOnTop
	}
	if _, err := add(lib.ID, items); err != nil {
		return lib, false, err
	}
	if a.imports.memory.Lists == nil {
		a.imports.memory.Lists = map[string]importedSongs{}
	}
	a.imports.memory.Lists[list.id] = memory
	a.saveImport()
	a.page.rowsDirty = true
	lib, _ = a.libraries.Get(lib.ID)
	return lib, true, nil
}
