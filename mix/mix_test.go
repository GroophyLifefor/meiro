package mix

import (
	"fmt"
	"reflect"
	"strings"
	"testing"
	"time"

	"github.com/elianiva/meiro/taste"
)

var now = time.Date(2026, 12, 17, 12, 0, 0, 0, time.UTC)

// listener is a history of four artists in two circles: Ada and Bora, Cem and
// Deniz, each artist heard on a day of their own so no two are heard in one
// sitting. Ece is heard too, but her related page comes back empty.
func listener() []taste.Play {
	var plays []taste.Play
	for day, artist := range []string{"Ece", "Deniz", "Cem", "Bora", "Ada"} {
		for n := 1; n <= 8; n++ {
			for rep := range 2 {
				plays = append(plays, taste.Play{
					Provider: "ytm", ID: songID(artist, n), Title: fmt.Sprintf("%s %d", artist, n), Artist: artist,
					At:       now.Add(-time.Duration(20-day) * 24 * time.Hour).Add(time.Duration(rep*8+n) * time.Hour),
					PlayedMS: 200000, DurationMS: 200000, Completed: true,
				})
			}
		}
	}
	return plays
}

func songID(artist string, n int) string { return fmt.Sprintf("%s-%d", strings.ToLower(artist), n) }

// seedPage is the related page of an artist's last played song.
func seedPage(artist string) string { return songID(artist, 8) }

// newSongs are n songs by n artists new to the listener, one each.
func newSongs(prefix string, from, to int) []Song {
	var out []Song
	for k := from; k <= to; k++ {
		a := fmt.Sprintf("%s%d", prefix, k)
		out = append(out, Song{ID: "v-" + a, Title: a + " şarkısı", Artist: a})
	}
	return out
}

// world answers the tasks of a run: the related pages it knows, and an empty
// page for any other; every search finds the artist, and every artist page
// names the artists in similar.
type world struct {
	pages   map[string][]Song
	similar map[string][]string
}

func baseWorld() world {
	g1 := newSongs("Kuzey", 1, 12)
	g2 := newSongs("Güney", 1, 12)
	return world{
		pages: map[string][]Song{
			seedPage("Ada"):   append(clone(g1), Song{ID: "b9", Title: "Bora 9", Artist: "Bora"}),
			seedPage("Bora"):  append(clone(g1), Song{ID: "a9", Title: "Ada 9", Artist: "Ada"}),
			seedPage("Cem"):   append(clone(g2), Song{ID: "d9", Title: "Deniz 9", Artist: "Deniz"}),
			seedPage("Deniz"): append(clone(g2), Song{ID: "c9", Title: "Cem 9", Artist: "Cem"}),
			seedPage("Ece"):   nil,
		},
		similar: map[string][]string{},
	}
}

func clone(s []Song) []Song { return append([]Song(nil), s...) }

func (w world) input() Input {
	return Input{Plays: listener(), Now: now, Pages: map[string]Page{}, ArtistIDs: map[string]string{}, Similar: map[string][]string{}}
}

// answer records what the devices would bring back for the tasks.
func (w world) answer(in *Input, tasks []Task) {
	for _, task := range tasks {
		switch task.Kind {
		case KindRelated:
			in.Pages[task.Arg] = Page{Owner: task.Owner, Songs: w.pages[task.Arg]}
		case KindSearch:
			in.ArtistIDs[task.Owner] = "UC" + task.Owner
		case KindArtist:
			in.Similar[task.Owner] = w.similar[task.Owner]
		case KindReleases, KindAlbum:
		}
	}
}

// run answers every task until the mixes are made.
func (w world) run(t *testing.T, in Input) Result {
	t.Helper()
	for range 20 {
		res := Plan(in)
		if res.Stage == StageReady {
			return res
		}
		w.answer(&in, res.Tasks)
	}
	t.Fatal("the run never got ready")
	return Result{}
}

func mixOf(res Result, artist string) []int {
	var out []int
	for i, m := range res.Mixes {
		for _, tr := range m.Tracks {
			if taste.ArtistKey(tr.Artist) == taste.ArtistKey(artist) {
				out = append(out, i)
				break
			}
		}
	}
	return out
}

func track(res Result, title string) (Track, bool) {
	for _, m := range res.Mixes {
		for _, tr := range m.Tracks {
			if tr.Title == title {
				return tr, true
			}
		}
	}
	return Track{}, false
}

