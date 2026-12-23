package mix

import (
	"testing"
	"time"

	"github.com/elianiva/meiro/taste"
)

func TestBadArtist(t *testing.T) {
	for _, a := range []string{"Video • 1.6M views", "Video • 35K views", "Şarkı • Wegh", "1,2 Mn görüntüleme", "12 B izlenme"} {
		if !BadArtist(a) {
			t.Errorf("%q is a byline, not an artist", a)
		}
	}
	for _, a := range []string{"tai", "Wegh", "Video", "Good Views", "No.1, Çağrı Sinci, Aras", "EP Sevgi"} {
		if BadArtist(a) {
			t.Errorf("%q is a name", a)
		}
	}
}

// A song whose stored artist is a card's byline never reaches a mix, not as
// the listener's own song, not from a related page, and the byline never
// becomes a seed artist.
func TestBylineArtistNeverAppears(t *testing.T) {
	const byline = "Video • 1.6M views"
	w := baseWorld()
	w.pages[seedPage("Ada")] = append(w.pages[seedPage("Ada")], Song{ID: "bl1", Title: "Sayfadan", Artist: byline})
	w.pages[seedPage("Bora")] = append(w.pages[seedPage("Bora")], Song{ID: "bl1", Title: "Sayfadan", Artist: byline})
	in := w.input()
	for n := range 30 {
		in.Plays = append(in.Plays, taste.Play{
			Provider: "ytm", ID: "bl0", Title: "Balbiber 2.0", Artist: byline,
			At: now.Add(-time.Duration(n+1) * time.Hour), PlayedMS: 200000, DurationMS: 200000, Completed: true,
		})
	}
	res := w.run(t, in)
	if len(res.Mixes) == 0 {
		t.Fatal("no mix was made")
	}
	for _, m := range res.Mixes {
		for _, tr := range m.Tracks {
			if BadArtist(tr.Artist) {
				t.Errorf("%s holds %q by %q", m.Name, tr.Title, tr.Artist)
			}
		}
		for _, a := range m.Artists {
			if BadArtist(a) {
				t.Errorf("%s names %q as an artist", m.Name, a)
			}
		}
	}
}

// A disliked song and a disliked artist are in no list, not as the listener's
// own and not from a page, also where the artist shares the credit.
func TestDislikedNeverAppears(t *testing.T) {
	w := baseWorld()
	for _, page := range []string{"Ada", "Bora"} {
		w.pages[seedPage(page)] = append(w.pages[seedPage(page)],
			Song{ID: "dl1", Title: "İstenmeyen", Artist: "Kimse"}, Song{ID: "dl2", Title: "Ortak", Artist: "Kimse, Yasak"})
	}
	before := w.run(t, w.input())
	if len(before.Mixes) == 0 {
		t.Fatal("no mix was made")
	}
	own := before.Mixes[0].Tracks[0]
	in := w.input()
	in.Dislikes = Dislikes{Songs: []Song{{Title: "istenmeyen", Artist: "kimse"}, {Title: own.Title, Artist: own.Artist}}, Artists: []string{"Bora", "yasak"}}
	after := w.run(t, in)
	if len(after.Mixes) == 0 {
		t.Fatal("no mix was made")
	}
	for _, m := range after.Mixes {
		for _, tr := range m.Tracks {
			if in.Dislikes.without()(tr.Title, tr.Artist) {
				t.Errorf("%s holds %q by %q", m.Name, tr.Title, tr.Artist)
			}
		}
	}
}
