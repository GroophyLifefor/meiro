package mix

import (
	"fmt"
	"reflect"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/elianiva/meiro/taste"
)

// istanbul stands for Europe/Istanbul without the time zone database.
var istanbul = time.FixedZone("TRT", 3*60*60)

func TestPeriodOf(t *testing.T) {
	at := func(day, hour int) time.Time { return time.Date(2026, 12, day, hour, 30, 0, 0, istanbul) }
	cases := []struct {
		list List
		now  time.Time
		key  string
		end  time.Time
	}{
		{ListDaily, at(17, 9), "2026-12-17", time.Date(2026, 12, 18, 0, 0, 0, 0, istanbul)},
		{ListDaylist, at(17, 9), "2026-12-17T06", time.Date(2026, 12, 17, 12, 0, 0, 0, istanbul)},
		{ListDaylist, at(17, 12), "2026-12-17T12", time.Date(2026, 12, 17, 17, 0, 0, 0, istanbul)},
		{ListDaylist, at(17, 21), "2026-12-17T17", time.Date(2026, 12, 17, 22, 0, 0, 0, istanbul)},
		{ListDaylist, at(17, 23), "2026-12-17T22", time.Date(2026, 12, 18, 6, 0, 0, 0, istanbul)},
		// The small hours belong to the night that began the day before.
		{ListDaylist, at(18, 3), "2026-12-17T22", time.Date(2026, 12, 18, 6, 0, 0, 0, istanbul)},
		// 17 December 2026 is a Thursday: the week began on Monday the 14th,
		// and the radar's on Friday the 11th.
		{ListDiscover, at(17, 9), "2026-12-14", time.Date(2026, 12, 21, 0, 0, 0, 0, istanbul)},
		{ListDiscover, at(14, 0), "2026-12-14", time.Date(2026, 12, 21, 0, 0, 0, 0, istanbul)},
		{ListRadar, at(17, 9), "2026-12-11", time.Date(2026, 12, 18, 0, 0, 0, 0, istanbul)},
		{ListRadar, at(18, 0), "2026-12-18", time.Date(2026, 12, 25, 0, 0, 0, 0, istanbul)},
	}
	for _, c := range cases {
		p := PeriodOf(c.list, c.now.UTC(), istanbul)
		if p.Key != c.key || !p.End.Equal(c.end) {
			t.Errorf("PeriodOf(%s, %s) = %s until %s, want %s until %s", c.list, c.now, p.Key, p.End, c.key, c.end)
		}
	}
}

// dayListener plays two artists in the morning and two at night, in
// Istanbul's time, every day for three weeks.
func dayListener(at time.Time) []taste.Play {
	var plays []taste.Play
	for d := 21; d >= 1; d-- {
		day := at.In(istanbul).AddDate(0, 0, -d)
		for _, a := range []struct {
			name string
			hour int
		}{{"Sabahçı", 8}, {"Kahvaltı", 9}, {"Gececi", 23}, {"Baykuş", 0}} {
			for n := 1; n <= 8; n++ {
				plays = append(plays, taste.Play{
					Provider: "ytm", ID: songID(a.name, n), Title: fmt.Sprintf("%s %d", a.name, n), Artist: a.name,
					At:       time.Date(day.Year(), day.Month(), day.Day(), a.hour, 5*n, 0, 0, istanbul).UTC(),
					PlayedMS: 200000, DurationMS: 200000, Completed: true,
				})
			}
		}
	}
	return plays
}

// dayWorld answers a related page by whose it is: the morning artists' pages
// share 30 songs by new artists, and so do the night artists'.
func dayAnswer(in *Input, tasks []Task) {
	for _, task := range tasks {
		var songs []Song
		switch task.Owner {
		case "sabahci", "kahvalti":
			songs = newSongs("Şafak", 1, 30)
		case "gececi", "baykus":
			songs = newSongs("Yıldız", 1, 30)
		}
		in.Pages[task.Arg] = Page{Owner: task.Owner, Songs: songs}
	}
}

