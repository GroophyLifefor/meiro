package main

import (
	"context"
	"errors"
	"fmt"
	"image"
	"log"
	"net/http"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/transfer"
	"github.com/egoist/mygo/ui"

	"github.com/elianiva/meiro/internal/applog"
	"github.com/elianiva/meiro/internal/keymap"
	"github.com/elianiva/meiro/internal/report"
	"github.com/elianiva/meiro/internal/screenshot"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/m3"
)

const (
	// feedbackMaxText is how many characters the server takes, and
	// feedbackMaxImages how many pictures.
	feedbackMaxText   = 5000
	feedbackMaxImages = 3
	// feedbackTimeout bounds the request, which carries megabytes.
	feedbackTimeout = 60 * time.Second
	// feedbackTileWidth and feedbackTileHeight are the size of a picture on
	// the page. Its thumbnail has more pixels, for a sharp display.
	feedbackTileWidth  = 88
	feedbackTileHeight = 120
	feedbackThumbScale = 3
)

// feedbackState is the feedback being written. It outlives the page, so
// leaving the page and a failed send both keep it, until it is sent.
type feedbackState struct {
	// id is made as the page opens and kept until the feedback is sent: a
	// retry sends the same one, so the server never takes it twice.
	id     string
	text   string
	images []feedbackImage
	// nextKey numbers the pictures, to tell them apart as others come and go.
	nextKey int
	// choosing is set while the file dialog is open, and adding counts the
	// pictures being made ready, which have a place already.
	choosing bool
	adding   int
	// send is busy while the feedback is on its way.
	send task
	// err is why sending failed, and imageErr why a picture was not added.
	err, imageErr string
}

// feedbackImage is a picture added to the feedback, ready to send.
type feedbackImage struct {
	key   int
	jpeg  []byte
	thumb *ui.Bitmap
}

// free is how many more pictures fit.
func (f *feedbackState) free() int { return feedbackMaxImages - len(f.images) - f.adding }

// tooLong is how many characters the text is over what the server takes.
func (f *feedbackState) tooLong() int {
	return max(utf8.RuneCountInString(strings.TrimSpace(f.text))-feedbackMaxText, 0)
}

// ready says there is a feedback to send, and nothing it waits for.
func (f *feedbackState) ready() bool {
	return strings.TrimSpace(f.text) != "" && f.tooLong() == 0 && f.adding == 0 && !f.choosing && !f.send.busy()
}

// openFeedback runs as the page opens. A draft left there keeps its ID.
func (a *app) openFeedback() {
	if a.feedback.id == "" {
		a.feedback.id = meirosync.NewID()
	}
}

// feedbackSource is a picture to add: what to call it in a message, and how to
// read it.
type feedbackSource struct {
	name string
	read func() ([]byte, error)
}

// openImageDialog asks for pictures with the system's file dialog. It returns
// none when the user cancels.
func openImageDialog(parent *mygo.Window) ([]string, error) {
	return mygo.Dialog.Open(mygo.OpenDialogOptions{
		Parent: parent, Title: "Add screenshots", Multiple: true,
		Filters: []mygo.FileFilter{{Name: "Images", Extensions: []string{"jpg", "jpeg", "png", "webp"}}},
	})
}

// chooseFeedbackImages adds the pictures the user picks in the file dialog.
func (a *app) chooseFeedbackImages() {
	f := &a.feedback
	if f.choosing || f.send.busy() || f.free() <= 0 {
		return
	}
	f.choosing, f.imageErr = true, ""
	choose, parent := a.chooseImages, a.desktop.window()
	type choice struct {
		paths []string
		err   error
	}
	spawn(a, func() choice {
		paths, err := choose(parent)
		return choice{paths, err}
	}, func(c choice) {
		f.choosing = false
		if c.err != nil {
			f.imageErr = "Could not open the file picker: " + firstLine(c.err.Error())
			return
		}
		sources := make([]feedbackSource, 0, len(c.paths))
		for _, path := range c.paths {
			sources = append(sources, feedbackSource{filepath.Base(path), func() ([]byte, error) { return screenshot.ReadFile(path) }})
		}
		a.addFeedbackImages(sources)
	})
}

// pasteFeedbackImage adds the picture on the clipboard, and reports whether
// there is one.
func (a *app) pasteFeedbackImage(services ui.Services) bool {
	if !slices.Contains(services.ClipboardFormats(), transfer.PNG) {
		return false
	}
	data, err := services.ReadClipboardData(transfer.PNG).Read(transfer.PNG)
	a.addFeedbackImages([]feedbackSource{{"The image on the clipboard", func() ([]byte, error) {
		if err != nil {
			return nil, fmt.Errorf("%w: %w", screenshot.ErrBroken, err)
		}
		return data, nil
	}}})
	return true
}

