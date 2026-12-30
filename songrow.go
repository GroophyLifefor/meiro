package main

import (
	"strconv"

	"github.com/egoist/mygo/ui"
	meirosync "github.com/elianiva/meiro/internal/sync"
	"github.com/elianiva/meiro/m3"
	"github.com/elianiva/meiro/youtube"
)

// songOptions shape a row of a song.
type songOptions struct {
	// number shows a place in the list where the artwork would be.
	number int
	// list names the list the row belongs to, so that the same song in two
	// lists, as in the queue behind a page of quick picks, is two rows with
	// two keys rather than one shared menu.
	list     string
	position int
	// track is the exact occurrence in the queue. It differs from position
	// when a playlist search hides entries before this row.
	track int
	// inset puts the row in from the edges of the page, as the rows of a
	// page of songs are; rows in a shelf sit flush.
	inset bool
	// related plays the row's song from the related songs of the one playing,
	// rather than from the page.
	related bool
	// compact fits queue rows in the tray mini player.
	compact bool
	// doublePress makes a song that is not playing start only on a double
	// press, as the rows of a playlist do, so a stray press does not change
	// the song.
	doublePress bool
	// note is a muted line under the subtitle, such as when and where a play
	// of the listening history happened. A row with one is taller.
	note string
	// dim fades the whole row, for a play the stats do not count, or one that
	// is over.
	dim bool
	// played is a song played before, above the queue: it is never the one
	// playing, and choosing it plays it again without giving up the queue.
	played bool
}

// songKey identifies a row of a song in its list, for the element tree and
// for the menu state that a row opens.
func songKey(item youtube.MusicItem, o songOptions) string {
	return itemKey("song", item) + "\x00" + strconv.Itoa(o.number) + "\x00" + o.list + "#" + strconv.Itoa(o.position)
}

// playingRow says whether a row is picked out as the one playing. In the
// queue, which can hold the same song twice, it is the place that plays; in
// every other list it is the song playing, by its own ID.
func (a *app) playingRow(item youtube.MusicItem, o songOptions) bool {
	if !item.IsTrack() || o.played {
		return false
	}
	if o.list == "queue" {
		return o.position == a.queue.index
	}
	return item.Key() == a.current.Key()
}

// rowClicked reports a click on a row: on main, its button, or on the space the
// row leaves round it and its other buttons, which lights up with the row and
// so has to answer as the row does.
func rowClicked(row, main ui.Element) (clicked bool, mods ui.Modifiers) {
	onRow, onMain := row.Clicked(), main.Clicked()
	if onMain {
		return true, main.ClickModifiers()
	}
	return onRow, row.ClickModifiers()
}

