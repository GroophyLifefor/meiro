package mix

import (
	"fmt"
	"hash/fnv"
	"math"
	"slices"
	"sort"
	"strings"
	"time"
	"unicode"

	"github.com/elianiva/meiro/recommend"
	"github.com/elianiva/meiro/taste"
)

// List is which list a run makes. Every list is a run of its own: Plan reads
// Input.List, asks for the pages that list needs and gives its Mix (the Daily
// Mixes give up to six). The caller keeps one run per list and Period.
type List string

const (
	// ListDaily is the Daily Mixes, made once a day.
	ListDaily List = "daily"
	// ListDaylist is one list for the time of day, made four times a day:
	// the songs the listener plays at that time, and songs related to them.
	ListDaylist List = "daylist"
	// ListDiscover is Discover Weekly, made each Monday: songs only by
	// artists the listener has never played, found near several of theirs.
	ListDiscover List = "discover"
	// ListRadar is the Release Radar, made each Friday: songs of the new
	// releases of the artists the listener plays most.
	ListRadar List = "radar"
)

const (
	// DaylistSeeds is how many of the time of day's artists seed a Daylist,
	// and daylistFamiliar the most of the listener's own songs it holds
	// before it runs short.
	DaylistSeeds    = 8
	daylistFamiliar = 15
	// discoverPerArtist is the most songs of one artist in Discover Weekly,
	// and discoverFill how many seed artists a short one reads more pages of.
	discoverPerArtist = 2
	discoverFill      = 8
	// RadarArtists is how many of the listener's top artists the Release
	// Radar follows; radarPerRelease and radarPerArtist are the most songs
	// it takes of one release and of one artist, and radarBatch how many
	// releases it reads a round.
	RadarArtists    = 20
	radarPerRelease = 3
	radarPerArtist  = 6
	radarBatch      = 10
)

// Period is the stretch of time a list is made for, in the listener's time
// zone: a day for the Daily Mixes, a time of day for the Daylist, the week
// from Monday for Discover Weekly and the week from Friday for the Release
// Radar. Key names it ("2026-12-14", or "2026-12-17T22" for a Daylist), so the
// caller keeps one run per list and key.
type Period struct {
	Key        string
	Start, End time.Time
}

// PeriodOf is the period of a list that now falls in, read in loc (nil is
// now's own location).
func PeriodOf(l List, now time.Time, loc *time.Location) Period {
	if loc == nil {
		loc = now.Location()
	}
	t := now.In(loc)
	day := time.Date(t.Year(), t.Month(), t.Day(), 0, 0, 0, 0, loc)
	switch l {
	case ListDaylist:
		s := slotOf(t.Hour())
		if t.Hour() < s.from {
			day = day.AddDate(0, 0, -1) // the small hours belong to the night before
		}
		start := time.Date(day.Year(), day.Month(), day.Day(), s.from, 0, 0, 0, loc)
		end := time.Date(day.Year(), day.Month(), day.Day(), s.to, 0, 0, 0, loc)
		return Period{Key: start.Format("2006-01-02T15"), Start: start, End: end}
	case ListDiscover:
		return week(day, time.Monday)
	case ListRadar:
		return week(day, time.Friday)
	case ListDaily:
	}
	return Period{Key: day.Format("2006-01-02"), Start: day, End: day.AddDate(0, 0, 1)}
}

// week is the seven days from the last first day on or before day.
func week(day time.Time, first time.Weekday) Period {
	back := (int(day.Weekday()) - int(first) + 7) % 7
	start := day.AddDate(0, 0, -back)
	return Period{Key: start.Format("2006-01-02"), Start: start, End: start.AddDate(0, 0, 7)}
}

func (in Input) location() *time.Location {
	if in.Location != nil {
		return in.Location
	}
	return in.Now.Location()
}

// slot is a time of day, from one hour to another; the night runs past
// midnight, to 30 (06:00 the next day).
type slot struct {
	name, when string
	from, to   int
}

var daySlots = []slot{
	{"Sabah", "sabahları", 6, 12},
	{"Öğlen", "öğlenleri", 12, 17},
	{"Akşam", "akşamları", 17, 22},
	{"Gece", "geceleri", 22, 30},
}