// addFeedbackImages makes pictures ready to send, off the main thread, and adds
// them, as many as there is room for.
func (a *app) addFeedbackImages(sources []feedbackSource) {
	f := &a.feedback
	if len(sources) == 0 || f.send.busy() {
		return
	}
	f.imageErr = ""
	if free := max(f.free(), 0); len(sources) > free {
		sources = sources[:free]
		f.imageErr = "Only " + strconv.Itoa(feedbackMaxImages) + " screenshots fit. The rest was left out."
	}
	if len(sources) == 0 {
		return
	}
	f.adding += len(sources)
	type result struct {
		images []feedbackImage
		err    string
	}
	spawn(a, func() result {
		var out result
		for _, source := range sources {
			picture, err := prepareFeedbackImage(source)
			if err != nil {
				log.Printf("feedback: adding a screenshot: %v", err)
				out.err = source.name + " " + screenshotProblem(err) + "."
				continue
			}
			out.images = append(out.images, feedbackImage{jpeg: picture.JPEG, thumb: ui.NewBitmap(picture.Thumb)})
		}
		return out
	}, func(r result) {
		f.adding -= len(sources)
		for _, img := range r.images {
			f.nextKey++
			img.key = f.nextKey
			f.images = append(f.images, img)
		}
		if r.err != "" {
			f.imageErr = r.err
		}
	})
}

func prepareFeedbackImage(source feedbackSource) (screenshot.Picture, error) {
	data, err := source.read()
	if err != nil {
		return screenshot.Picture{}, err
	}
	return screenshot.Prepare(data, image.Pt(feedbackTileWidth*feedbackThumbScale, feedbackTileHeight*feedbackThumbScale))
}

// screenshotProblem is why a picture was not added, without the details, which
// are for the log.
func screenshotProblem(err error) string {
	for _, known := range []error{screenshot.ErrFormat, screenshot.ErrTooLarge} {
		if errors.Is(err, known) {
			return known.Error()
		}
	}
	return screenshot.ErrBroken.Error()
}

// removeFeedbackImage takes a picture out of the feedback.
func (a *app) removeFeedbackImage(key int) {
	f := &a.feedback
	f.images = slices.DeleteFunc(f.images, func(img feedbackImage) bool { return img.key == key })
	f.imageErr = ""
}

// sendFeedback sends the feedback with the app's log. If that fails the page
// keeps all of it, to send again.
func (a *app) sendFeedback() {
	f := &a.feedback
	if !f.ready() {
		return
	}
	f.err, f.imageErr = "", ""
	if a.sync.token == "" {
		// The saved session has not been read yet, or could not be.
		a.loadSyncToken()
		if a.sync.token == "" {
			f.err = "Meiro is not connected to your account yet. Try again in a moment."
			return
		}
	}
	feedback := meirosync.Feedback{
		ID: f.id, Text: strings.TrimSpace(f.text), Device: a.device,
		AppVersion: report.Info{App: mygo.App.Version()}.Version(),
	}
	for _, img := range f.images {
		feedback.Images = append(feedback.Images, img.jpeg)
	}
	client := &meirosync.Client{BaseURL: a.settings.SyncURL, Token: a.sync.token, HTTP: &http.Client{Timeout: feedbackTimeout}}
	logs := a.logsDir
	startTask(a, &f.send, noTimeout, func(ctx context.Context) (struct{}, error) {
		feedback.OS = report.System()
		if logs != "" {
			packed, err := applog.Bundle(logs)
			if err != nil {
				log.Printf("feedback: reading the log, sending without it: %v", err)
			}
			feedback.Logs = packed
		}
		return struct{}{}, client.SendFeedback(ctx, feedback)
	}, func(_ struct{}, err error) {
		if err != nil {
			log.Printf("feedback: %v", err)
			// Without a session the page asks for a new sign in instead.
			if !a.endSyncSession(err) {
				f.err = feedbackMessage(err)
			}
			return
		}
		a.feedback = feedbackState{}
		a.notice = "Feedback sent"
		if r, _ := a.route(); r.id == routeFeedback {
			a.router.Back()
		}
	})
}