func daylist(t *testing.T, at time.Time, avoid []Song) Mix {
	t.Helper()
	in := Input{List: ListDaylist, Plays: dayListener(at), Now: at, Location: istanbul, Avoid: avoid, Pages: map[string]Page{}, Similar: map[string][]string{}}
	for range 30 {
		res := Plan(in)
		if res.Stage == StageReady {
			if len(res.Mixes) != 1 || res.Mixes[0].List != ListDaylist {
				t.Fatalf("a Daylist run gave %+v", res.Mixes)
			}
			return res.Mixes[0]
		}
		for _, task := range res.Tasks {
			if task.Kind != KindRelated {
				t.Fatalf("a Daylist asked for %+v", task)
			}
		}
		dayAnswer(&in, res.Tasks)
	}
	t.Fatal("the Daylist never got ready")
	return Mix{}
}

func artistsOf(m Mix) map[string]bool {
	out := map[string]bool{}
	for _, tr := range m.Tracks {
		out[strings.TrimRight(tr.Artist, "0123456789")] = true
	}
	return out
}

func checkList(t *testing.T, m Mix) {
	t.Helper()
	if len(m.Tracks) != MixSize {
		t.Errorf("%s has %d songs, want %d", m.Name, len(m.Tracks), MixSize)
	}
	seen := map[string]bool{}
	for _, tr := range m.Tracks {
		k := taste.TrackKey(tr.Title, tr.Artist)
		if seen[k] {
			t.Errorf("%s holds %q twice", m.Name, tr.Title)
		}
		seen[k] = true
	}
}

// The morning's Daylist is the morning's artists and the songs near them;
// the night's, the night's. Nothing of the one is in the other.
func TestDaylistFollowsTheTimeOfDay(t *testing.T) {
	morning := daylist(t, time.Date(2026, 12, 17, 9, 15, 0, 0, istanbul), nil)
	night := daylist(t, time.Date(2026, 12, 17, 23, 15, 0, 0, istanbul), nil)
	smallHours := daylist(t, time.Date(2026, 12, 18, 2, 0, 0, 0, istanbul), nil)
	if morning.Name != "Daylist · Sabah" || night.Name != "Daylist · Gece" || smallHours.Name != "Daylist · Gece" {
		t.Errorf("names = %q, %q, %q", morning.Name, night.Name, smallHours.Name)
	}
	checkList(t, morning)
	checkList(t, night)
	if got := artistsOf(morning); !reflect.DeepEqual(got, map[string]bool{"Sabahçı": true, "Kahvaltı": true, "Şafak": true}) {
		t.Errorf("the morning's artists = %v", got)
	}
	if got := artistsOf(night); !reflect.DeepEqual(got, map[string]bool{"Gececi": true, "Baykuş": true, "Yıldız": true}) {
		t.Errorf("the night's artists = %v", got)
	}
	if morning.Subtitle != "Kahvaltı ve Sabahçı" && morning.Subtitle != "Sabahçı ve Kahvaltı" {
		t.Errorf("the morning's subtitle = %q", morning.Subtitle)
	}
	own := 0
	for _, tr := range morning.Tracks {
		if tr.Kind == Favourite {
			own++
			if tr.Reason != "sabahları sık dinliyorsun" {
				t.Errorf("the reason of %q = %q", tr.Title, tr.Reason)
			}
		}
	}
	if own == 0 || own > daylistFamiliar {
		t.Errorf("the morning holds %d of the listener's own songs", own)
	}
}

// A song already in the day's Daily Mixes stays out of the Daylist while it
// has others to take.
func TestDaylistLeavesOutTheDailyMixesSongs(t *testing.T) {
	at := time.Date(2026, 12, 17, 9, 15, 0, 0, istanbul)
	var avoid []Song
	for n := 1; n <= 8; n++ {
		avoid = append(avoid, Song{ID: songID("Sabahçı", n), Title: fmt.Sprintf("Sabahçı %d", n), Artist: "Sabahçı"})
	}
	m := daylist(t, at, avoid)
	checkList(t, m)
	for _, tr := range m.Tracks {
		if tr.Artist == "Sabahçı" {
			t.Errorf("the Daylist holds %q, which a Daily Mix holds", tr.Title)
		}
	}
}