func slotOf(hour int) slot {
	if hour < 6 {
		hour += 24
	}
	for _, s := range daySlots {
		if hour >= s.from && hour < s.to {
			return s
		}
	}
	return daySlots[0]
}

// tieHash orders two things of the same score the same way for a period.
func tieHash(salt, key string) uint32 {
	h := fnv.New32a()
	_, _ = h.Write([]byte(salt + "\x00" + key))
	return h.Sum32()
}

// heardThrough: a play that says the listener wanted the song, heard to the
// end, for thirty seconds, or for half of it.
func heardThrough(pl taste.Play) bool {
	return pl.Completed || pl.PlayedMS >= 30000 || (pl.DurationMS > 0 && 2*pl.PlayedMS >= pl.DurationMS)
}

// slotTaste is what the listener plays at a time of day: for each song and
// artist, the weight of its plays in the slot and in all, recent plays
// counting for more.
type slotTaste struct {
	song, songAll     map[string]float64
	artist, artistAll map[string]float64
	// share is the part of all plays that fall in the slot.
	share float64
}

// slotHalfLife is how fast an old habit fades from a Daylist.
const slotHalfLife = 60 * 24 * time.Hour

func newSlotTaste(plays []taste.Play, s slot, loc *time.Location, now time.Time) slotTaste {
	st := slotTaste{song: map[string]float64{}, songAll: map[string]float64{}, artist: map[string]float64{}, artistAll: map[string]float64{}}
	var in, all float64
	for _, pl := range plays {
		key := taste.TrackKey(pl.Title, pl.Artist)
		if key == "" || pl.At.After(now) || !heardThrough(pl) {
			continue
		}
		w := math.Pow(0.5, float64(now.Sub(pl.At))/float64(slotHalfLife))
		ak := taste.ArtistKey(pl.Artist)
		st.songAll[key] += w
		st.artistAll[ak] += w
		all += w
		if slotOf(pl.At.In(loc).Hour()) == s {
			st.song[key] += w
			st.artist[ak] += w
			in += w
		}
	}
	if all > 0 {
		st.share = in / all
	}
	return st
}

// score is how much a song or an artist belongs to the slot: its weight in
// the slot, times how much more of it falls in the slot than of all plays.
func (st slotTaste) score(in, all map[string]float64, key string) float64 {
	if st.share <= 0 || all[key] <= 0 {
		return 0
	}
	return in[key] * (in[key] / all[key]) / st.share
}

// ranked are the keys of a slot map with a positive score, best first.
func (st slotTaste) ranked(in, all map[string]float64) []string {
	var keys []string
	scores := map[string]float64{}
	for k := range in {
		if s := st.score(in, all, k); s > 0 {
			keys = append(keys, k)
			scores[k] = s
		}
	}
	sort.Slice(keys, func(i, j int) bool {
		if scores[keys[i]] != scores[keys[j]] {
			return scores[keys[i]] > scores[keys[j]]
		}
		return keys[i] < keys[j]
	})
	return keys
}

