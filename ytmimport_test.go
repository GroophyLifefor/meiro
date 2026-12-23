package main

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/library"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/youtube"
)

// ytmAccount is a YouTube Music account for the import to read: its library and
// its playlists, a few songs to a page, and what was asked of it.
type ytmAccount struct {
	mu    sync.Mutex
	liked []string
	lists []ytmList
	// perPage is how many songs a page of a playlist holds.
	perPage int
	// asked are the pages asked for: "library", a playlist's id, or a
	// playlist's id and the place the page starts at.
	asked []string
	// refuse answers the page named with a status instead of itself.
	refuse map[string]int
	// before runs as a page is asked for.
	before func(page string)
}

type ytmList struct {
	id, name string
	songs    []string
	// silent is a card that does not say how many songs there are.
	silent bool
}

func (y *ytmAccount) RoundTrip(request *http.Request) (*http.Response, error) {
	body, _ := io.ReadAll(request.Body)
	asked := string(body)
	page, reply := "library", ""
	songs := map[string][]string{"LM": y.liked}
	cards := `{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Liked Music"}]},"subtitle":{"runs":[{"text":"Auto playlist"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"VLLM"}}}}`
	for _, list := range y.lists {
		songs[list.id] = list.songs
		line := "Someone"
		if !list.silent {
			line += " • " + strconv.Itoa(len(list.songs)) + " tracks"
		}
		cards += fmt.Sprintf(`,{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":%q}]},"subtitle":{"runs":[{"text":%q}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"VL%s"}}}}`, list.name, line, list.id)
	}
	part := func(id string, from int) string {
		var rows []string
		to := min(from+y.perPage, len(songs[id]))
		for _, song := range songs[id][from:to] {
			rows = append(rows, ytmSong(song))
		}
		more := ""
		if to < len(songs[id]) {
			more = fmt.Sprintf(`,"continuations":[{"nextContinuationData":{"continuation":"%s@%d"}}]`, id, to)
		}
		if from > 0 {
			return `{"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[` + strings.Join(rows, ",") + `]` + more + `}}}`
		}
		return `{"contents":{"playlistVideoListRenderer":{"contents":[` + strings.Join(rows, ",") + `]}}` + more + `}`
	}
	if strings.Contains(asked, "FEmusic_library_landing") {
		reply = `{"contents":{"musicCarouselShelfRenderer":{"contents":[` + cards + `]}}}`
	}
	for id := range songs {
		if strings.Contains(asked, `"browseId":"VL`+id+`"`) {
			page, reply = id, part(id, 0)
		}
		if _, rest, ok := strings.Cut(asked, `"continuation":"`+id+`@`); ok {
			number, _, _ := strings.Cut(rest, `"`)
			from, _ := strconv.Atoi(number)
			page, reply = id+"@"+number, part(id, from)
		}
	}
	y.mu.Lock()
	y.asked = append(y.asked, page)
	y.mu.Unlock()
	if y.before != nil {
		y.before(page)
	}
	status := http.StatusOK
	if refused := y.refuse[page]; refused != 0 {
		status, reply = refused, "no"
	}
	return &http.Response{StatusCode: status, Header: http.Header{}, Body: io.NopCloser(strings.NewReader(reply)), Request: request}, nil
}

// ytmSong is the row of a song that names its artist with a link, as a playlist
// page's does.
func ytmSong(id string) string {
	return `{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"` + id + `"},"flexColumns":[
	{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song ` + id + `"}]}}},
	{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Nova","navigationEndpoint":{"browseEndpoint":{"browseId":"UCnova"}}},{"text":" • "},{"text":"3:00"}]}}}]}}`
}

// took returns what was asked for since the last call.
func (y *ytmAccount) took() []string {
	y.mu.Lock()
	defer y.mu.Unlock()
	asked := y.asked
	y.asked = nil
	return asked
}