// discoverRun answers a Discover Weekly run with the world's pages.
func discoverRun(t *testing.T, w world, in Input) Result {
	t.Helper()
	in.List = ListDiscover
	res := w.run(t, in)
	if len(res.Mixes) != 1 || res.Mixes[0].List != ListDiscover {
		t.Fatalf("a Discover Weekly run gave %+v", res.Mixes)
	}
	return res
}

func TestDiscoverWeeklyHoldsOnlyNewArtistsFoundNearSeveral(t *testing.T) {
	w := baseWorld()
	// Tek is near Ada only; Raf too, but Ada's page names Raf on its shelf.
	// Çok has three songs near both Ada and Bora.
	extra := []Song{{ID: "tek", Title: "Tek şarkı", Artist: "Tek"}, {ID: "raf", Title: "Raf şarkısı", Artist: "Raf", Thumbnail: "https://covers/raf"}}
	for n := 1; n <= 3; n++ {
		extra = append(extra, Song{ID: fmt.Sprintf("cok%d", n), Title: fmt.Sprintf("Çok %d", n), Artist: "Çok"})
	}
	w.pages[seedPage("Ada")] = append(w.pages[seedPage("Ada")], extra...)
	w.pages[seedPage("Bora")] = append(w.pages[seedPage("Bora")], extra[2:]...)
	w.similar["ada"] = []string{"Raf"}
	res := discoverRun(t, w, w.input())
	m := res.Mixes[0]
	if m.Name != "Haftalık Keşif" {
		t.Errorf("name = %q", m.Name)
	}
	per := map[string]int{}
	for i, tr := range m.Tracks {
		if tr.Kind != New {
			t.Errorf("%q by %s is not new", tr.Title, tr.Artist)
		}
		for _, known := range []string{"Ada", "Bora", "Cem", "Deniz", "Ece", "Tek"} {
			if tr.Artist == known {
				t.Errorf("Discover Weekly holds %q by %s", tr.Title, known)
			}
		}
		per[tr.Artist]++
		if i > 0 && m.Tracks[i-1].Artist == tr.Artist {
			t.Errorf("%s is heard twice in a row", tr.Artist)
		}
	}
	if per["Çok"] != discoverPerArtist {
		t.Errorf("Çok has %d songs, want %d", per["Çok"], discoverPerArtist)
	}
	if per["Raf"] != 1 {
		t.Error("Raf, on Ada's shelf, is left out")
	}
	if tr, _ := findTrack(m, "Raf şarkısı"); tr.Reason != "Ada dinleyenler bu sanatçıyı da dinliyor" {
		t.Errorf("Raf's reason = %q", tr.Reason)
	} else if tr.Thumbnail != "https://covers/raf" {
		t.Errorf("Raf's cover = %q", tr.Thumbnail)
	}
	if tr := byArtist(m, "Çok"); tr.Reason != "dinlediğin Ada ve Bora ile birlikte çıkıyor" {
		t.Errorf("Çok's reason = %q", tr.Reason)
	}
	if res.Dropped.NoConsensus == 0 || res.Dropped.Known == 0 {
		t.Errorf("dropped = %+v, want Tek's song and the known artists' counted", res.Dropped)
	}
	// 24 artists near two of the listener's, Çok's two songs and Raf's: 27,
	// and no page is left to read.
	if len(m.Tracks) != 27 {
		t.Errorf("Discover Weekly has %d songs, want 27", len(m.Tracks))
	}
}

func byArtist(m Mix, artist string) Track {
	for _, tr := range m.Tracks {
		if tr.Artist == artist {
			return tr
		}
	}
	return Track{}
}

