// Package mix builds a listener's Daily Mixes: up to six lists of thirty
// songs, each around a few artists the listener plays together, with the
// listener's own favourites first and then related songs, each with a reason.
//
// It fetches nothing. The pages it reads (a song's related tab, an artist
// search, an artist's page) are fetched by the listener's devices; Plan says
// which pages it still needs, and once it has them all, gives the mixes. It is
// a pure function: the same input gives the same answer, and the only clock
// it reads is Input.Now.
//
// A run goes through three stages. Seeds: the related page of the song last
// played by each of the listener's top artists. Fans: each of those artists
// searched for, and their page read for the "Benzer sanatçılar" shelf. Fill:
// when a mix is short of thirty songs, the related pages of more of its
// artists' top songs, two per artist a round, until the mix is full or the
// songs run out.
//
// The same Plan makes three more lists, chosen by Input.List: the Daylist of
// the time of day, the week's Discover Weekly and the Release Radar (see
// lists.go). Each is a run of its own, kept by the caller for its Period.
package mix

import (
	"fmt"
	"slices"
	"sort"
	"strings"
	"time"
	"unicode"

	"github.com/elianiva/meiro/recommend"
	"github.com/elianiva/meiro/taste"
)

const (
	// SeedCount is how many of the listener's top artists seed the mixes.
	SeedCount = 32
	// MaxMixes is the most mixes made, and MixSize the songs in each.
	MaxMixes = 6
	MixSize  = 30
	// familiar is the most of the listener's own favourites a mix starts with,
	// and maxGroup the most seed artists one mix is built around.
	familiar = 18
	maxGroup = 5
)

// Provider is the provider of the songs the related pages give: YouTube Music.
const Provider = "ytm"

// Song is one song of a fetched page.
type Song struct {
	ID     string `json:"id"`
	Title  string `json:"title"`
	Artist string `json:"artist"`
	// Thumbnail is the address of the song's cover, empty when the page gives
	// none.
	Thumbnail string `json:"thumbnail,omitempty"`
}

// Page is a song's related page and the seed artist it was fetched for: the
// Owner of the Task that asked for it.
type Page struct {
	Owner string
	Songs []Song
}

// Input is everything known for one listener's run.
type Input struct {
	// Plays are the listener's plays, oldest first, and Saved the songs in
	// their lists. A list Meiro made (an earlier Daily mix) is left out by the
	// caller.
	Plays []taste.Play
	Saved []taste.Signal
	// Now is the run's moment, the same for the whole run: the taste profile
	// is read at it, and its date (in its own location) orders ties for the
	// day.
	Now time.Time
	// Dislikes are the songs and artists no list may hold.
	Dislikes Dislikes
	// Pages are the related pages fetched, by the video ID asked for. A page
	// that could not be fetched is recorded with no songs, so it is not asked
	// for again.
	Pages map[string]Page
	// ArtistIDs are the seed artists' pages found by searching, by artist key
	// (the Owner of the search task): ArtistID of the search response, "" when
	// none matched or the search failed.
	ArtistIDs map[string]string
	// Similar are the artists named on a seed artist's page, by artist key:
	// SimilarArtists of the artist page, nil when it could not be read.
	Similar map[string][]string

	// List is the list the run makes; "" is ListDaily.
	List List
	// Location is the listener's time zone: the Daylist's time of day and the
	// day, week and year of a Period are read in it. Nil is Now's location.
	Location *time.Location
	// Avoid are songs the listener already has in another list of the
	// period, the day's Daily Mixes: a Daylist takes them only when it runs
	// short.
	Avoid []Song
	// Releases are the releases on an artist's page, by artist key (the
	// Owner of the KindReleases task): ReleasesOf of the page, nil when it
	// could not be read.
	Releases map[string][]Release
	// KnownReleases are the release IDs seen on an artist's page by earlier
	// Release Radar runs, by artist key: the caller keeps Result.Releases of
	// the last run. An artist missing from it has not been seen yet.
	KnownReleases map[string][]string
	// Albums are the songs of a release, by its browse ID (the Arg of the
	// KindAlbum task): AlbumSongs of its page, nil when it could not be read.
	Albums map[string][]Song
}