// signedInToYTM signs the app in to the YouTube Music account y.
func signedInToYTM(t *testing.T, a *app, y *ytmAccount) {
	t.Helper()
	auth, err := youtube.NewCookieAuth("SAPISID=test", youtube.CookieOptions{})
	if err != nil {
		t.Fatal(err)
	}
	a.account.session = &session{cookie: "SAPISID=test", client: youtube.NewClient(youtube.Options{
		APIKey: "test", HTTPClient: &http.Client{Transport: y}, CookieAuth: auth,
	})}
}

// importDevices are n devices of one Meiro account and one of YouTube Music.
func importDevices(t *testing.T, n int, y *ytmAccount) (*serverState, []*app) {
	t.Helper()
	server := newServerState()
	server.page = 500
	srv := httptest.NewServer(server)
	t.Cleanup(srv.Close)
	devices := make([]*app, n)
	for i := range devices {
		devices[i] = signedInTo(t, srv.URL)
		devices[i].device = "device-" + strconv.Itoa(i)
		signedInToYTM(t, devices[i], y)
	}
	return server, devices
}

// aDayLater makes the next import due, on the server and on the devices.
func aDayLater(server *serverState, devices ...*app) {
	if server != nil {
		server.mu.Lock()
		for _, in := range server.imports {
			in.doneAt, in.until = time.Time{}, time.Time{}
		}
		server.mu.Unlock()
	}
	for _, a := range devices {
		a.imports.notBefore, a.imports.memory.DoneAt, a.settings.MixStoppedOn = time.Time{}, time.Time{}, ""
	}
}

// imported is the songs of the list a playlist came over as, or nil.
func imported(a *app, providerID string) []string {
	lib, ok := a.importedList(providerID)
	if !ok {
		return nil
	}
	return listKeys(lib)
}

func wantSongs(t *testing.T, a *app, providerID string, want ...string) {
	t.Helper()
	if got := imported(a, providerID); !slices.Equal(got, want) {
		t.Errorf("%s: %s = %v, want %v", a.device, providerID, got, want)
	}
}

func testAccount() *ytmAccount {
	return &ytmAccount{
		perPage: 2,
		liked:   []string{"l1", "l2", "l3"},
		lists:   []ytmList{{id: "PLroad", name: "Road", songs: []string{"a", "b", "c"}}, {id: "PLcalm", name: "Calm", songs: []string{"x"}}},
	}
}

// Two devices of one account: the first brings the lists over, the second gets
// them from the sync and asks YouTube for nothing. A day later one of them
// brings what is new, playlists at their end and liked songs at the top, and
// both hold the same.
func TestImportAcrossTwoDevices(t *testing.T) {
	y := testAccount()
	server, d := importDevices(t, 2, y)
	d[0].importLists()
	settled(t, d[0])
	wantSongs(t, d[0], "LM", "l1", "l2", "l3")
	wantSongs(t, d[0], "PLroad", "a", "b", "c")
	wantSongs(t, d[0], "PLcalm", "x")
	if got := y.took(); !slices.Equal(got, []string{"library", "LM", "LM@2", "PLroad", "PLroad@2", "PLcalm"}) {
		t.Errorf("asked for %v", got)
	}
	liked, _ := d[0].importedList("LM")
	if liked.Name != "Beğenilenler" || liked.Provider != "ytm" {
		t.Errorf("the liked songs came over as %q of %q", liked.Name, liked.Provider)
	}
	for _, id := range []string{"LM", "PLroad", "PLcalm"} {
		lib, ok := server.library(meirosync.ImportedListID("me@example.com", id))
		if !ok || lib.Provider != "ytm" || lib.ProviderID != id || lib.Kind != "custom" {
			t.Errorf("the server holds %s as %+v (%t)", id, lib, ok)
		}
	}

	syncBoth(t, d[1])
	d[1].importLists()
	settled(t, d[1])
	if got := y.took(); len(got) != 0 {
		t.Errorf("the second device asked YouTube for %v on the same day", got)
	}
	wantSongs(t, d[1], "PLroad", "a", "b", "c")

	y.liked = []string{"l0", "l1", "l2", "l3"}
	y.lists[0].songs = []string{"a", "b", "c", "d"}
	aDayLater(server, d...)
	d[1].importLists()
	settled(t, d[1])
	if got := y.took(); !slices.Equal(got, []string{"library", "LM", "LM@2", "PLroad", "PLroad@2", "PLcalm"}) {
		t.Errorf("a day later it asked for %v", got)
	}
	syncBoth(t, d[1])
	syncBoth(t, d[0])
	for _, a := range d {
		wantSongs(t, a, "LM", "l0", "l1", "l2", "l3")
		wantSongs(t, a, "PLroad", "a", "b", "c", "d")
		if n := len(a.ownLists()); n != 3 {
			t.Errorf("%s has %d lists, want 3", a.device, n)
		}
	}

	// Nothing new: the first page of each is enough.
	aDayLater(server, d...)
	d[0].importLists()
	settled(t, d[0])
	if got := y.took(); !slices.Equal(got, []string{"library", "LM", "PLroad", "PLcalm"}) {
		t.Errorf("with nothing new it asked for %v", got)
	}
}