func findTrack(m Mix, title string) (Track, bool) {
	for _, tr := range m.Tracks {
		if tr.Title == title {
			return tr, true
		}
	}
	return Track{}, false
}

// The same week gives the same list, whatever day it is made on.
func TestDiscoverWeeklyIsTheSameAllWeek(t *testing.T) {
	w := baseWorld()
	a := discoverRun(t, w, w.input())
	in := w.input()
	in.Now = now.Add(48 * time.Hour) // Saturday, the same week
	b := discoverRun(t, w, in)
	if !reflect.DeepEqual(a.Mixes[0].Tracks, b.Mixes[0].Tracks) {
		t.Error("two days of one week give two Discover Weekly lists")
	}
}

// radarWorld answers a Release Radar run: every search finds the artist, and
// the pages are the releases and songs it holds.
type radarWorld struct {
	releases map[string][]Release
	albums   map[string][]Song
}

func (w radarWorld) run(t *testing.T, in Input) Result {
	t.Helper()
	in.List = ListRadar
	for range 20 {
		res := Plan(in)
		if res.Stage == StageReady {
			return res
		}
		for _, task := range res.Tasks {
			switch task.Kind {
			case KindSearch:
				in.ArtistIDs[task.Owner] = "UC" + task.Owner
			case KindReleases:
				if task.Stage != StageReleases || task.Arg != "UC"+task.Owner {
					t.Fatalf("task %+v", task)
				}
				rels := w.releases[task.Owner]
				if rels == nil {
					rels = []Release{}
				}
				in.Releases[task.Owner] = rels
			case KindAlbum:
				in.Albums[task.Arg] = w.albums[task.Arg]
			case KindRelated, KindArtist:
				t.Fatalf("a Release Radar asked for %+v", task)
			}
		}
	}
	t.Fatal("the Release Radar never got ready")
	return Result{}
}

func radarInput(known map[string][]string) Input {
	return Input{
		Plays: listener(), Now: now, Location: istanbul, KnownReleases: known,
		ArtistIDs: map[string]string{}, Releases: map[string][]Release{}, Albums: map[string][]Song{},
	}
}

func songsOf(prefix, artist string, n int) []Song {
	var out []Song
	for k := 1; k <= n; k++ {
		out = append(out, Song{ID: fmt.Sprintf("%s-%d", prefix, k), Title: fmt.Sprintf("%s %d", prefix, k), Artist: artist})
	}
	return out
}