// Stage is how far a run has come.
type Stage string

const (
	StageSeeds Stage = "seeds"
	StageFans  Stage = "fans"
	StageFill  Stage = "fill"
	// StageReleases reads the Release Radar artists' pages, and StageAlbums
	// the songs of their new releases.
	StageReleases Stage = "releases"
	StageAlbums   Stage = "albums"
	// StageReady is a run with nothing left to fetch: its mixes are made.
	StageReady Stage = "ready"
)

// Kind is the page a task asks a device for.
type Kind string

const (
	// KindRelated is a song's related tab: Arg is the video ID, and the
	// answer is the browse response of the tab, read with SongsOf.
	KindRelated Kind = "related"
	// KindSearch is a search: Arg is the query, and the answer is the search
	// response, read with ArtistID.
	KindSearch Kind = "search"
	// KindArtist is an artist's page: Arg is its browse ID, and the answer is
	// the browse response, read with SimilarArtists.
	KindArtist Kind = "artist"
	// KindReleases is an artist's page read for its releases: Arg is its
	// browse ID, and the answer is the browse response, read with ReleasesOf
	// into Input.Releases under Owner.
	KindReleases Kind = "releases"
	// KindAlbum is a release's page (an album, a single or an EP): Arg is its
	// browse ID, and the answer is the browse response, read with AlbumSongs
	// into Input.Albums under Arg.
	KindAlbum Kind = "album"
)

// Task is one page a device is asked to fetch. Owner is the key of the seed
// artist it is for; the answer goes back into Input under it (or under Arg,
// for a related page).
type Task struct {
	Stage Stage
	Kind  Kind
	Arg   string
	Owner string
}

// TrackKind is how a song came into a mix.
type TrackKind string

const (
	// Favourite is one of the listener's own best-liked songs.
	Favourite TrackKind = "favourite"
	// Known is a related song by an artist the listener has played.
	Known TrackKind = "known"
	// New is a related song by an artist the listener has never played.
	New TrackKind = "new"
	// Released is a song of a release new on its artist's page.
	Released TrackKind = "release"
)

// Track is one song of a mix. Reason is empty for a Daily Mix favourite.
type Track struct {
	Provider string
	ID       string
	Title    string
	Artist   string
	// Thumbnail is the cover the page gave, empty for a song of the listener's
	// own or a page without one.
	Thumbnail string
	Kind      TrackKind
	Reason    string
}

// Mix is one list a run makes: a Daily Mix, or one of the lists of lists.go.
type Mix struct {
	List List
	// Name is "Daily Mix N", Subtitle its first artists ("A, B ve C").
	Name     string
	Subtitle string
	// Artists are the seed artists it is built around, the best-liked first.
	Artists []string
	Tracks  []Track
}

// Dropped counts the related songs left out, and why.
type Dropped struct {
	// Script is a song in a writing system the listener does not play (or
	// Arabic, never). SingleSource is a song by a new artist that only one
	// page named, and no seed artist's page names its artist.
	Script       int
	SingleSource int
	// Known is a Discover Weekly song by an artist the listener has played,
	// and NoConsensus one by a new artist found near only one of the
	// listener's artists and on no seed artist's shelf.
	Known       int
	NoConsensus int
	// OldRelease is a release left out of the Release Radar as not new.
	OldRelease int
}

// Result is what a run needs next, or its mixes.
type Result struct {
	Stage Stage
	// Tasks are the pages still needed; empty when Stage is StageReady.
	Tasks []Task
	// Mixes are the mixes, best first, when Stage is StageReady.
	Mixes   []Mix
	Dropped Dropped
	// Releases are, for a ready Release Radar, every release ID now known
	// per artist key: the ones seen this run and the ones known before. The
	// caller keeps them for the next run's KnownReleases.
	Releases map[string][]string
}

type seed struct {
	artist taste.Entry
	id     string
}