// planDaylist makes the Daylist of the time of day Now falls in. Its seeds
// are the artists the listener plays most at that time compared with the
// rest of the day, each with the related page of their song played most then.
// It holds up to daylistFamiliar of those songs (three an artist), the day's
// Daily Mix songs (Input.Avoid) only when it runs short, and related songs
// ranked as a Daily Mix ranks them, under the same rules.
func planDaylist(in Input) Result {
	loc := in.location()
	s := slotOf(in.Now.In(loc).Hour())
	period := PeriodOf(ListDaylist, in.Now, loc)
	profile := taste.Build(in.Plays, in.Saved, in.Now)
	st := newSlotTaste(in.Plays, s, loc, in.Now)
	songs := st.ranked(st.song, st.songAll)
	b := newBuilder(in, profile, nil)

	var seeds []seed
	for _, ak := range st.ranked(st.artist, st.artistAll) {
		if len(seeds) >= DaylistSeeds {
			break
		}
		if profile.Artist(ak) <= 0 {
			continue // an artist left early more than heard
		}
		for _, k := range songs {
			title, artist, _ := strings.Cut(k, "\x00")
			if artist != ak {
				continue
			}
			if provider, id := b.songID(title, artist); id != "" && isYouTube(provider) {
				seeds = append(seeds, seed{artist: taste.Entry{Key: ak, Name: b.artistName(ak), Score: st.score(st.artist, st.artistAll, ak)}, id: id})
				break
			}
		}
	}
	if tasks := seedTasks(in, seeds); len(tasks) > 0 {
		return Result{Stage: StageSeeds, Tasks: tasks}
	}
	live := liveSeeds(in, seeds)
	b = newBuilder(in, profile, seeds)

	avoid := map[string]bool{}
	for _, a := range in.Avoid {
		avoid[taste.TrackKey(a.Title, a.Artist)] = true
	}
	used := map[string]bool{}
	perArtist := map[string]int{}
	familiar := func(limit, cap int, withAvoided bool) []Track {
		var out []Track
		for _, k := range songs {
			title, artist, _ := strings.Cut(k, "\x00")
			if len(out) >= limit || used[k] || perArtist[artist] >= cap || (avoid[k] && !withAvoided) {
				continue
			}
			disp := b.display(title, artist)
			if profile.Track(disp, b.artistName(artist)) < 0 || profile.Artist(artist) < -0.5 {
				continue
			}
			used[k] = true
			perArtist[artist]++
			provider, id := b.songID(title, artist)
			out = append(out, Track{Provider: provider, ID: id, Title: disp, Artist: b.artistName(artist), Kind: Favourite, Reason: s.when + " sık dinliyorsun"})
		}
		return out
	}
	own := familiar(daylistFamiliar, 3, false)

	var related []Track
	if len(live) > 0 {
		inGroup := map[string]bool{}
		for _, sd := range live {
			inGroup[sd.artist.Key] = true
		}
		opts := recommend.Defaults(in.Now)
		opts.N = 2 * MixSize
		opts.Salt = period.Key
		for _, pick := range recommend.Rank(profile, b.candidates(live, inGroup), opts) {
			k := taste.TrackKey(pick.Title, pick.Artist)
			if used[k] || avoid[k] || len(own)+len(related) >= MixSize {
				continue
			}
			used[k] = true
			kind := Known
			if pick.Fresh {
				kind = New
			}
			song, _ := pick.Ref.(Song)
			related = append(related, Track{Provider: Provider, ID: song.ID, Title: pick.Title, Artist: pick.Artist, Thumbnail: song.Thumbnail, Kind: kind, Reason: b.reason(pick)})
		}
	}
	// One of the listener's own, one related, in turn.
	var tracks []Track
	for i := range max(len(own), len(related)) {
		if i < len(own) {
			tracks = append(tracks, own[i])
		}
		if i < len(related) {
			tracks = append(tracks, related[i])
		}
	}
	if len(tracks) < MixSize && len(live) > 0 {
		if needs := b.fillTasks(live, songs, tracks, map[string]bool{}); len(needs) > 0 {
			return Result{Stage: StageFill, Tasks: needs, Dropped: b.dropped}
		}
	}
	// No page is left to read: the listener's own songs of the time of day,
	// the Daily Mixes' too, make up the rest.
	if len(tracks) < MixSize {
		tracks = append(tracks, familiar(MixSize-len(tracks), 5, true)...)
	}
	var names []string
	for _, sd := range seeds {
		names = append(names, sd.artist.Name)
	}
	m := Mix{List: ListDaylist, Name: "Daylist · " + s.name, Subtitle: subtitle(names[:min(3, len(names))]), Artists: names, Tracks: tracks}
	return Result{Stage: StageReady, Mixes: []Mix{m}, Dropped: b.dropped}
}