// While one device is bringing the lists over, the other waits its turn, even
// right after a sign in.
func TestOnlyOneDeviceImportsAtATime(t *testing.T) {
	y := testAccount()
	_, d := importDevices(t, 2, y)
	tried := false
	y.before = func(page string) {
		if page != "PLroad" || tried {
			return
		}
		tried = true
		d[1].importNow()
	}
	d[0].importNow()
	settled(t, d[0])
	settled(t, d[1])
	if got := y.took(); !tried || slices.Index(got, "library") != 0 || slices.Contains(got[1:], "library") {
		t.Errorf("asked for %v", got)
	}
}

// What the user did to the lists here holds: a song and a list taken away do
// not come back, on either device, and a new name stays.
func TestImportKeepsWhatTheUserChanged(t *testing.T) {
	y := testAccount()
	server, d := importDevices(t, 2, y)
	d[0].importLists()
	settled(t, d[0])
	syncBoth(t, d[1])

	road, _ := d[1].importedList("PLroad")
	d[1].removeFromLibrary(road.ID, "b")
	if err := d[1].libraries.Rename(road.ID, "My road"); err != nil {
		t.Fatal(err)
	}
	calm, _ := d[1].importedList("PLcalm")
	if err := d[1].libraries.Delete(calm.ID); err != nil {
		t.Fatal(err)
	}
	syncBoth(t, d[1])
	syncBoth(t, d[0])

	y.lists[0].songs = []string{"a", "b", "c", "d"}
	y.lists[0].name = "Road 2"
	y.lists[1].songs = []string{"x", "y"}
	for i, a := range d {
		aDayLater(server, d...)
		y.took()
		a.importLists()
		settled(t, a)
		if got := y.took(); slices.Contains(got, "PLcalm") || !slices.Contains(got, "PLroad") {
			t.Errorf("device %d asked for %v, want the deleted list left alone", i, got)
		}
		syncBoth(t, d[0])
		syncBoth(t, d[1])
	}
	for _, a := range d {
		wantSongs(t, a, "PLroad", "a", "c", "d")
		wantSongs(t, a, "PLcalm")
		if lib, _ := a.importedList("PLroad"); lib.Name != "My road" {
			t.Errorf("%s calls the list %q", a.device, lib.Name)
		}
	}
}