// Plan reads a run's input and says what it needs next: the tasks of the
// stage it is in, or, when every page it asked for is in, the lists.
func Plan(in Input) Result {
	in = withoutUnwanted(in)
	switch in.List {
	case ListDaylist:
		return planDaylist(in)
	case ListDiscover:
		return planDiscover(in)
	case ListRadar:
		return planRadar(in)
	case ListDaily:
	}
	return planDaily(in)
}

func planDaily(in Input) Result {
	profile := taste.Build(in.Plays, in.Saved, in.Now)
	seeds := pickSeeds(profile, in.Plays)
	if tasks := seedTasks(in, seeds); len(tasks) > 0 {
		return Result{Stage: StageSeeds, Tasks: tasks}
	}
	live := liveSeeds(in, seeds)
	if tasks := fanTasks(in, live); len(tasks) > 0 {
		return Result{Stage: StageFans, Tasks: tasks}
	}

	b := newBuilder(in, profile, seeds)
	mixes, needs := b.build(live)
	if len(needs) > 0 {
		return Result{Stage: StageFill, Tasks: needs, Dropped: b.dropped}
	}
	return Result{Stage: StageReady, Mixes: mixes, Dropped: b.dropped}
}

// seedTasks ask for the related pages of the seeds not fetched yet.
func seedTasks(in Input, seeds []seed) []Task {
	var tasks []Task
	for _, s := range seeds {
		if _, ok := in.Pages[s.id]; !ok {
			tasks = append(tasks, Task{Stage: StageSeeds, Kind: KindRelated, Arg: s.id, Owner: s.artist.Key})
		}
	}
	return tasks
}

// liveSeeds are the seeds with something to offer: a seed whose related page
// is empty is dropped.
func liveSeeds(in Input, seeds []seed) []seed {
	var live []seed
	for _, s := range seeds {
		if len(in.Pages[s.id].Songs) > 0 {
			live = append(live, s)
		}
	}
	return live
}

// fanTasks ask, for each live seed whose page is not read yet, for the search
// that finds the page, or for the page.
func fanTasks(in Input, live []seed) []Task {
	var searches, artists []Task
	for _, s := range live {
		key := s.artist.Key
		if _, ok := in.Similar[key]; ok {
			continue
		}
		id, searched := in.ArtistIDs[key]
		switch {
		case !searched:
			searches = append(searches, Task{Stage: StageFans, Kind: KindSearch, Arg: SearchQuery(s.artist.Name), Owner: key})
		case id != "":
			artists = append(artists, Task{Stage: StageFans, Kind: KindArtist, Arg: id, Owner: key})
		}
	}
	return append(searches, artists...)
}

// pickSeeds: the top artists, each with the YouTube Music song of theirs played
// last. An artist with no such song is no seed.
func pickSeeds(p *taste.Profile, plays []taste.Play) []seed {
	var out []seed
	for _, a := range p.TopArtists(SeedCount) {
		var id string
		var at time.Time
		for _, pl := range plays {
			if taste.ArtistKey(pl.Artist) == a.Key && pl.ID != "" && isYouTube(pl.Provider) && pl.At.After(at) {
				id, at = pl.ID, pl.At
			}
		}
		if id != "" {
			out = append(out, seed{artist: a, id: id})
		}
	}
	return out
}

func isYouTube(provider string) bool {
	return provider == "" || provider == Provider || strings.HasPrefix(provider, "youtube")
}

type builder struct {
	in      Input
	profile *taste.Profile
	seeds   []seed
	// ids are the fetched pages' video IDs in a fixed order.
	ids []string
	// heard are the writing systems the listener has played.
	heard map[string]bool
	// support is in how many fetched pages a song shows up, by track key.
	support map[string]map[string]bool
	// fanOf is which seed artists name an artist on their page, by artist key.
	fanOf   map[string][]string
	dropped Dropped
}