func TestStagesAskForSeedsThenFansThenFill(t *testing.T) {
	w := baseWorld()
	in := w.input()

	res := Plan(in)
	if res.Stage != StageSeeds {
		t.Fatalf("stage %s, want seeds", res.Stage)
	}
	var got []string
	for _, task := range res.Tasks {
		if task.Kind != KindRelated || task.Stage != StageSeeds {
			t.Errorf("seed task %+v", task)
		}
		got = append(got, task.Arg+"/"+task.Owner)
	}
	// The best-liked artist first, each with the song played last.
	want := []string{"ada-8/ada", "bora-8/bora", "cem-8/cem", "deniz-8/deniz", "ece-8/ece"}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("seed tasks %v, want %v", got, want)
	}

	w.answer(&in, res.Tasks)
	res = Plan(in)
	if res.Stage != StageFans {
		t.Fatalf("stage %s, want fans", res.Stage)
	}
	got = nil
	for _, task := range res.Tasks {
		got = append(got, string(task.Kind)+":"+task.Arg)
	}
	// Ece's page was empty: she is dropped, and not looked up.
	want = []string{"search:Ada", "search:Bora", "search:Cem", "search:Deniz"}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("fan tasks %v, want %v", got, want)
	}

	// Bora's search finds no page: Bora is not asked for again.
	w.answer(&in, res.Tasks)
	in.ArtistIDs["bora"] = ""
	res = Plan(in)
	got = nil
	for _, task := range res.Tasks {
		got = append(got, string(task.Kind)+":"+task.Arg+"/"+task.Owner)
	}
	want = []string{"artist:UCada/ada", "artist:UCcem/cem", "artist:UCdeniz/deniz"}
	if res.Stage != StageFans || !reflect.DeepEqual(got, want) {
		t.Fatalf("stage %s, artist tasks %v, want %v", res.Stage, got, want)
	}

	// Each circle has 12 favourites and 14 related songs: short, so each
	// artist's next two top songs not fetched yet are asked for: the ones
	// played most lately, after the seed song.
	w.answer(&in, res.Tasks)
	res = Plan(in)
	if res.Stage != StageFill {
		t.Fatalf("stage %s, want fill", res.Stage)
	}
	got = nil
	for _, task := range res.Tasks {
		if task.Kind != KindRelated || task.Stage != StageFill {
			t.Errorf("fill task %+v", task)
		}
		got = append(got, task.Arg+"/"+task.Owner)
	}
	want = []string{"ada-7/ada", "ada-6/ada", "bora-7/bora", "bora-6/bora", "cem-7/cem", "cem-6/cem", "deniz-7/deniz", "deniz-6/deniz"}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("fill tasks %v, want %v", got, want)
	}

	// The pages come back empty: the next round asks for the next two.
	w.answer(&in, res.Tasks)
	res = Plan(in)
	if res.Stage != StageFill || len(res.Tasks) != 8 || res.Tasks[0].Arg != "ada-5" {
		t.Fatalf("second round: stage %s, tasks %+v", res.Stage, res.Tasks)
	}

	// When the songs run out, the short mixes are made as they are.
	res = w.run(t, in)
	if len(res.Mixes) != 2 {
		t.Fatalf("%d mixes, want 2", len(res.Mixes))
	}
	for _, m := range res.Mixes {
		if len(m.Tracks) >= MixSize {
			t.Errorf("%s has %d songs, want it short", m.Name, len(m.Tracks))
		}
	}
}

