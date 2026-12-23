package main

import (
	"bytes"
	"compress/gzip"
	"errors"
	"image"
	"image/color"
	"image/jpeg"
	"image/png"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"testing"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/transfer"
	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/m3"
)

// sentFeedback is one feedback the fake server was sent.
type sentFeedback struct {
	fields map[string]string
	images []image.Point
	logs   string
}

// feedbackServer is a Meiro server that takes feedback, or answers status
// instead while it is set.
type feedbackServer struct {
	t      *testing.T
	mu     sync.Mutex
	status int
	got    []sentFeedback
}

func (s *feedbackServer) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path != "/api/v1/feedback" {
		_, _ = io.WriteString(w, "{}")
		return
	}
	if err := r.ParseMultipartForm(20 << 20); err != nil {
		s.t.Errorf("reading the feedback: %v", err)
	}
	got := sentFeedback{fields: map[string]string{}}
	for name, values := range r.MultipartForm.Value {
		got.fields[name] = values[0]
	}
	for _, header := range r.MultipartForm.File["image"] {
		file, err := header.Open()
		if err != nil {
			s.t.Error(err)
			continue
		}
		config, err := jpeg.DecodeConfig(file)
		_ = file.Close()
		if err != nil {
			s.t.Errorf("an image is not a JPEG: %v", err)
		}
		got.images = append(got.images, image.Pt(config.Width, config.Height))
	}
	for _, header := range r.MultipartForm.File["logs"] {
		file, err := header.Open()
		if err != nil {
			s.t.Error(err)
			continue
		}
		zr, err := gzip.NewReader(file)
		if err != nil {
			s.t.Errorf("the log is not gzipped: %v", err)
			continue
		}
		text, _ := io.ReadAll(zr)
		_ = file.Close()
		got.logs = string(text)
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	s.got = append(s.got, got)
	if s.status != 0 {
		w.WriteHeader(s.status)
		_, _ = io.WriteString(w, `{"error":"no"}`)
		return
	}
	w.WriteHeader(http.StatusCreated)
	_, _ = io.WriteString(w, `{"id":"`+got.fields["id"]+`"}`)
}

// feedbackApp is an app signed in to a fake server, on the feedback page,
// opened from the stats.
func feedbackApp(t *testing.T) (*app, *ui.Tester, *feedbackServer) {
	t.Helper()
	server := &feedbackServer{t: t}
	a := signedInToServer(t, server)
	a.device = "laptop"
	a.router.Push("/stats")
	tt := ui.NewTester(a.view, 1180, 760)
	tt.Frame()
	a.router.Push("/feedback")
	tt.Frame()
	return a, tt, server
}

// screenshotPNG is a picture of the app as large as a screen.
func screenshotPNG(t *testing.T, w, h int) []byte {
	t.Helper()
	img := image.NewRGBA(image.Rect(0, 0, w, h))
	for y := range h {
		for x := range w {
			img.SetRGBA(x, y, color.RGBA{uint8(x * 255 / w), uint8(y * 255 / h), 160, 255})
		}
	}
	var out bytes.Buffer
	if err := png.Encode(&out, img); err != nil {
		t.Fatal(err)
	}
	return out.Bytes()
}

// pick has the file dialog return files with these contents, by name.
func pick(t *testing.T, a *app, files map[string][]byte, order ...string) {
	t.Helper()
	dir := t.TempDir()
	var paths []string
	for _, name := range order {
		path := filepath.Join(dir, name)
		if err := os.WriteFile(path, files[name], 0o600); err != nil {
			t.Fatal(err)
		}
		paths = append(paths, path)
	}
	a.chooseImages = func(*mygo.Window) ([]string, error) { return paths, nil }
}

func mustClick(t *testing.T, tt *ui.Tester, label string) {
	t.Helper()
	if err := tt.Click(label); err != nil {
		t.Fatalf("clicking %q: %v", label, err)
	}
	tt.Frame()
}