func newBuilder(in Input, profile *taste.Profile, seeds []seed) *builder {
	b := &builder{
		in: in, profile: profile, seeds: seeds,
		heard: map[string]bool{}, support: map[string]map[string]bool{}, fanOf: map[string][]string{},
	}
	for id := range in.Pages {
		b.ids = append(b.ids, id)
	}
	slices.Sort(b.ids)
	for _, pl := range in.Plays {
		for sc := range scripts(pl.Title + " " + pl.Artist) {
			b.heard[sc] = true
		}
	}
	for _, id := range b.ids {
		for _, r := range in.Pages[id].Songs {
			k := taste.TrackKey(r.Title, r.Artist)
			if b.support[k] == nil {
				b.support[k] = map[string]bool{}
			}
			b.support[k][id] = true
		}
	}
	isSeed := map[string]bool{}
	for _, s := range seeds {
		isSeed[s.artist.Key] = true
		for _, n := range in.Similar[s.artist.Key] {
			b.fanOf[taste.ArtistKey(n)] = append(b.fanOf[taste.ArtistKey(n)], s.artist.Name)
		}
	}
	// The pages of artists that are not this run's seeds (a Daylist reads
	// the shelves the day's Daily Mixes read) name artists too.
	var others []string
	for key := range in.Similar {
		if !isSeed[key] {
			others = append(others, key)
		}
	}
	slices.Sort(others)
	for _, key := range others {
		name := b.artistName(key)
		for _, n := range in.Similar[key] {
			b.fanOf[taste.ArtistKey(n)] = append(b.fanOf[taste.ArtistKey(n)], name)
		}
	}
	return b
}

// build makes the mixes from the live seeds, and lists the related pages a
// short mix still needs.
func (b *builder) build(live []seed) ([]Mix, []Task) {
	var needs []Task
	asked := map[string]bool{}
	mixArtist := map[string]int{} // an artist stays in the first mix that takes them
	groups := cluster(live, b.in.Pages, b.in.Similar, b.in.Plays)
	groupOf := map[string]int{}
	for gi, g := range groups {
		for _, s := range g {
			groupOf[s.artist.Key] = gi
		}
	}
	used := map[string]bool{}
	topSongs := b.profile.Songs(2000)
	topKeys := make([]string, len(topSongs))
	for i, e := range topSongs {
		topKeys[i] = e.Key
	}
	mixes := make([]Mix, 0, len(groups))
	for gi, g := range groups {
		inGroup := map[string]bool{}
		var names []string
		for _, s := range g {
			inGroup[s.artist.Key] = true
			names = append(names, s.artist.Name)
		}
		// Favourites: the listener's best-liked songs by these artists, an even
		// share of familiar each.
		var tracks []Track
		perArtist := map[string]int{}
		limit := max(2, min(6, (familiar+len(g)-1)/len(g)))
		for _, e := range topSongs {
			title, artist, _ := strings.Cut(e.Key, "\x00")
			if !inGroup[artist] || used[e.Key] || perArtist[artist] >= limit || len(tracks) >= familiar {
				continue
			}
			perArtist[artist]++
			used[e.Key] = true
			provider, id := b.songID(title, artist)
			tracks = append(tracks, Track{Provider: provider, ID: id, Title: b.display(title, artist), Artist: b.artistName(artist), Kind: Favourite})
		}
		// Related songs, ranked.
		opts := recommend.Defaults(b.in.Now)
		opts.N = MixSize
		for _, pick := range recommend.Rank(b.profile, b.candidates(g, inGroup), opts) {
			k := taste.TrackKey(pick.Title, pick.Artist)
			ak := taste.ArtistKey(pick.Artist)
			if og, ok := groupOf[ak]; ok && og != gi {
				continue // that artist has a mix of their own
			}
			if mg, ok := mixArtist[ak]; ok && mg != gi {
				continue // already in an earlier mix
			}
			if used[k] || len(tracks) >= MixSize {
				continue
			}
			used[k] = true
			if _, ok := mixArtist[ak]; !ok {
				mixArtist[ak] = gi
			}
			kind := Known
			if pick.Fresh {
				kind = New
			}
			song, _ := pick.Ref.(Song)
			tracks = append(tracks, Track{Provider: Provider, ID: song.ID, Title: pick.Title, Artist: pick.Artist, Thumbnail: song.Thumbnail, Kind: kind, Reason: b.reason(pick)})
		}
		if len(tracks) < MixSize {
			needs = append(needs, b.fillTasks(g, topKeys, tracks, asked)...)
		}
		mixes = append(mixes, Mix{List: ListDaily, Name: fmt.Sprintf("Daily Mix %d", gi+1), Subtitle: subtitle(names), Artists: names, Tracks: tracks})
	}
	return mixes, needs
}