// planDiscover makes Discover Weekly. It reads what the Daily Mixes read (the
// seeds' related pages and the artist pages that name similar artists), so a
// caller that shares the day's pages pays for nothing more, and keeps only
// songs by artists the listener has never played and who are found near two
// or more of the listener's artists, or on a seed artist's "Benzer
// sanatçılar" shelf. An artist found near more of the listener's artists, the
// better-liked ones counting for more, comes first; two songs an artist at
// most. Ties fall the same way all week.
func planDiscover(in Input) Result {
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
	salt := PeriodOf(ListDiscover, in.Now, in.location()).Key

	top := 0.0
	weight := map[string]float64{} // seed artist key -> how much they count
	for _, s := range seeds {
		top = max(top, s.artist.Score)
	}
	for _, s := range seeds {
		if top > 0 {
			weight[s.artist.Key] = s.artist.Score / top
		}
	}
	fanWeight := map[string]float64{}
	for _, s := range seeds {
		for _, n := range in.Similar[s.artist.Key] {
			fanWeight[taste.ArtistKey(n)] += weight[s.artist.Key]
		}
	}

	type found struct {
		name   string
		owners map[string]bool
		songs  []Song
		seen   map[string]bool
	}
	artists := map[string]*found{}
	looked := map[string]bool{}
	for _, id := range b.ids {
		page := b.in.Pages[id]
		for _, r := range page.Songs {
			k := taste.TrackKey(r.Title, r.Artist)
			if r.Title == "" || r.Artist == "" || k == "" {
				continue
			}
			first := !looked[k]
			looked[k] = true
			if knownCredit(profile, r.Artist) {
				if first {
					b.dropped.Known++
				}
				continue
			}
			if !allowedScript(r.Title+" "+r.Artist, b.heard) {
				if first {
					b.dropped.Script++
				}
				continue
			}
			ak := taste.ArtistKey(r.Artist)
			f := artists[ak]
			if f == nil {
				f = &found{name: r.Artist, owners: map[string]bool{}, seen: map[string]bool{}}
				artists[ak] = f
			}
			if _, ok := weight[page.Owner]; ok {
				f.owners[page.Owner] = true
			}
			if !f.seen[k] {
				f.seen[k] = true
				f.songs = append(f.songs, r)
			}
		}
	}
	type ranked struct {
		key   string
		score float64
	}
	var order []ranked
	for ak, f := range artists {
		if len(f.owners) < 2 && fanWeight[ak] == 0 {
			b.dropped.NoConsensus += len(f.songs)
			continue
		}
		score := fanWeight[ak]
		for o := range f.owners {
			score += weight[o]
		}
		order = append(order, ranked{ak, score})
	}
	sort.Slice(order, func(i, j int) bool {
		if order[i].score != order[j].score {
			return order[i].score > order[j].score
		}
		return tieHash(salt, order[i].key) < tieHash(salt, order[j].key)
	})

	// Each artist's best-supported songs; the first song of every artist
	// chosen, then their second, so one artist is never heard twice in a row.
	var rounds [discoverPerArtist][]Track
	var names []string
	count := 0
	for _, r := range order {
		if count >= MixSize {
			break
		}
		f := artists[r.key]
		songs := slices.Clone(f.songs)
		sort.SliceStable(songs, func(i, j int) bool {
			si, sj := len(b.support[taste.TrackKey(songs[i].Title, songs[i].Artist)]), len(b.support[taste.TrackKey(songs[j].Title, songs[j].Artist)])
			if si != sj {
				return si > sj
			}
			return tieHash(salt, songs[i].ID) < tieHash(salt, songs[j].ID)
		})
		reason := b.discoverReason(r.key, f.owners)
		names = append(names, f.name)
		for i, sg := range songs {
			if i >= discoverPerArtist || count >= MixSize {
				break
			}
			rounds[i] = append(rounds[i], Track{Provider: Provider, ID: sg.ID, Title: sg.Title, Artist: sg.Artist, Thumbnail: sg.Thumbnail, Kind: New, Reason: reason})
			count++
		}
	}
	var tracks []Track
	for _, r := range rounds {
		tracks = append(tracks, r...)
	}
	if len(tracks) < MixSize && len(live) > 0 {
		g := live[:min(discoverFill, len(live))]
		keys := songKeys(profile)
		if needs := b.fillTasks(g, keys, nil, map[string]bool{}); len(needs) > 0 {
			return Result{Stage: StageFill, Tasks: needs, Dropped: b.dropped}
		}
	}
	m := Mix{List: ListDiscover, Name: "Haftalık Keşif", Subtitle: subtitle(names[:min(3, len(names))]), Artists: names, Tracks: tracks}
	return Result{Stage: StageReady, Mixes: []Mix{m}, Dropped: b.dropped}
}

