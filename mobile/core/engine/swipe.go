package engine

import (
	"slices"
	"strings"
	"unicode/utf8"

	"github.com/watzon/sayso/mobile/core/decoder"
	"github.com/watzon/sayso/mobile/core/gesture"
	"github.com/watzon/sayso/mobile/core/textrules"
)

type swipeCommit struct {
	text    string // includes only the leading space inserted by this swipe
	choices [3]Suggestion
	count   int
}

// OnSwipe commits a completed gesture (x, y, relative milliseconds per point).
// A rejected gesture makes no edit. The trace is never retained or learned.
func (e *Engine) OnSwipe(trace []float32, shifted bool) Action {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.flags&FlagNoSuggest != 0 {
		return Action{}
	}
	personal := e.dec.Personal()
	var bonus decoder.Bonus = &e.bonus
	if e.flags&FlagPrivacy != 0 {
		personal = nil
		bonus = nil
	}
	ctx := e.dec.Context()
	if len(e.typed) > 0 {
		// The tapped word becomes the previous word, not a prefix of the swipe.
		w1, w2, _ := e.lastWords(len(e.before))
		current := e.model.NewContext(w1, w2)
		ctx = &current
		bonus = nil
	}
	top, n := gesture.Match(trace, e.layout, e.model, personal, ctx, bonus)
	if n == 0 {
		return Action{}
	}
	var swipe swipeCommit
	for i, c := range top[:n] {
		w := e.candText(c)
		if shifted {
			w = textrules.CapitalizeFirst(w)
		}
		swipe.choices[i] = Suggestion{Text: w, Score: c.Total}
	}
	swipe.count = n
	swipe.text = swipe.choices[0].Text
	if r, _ := utf8.DecodeLastRune(e.before); isWordChar(r) {
		swipe.text = " " + swipe.text
	}
	e.confirmPending()
	e.lastValid, e.autoSpace, e.reopenedOK, e.edited = false, false, false, false
	e.resetWord()
	e.appendBefore(swipe.text)
	e.refreshContext()
	e.swipe = swipe
	return replaceAction("", swipe.text)
}

func (e *Engine) swipeSuggestions(n int) []Suggestion {
	e.nsugs = min(max(n, 0), e.swipe.count)
	return slices.Clone(e.swipe.choices[:e.nsugs])
}

func (e *Engine) pickSwipe(i int) Action {
	if i < 0 || i >= e.nsugs {
		return Action{}
	}
	text := e.swipe.choices[i].Text
	if strings.HasPrefix(e.swipe.text, " ") {
		text = " " + text
	}
	act := e.undoSwipe()
	act.Text = text
	e.appendBefore(text)
	e.refreshContext()
	e.swipe = swipeCommit{text: text}
	return act
}

func (e *Engine) undoSwipe() Action {
	written := e.swipe.text
	e.swipe = swipeCommit{}
	e.before = e.before[:len(e.before)-len(written)]
	e.nsugs = 0
	e.refreshContext()
	return replaceAction(written, "")
}