// fillTasks are what a short list asks for: the related pages of the next two
// songs of each of its artists not fetched yet, in the order of songs (track
// keys, best first). When its artists' songs are all read, the pages of the
// songs it already holds, a few a round, so it grows from its own picks until
// it is full or none are left. asked keeps a page from being asked twice in a
// round.
func (b *builder) fillTasks(g []seed, songs []string, tracks []Track, asked map[string]bool) []Task {
	var needs []Task
	for _, s := range g {
		n := 0
		for _, key := range songs {
			title, artist, _ := strings.Cut(key, "\x00")
			if artist != s.artist.Key || n >= 2 {
				continue
			}
			_, id := b.songID(title, artist)
			if id == "" {
				continue
			}
			if _, done := b.in.Pages[id]; done {
				continue
			}
			n++
			if !asked[id] {
				asked[id] = true
				needs = append(needs, Task{Stage: StageFill, Kind: KindRelated, Arg: id, Owner: artist})
			}
		}
	}
	if len(needs) > 0 {
		return needs
	}
	n := 0
	for _, t := range tracks {
		if t.ID == "" || n >= 3 {
			continue
		}
		if _, done := b.in.Pages[t.ID]; done || asked[t.ID] {
			continue
		}
		n++
		asked[t.ID] = true
		needs = append(needs, Task{Stage: StageFill, Kind: KindRelated, Arg: t.ID, Owner: g[0].artist.Key})
	}
	return needs
}

// candidates are the related songs a group may draw from: those of its own
// artists' pages, and those of the other seeds' pages by artists near the
// group (its own, or named on its artists' pages), which count for less.
func (b *builder) candidates(g []seed, inGroup map[string]bool) []recommend.Candidate {
	var cands []recommend.Candidate
	for _, id := range b.ids {
		owner := b.in.Pages[id].Owner
		if !inGroup[owner] {
			continue
		}
		s := g[0]
		for _, gs := range g {
			if gs.artist.Key == owner {
				s = gs
			}
		}
		for _, r := range b.in.Pages[id].Songs {
			if r.Title == "" || r.Artist == "" {
				continue
			}
			if !allowedScript(r.Title+" "+r.Artist, b.heard) {
				b.dropped.Script++
				continue
			}
			ak := taste.ArtistKey(r.Artist)
			if !b.profile.Known(r.Artist) && len(b.support[taste.TrackKey(r.Title, r.Artist)]) < 2 && len(b.fanOf[ak]) == 0 {
				b.dropped.SingleSource++
				continue
			}
			cands = append(cands, recommend.Candidate{Title: r.Title, Artist: r.Artist, Ref: r, Relation: recommend.YouTubeRelated, Strength: 1, Seed: recommend.Seed{Name: s.artist.Name, Score: s.artist.Score}})
		}
	}
	near := map[string]bool{}
	for _, s := range g {
		near[s.artist.Key] = true
		for _, n := range b.in.Similar[s.artist.Key] {
			near[taste.ArtistKey(n)] = true
		}
	}
	for _, s := range b.seeds {
		if inGroup[s.artist.Key] {
			continue
		}
		for _, r := range b.in.Pages[s.id].Songs {
			if r.Title == "" || r.Artist == "" || !near[taste.ArtistKey(r.Artist)] || !allowedScript(r.Title+" "+r.Artist, b.heard) {
				continue
			}
			cands = append(cands, recommend.Candidate{Title: r.Title, Artist: r.Artist, Ref: r, Relation: recommend.YouTubeRelated, Strength: 0.6, Seed: recommend.Seed{Name: g[0].artist.Name, Score: g[0].artist.Score}})
		}
	}
	return cands
}

