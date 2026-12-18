package engine

import (
	"testing"

	"github.com/watzon/sayso/mobile/core/touch"
)

func TestMissedSpaceOverN(t *testing.T) {
	f := newField(t, "")
	if err := f.e.SetLayout(touch.QWERTY(38.4, 56)); err != nil {
		t.Fatal(err)
	}
	l := f.e.layout
	f.typeText("one of")
	x, y := l.Center(l.LetterKey('n'))
	r := f.e.OnTouch(x, y+9, false)
	if r.Code != 'n' {
		t.Fatalf("expected missed space, got %+v", r)
	}
	f.text += "n"
	f.typeText("the ")
	f.check("one of the ")
}

func TestTopRowDrift(t *testing.T) {
	f := newField(t, "")
	e := f.e
	e.SetFlags(FlagNoAutocorrect)
	for range 12 {
		for _, c := range []byte("eat") {
			k := e.layout.LetterKey(c)
			x, y := e.layout.Center(k)
			if e.layout.Row(k) == 0 {
				y += 14
			} else {
				y -= 8
			}
			e.OnTouch(x, y, false)
		}
		e.TypeChar(' ')
	}
	f.tap('e')
	_, hy := e.tm.Offset(e.layout.LetterKey('h'))
	if hy >= 0 {
		t.Errorf("unseen home key inherited top row: %.2f", hy)
	}
	if err := e.SetLayout(touch.QWERTY(38.4, 56)); err != nil {
		t.Fatal(err)
	}
	k := e.layout.LetterKey('r')
	_, dy := e.tm.Offset(k)
	if dy < 12 || dy > 15 {
		t.Errorf("top row shift after resize %.2f", dy)
	}
	x, y := e.layout.Center(k)
	if r := e.OnTouch(x, y+31, false); r.Code != 'r' {
		t.Errorf("row crossing: %+v", r)
	}
}

func TestPhoneRowCrossings(t *testing.T) {
	for _, drift := range []float32{10, 15} {
		e := newField(t, "").e
		if err := e.SetLayout(touch.QWERTY(38.4, 56)); err != nil {
			t.Fatal(err)
		}
		e.SetFlags(FlagNoAutocorrect)
		for range 16 {
			for _, c := range []byte("top") {
				x, y := e.layout.Center(e.layout.LetterKey(c))
				e.OnTouch(x, y+drift, false)
			}
			e.TypeChar(' ')
		}
		x, y := e.layout.Center(e.layout.LetterKey('t'))
		if r := e.OnTouch(x, y+28+drift-3, false); r.Code != 't' {
			t.Errorf("drift %.1f: row crossing %+v", drift, r)
		}
	}
}
