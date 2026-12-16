package engine

import (
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/watzon/sayso/mobile/core/touch"
)

func swipeTrace(e *Engine, w string) []float32 {
	var trace []float32
	for i, c := range []byte(w) {
		x, y := e.layout.Center(e.layout.LetterKey(c))
		trace = append(trace, x, y, float32(i)*80)
	}
	return trace
}

func TestSwipeEditing(t *testing.T) {
	f := newField(t, "")
	e := f.e
	hello, world := swipeTrace(e, "hello"), swipeTrace(e, "world")
	f.apply(e.OnSwipe(hello, true), "")
	f.check("Hello")
	f.apply(e.OnSwipe(world, false), "")
	f.check("Hello world")
	e.SetContext(f.text)
	f.backspace()
	f.check("Hello")
	f.tap(',')
	f.apply(e.OnSwipe(world, false), "")
	f.check("Hello,world")
	f.backspace()
	f.check("Hello,")
	f.tap(' ')
	f.apply(e.OnSwipe(world, false), "")
	f.check("Hello, world")
	f.backspace()
	f.check("Hello, ")
	f.typeText("the")
	f.apply(e.OnSwipe(world, false), "")
	f.check("Hello, the world")
	f.tap('!')
	f.backspace()
	f.check("Hello, the world")
	f.backspace()
	f.check("Hello, the worl")
}

func TestSwipePick(t *testing.T) {
	f := newField(t, "")
	e := f.e
	f.typeText("go")
	e.SetPreferences(AutocorrectNormal, false)
	f.apply(e.OnSwipe(swipeTrace(e, "to"), false), "")
	s := e.Suggestions(3)
	if len(s) != 3 || f.text != "go "+s[0].Text || e.Pick(3).Kind != ActionNone {
		t.Fatalf("%q %v", f.text, s)
	}
	want := s[1].Text
	s[1].Text = "changed"
	f.apply(e.Pick(1), "")
	f.check("go " + want)
	if e.Pick(1).Kind != ActionNone {
		t.Fatal("stale pick")
	}
	f.backspace()
	f.check("go")
}

func TestSwipeInvalidation(t *testing.T) {
	f := newField(t, "")
	e := f.e
	trace := swipeTrace(e, "hello")
	for name, edit := range map[string]func(){
		"context": func() { e.SetContext("else") },
		"letter":  func() { f.tap('x') },
		"digit":   func() { e.TypeChar('1') },
		"space":   func() { e.TypeChar(' ') },
		"flags":   func() { e.SetFlags(FlagPrivacy) },
		"layout": func() {
			if err := e.SetLayout(touch.QWERTY(36, 54)); err != nil {
				t.Fatal(err)
			}
		},
	} {
		e.SetFlags(0)
		e.SetContext("")
		if e.OnSwipe(trace, false).Text != "hello" {
			t.Fatal(name)
		}
		e.Suggestions(3)
		edit()
		if e.Pick(0).Kind != ActionNone || e.Backspace().Kind != ActionNone {
			t.Fatal(name, "stale action")
		}
	}
}

func TestSwipePersonalPrivacy(t *testing.T) {
	journal := filepath.Join(t.TempDir(), "personal")
	f := newField(t, journal)
	e := f.e
	e.AddWord("Zyqxw")
	trace := swipeTrace(e, "zyqxw")
	if got := e.OnSwipe(trace, false).Text; got != "Zyqxw" {
		t.Fatal(got)
	}
	e.Backspace()
	info, err := os.Stat(journal)
	if err != nil {
		t.Fatal(err)
	}
	e.SetFlags(FlagPrivacy | FlagNoSuggest)
	if e.OnSwipe(trace, false).Kind != ActionNone || len(e.Suggestions(3)) != 0 {
		t.Fatal("password swipe")
	}
	e.SetFlags(FlagPrivacy)
	e.OnSwipe(trace, false)
	for _, s := range e.Suggestions(3) {
		if strings.EqualFold(s.Text, "Zyqxw") {
			t.Fatal("private dictionary exposed")
		}
	}
	e.SetContext("private")
	if e.OnSwipe(swipeTrace(e, "hello"), false).Text != " hello" {
		t.Fatal(e.Before())
	}
	e.Suggestions(3)
	e.Pick(0)
	e.Backspace()
	if err := e.Close(); err != nil {
		t.Fatal(err)
	}
	after, err := os.Stat(journal)
	if err != nil || after.Size() != info.Size() || e.histN != 0 {
		t.Fatal("private history", err)
	}
}

func TestSwipeLongContextEcho(t *testing.T) {
	f := newField(t, "")
	f.text = strings.Repeat("ok ", 85)
	f.e.SetContext(f.text)
	f.apply(f.e.OnSwipe(swipeTrace(f.e, "hello"), false), "")
	f.e.SetContext(f.text)
	f.backspace()
	f.check(strings.Repeat("ok ", 85))
}
