package main

import (
	"testing"

	"github.com/egoist/mygo/ui"
)

// Pressing anywhere on the search bar, not only on its text, focuses the field.
func TestPressingTheSearchBarFocusesItsField(t *testing.T) {
	a := newTestApp(t)
	a.router.Push("/home")
	tt := ui.NewTester(a.view, 1000, 700)
	tt.Frame()
	text, ok := tt.Find(searchPlaceholder)
	if !ok {
		t.Fatalf("no search bar: %q", tt.Texts())
	}
	// The search icon, left of the text, belongs to the bar and not to the
	// field.
	tt.ClickAt(text.X-30, text.Y+text.H/2)
	tt.Type("yor")
	tt.Frame()
	if a.search.query != "yor" {
		t.Errorf("typing after pressing the bar's icon wrote %q, want %q", a.search.query, "yor")
	}
}

// Library is the YouTube Music account's, so it is offered only to a signed-in
// user; the app's own playlists and downloads are always offered.
func TestLibraryIsOfferedOnlyWithYouTubeSignedIn(t *testing.T) {
	out := newTestApp(t)
	out.router.Push("/home")
	tt := ui.NewTester(out.view, 1000, 700)
	tt.Frame()
	if _, ok := tt.Find("Library"); ok {
		t.Errorf("a signed-out app offers Library: %q", tt.Texts())
	}
	for _, want := range []string{"Playlists", "Downloads"} {
		if !tt.HasText(want) {
			t.Errorf("a signed-out app does not offer %q: %q", want, tt.Texts())
		}
	}
	resetFakes()
	in := signedInApp(t)
	in.router.Push("/home")
	ti := ui.NewTester(in.view, 1000, 700)
	ti.Frame()
	if _, ok := ti.Find("Library"); !ok {
		t.Errorf("a signed-in app does not offer Library: %q", ti.Texts())
	}
}