// feedbackMessage turns a failed send into a line for the page.
func feedbackMessage(err error) string {
	var api *meirosync.APIError
	if !errors.As(err, &api) {
		return "Could not send it: the server could not be reached. What you wrote is still here."
	}
	switch api.Status {
	case http.StatusUnauthorized:
		return sessionEndedMessage
	case http.StatusNotFound:
		return "Your Meiro server is an older version that does not take feedback yet. What you wrote is still here."
	case http.StatusRequestEntityTooLarge:
		return "This is too large for the server. Remove a screenshot and try again."
	case http.StatusTooManyRequests:
		return "You have sent a lot of feedback today. Try again later, what you wrote is still here."
	}
	return "Could not send it: the server answered with an error (" + strconv.Itoa(api.Status) + "). What you wrote is still here."
}

// feedbackCard leads from the settings to the feedback page.
func (a *app) feedbackCard(c *ui.Context) {
	a.settingsCard(c, "Feedback", m3.IconFeedback, func() {
		ui.Row(c).Gap(16).AlignItems(ui.Center).Children(func() {
			settingLabel(c, "Something wrong, or an idea?", "Write it down and it goes to Murat.").Grow(1)
			if m3.Button(c, m3.ButtonSpec{Label: "Give feedback", Kind: m3.Tonal, Size: m3.Medium56, Key: "give-feedback"}).Clicked() {
				a.navigate(routeFeedback)
			}
		})
	})
}

// feedbackPage is where the user writes to the people who make Meiro, with
// screenshots. It needs the Meiro account.
func (a *app) feedbackPage(c *ui.Context) {
	if a.settings.SyncEmail == "" || a.sync.expired {
		a.feedbackSignIn(c)
		return
	}
	f := &a.feedback
	// A paste into the text field comes to the field first.
	if c.Shortcut(ui.Cmd, ui.KeyV) {
		a.pasteFeedbackImage(c.Services())
	}
	ui.Scroll(c).Grow(1).Padding(0, pageGutter, a.clearance()).Children(func() {
		a.settingsCard(c, "Tell Murat what happened", m3.IconFeedback, func() {
			a.feedbackText(c)
			a.feedbackImages(c)
			// The error shares the button's row, so the button stays where it
			// was pressed and in view in a low window.
			ui.Row(c).Gap(12).Justify(ui.End).AlignItems(ui.Center).Children(func() {
				if f.err != "" {
					feedbackError(c, f.err)
				}
				if f.send.busy() {
					m3.LoadingIndicator(c, 40, false)
				}
				label := "Send"
				if f.err != "" {
					label = "Try again"
				}
				if m3.Button(c, m3.ButtonSpec{Label: label, Size: m3.Medium56, Disabled: !f.ready(), Key: "send-feedback"}).Clicked() {
					a.sendFeedback()
				}
			})
		})
	})
}

// feedbackSignIn is the page without a Meiro account to send from.
func (a *app) feedbackSignIn(c *ui.Context) {
	title, body := "Sign in to send feedback", "Feedback is sent with your Meiro account."
	if a.sync.expired {
		title, body = "Your session ended", "Sign in to your Meiro account again to send feedback."
	}
	if strings.TrimSpace(a.feedback.text) != "" || len(a.feedback.images) > 0 {
		body += " What you wrote is still here."
	}
	ui.Column(c).Fill().Center().Children(func() {
		a.message(c, m3.IconFeedback, title, body, "Sign in", func() {
			// The sign-in form is the first card of Settings, so the page opens
			// at its top and not where it was left.
			a.pages.Delete(routeByID(routeSettings).path(""))
			a.navigate(routeSettings)
		})
	})
}

// feedbackText is the field the feedback is written in. It grows with the
// text, and takes a pasted image as a screenshot.
func (a *app) feedbackText(c *ui.Context) {
	f := &a.feedback
	sc := m3.Of(c).Scheme
	ui.Column(c).Gap(8).Children(func() {
		services := c.Services()
		input := ui.TextAreaBase(c.Key("feedback-text"), &f.text).Lines(5, 12).
			Padding(14, 16).Radius(m3.Large).Background(sc.SurfaceContainerHigh).Border(2, ui.Transparent).
			TextColor(sc.OnSurface).FontSize(16).Label("Your feedback").
			Placeholder("What happened, and what did you expect?").
			ReadOnly(f.send.busy()).AutoFocus().
			OnPaste(func(text string) bool { return text == "" && a.pasteFeedbackImage(services) })
		if input.Focused() {
			input.Border(2, sc.Primary)
		}
		if n := f.tooLong(); n > 0 {
			m3.Text(c, m3.BodyMedium, "This is "+strconv.Itoa(n)+" characters too long. "+strconv.Itoa(feedbackMaxText)+" fit.").TextColor(sc.Error)
		}
	})
}

