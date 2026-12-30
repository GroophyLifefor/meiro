package main

import (
	"cmp"
	"slices"
	"strings"
	"unicode"

	"github.com/elianiva/meiro/internal/history"
	"github.com/elianiva/meiro/youtube"
)

// foldLetters writes letters as they are typed on a keyboard without them, so
// that "sarki" finds "Şarkı", and leaves apostrophes out, so that "dont" finds
// "Don't".
var foldLetters = strings.NewReplacer(
	"ı", "i", "ş", "s", "ğ", "g", "ç", "c", "ö", "o", "ü", "u",
	"â", "a", "à", "a", "á", "a", "ä", "a", "ã", "a", "å", "a",
	"é", "e", "è", "e", "ê", "e", "ë", "e", "î", "i", "í", "i", "ì", "i", "ï", "i",
	"ô", "o", "ó", "o", "ò", "o", "õ", "o", "û", "u", "ú", "u", "ù", "u", "ñ", "n",
	"'", "", "’", "",
)

// searchWords are the words of a text in lower case, without accents.
func searchWords(text string) []string {
	return strings.FieldsFunc(foldLetters.Replace(strings.ToLower(text)), func(r rune) bool {
		return !unicode.IsLetter(r) && !unicode.IsDigit(r) && !unicode.IsMark(r)
	})
}

// startsWords says every word of the query begins a word of the text.
func startsWords(text, query []string) bool {
	for _, want := range query {
		if !slices.ContainsFunc(text, func(word string) bool { return strings.HasPrefix(word, want) }) {
			return false
		}
	}
	return len(query) > 0
}

// listenedMatches are the songs of the history whose title or artist the query
// matches, the most played first and, among equals, the last played. A song
// that was only skipped is left out.
func listenedMatches(entries []history.Entry, query string, limit int) []youtube.MusicItem {
	words := searchWords(query)
	if len(words) == 0 {
		return nil
	}
	type listened struct {
		plays, last int
	}
	songs := map[string]*listened{}
	for i, e := range entries {
		if e.VideoID == "" || !history.Counted(e) {
			continue
		}
		key := e.Source + "\x00" + e.VideoID
		if song, ok := songs[key]; ok {
			song.plays, song.last = song.plays+1, i
			continue
		}
		if startsWords(searchWords(e.Title+" "+e.Artist), words) {
			songs[key] = &listened{plays: 1, last: i}
		}
	}
	found := make([]*listened, 0, len(songs))
	for _, song := range songs {
		found = append(found, song)
	}
	slices.SortFunc(found, func(x, y *listened) int {
		return cmp.Or(cmp.Compare(y.plays, x.plays), cmp.Compare(y.last, x.last))
	})
	items := make([]youtube.MusicItem, 0, min(limit, len(found)))
	for _, song := range found[:min(limit, len(found))] {
		items = append(items, historyItem(entries[song.last]))
	}
	return items
}