func TestReleaseRadarTakesWhatIsNewOnTheArtistsPages(t *testing.T) {
	w := radarWorld{
		releases: map[string][]Release{
			"ada": {
				{ID: "MPREb_yeni", Title: "Yeni", Kind: "single", Year: 2026},
				{ID: "MPREb_ikinci", Title: "İkinci", Kind: "single", Year: 2026},
				{ID: "MPREb_gecen", Title: "Geçen", Kind: "single", Year: 2025},
				{ID: "MPREb_eski", Title: "Eski", Kind: "album", Year: 2019},
			},
			"bora": {{ID: "MPREb_albüm", Title: "Albüm", Kind: "album", Year: 2026}},
		},
		albums: map[string][]Song{
			"MPREb_yeni":   songsOf("Yeni", "Ada", 2),
			"MPREb_ikinci": songsOf("İkinci", "Ada", 1),
			"MPREb_albüm":  append(append([]Song{{ID: "intro", Title: "Intro", Artist: "Bora"}}, songsOf("Albüm", "", 5)...), Song{ID: "ar", Title: "أغنية", Artist: "Bora"}),
		},
	}
	w.albums["MPREb_yeni"][0].Thumbnail = "https://covers/yeni"
	// The first run knows nothing: this year's releases.
	first := w.run(t, radarInput(nil))
	m := first.Mixes[0]
	if m.List != ListRadar || m.Name != "Yeni Çıkanlar Radarı" {
		t.Errorf("mix = %q %q", m.List, m.Name)
	}
	var titles []string
	for _, tr := range m.Tracks {
		titles = append(titles, tr.Title+" · "+tr.Artist)
		if tr.Kind != Released {
			t.Errorf("%q is %s", tr.Title, tr.Kind)
		}
	}
	// Ada is the better liked, so her newest release leads, then Bora's,
	// then Ada's next; the first song of each before any second; an album
	// gives three songs at most, and not its intro; a song with no artist
	// is its release's artist's.
	want := []string{"Yeni 1 · Ada", "Albüm 1 · Bora", "İkinci 1 · Ada", "Yeni 2 · Ada", "Albüm 2 · Bora", "Albüm 3 · Bora"}
	if !reflect.DeepEqual(titles, want) {
		t.Errorf("first run = %v, want %v", titles, want)
	}
	if m.Tracks[0].Reason != "yeni single · Yeni (2026)" || m.Tracks[1].Reason != "yeni albüm · Albüm (2026)" {
		t.Errorf("reasons = %q, %q", m.Tracks[0].Reason, m.Tracks[1].Reason)
	}
	if m.Tracks[0].Thumbnail != "https://covers/yeni" {
		t.Errorf("the first song's cover = %q", m.Tracks[0].Thumbnail)
	}
	wantKnown := map[string][]string{
		"ada": {"MPREb_eski", "MPREb_gecen", "MPREb_ikinci", "MPREb_yeni"}, "bora": {"MPREb_albüm"},
		"cem": {}, "deniz": {}, "ece": {},
	}
	if !reflect.DeepEqual(first.Releases, wantKnown) {
		t.Errorf("releases to keep = %v, want %v", first.Releases, wantKnown)
	}

	// A week later Ada's page shows a single it did not before, and an old
	// album newly listed; Cem, never seen before, has one of this year.
	w.releases["ada"] = append([]Release{
		{ID: "MPREb_taze", Title: "Taze", Kind: "single", Year: 2026},
		{ID: "MPREb_yeniden", Title: "Yeniden", Kind: "album", Year: 2018},
	}, w.releases["ada"]...)
	w.releases["cem"] = []Release{{ID: "MPREb_cem", Title: "Cem", Kind: "ep", Year: 2026}}
	w.albums["MPREb_taze"] = songsOf("Taze", "Ada", 1)
	w.albums["MPREb_cem"] = songsOf("Cem EP", "Cem", 1)
	known := first.Releases
	delete(known, "cem")
	second := w.run(t, radarInput(known))
	titles = nil
	for _, tr := range second.Mixes[0].Tracks {
		titles = append(titles, tr.Title)
	}
	if want := []string{"Taze 1", "Cem EP 1"}; !reflect.DeepEqual(titles, want) {
		t.Errorf("second run = %v, want %v", titles, want)
	}
	if !slices.Contains(second.Releases["ada"], "MPREb_taze") || !slices.Contains(second.Releases["ada"], "MPREb_eski") {
		t.Errorf("Ada's releases to keep = %v", second.Releases["ada"])
	}
}

// A page that could not be read keeps what was known of its artist, and asks
// nothing more.
func TestReleaseRadarKeepsWhatItKnewOfAPageItCouldNotRead(t *testing.T) {
	in := radarInput(map[string][]string{"ada": {"MPREb_a"}})
	for _, k := range []string{"ada", "bora", "cem", "deniz", "ece"} {
		in.ArtistIDs[k] = "UC" + k
		in.Releases[k] = nil
	}
	in.List = ListRadar
	res := Plan(in)
	if res.Stage != StageReady || len(res.Tasks) != 0 {
		t.Fatalf("stage %s, tasks %v", res.Stage, res.Tasks)
	}
	if !reflect.DeepEqual(res.Releases, map[string][]string{"ada": {"MPREb_a"}}) {
		t.Errorf("releases to keep = %v", res.Releases)
	}
}