// feedbackImages is the row of screenshots, with a tile that adds one while
// there is room.
func (a *app) feedbackImages(c *ui.Context) {
	f := &a.feedback
	sc := m3.Of(c).Scheme
	ui.Column(c).Gap(10).Children(func() {
		ui.Row(c).AlignItems(ui.Center).Children(func() {
			m3.EmphasizedText(c, m3.TitleSmall, "Screenshots").Grow(1)
			m3.Text(c, m3.BodyMedium, strconv.Itoa(len(f.images))+"/"+strconv.Itoa(feedbackMaxImages)).TextColor(sc.OnSurfaceVariant)
		})
		ui.Row(c).Gap(12).AlignItems(ui.Center).Wrap().Children(func() {
			for i, img := range f.images {
				a.feedbackThumb(c, i+1, img)
			}
			for i := range f.adding {
				ui.Box(c.Key("adding-"+strconv.Itoa(i))).Size(feedbackTileWidth, feedbackTileHeight).Shrink(0).
					Radius(m3.Medium).Background(sc.SurfaceContainerHighest).Center().Children(func() {
					m3.LoadingIndicator(c, 40, false)
				})
			}
			if f.free() <= 0 {
				return
			}
			a.feedbackAddTile(c)
			m3.Text(c, m3.BodyMedium, "Choose a file, or paste with "+keymap.CmdLabel(keymap.OS())+"+V").
				Padding(0, 0, 0, 6).MinWidth(0).TextColor(sc.OnSurfaceVariant)
		})
		if f.imageErr != "" {
			m3.Text(c, m3.BodyMedium, f.imageErr).TextColor(sc.Error).MaxLines(3)
		}
	})
}

// feedbackThumb is one screenshot, with the button that takes it out.
func (a *app) feedbackThumb(c *ui.Context, place int, img feedbackImage) {
	sc := m3.Of(c).Scheme
	number := strconv.Itoa(place)
	ui.Box(c.Key("shot-"+strconv.Itoa(img.key))).Size(feedbackTileWidth, feedbackTileHeight).Shrink(0).Children(func() {
		ui.Image(c, img.thumb).Fill().Fit(ui.Cover).Radius(m3.Medium).Border(1, sc.OutlineVariant).Label("Screenshot " + number)
		if a.feedback.send.busy() {
			return
		}
		ui.Box(c).Absolute().Top(4).Right(4).Size(28, 28).Children(func() {
			if m3.IconButton(c, m3.IconButtonSpec{
				Icon: m3.IconClose, Label: "Remove screenshot " + number, Dimension: 28, Key: "remove",
				Container: sc.InverseSurface, Content: sc.InverseOnSurface,
			}).Clicked() {
				a.removeFeedbackImage(img.key)
			}
		})
	})
}

// feedbackAddTile opens the file dialog.
func (a *app) feedbackAddTile(c *ui.Context) {
	sc := m3.Of(c).Scheme
	off := a.feedback.choosing || a.feedback.send.busy()
	content := sc.OnSurfaceVariant
	if off {
		content = sc.OnSurface.Alpha(m3.StateDisable)
	}
	tile := ui.ButtonBase(c.Key("add-screenshot"))
	tile.Size(feedbackTileWidth, feedbackTileHeight).Shrink(0).Center().Gap(6).Radius(m3.Medium).
		Border(1, sc.Outline).BorderStyle(ui.BorderDashed).Cursor(ui.CursorPointer).Label("Add screenshots").Disabled(off).
		Background(m3.StateFill(ui.Transparent, sc.OnSurface, tile.Hovered() && !off, tile.Pressed(), tile.FocusVisible())).
		Children(func() {
			ui.Column(c).Gap(6).AlignItems(ui.Center).Children(func() {
				ui.Icon(c, m3.IconAddPhoto).FontSize(24).TextColor(content)
				m3.Text(c, m3.BodyMedium, "Add").TextColor(content)
			})
		})
	if tile.Clicked() {
		a.chooseFeedbackImages()
	}
}

// feedbackError says why the feedback was not sent.
func feedbackError(c *ui.Context, text string) {
	sc := m3.Of(c).Scheme
	ui.Row(c).Grow(1).MinWidth(0).Gap(12).Padding(12, 14).AlignItems(ui.Center).Radius(m3.Large).Background(sc.ErrorContainer).Children(func() {
		ui.Icon(c, m3.IconError).FontSize(20).TextColor(sc.OnErrorContainer)
		m3.Text(c, m3.BodyMedium, text).Grow(1).MinWidth(0).MaxLines(5).TextColor(sc.OnErrorContainer)
	})
}