// The menu of the account and a card of the settings both open the page, and
// Back returns to where it was opened from.
func TestFeedbackOpensFromTheMenuAndTheSettings(t *testing.T) {
	a := newTestApp(t)
	tt := ui.NewTester(a.view, 1180, 760)
	tt.Frame()
	mustClick(t, tt, "Account")
	mustClick(t, tt, "Feedback")
	if got := a.path(); got != "/feedback" {
		t.Fatalf("the menu opened %s", got)
	}
	mustClick(t, tt, "Back")
	if got := a.path(); got != "/home" {
		t.Errorf("Back led to %s", got)
	}

	a.router.Push("/settings")
	tt.Frame()
	mustClick(t, tt, "Search settings")
	tt.Type("screenshot")
	tt.Frame()
	mustShow(t, tt, "About and support")
	mustNotShow(t, tt, "Appearance")
	mustClick(t, tt, "Give feedback")
	if got := a.path(); got != "/feedback" {
		t.Fatalf("the settings opened %s", got)
	}
	mustClick(t, tt, "Back")
	if got := a.path(); got != "/settings" {
		t.Errorf("Back led to %s", got)
	}
}

// Without an account the page says so and leads to the form that signs in,
// even when the settings were left scrolled down.
func TestFeedbackNeedsAnAccount(t *testing.T) {
	a := newTestApp(t)
	a.router.Push("/settings")
	tt := ui.NewTester(a.view, 1180, 760)
	tt.Frame()
	a.list.ScrollTo(len(settingsRows)-1, ui.End)
	tt.Frame()
	mustNotShow(t, tt, "Sign in to sync")
	a.router.Push("/feedback")
	tt.Frame()
	mustShow(t, tt, "Sign in to send feedback")
	mustNotShow(t, tt, "Send", "Screenshots")
	mustClick(t, tt, "Sign in")
	mustShow(t, tt, "Sign in to sync")
}