// knownCredit: the listener has played the artist, or one of the artists of a
// credit such as "A & B" or "A, B".
func knownCredit(p *taste.Profile, artist string) bool {
	if p.Known(artist) {
		return true
	}
	for _, part := range strings.FieldsFunc(artist, func(r rune) bool { return r == ',' || r == '&' }) {
		if strings.TrimSpace(part) != "" && p.Known(strings.TrimSpace(part)) {
			return true
		}
	}
	return false
}

func songKeys(p *taste.Profile) []string {
	top := p.Songs(2000)
	keys := make([]string, len(top))
	for i, e := range top {
		keys[i] = e.Key
	}
	return keys
}

// discoverReason is the Turkish line beside a Discover Weekly song: the seed
// artist whose shelf names the artist, or the listener's artists it was found
// near.
func (b *builder) discoverReason(ak string, owners map[string]bool) string {
	if f := b.fanOf[ak]; len(f) > 0 {
		return f[0] + " dinleyenler bu sanatçıyı da dinliyor"
	}
	var near []string
	for _, s := range b.seeds {
		if owners[s.artist.Key] {
			near = append(near, s.artist.Name)
		}
	}
	switch {
	case len(near) == 2:
		return "dinlediğin " + near[0] + " ve " + near[1] + " ile birlikte çıkıyor"
	case len(near) > 2:
		return fmt.Sprintf("dinlediğin %s, %s ve %d sanatçıyla daha birlikte çıkıyor", near[0], near[1], len(near)-2)
	}
	return "dinlediğin sanatçıların yanında çıkıyor"
}