// reason is the Turkish line shown beside a related song.
func (b *builder) reason(pick recommend.Pick) string {
	if !pick.Fresh {
		return "dinlediğin sanatçıdan, son zamanlarda çalmadın"
	}
	if f := b.fanOf[taste.ArtistKey(pick.Artist)]; len(f) > 0 {
		return f[0] + " dinleyenler bu sanatçıyı da dinliyor"
	}
	if n := len(b.support[taste.TrackKey(pick.Title, pick.Artist)]); n >= 2 {
		return fmt.Sprintf("dinlediğin %d şarkının yanında çıkıyor", n)
	}
	return pick.Seed.Name + " ile birlikte dinleniyor"
}

// songID is the provider and ID of the song's latest play that has one.
func (b *builder) songID(titleKey, artistKey string) (provider, id string) {
	for i := len(b.in.Plays) - 1; i >= 0; i-- {
		pl := b.in.Plays[i]
		if pl.ID != "" && taste.TrackKey(pl.Title, pl.Artist) == titleKey+"\x00"+artistKey {
			return pl.Provider, pl.ID
		}
	}
	return "", ""
}

// display is the song's title as its first play wrote it.
func (b *builder) display(titleKey, artistKey string) string {
	for _, pl := range b.in.Plays {
		if taste.TrackKey(pl.Title, pl.Artist) == titleKey+"\x00"+artistKey {
			return pl.Title
		}
	}
	return titleKey
}

func (b *builder) artistName(key string) string {
	for _, e := range b.profile.TopArtists(100000) {
		if e.Key == key {
			return e.Name
		}
	}
	return key
}

// subtitle names a mix by its first artists: "A", "A ve B", "A, B ve C", and
// "A, B, C ve diğerleri" for more.
func subtitle(names []string) string {
	switch {
	case len(names) == 0:
		return ""
	case len(names) == 1:
		return names[0]
	case len(names) <= 3:
		return strings.Join(names[:len(names)-1], ", ") + " ve " + names[len(names)-1]
	}
	return strings.Join(names[:3], ", ") + " ve diğerleri"
}