// songRow shows a song, an album, an artist or a playlist as a row: artwork,
// name over details, and the length. The song playing is picked out in a
// tonal container with dancing bars.
func (a *app) songRow(c *ui.Context, item youtube.MusicItem, queue []youtube.MusicItem, o songOptions) {
	sc := m3.Of(c).Scheme
	isSong := item.IsTrack()
	playing := a.playingRow(item, o)
	selected, queueCursor := false, false
	if o.list == "queue" {
		rows := a.queueRows()
		queueRow := rows.rowOf(o.position)
		selected = a.nowPlaying.queueSelection.Has(rows.key(queueRow))
		queueCursor = a.nowPlaying.queueList.Focused(c) && a.nowPlaying.queueSelectionCursor == queueRow
	}
	key := songKey(item, o)
	height, artSize, padding, gap, iconSize := float32(rowHeight), float32(48), float32(8), float32(12), float32(24)
	titleRole, subtitleRole := m3.BodyLarge, m3.BodyMedium
	artPixels := 128
	// An episode on its show's page says what it is about under its title,
	// as YouTube Music's does, so its row is taller and its picture larger.
	described := o.inset && item.Description != ""
	switch {
	case o.compact:
		height, artSize, padding, gap, iconSize, artPixels = 44, 32, 4, 8, 20, 96
		titleRole, subtitleRole = m3.TitleSmall, m3.BodySmall
	case described:
		height, artSize, gap, artPixels = 120, 96, 16, 256
	case o.note != "":
		height = 80
	}
	row := ui.Row(c.Key(key))
	row.Height(height).Shrink(0).Padding(padding, 8).Gap(4).AlignItems(ui.Center).Radius(m3.Large).Cursor(ui.CursorPointer)
	if o.inset {
		row.Margin(0, pageGutter-8)
	}
	if o.dim {
		row.Opacity(0.55)
	}
	container := ui.Transparent
	if playing {
		container = sc.SecondaryContainer
	}
	var main, menuButton, menuAnchor ui.Element
	hasAnchor := false
	sourceSwitched := false
	row.Children(func() {
		main = ui.ButtonBase(c.Key(key + "-activate")).FocusRing(false)
		hovered := row.Hovered()
		main.Grow(1).Basis(0).MinWidth(0).Height(height - 2*padding).Gap(gap).AlignItems(ui.Center).
			Radius(m3.Large).Cursor(ui.CursorPointer).Label(item.Title).Background(ui.Transparent)
		row.Background(m3.StateFill(container, sc.OnSurface, hovered && !playing, main.Pressed() || row.Pressed(), false))
		// The list already outlines an unselected cursor. Selected rows and
		// the row's own button need one outline around the whole row instead.
		if main.FocusVisible() || queueCursor && selected {
			focusColor := sc.Primary
			if selected && !playing {
				focusColor = sc.OnPrimary
			}
			row.DrawOver(func(p *ui.Painter, r ui.Rect) {
				p.Stroke(ui.Rect{X: r.X + 1, Y: r.Y + 1, W: r.W - 2, H: r.H - 2}, focusColor, m3.Large, 2)
			})
		}
		main.Children(func() {
			titleColour, subColour := sc.OnSurface, sc.OnSurfaceVariant
			if playing {
				titleColour, subColour = sc.OnSecondaryContainer, sc.OnSecondaryContainer.Alpha(0.8)
			} else if selected {
				titleColour, subColour = sc.OnPrimary, sc.OnPrimary.Alpha(0.8)
			}
			if o.number > 0 {
				ui.Row(c).Size(artSize, artSize).Shrink(0).Center().Children(func() {
					switch {
					case playing && a.loading():
						m3.LoadingIndicatorIn(c, iconSize, sc.Primary)
					case playing:
						m3.Equalizer(c, 18, a.player.Playing(), sc.Primary)
					case hovered && isSong:
						ui.Icon(c, m3.IconPlay).FontSize(iconSize).TextColor(sc.OnSurface)
					default:
						m3.Text(c, m3.BodyLarge, strconv.Itoa(o.number)).TextColor(sc.OnSurfaceVariant)
					}
				})
			} else {
				a.art(c, item.Thumbnail, artPixels, artSize, artRadius(item, m3.Medium), func() {
					if isSong && (playing || hovered) {
						ui.Box(c).Fill().Attach(ui.AnchorTopLeft, ui.AnchorTopLeft).Radius(artRadius(item, m3.Medium)).Center().Background(sc.Scrim.Alpha(0.45)).Children(func() {
							switch {
							case playing && a.loading():
								m3.LoadingIndicatorIn(c, iconSize, ui.RGB(255, 255, 255))
							case playing:
								m3.Equalizer(c, 18, a.player.Playing(), ui.RGB(255, 255, 255))
							default:
								ui.Icon(c, m3.IconPlay).FontSize(iconSize).TextColor(ui.RGB(255, 255, 255))
							}
						})
					}
					if item.IsVideo() {
						m3.VideoBadge(c, artSize)
					}
				})
			}
			ui.Column(c).Grow(1).MinWidth(0).Gap(0).Children(func() {
				title := m3.Text(c, titleRole, item.Title).SingleLine().Tooltip(item.Title).TextColor(titleColour)
				if playing {
					title.FontWeight(600)
				}
				if described {
					m3.Text(c, m3.BodyMedium, item.Description).MaxLines(2).TextColor(subColour).Padding(2, 0)
				}
				if item.Subtitle != "" {
					m3.Text(c, subtitleRole, item.Subtitle).SingleLine().Tooltip(item.Subtitle).TextColor(subColour)
				}
				if o.note != "" {
					m3.Text(c, m3.BodySmall, o.note).SingleLine().Tooltip(o.note).TextColor(subColour).FontFeatures("tnum")
				}
			})
			// Every song says whether it is kept as a download, and what its
			// MusicBrainz link is, and offers to make one, wherever it is
			// shown. The small queue of the mini player has no room for them.
			if isSong && !o.compact {
				a.downloadedMark(c, item)
				if a.linkControls(c, item) {
					sourceSwitched = true
				}
			}
			if source, ok := a.sourceFor(item); ok && isPreview(item, source) {
				previewChip(c)
			}
			switch {
			case item.Duration != "":
				m3.Text(c, m3.BodyMedium, item.Duration).SingleLine().Width(48).TextAlign(ui.End).
					TextColor(subColour).Shrink(0).FontFeatures("tnum")
			case !isSong:
				ui.Icon(c, m3.IconChevronRight).FontSize(24).TextColor(sc.OnSurfaceVariant)
			}
			// A track more than one source holds shows a mark for each of
			// them, so the row says where it can play from and lets the
			// listener switch between them.
			if a.sourceBadges(c, item) {
				sourceSwitched = true
			}
			// A menu the pointer opened points at the pointer; one the menu
			// button opened points at the button.
			menuAnchor, hasAnchor = a.menu.pointerAnchor(c, key)
		})
		// Keep the button in the focus order even while its dots are hidden.
		// Removing it when the main button loses focus strands Tab here.
		menuContainer := ui.Transparent
		if selected && !playing {
			menuContainer = sc.SurfaceContainerHighest
		}
		menuButton = m3.IconButton(c, m3.IconButtonSpec{
			Icon: m3.IconMore, Label: "More options for " + item.Title, Key: key + "-menu",
			Container: menuContainer,
		})
		if !main.FocusVisible() && !menuButton.FocusVisible() && !a.menu.opened(key) && (!hovered || o.list == "queue" || o.played) {
			menuButton.Opacity(0).PassThrough()
		}
	})
	onMain, onRow, onMenu := main.RightClicked(), row.RightClicked(), menuButton.RightClicked()
	pointer := onMain || onRow || onMenu
	if menuButton.Clicked() || pointer || main.Shortcut(ui.Shift, ui.KeyF10) {
		// Read the pointer only when opening, so dragging the row still works.
		x, y, _ := main.PointerPosition()
		a.menu.show(key, pointer, x, y)
	}
	if a.menu.owns(key) {
		anchor := a.menu.anchor(menuButton, menuAnchor, hasAnchor)
		if isSong {
			a.songMenu(c, anchor, key, item, o)
		} else {
			// A row of an album, an artist or a playlist is a row of
			// something that opens a page, as a card in a shelf is, and
			// offers what that card's menu does.
			a.cardMenu(c, anchor, key, item, queue)
		}
	}
	if clicked, mods := rowClicked(row, main); clicked && !sourceSwitched {
		if o.list == "queue" {
			if mods&(ui.Cmd|ui.Shift) != 0 {
				a.selectQueueRow(o.position, mods)
				return
			}
			a.clearQueueSelection()
		}
		if playing && isSong {
			a.pressPlaying(item)
			return
		}
		if o.doublePress && isSong && !a.pressedTwice(item) {
			return
		}
		switch {
		case o.list == "queue":
			a.playQueueAt(o.position)
		case o.played:
			a.replay(item)
		case o.related:
			a.playAs(meirosync.Origin{Kind: meirosync.OriginRelated}, item, queue, o.position, youtube.UpNextOptions{}, "Related")
		case o.track >= 0:
			a.activateAt(item, queue, o.track)
		default:
			a.activate(item, queue)
		}
	}
}