// planRadar makes the Release Radar from the pages of the listener's top
// RadarArtists artists. A release is new when it was not on its artist's page
// the last time it was read (Input.KnownReleases) and came out this year or
// last; for an artist never read before, a release of this year. It reads the
// songs of the new releases, one release of each artist in turn (the
// better-liked artists first, each artist's newest first), radarBatch a round
// while the list is short, and takes up to radarPerRelease songs of each, the
// first song of every release before any second, an intro or a skit only
// when the release has nothing else.
func planRadar(in Input) Result {
	profile := taste.Build(in.Plays, in.Saved, in.Now)
	top := profile.TopArtists(RadarArtists)
	var searches, pages []Task
	for _, a := range top {
		if _, ok := in.Releases[a.Key]; ok {
			continue
		}
		id, searched := in.ArtistIDs[a.Key]
		switch {
		case !searched:
			searches = append(searches, Task{Stage: StageReleases, Kind: KindSearch, Arg: SearchQuery(a.Name), Owner: a.Key})
		case id != "":
			pages = append(pages, Task{Stage: StageReleases, Kind: KindReleases, Arg: id, Owner: a.Key})
		}
	}
	if len(searches)+len(pages) > 0 {
		return Result{Stage: StageReleases, Tasks: append(searches, pages...)}
	}

	b := newBuilder(in, profile, nil)
	year := in.Now.In(in.location()).Year()
	type fresh struct {
		artist taste.Entry
		rel    Release
		// place is the release's place on its shelf, which lists the
		// newest first.
		place int
	}
	var news []fresh
	all := map[string][]string{}
	for key, ids := range in.KnownReleases {
		all[key] = slices.Clone(ids)
	}
	for _, a := range top {
		rels := in.Releases[a.Key]
		if rels == nil {
			continue
		}
		known, has := in.KnownReleases[a.Key]
		if all[a.Key] == nil {
			all[a.Key] = []string{}
		}
		places := map[bool]int{}
		for _, r := range rels {
			place := places[r.Kind == "album"]
			places[r.Kind == "album"]++
			isNew := r.Year == year
			if has {
				isNew = !slices.Contains(known, r.ID) && r.Year >= year-1
			}
			if !slices.Contains(all[a.Key], r.ID) {
				all[a.Key] = append(all[a.Key], r.ID)
			}
			if !isNew {
				b.dropped.OldRelease++
				continue
			}
			news = append(news, fresh{a, r, place})
		}
	}
	for key := range all {
		slices.Sort(all[key])
	}
	// Each artist's newest first, then one of each artist in turn.
	byArtist := map[string][]fresh{}
	for _, n := range news {
		byArtist[n.artist.Key] = append(byArtist[n.artist.Key], n)
	}
	news = news[:0]
	for turn := 0; ; turn++ {
		took := false
		for _, a := range top {
			list := byArtist[a.Key]
			if turn == 0 {
				sort.SliceStable(list, func(i, j int) bool {
					if list[i].rel.Year != list[j].rel.Year {
						return list[i].rel.Year > list[j].rel.Year
					}
					return list[i].place < list[j].place
				})
			}
			if turn < len(list) {
				news = append(news, list[turn])
				took = true
			}
		}
		if !took {
			break
		}
	}

	// The songs of the releases read so far, in turn; and while the list is
	// short, the next releases to read.
	var rounds [radarPerRelease][]Track
	used := map[string]bool{}
	perArtist := map[string]int{}
	var asks []Task
	count := 0
	for _, n := range news {
		songs, ok := in.Albums[n.rel.ID]
		if !ok {
			if count < MixSize && len(asks) < radarBatch {
				asks = append(asks, Task{Stage: StageAlbums, Kind: KindAlbum, Arg: n.rel.ID, Owner: n.artist.Key})
			}
			continue
		}
		taken := 0
		for _, sg := range mainSongs(songs) {
			artist := sg.Artist
			if artist == "" {
				artist = n.artist.Name
			}
			k := taste.TrackKey(sg.Title, artist)
			if taken >= radarPerRelease || perArtist[n.artist.Key] >= radarPerArtist || used[k] || sg.ID == "" {
				continue
			}
			if !allowedScript(sg.Title+" "+artist, b.heard) {
				b.dropped.Script++
				continue
			}
			used[k] = true
			rounds[taken] = append(rounds[taken], Track{Provider: Provider, ID: sg.ID, Title: sg.Title, Artist: artist, Thumbnail: sg.Thumbnail, Kind: Released, Reason: releaseReason(n.rel)})
			taken++
			perArtist[n.artist.Key]++
			count++
		}
	}
	var tracks []Track
	var names []string
	for _, r := range rounds {
		for _, t := range r {
			if len(tracks) < MixSize {
				tracks = append(tracks, t)
			}
		}
	}
	if len(tracks) < MixSize && len(asks) > 0 {
		return Result{Stage: StageAlbums, Tasks: asks, Dropped: b.dropped}
	}
	for _, n := range news {
		if perArtist[n.artist.Key] > 0 && !slices.Contains(names, n.artist.Name) {
			names = append(names, n.artist.Name)
		}
	}
	m := Mix{List: ListRadar, Name: "Yeni Çıkanlar Radarı", Subtitle: subtitle(names[:min(3, len(names))]), Artists: names, Tracks: tracks}
	return Result{Stage: StageReady, Mixes: []Mix{m}, Dropped: b.dropped, Releases: all}
}

// mainSongs are a release's songs without its intro, outro, skits and
// interludes, or all of them when it has nothing else.
func mainSongs(songs []Song) []Song {
	var out []Song
	for _, sg := range songs {
		words := strings.FieldsFunc(strings.ToLower(sg.Title), func(r rune) bool { return !unicode.IsLetter(r) })
		// "Giriş" names a Turkish album's intro only when it is the whole title.
		filler := len(words) == 1 && words[0] == "giriş"
		for _, w := range words {
			switch w {
			case "intro", "outro", "skit", "interlude":
				filler = true
			}
		}
		if !filler {
			out = append(out, sg)
		}
	}
	if len(out) == 0 {
		return songs
	}
	return out
}

// releaseReason is the Turkish line beside a Release Radar song.
func releaseReason(r Release) string {
	kind := map[string]string{"album": "albüm", "single": "single", "ep": "EP"}[r.Kind]
	if kind == "" {
		kind = "çıkış"
	}
	s := "yeni " + kind + " · " + r.Title
	if r.Year > 0 {
		s += fmt.Sprintf(" (%d)", r.Year)
	}
	return s
}