// A device that removed a song and has yet to say so keeps it out, though new
// liked songs moved every other one down meanwhile.
func TestARemovalNotYetSentSurvivesNewLikedSongs(t *testing.T) {
	y := testAccount()
	server, d := importDevices(t, 2, y)
	d[0].importLists()
	settled(t, d[0])
	syncBoth(t, d[1])
	liked, _ := d[1].importedList("LM")
	time.Sleep(5 * time.Millisecond) // later than the song came over
	d[1].removeFromLibrary(liked.ID, "l2")

	y.liked = []string{"l0", "l1", "l2", "l3"}
	aDayLater(server, d...)
	d[0].importLists()
	settled(t, d[0])
	syncBoth(t, d[0])
	syncBoth(t, d[1])
	syncBoth(t, d[0])
	for _, a := range d {
		wantSongs(t, a, "LM", "l0", "l1", "l3")
	}
}

// A 429 in the middle stops the import, and the mixes with it, until the next
// day; what came over before it stays, and the next day goes on from there.
func TestImportStopsForTheDayWhenTurnedAway(t *testing.T) {
	for _, status := range []int{http.StatusTooManyRequests, http.StatusForbidden} {
		y := testAccount()
		y.refuse = map[string]int{"PLroad@2": status}
		server, d := importDevices(t, 1, y)
		a := d[0]
		a.importLists()
		settled(t, a)
		if got := y.took(); !slices.Equal(got, []string{"library", "LM", "LM@2", "PLroad", "PLroad@2"}) {
			t.Errorf("%d: asked for %v", status, got)
		}
		if a.settings.MixStoppedOn != today() || a.importLine() != "YouTube bugünlük istekleri durdurdu, yarın yeniden denenecek." {
			t.Errorf("%d: stopped on %q, the page says %q", status, a.settings.MixStoppedOn, a.importLine())
		}
		wantSongs(t, a, "LM", "l1", "l2", "l3")
		wantSongs(t, a, "PLroad") // half a playlist is not brought over

		y.refuse = nil
		a.imports.notBefore = time.Time{}
		a.importNow() // not even right after a sign in
		settled(t, a)
		if got := y.took(); len(got) != 0 {
			t.Errorf("%d: later that day it asked for %v", status, got)
		}
		aDayLater(server, a)
		a.importLists()
		settled(t, a)
		wantSongs(t, a, "PLroad", "a", "b", "c")
		wantSongs(t, a, "PLcalm", "x")
		if a.importLine() != "" {
			t.Errorf("%d: the page still says %q", status, a.importLine())
		}
	}
}

// An app closed in the middle goes on where it stopped: the lists it had
// brought over are read for one page and nothing is added twice, also when the
// server had not heard of the last of them.
func TestImportGoesOnAfterARestart(t *testing.T) {
	y := testAccount()
	server, d := importDevices(t, 1, y)
	dir := t.TempDir()
	open := func(a *app) {
		a.libraries = library.New(filepath.Join(dir, "libraries.json"))
		a.openImport(filepath.Join(dir, "ytm-import.json"))
	}
	a := d[0]
	open(a)
	y.before = func(page string) {
		if page == "PLcalm" {
			a.imports.work.stop() // the app is closed
		}
	}
	a.importLists()
	settled(t, a)
	wantSongs(t, a, "PLcalm")
	y.before = nil
	y.took()
	// The server lost the last word it was sent.
	server.mu.Lock()
	for _, in := range server.imports {
		delete(in.lists, "PLroad")
	}
	server.mu.Unlock()

	b := signedInTo(t, a.settings.SyncURL)
	b.device = a.device
	open(b)
	signedInToYTM(t, b, y)
	road, _ := b.importedList("PLroad")
	b.removeFromLibrary(road.ID, "a")
	b.importLists()
	settled(t, b)
	if got := y.took(); !slices.Equal(got, []string{"library", "LM", "PLroad", "PLcalm"}) {
		t.Errorf("after the restart it asked for %v", got)
	}
	wantSongs(t, b, "LM", "l1", "l2", "l3")
	wantSongs(t, b, "PLroad", "b", "c")
	wantSongs(t, b, "PLcalm", "x")
	server.mu.Lock()
	defer server.mu.Unlock()
	for _, in := range server.imports {
		if list := in.lists["PLroad"]; list == nil || !slices.Equal(list.Seen, []string{"a", "b", "c"}) || in.doneAt.IsZero() {
			t.Errorf("the server remembers %+v, done %v", list, in.doneAt)
		}
	}
}