func TestShortMixIsFilledToThirty(t *testing.T) {
	w := baseWorld()
	// The first fill round brings new songs that both pages name.
	more := newSongs("Doğu", 1, 10)
	w.pages["ada-7"] = clone(more)
	w.pages["bora-7"] = clone(more)
	more = newSongs("Batı", 1, 10)
	w.pages["cem-7"] = clone(more)
	w.pages["deniz-7"] = clone(more)
	res := w.run(t, w.input())

	if len(res.Mixes) != 2 {
		t.Fatalf("%d mixes, want 2", len(res.Mixes))
	}
	for i, m := range res.Mixes {
		if len(m.Tracks) != MixSize {
			t.Errorf("%s has %d songs, want %d", m.Name, len(m.Tracks), MixSize)
		}
		if m.Name != fmt.Sprintf("Daily Mix %d", i+1) {
			t.Errorf("name %q", m.Name)
		}
		favourites := 0
		for j, tr := range m.Tracks {
			if tr.Kind == Favourite {
				favourites++
				if j >= 12 || tr.ID == "" || tr.Provider != "ytm" || tr.Reason != "" {
					t.Errorf("%s: favourite %+v at %d", m.Name, tr, j)
				}
			} else if tr.Reason == "" || tr.ID == "" || tr.Provider != Provider {
				t.Errorf("%s: related song %+v has no reason or ID", m.Name, tr)
			}
		}
		if favourites != 12 {
			t.Errorf("%s: %d favourites, want 12 (6 of each artist)", m.Name, favourites)
		}
	}
	if got := res.Mixes[0].Subtitle; got != "Ada ve Bora" {
		t.Errorf("subtitle %q, want %q", got, "Ada ve Bora")
	}
	if got := res.Mixes[1].Artists; !reflect.DeepEqual(got, []string{"Cem", "Deniz"}) {
		t.Errorf("second mix artists %v", got)
	}
}

func TestArtistIsInOneMixOnly(t *testing.T) {
	w := baseWorld()
	// Yıldız is new, on pages of both circles; Cem is a seed artist of the
	// second circle, named on Ada's page.
	w.pages[seedPage("Ada")] = append(w.pages[seedPage("Ada")], Song{ID: "y1", Title: "Yıldız bir", Artist: "Yıldız"}, Song{ID: "c10", Title: "Cem 10", Artist: "Cem"})
	w.pages[seedPage("Cem")] = append(w.pages[seedPage("Cem")], Song{ID: "y1", Title: "Yıldız bir", Artist: "Yıldız"})
	w.pages[seedPage("Bora")] = append(w.pages[seedPage("Bora")], Song{ID: "y2", Title: "Yıldız iki", Artist: "Yıldız"})
	w.pages[seedPage("Deniz")] = append(w.pages[seedPage("Deniz")], Song{ID: "y2", Title: "Yıldız iki", Artist: "Yıldız"}, Song{ID: "y3", Title: "Yıldız üç", Artist: "Yıldız"})
	// Yıldız üç is named by the second circle's pages only: it stays out too.
	w.pages[seedPage("Cem")] = append(w.pages[seedPage("Cem")], Song{ID: "y3", Title: "Yıldız üç", Artist: "Yıldız"})
	res := w.run(t, w.input())

	seen := map[string]int{}
	for i, m := range res.Mixes {
		for _, a := range m.Artists {
			if j, ok := seen[a]; ok {
				t.Errorf("seed artist %s in mix %d and %d", a, j+1, i+1)
			}
			seen[a] = i
		}
		for _, tr := range m.Tracks {
			k := "track:" + taste.ArtistKey(tr.Artist)
			if j, ok := seen[k]; ok && j != i {
				t.Errorf("%s in mix %d and %d", tr.Artist, j+1, i+1)
			}
			seen[k] = i
		}
	}
	if got := mixOf(res, "Yıldız"); !reflect.DeepEqual(got, []int{0}) {
		t.Errorf("Yıldız in mixes %v, want only the first", got)
	}
	if got := mixOf(res, "Cem"); !reflect.DeepEqual(got, []int{1}) {
		t.Errorf("Cem in mixes %v, want only his own", got)
	}
}

func TestArabicNeverAppears(t *testing.T) {
	w := baseWorld()
	arabic := Song{ID: "ar", Title: "أغنية", Artist: "Kuzey1"}
	w.pages[seedPage("Ada")] = append(w.pages[seedPage("Ada")], arabic)
	w.pages[seedPage("Bora")] = append(w.pages[seedPage("Bora")], arabic)
	in := w.input()
	// Even a listener who plays Arabic gets none.
	in.Plays = append(in.Plays, taste.Play{Title: "سلام", Artist: "Ada", At: now.Add(-48 * time.Hour), PlayedMS: 1000, Completed: true})
	res := w.run(t, in)
	if _, ok := track(res, arabic.Title); ok {
		t.Fatal("an Arabic title is in a mix")
	}
	if res.Dropped.Script == 0 {
		t.Error("no song was counted as dropped for its script")
	}
}