func TestFeedbackIsSentWithItsImagesAndTheLog(t *testing.T) {
	a, tt, server := feedbackApp(t)
	a.logsDir = t.TempDir()
	for name, text := range map[string]string{
		"meiro.log.1": "older line\n",
		"meiro.log":   "newer line for me@example.com\n",
	} {
		if err := os.WriteFile(filepath.Join(a.logsDir, name), []byte(text), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	mustShow(t, tt, "Tell Murat what happened", "Screenshots", "0/3", "Add")

	// Nothing to send yet, nor with only spaces.
	mustClick(t, tt, "Send")
	tt.Type("  ")
	mustClick(t, tt, "Send")
	if len(server.got) != 0 {
		t.Fatal("a blank feedback was sent")
	}

	mustClick(t, tt, "Your feedback")
	tt.Type("The music stopped ")
	pick(t, a, map[string][]byte{"wide.png": screenshotPNG(t, 3000, 1500), "small.png": screenshotPNG(t, 300, 400)}, "wide.png", "small.png")
	mustClick(t, tt, "Add screenshots")
	mustShow(t, tt, "2/3")
	id := a.feedback.id
	mustClick(t, tt, "Send")

	if len(server.got) != 1 {
		t.Fatalf("sent %d times", len(server.got))
	}
	got := server.got[0]
	for name, want := range map[string]string{
		"id": id, "text": "The music stopped", "platform": "desktop", "device": "laptop", "app_version": "development build",
	} {
		if got.fields[name] != want {
			t.Errorf("%s = %q, want %q", name, got.fields[name], want)
		}
	}
	if got.fields["os"] == "" {
		t.Error("the system was not named")
	}
	if len(got.images) != 2 || got.images[0] != image.Pt(2000, 1000) || got.images[1] != image.Pt(300, 400) {
		t.Errorf("images = %v", got.images)
	}
	if got.logs != "older line\nnewer line for <redacted>\n" {
		t.Errorf("logs = %q", got.logs)
	}

	// It goes back to where it was opened from and says so, and the next
	// feedback starts empty, as another one.
	if a.path() != "/stats" {
		t.Errorf("sending led to %s", a.path())
	}
	mustShow(t, tt, "Feedback sent")
	a.router.Push("/feedback")
	tt.Frame()
	mustShow(t, tt, "0/3")
	if a.feedback.text != "" || a.feedback.id == id || a.feedback.id == "" {
		t.Errorf("the next feedback starts as %q with id %q", a.feedback.text, a.feedback.id)
	}
}

// Three pictures fit: the tile goes at three and comes back when one is taken
// out.
func TestFeedbackTakesThreeImages(t *testing.T) {
	a, tt, _ := feedbackApp(t)
	shot := screenshotPNG(t, 40, 30)
	pick(t, a, map[string][]byte{"1.png": shot, "2.png": shot, "3.png": shot, "4.png": shot}, "1.png", "2.png", "3.png", "4.png")
	mustClick(t, tt, "Add screenshots")
	mustShow(t, tt, "3/3", "Only 3 screenshots fit. The rest was left out.")
	mustNotShow(t, tt, "Add", "Choose a file, or paste with Ctrl+V")

	second := a.feedback.images[1].key
	mustClick(t, tt, "Remove screenshot 2")
	mustShow(t, tt, "2/3", "Add")
	mustNotShow(t, tt, "Only 3 screenshots fit. The rest was left out.")
	for _, img := range a.feedback.images {
		if img.key == second {
			t.Error("another picture was removed")
		}
	}
}

func TestFeedbackSaysWhyAnImageWasNotAdded(t *testing.T) {
	a, tt, _ := feedbackApp(t)
	shot := screenshotPNG(t, 40, 30)
	pick(t, a, map[string][]byte{"notes.png": []byte("text"), "cut.png": shot[:60], "ok.png": shot}, "notes.png", "ok.png")
	mustClick(t, tt, "Add screenshots")
	mustShow(t, tt, "1/3", "notes.png is not a JPEG, PNG or WebP image.")

	pick(t, a, map[string][]byte{"cut.png": shot[:60]}, "cut.png")
	mustClick(t, tt, "Add screenshots")
	mustShow(t, tt, "1/3", "cut.png could not be read.")

	a.chooseImages = func(*mygo.Window) ([]string, error) { return nil, errors.New("no portal") }
	mustClick(t, tt, "Add screenshots")
	mustShow(t, tt, "1/3", "Could not open the file picker: no portal")

	// Cancelling the dialog is not an error.
	a.chooseImages = func(*mygo.Window) ([]string, error) { return nil, nil }
	mustClick(t, tt, "Add screenshots")
	mustShow(t, tt, "1/3")
	mustNotShow(t, tt, "Could not open the file picker: no portal")
}

// Pasting adds a picture whether or not the text field has the keyboard, and
// text still goes into the field, also when the clipboard has both.
func TestFeedbackPastesImagesAndText(t *testing.T) {
	a, tt, _ := feedbackApp(t)
	picture := transfer.Bytes(transfer.PNG, screenshotPNG(t, 40, 30))
	mustClick(t, tt, "Your feedback")
	tt.SetClipboardData(transfer.New(transfer.NewItem(picture)))
	tt.Key(ui.Cmd, ui.KeyV)
	tt.Frame()
	mustShow(t, tt, "1/3")

	tt.SetClipboard("pasted words")
	tt.Key(ui.Cmd, ui.KeyV)
	tt.Frame()
	tt.SetClipboardData(transfer.New(transfer.NewItem(transfer.Bytes(transfer.Text, []byte(" and a cell")), picture)))
	tt.Key(ui.Cmd, ui.KeyV)
	tt.Frame()
	mustShow(t, tt, "1/3")
	if a.feedback.text != "pasted words and a cell" {
		t.Errorf("text = %q", a.feedback.text)
	}

	mustClick(t, tt, "Remove screenshot 1") // takes the keyboard off the field
	mustShow(t, tt, "0/3")
	tt.SetClipboardData(transfer.New(transfer.NewItem(picture)))
	for range 4 {
		tt.Key(ui.Cmd, ui.KeyV)
		tt.Frame()
	}
	mustShow(t, tt, "3/3", "Only 3 screenshots fit. The rest was left out.")
	if a.feedback.text != "pasted words and a cell" {
		t.Errorf("text = %q", a.feedback.text)
	}
}

func TestFeedbackTooLongIsNotSentNorCut(t *testing.T) {
	a, tt, server := feedbackApp(t)
	tt.SetClipboard(strings.Repeat("ş", feedbackMaxText+3))
	mustClick(t, tt, "Your feedback")
	tt.Key(ui.Cmd, ui.KeyV)
	tt.Frame()
	mustShow(t, tt, "This is 3 characters too long. 5000 fit.")
	mustClick(t, tt, "Send")
	if len(server.got) != 0 {
		t.Fatal("a feedback that is too long was sent")
	}
	mustClick(t, tt, "Your feedback")
	tt.Key(ui.Cmd, ui.KeyEnd)
	for range 3 {
		tt.Key(0, ui.KeyBackspace)
	}
	tt.Frame()
	mustNotShow(t, tt, "This is 3 characters too long. 5000 fit.")
	mustClick(t, tt, "Send")
	if len(server.got) != 1 || server.got[0].fields["text"] != strings.Repeat("ş", feedbackMaxText) {
		t.Errorf("sent %d, text of %d bytes", len(server.got), len(a.feedback.text))
	}
}

// A failure keeps everything, also while the user looks at another page, and
// the retry is the same feedback to the server.
func TestFeedbackFailureKeepsTheDraftAndItsID(t *testing.T) {
	a, tt, server := feedbackApp(t)
	pick(t, a, map[string][]byte{"1.png": screenshotPNG(t, 40, 30)}, "1.png")
	mustClick(t, tt, "Add screenshots")
	mustClick(t, tt, "Your feedback")
	tt.Type("It broke")

	for status, want := range map[int]string{
		http.StatusNotFound:              "Your Meiro server is an older version that does not take feedback yet. What you wrote is still here.",
		http.StatusRequestEntityTooLarge: "This is too large for the server. Remove a screenshot and try again.",
		http.StatusTooManyRequests:       "You have sent a lot of feedback today. Try again later, what you wrote is still here.",
		http.StatusInternalServerError:   "Could not send it: the server answered with an error (500). What you wrote is still here.",
	} {
		server.status = status
		label := "Send"
		if a.feedback.err != "" {
			label = "Try again"
		}
		mustClick(t, tt, label)
		mustShow(t, tt, want, "Try again", "1/3")
	}
	url := a.settings.SyncURL
	a.settings.SyncURL = "http://127.0.0.1:1"
	mustClick(t, tt, "Try again")
	mustShow(t, tt, "Could not send it: the server could not be reached. What you wrote is still here.")
	a.settings.SyncURL = url

	a.router.Push("/home")
	tt.Frame()
	mustNotShow(t, tt, "Try again")
	a.router.Push("/feedback")
	tt.Frame()
	mustShow(t, tt, "Try again", "1/3")

	server.status = 0
	mustClick(t, tt, "Try again")
	mustShow(t, tt, "Feedback sent")
	if len(server.got) != 5 {
		t.Fatalf("the server was asked %d times", len(server.got))
	}
	for _, got := range server.got {
		if got.fields["id"] != server.got[0].fields["id"] || got.fields["text"] != "It broke" || len(got.images) != 1 {
			t.Errorf("a retry sent %q with %d images", got.fields, len(got.images))
		}
	}
}

// A session the server ended asks for a new sign in, and keeps the draft.
func TestFeedbackAsksToSignInAgain(t *testing.T) {
	a, tt, server := feedbackApp(t)
	server.status = http.StatusUnauthorized
	mustClick(t, tt, "Your feedback")
	tt.Type("It broke")
	mustClick(t, tt, "Send")
	mustShow(t, tt, "Your session ended", "Sign in to your Meiro account again to send feedback. What you wrote is still here.")

	server.status = 0
	a.sync.expired, a.sync.token = false, "NEW"
	tt.Frame()
	mustClick(t, tt, "Send")
	if len(server.got) != 2 || server.got[1].fields["text"] != "It broke" || server.got[0].fields["id"] != server.got[1].fields["id"] {
		t.Errorf("sent %v", server.got)
	}
}

// While it is on its way nothing can be sent twice or changed, and a user who
// left the page is not moved when it arrives.
func TestFeedbackIsSentOnce(t *testing.T) {
	a, tt, server := feedbackApp(t)
	mustClick(t, tt, "Your feedback")
	tt.Type("It broke")
	var held []func()
	a.run = func(work func()) { held = append(held, work) }
	mustClick(t, tt, "Send")
	mustClick(t, tt, "Send")
	mustClick(t, tt, "Your feedback")
	tt.Type(" more")
	mustClick(t, tt, "Add screenshots")
	if len(held) != 1 || a.feedback.text != "It broke" {
		t.Fatalf("%d pieces of work, text %q", len(held), a.feedback.text)
	}
	a.router.Push("/downloads")
	tt.Frame()
	held[0]()
	tt.Frame()
	mustShow(t, tt, "Feedback sent")
	if len(server.got) != 1 || a.path() != "/downloads" {
		t.Errorf("sent %d times, now on %s", len(server.got), a.path())
	}
}

// A picture still being made ready holds its place and the sending.
func TestFeedbackWaitsForItsImages(t *testing.T) {
	a, tt, server := feedbackApp(t)
	mustClick(t, tt, "Your feedback")
	tt.Type("It broke")
	shot := screenshotPNG(t, 40, 30)
	pick(t, a, map[string][]byte{"1.png": shot, "2.png": shot, "3.png": shot}, "1.png", "2.png", "3.png")
	var held []func()
	a.run = func(work func()) { held = append(held, work) }
	mustClick(t, tt, "Add screenshots")
	mustClick(t, tt, "Add screenshots") // the dialog is open already
	mustClick(t, tt, "Send")
	if len(held) != 1 {
		t.Fatalf("%d pieces of work with the dialog open", len(held))
	}
	held[0]()
	tt.Frame()
	mustNotShow(t, tt, "Add")
	mustClick(t, tt, "Send")
	if len(held) != 2 || len(server.got) != 0 {
		t.Fatalf("%d pieces of work, sent %d times", len(held), len(server.got))
	}
	held[1]()
	tt.Frame()
	mustShow(t, tt, "3/3")
	mustClick(t, tt, "Send")
	held[2]()
	if len(server.got) != 1 || len(server.got[0].images) != 3 {
		t.Errorf("sent %v", server.got)
	}
}

// The page fits a small window in both themes, without anything off its side.
func TestFeedbackFitsANarrowWindow(t *testing.T) {
	a, tt, server := feedbackApp(t)
	pick(t, a, map[string][]byte{"1.png": screenshotPNG(t, 400, 300), "2.png": screenshotPNG(t, 300, 400)}, "1.png", "2.png")
	mustClick(t, tt, "Add screenshots")
	a.settings.SetMode(m3.Light)
	mustClick(t, tt, "Your feedback")
	tt.Type("It broke")
	server.status = http.StatusNotFound // the longest message
	mustClick(t, tt, "Send")
	for _, size := range [][2]int{{860, 560}, {520, 700}} {
		tt.SetSize(size[0], size[1])
		tt.Frame()
		for _, label := range []string{"Your feedback", "Remove screenshot 2", "Add screenshots", "Try again"} {
			box, ok := tt.Find(label)
			if !ok || box.X < 0 || box.X+box.W > float32(size[0])-sheetInset || box.Y+box.H > float32(size[1]) {
				t.Errorf("%v: %q is at %+v", size, label, box)
			}
		}
	}
}