// Two accounts that saved the same public playlist each get a list of their own.
func TestTwoAccountsWithTheSamePlaylist(t *testing.T) {
	ids := map[string]bool{}
	for _, email := range []string{"me@example.com", " You@Example.com "} {
		y := testAccount()
		server, d := importDevices(t, 1, y)
		d[0].settings.SyncEmail = email
		d[0].importLists()
		settled(t, d[0])
		id := ""
		for held := range server.libs {
			if server.libs[held].value.ProviderID == "PLroad" {
				id = held
			}
		}
		if id != meirosync.ImportedListID(strings.ToLower(strings.TrimSpace(email)), "PLroad") {
			t.Errorf("%q: the list went as %s", email, id)
		}
		ids[id] = true
	}
	if len(ids) != 2 {
		t.Errorf("the two accounts share a list: %v", ids)
	}
}

// Without a Meiro account the device remembers by itself, and what it brought
// over joins the account it signs in to later.
func TestImportWithoutAMeiroAccount(t *testing.T) {
	y := testAccount()
	a := newTestApp(t)
	a.device = "alone"
	signedInToYTM(t, a, y)
	a.importLists()
	wantSongs(t, a, "PLroad", "a", "b", "c")
	y.took()
	a.imports.notBefore = time.Time{}
	a.importLists()
	if got := y.took(); len(got) != 0 {
		t.Errorf("it asked for %v on the same day", got)
	}
	road, _ := a.importedList("PLroad")
	a.removeFromLibrary(road.ID, "a")
	calm, _ := a.importedList("PLcalm")
	_ = a.libraries.Delete(calm.ID)
	y.lists[0].songs = append(y.lists[0].songs, "d")
	aDayLater(nil, a)
	a.importLists()
	wantSongs(t, a, "PLroad", "b", "c", "d")
	wantSongs(t, a, "PLcalm")

	server := newServerState()
	server.page = 500
	srv := httptest.NewServer(server)
	t.Cleanup(srv.Close)
	phone := signedInTo(t, srv.URL)
	phone.device = "phone"
	signedInToYTM(t, phone, &ytmAccount{perPage: 5, liked: y.liked, lists: y.lists[:1]})
	phone.importLists()
	settled(t, phone)
	a.settings.SyncURL, a.settings.SyncEmail, a.settings.SyncEnabled, a.sync.token = srv.URL, "me@example.com", true, "TOKEN"
	syncBoth(t, a)
	if n := len(a.ownLists()); n != 2 {
		t.Errorf("%d lists after the sign in, want the liked songs and the one playlist, once each", n)
	}
}

// A playlist whose card gives no count is read to its end, or a song added
// there would be missed.
func TestImportReadsThroughAPlaylistWithoutACount(t *testing.T) {
	y := testAccount()
	y.lists = []ytmList{{id: "PLroad", name: "Road", songs: []string{"a", "b", "c"}, silent: true}}
	server, d := importDevices(t, 1, y)
	d[0].importLists()
	settled(t, d[0])
	y.lists[0].songs = []string{"a", "b", "c", "d"}
	aDayLater(server, d[0])
	d[0].importLists()
	settled(t, d[0])
	wantSongs(t, d[0], "PLroad", "a", "b", "c", "d")
}

// One playlist YouTube does not give does not hold up the others.
func TestImportGoesOnPastAPlaylistThatFails(t *testing.T) {
	y := testAccount()
	y.refuse = map[string]int{"PLroad": http.StatusBadRequest}
	server, d := importDevices(t, 1, y)
	d[0].importLists()
	settled(t, d[0])
	wantSongs(t, d[0], "PLroad")
	wantSongs(t, d[0], "PLcalm", "x")
	y.refuse = nil
	aDayLater(server, d[0])
	d[0].importLists()
	settled(t, d[0])
	wantSongs(t, d[0], "PLroad", "a", "b", "c")
}