func TestOtherScriptOnlyWhenHeard(t *testing.T) {
	korean := Song{ID: "ko", Title: "사랑", Artist: "Kuzey2"}
	build := func(heard bool) Result {
		w := baseWorld()
		w.pages[seedPage("Ada")] = append(w.pages[seedPage("Ada")], korean)
		w.pages[seedPage("Bora")] = append(w.pages[seedPage("Bora")], korean)
		in := w.input()
		if heard {
			// One Korean song, with no ID, so its artist is no seed.
			in.Plays = append(in.Plays, taste.Play{Title: "노래", Artist: "Kim", At: now.Add(-48 * time.Hour), PlayedMS: 200000, DurationMS: 200000, Completed: true})
		}
		return w.run(t, in)
	}
	if _, ok := track(build(false), korean.Title); ok {
		t.Error("a Korean title is in a mix of a listener who never played Korean")
	}
	if _, ok := track(build(true), korean.Title); !ok {
		t.Error("a Korean title is missing for a listener who played Korean")
	}
}

func TestNewArtistNeedsTwoPagesOrTheShelf(t *testing.T) {
	w := baseWorld()
	w.pages[seedPage("Ada")] = append(w.pages[seedPage("Ada")],
		Song{ID: "solo", Title: "Yalnız", Artist: "Tekil"},
		Song{ID: "raf", Title: "Raftaki", Artist: "Raf"},
	)
	w.similar["ada"] = []string{"Raf"}
	res := w.run(t, w.input())

	if _, ok := track(res, "Yalnız"); ok {
		t.Error("a new artist named on one page only is in a mix")
	}
	if res.Dropped.SingleSource == 0 {
		t.Error("the single-page song was not counted as dropped")
	}
	for title, want := range map[string]string{
		"Raftaki":        "Ada dinleyenler bu sanatçıyı da dinliyor",
		"Kuzey1 şarkısı": "dinlediğin 2 şarkının yanında çıkıyor",
		"Bora 9":         "dinlediğin sanatçıdan, son zamanlarda çalmadın",
		"Deniz 9":        "dinlediğin sanatçıdan, son zamanlarda çalmadın",
	} {
		tr, ok := track(res, title)
		if !ok {
			t.Errorf("%q is missing", title)
			continue
		}
		if tr.Reason != want {
			t.Errorf("%q: reason %q, want %q", title, tr.Reason, want)
		}
	}
	if tr, _ := track(res, "Raftaki"); tr.Kind != New {
		t.Errorf("Raftaki kind %s, want new", tr.Kind)
	}
	if tr, _ := track(res, "Bora 9"); tr.Kind != Known {
		t.Errorf("Bora 9 kind %s, want known", tr.Kind)
	}
}

func TestSameInputSameMixes(t *testing.T) {
	w := baseWorld()
	a := w.run(t, w.input())
	b := w.run(t, w.input())
	if !reflect.DeepEqual(a, b) {
		t.Fatal("two runs of the same input differ")
	}
}

func TestSubtitle(t *testing.T) {
	for _, test := range []struct {
		names []string
		want  string
	}{
		{nil, ""},
		{[]string{"A"}, "A"},
		{[]string{"A", "B"}, "A ve B"},
		{[]string{"A", "B", "C"}, "A, B ve C"},
		{[]string{"A", "B", "C", "D"}, "A, B, C ve diğerleri"},
	} {
		if got := subtitle(test.names); got != test.want {
			t.Errorf("subtitle(%v) = %q, want %q", test.names, got, test.want)
		}
	}
}

func TestShortMixGrowsFromItsOwnPicksWhenItsArtistsRunOut(t *testing.T) {
	w := baseWorld()
	// The artists' own other songs bring nothing; the pages of two songs the
	// first mix already holds both name ten new artists.
	more := newSongs("Doğu", 1, 10)
	w.pages["v-Kuzey1"] = clone(more)
	w.pages["v-Kuzey2"] = clone(more)
	res := w.run(t, w.input())

	if len(res.Mixes) != 2 {
		t.Fatalf("%d mixes, want 2", len(res.Mixes))
	}
	if n := len(res.Mixes[0].Tracks); n != MixSize {
		t.Errorf("first mix has %d songs, want %d", n, MixSize)
	}
	if _, ok := track(res, "Doğu1 şarkısı"); !ok {
		t.Error("a song from a picked track's page is missing")
	}
}