// cluster groups the seed artists: two artists are close when one shows up in
// the other's related page or names the other on their page, when their
// related pages name the same artists, and when they were played within 30
// minutes of each other. Average linkage, at most MaxMixes groups of at most
// maxGroup, no group of one artist while another can take them.
func cluster(seeds []seed, pages map[string]Page, similar map[string][]string, plays []taste.Play) [][]seed {
	keyOf := map[string]int{}
	for i, s := range seeds {
		keyOf[s.artist.Key] = i
	}
	n := len(seeds)
	aff := make([][]float64, n)
	for i := range aff {
		aff[i] = make([]float64, n)
	}
	for i, s := range seeds {
		for _, r := range pages[s.id].Songs {
			if j, ok := keyOf[taste.ArtistKey(r.Artist)]; ok && j != i {
				aff[i][j]++
				aff[j][i]++
			}
		}
	}
	sorted := slices.Clone(plays)
	sort.Slice(sorted, func(a, b int) bool { return sorted[a].At.Before(sorted[b].At) })
	for k := 1; k < len(sorted); k++ {
		if sorted[k].At.Sub(sorted[k-1].At) > 30*time.Minute {
			continue
		}
		i, ok1 := keyOf[taste.ArtistKey(sorted[k].Artist)]
		j, ok2 := keyOf[taste.ArtistKey(sorted[k-1].Artist)]
		if ok1 && ok2 && i != j {
			aff[i][j] += 0.2
			aff[j][i] += 0.2
		}
	}
	for i, s := range seeds {
		for _, name := range similar[s.artist.Key] {
			if j, ok := keyOf[taste.ArtistKey(name)]; ok && j != i {
				aff[i][j] += 3
				aff[j][i] += 3
			}
		}
	}
	nb := make([]map[string]bool, n)
	for i, s := range seeds {
		nb[i] = map[string]bool{s.artist.Key: true}
		for _, r := range pages[s.id].Songs {
			nb[i][taste.ArtistKey(r.Artist)] = true
		}
	}
	for i := range n {
		for j := i + 1; j < n; j++ {
			inter := 0
			for k := range nb[i] {
				if nb[j][k] {
					inter++
				}
			}
			union := len(nb[i]) + len(nb[j]) - inter
			jac := float64(inter) / float64(union)
			aff[i][j] += 10 * jac
			aff[j][i] += 10 * jac
		}
	}
	groups := make([][]int, n)
	for i := range groups {
		groups[i] = []int{i}
	}
	link := func(a, b []int) float64 {
		sum := 0.0
		for _, x := range a {
			for _, y := range b {
				sum += aff[x][y]
			}
		}
		return sum / float64(len(a)*len(b))
	}
	merge := func() bool {
		ba, bb, best := -1, -1, -1.0
		for a := range groups {
			for b := a + 1; b < len(groups); b++ {
				if len(groups[a])+len(groups[b]) > maxGroup {
					continue
				}
				if l := link(groups[a], groups[b]); l > best {
					ba, bb, best = a, b, l
				}
			}
		}
		if ba < 0 {
			return false
		}
		groups[ba] = append(groups[ba], groups[bb]...)
		groups = append(groups[:bb], groups[bb+1:]...)
		return true
	}
	for len(groups) > MaxMixes && merge() {
	}
	// A group of one artist is a playlist, not a mix: it joins its nearest group.
	for {
		lone := -1
		for g := range groups {
			if len(groups[g]) < 2 && len(groups) > 1 {
				lone = g
				break
			}
		}
		if lone < 0 {
			break
		}
		best, bestL := -1, -1.0
		for g := range groups {
			if g != lone && len(groups[g]) < maxGroup {
				if l := link(groups[lone], groups[g]); l > bestL {
					best, bestL = g, l
				}
			}
		}
		if best < 0 {
			break
		}
		groups[best] = append(groups[best], groups[lone]...)
		groups = append(groups[:lone], groups[lone+1:]...)
	}
	// Strongest group first, each ordered by the listener's score.
	for _, g := range groups {
		sort.Slice(g, func(a, b int) bool { return seeds[g[a]].artist.Score > seeds[g[b]].artist.Score })
	}
	sort.Slice(groups, func(a, b int) bool { return seeds[groups[a][0]].artist.Score > seeds[groups[b][0]].artist.Score })
	out := make([][]seed, 0, len(groups))
	for _, g := range groups {
		ss := make([]seed, 0, len(g))
		for _, i := range g {
			ss = append(ss, seeds[i])
		}
		out = append(out, ss)
	}
	return out
}

// scriptTables are the writing systems told apart; Latin is not among them.
var scriptTables = []struct {
	name  string
	table *unicode.RangeTable
}{
	{"Arabic", unicode.Arabic},
	{"Hangul", unicode.Hangul},
	{"Han", unicode.Han},
	{"Hiragana", unicode.Hiragana},
	{"Katakana", unicode.Katakana},
	{"Cyrillic", unicode.Cyrillic},
	{"Greek", unicode.Greek},
	{"Hebrew", unicode.Hebrew},
	{"Thai", unicode.Thai},
	{"Devanagari", unicode.Devanagari},
}

func scripts(s string) map[string]bool {
	out := map[string]bool{}
	for _, r := range s {
		for _, t := range scriptTables {
			if unicode.Is(t.table, r) {
				out[t.name] = true
			}
		}
	}
	return out
}

// allowedScript: Arabic never; another non-Latin script only if the listener
// has played something written in it.
func allowedScript(text string, heard map[string]bool) bool {
	for sc := range scripts(text) {
		if sc == "Arabic" || !heard[sc] {
			return false
		}
	}
	return true
}