// A server that keeps no imports is asked once and nothing is brought over.
func TestImportWithAnOlderServer(t *testing.T) {
	y := testAccount()
	server, d := importDevices(t, 1, y)
	server.old = true
	d[0].importLists()
	settled(t, d[0])
	d[0].importLists()
	if got := y.took(); len(got) != 0 || len(d[0].ownLists()) != 0 || d[0].importLine() != "" {
		t.Errorf("asked for %v, made %d lists, says %q", got, len(d[0].ownLists()), d[0].importLine())
	}
}

// The copies the user made by hand are left as they are beside the imported ones.
func TestImportLeavesManualCopiesAlone(t *testing.T) {
	y := testAccount()
	_, d := importDevices(t, 1, y)
	a := d[0]
	a.duplicateAsMeiro("Road", "", credited("a", "own"))
	copied := a.ownLists()[0]
	a.importLists()
	settled(t, a)
	after, _ := a.libraries.Get(copied.ID)
	if after.Imported() || after.Name != "Road" || !slices.Equal(listKeys(after), []string{"a", "own"}) || !after.UpdatedAt.Equal(copied.UpdatedAt) {
		t.Errorf("the copy became %+v", after)
	}
	wantSongs(t, a, "PLroad", "a", "b", "c")
}

// The mixes and the import ask one after the other, each after the pause.
func TestPagesAreAskedForOneAtATime(t *testing.T) {
	pace := newPagePace()
	var mu sync.Mutex
	var waits []time.Duration
	inside, most := 0, 0
	sleep := func(ctx context.Context, d time.Duration) error {
		mu.Lock()
		waits = append(waits, d)
		inside++
		most = max(most, inside)
		mu.Unlock()
		time.Sleep(time.Millisecond)
		return ctx.Err()
	}
	var group sync.WaitGroup
	for range 8 {
		group.Go(func() {
			_ = pace.page(context.Background(), sleep, func() error {
				mu.Lock()
				defer mu.Unlock()
				inside--
				return nil
			})
		})
	}
	group.Wait()
	if most != 1 || len(waits) != 8 || waits[0] != 10*time.Second {
		t.Errorf("%d at once, waits %v", most, waits)
	}
	ctx, cancel := context.WithCancel(context.Background())
	pace.turn <- struct{}{} // somebody else's turn
	cancel()
	if err := pace.page(ctx, sleep, func() error { t.Error("read without a turn"); return nil }); err == nil {
		t.Error("a stopped reader got a page")
	}
}

// The playlists page counts the lists as they come, and says nothing after.
func TestPlaylistsPageShowsTheImport(t *testing.T) {
	y := testAccount()
	_, d := importDevices(t, 1, y)
	a := d[0]
	a.navigate(routeLibraries)
	tt := ui.NewTester(a.view, 1000, 700)
	var lines []string
	y.before = func(page string) {
		if page == "PLroad" || page == "PLcalm" {
			lines = append(lines, a.importLine())
		}
	}
	a.importLists()
	settled(t, a)
	if !slices.Equal(lines, []string{"Listeler aktarılıyor · 1/3", "Listeler aktarılıyor · 2/3"}) {
		t.Errorf("it said %q", lines)
	}
	tt.Frame()
	if tt.HasText("Listeler aktarılıyor") || !tt.HasText("Beğenilenler") || !tt.HasText("Road") {
		t.Errorf("the page shows %q", tt.Texts())
	}
	a.imports.done, a.imports.total = 3, 12
	tt.Frame()
	if !tt.HasText("Listeler aktarılıyor · 3/12") {
		t.Errorf("no progress on the page: %q", tt.Texts())
	}
}
