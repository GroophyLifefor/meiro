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
