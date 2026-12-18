package engine

import (
	"testing"

	"github.com/watzon/sayso/mobile/core/touch"
)

func TestApostropheComposition(t *testing.T) {
	for _, word := range []string{"ZorbLax's", "MiKe's", "Teh's", "FroM's", "FroM’s", "we'll", "don't"} {
		t.Run(word, func(t *testing.T) {
			f := newField(t, "")
			f.typeText(word)
			if got := f.e.Suggestions(3); len(got) == 0 || got[0].Text != word {
				t.Errorf("suggestions: %v", got)
			}
			f.tap(' ')
			if f.text != word+" " {
				t.Errorf("commit: %q", f.text)
			}
		})
	}
}

func TestApostropheLayoutRoundTrip(t *testing.T) {
	f := newField(t, "")
	f.typeText("ZorbLax'")
	if err := f.e.SetLayout(touch.QWERTY(36, 54)); err != nil {
		t.Fatal(err)
	}
	f.tap('s')
	if got := f.e.CurrentWord(); got != "ZorbLax's" {
		t.Fatalf("composing %q", got)
	}
	f.backspace()
	f.backspace()
	if got := f.e.CurrentWord(); got != "ZorbLax" {
		t.Fatalf("after backspace: %q", got)
	}
	if err := f.e.SetLayout(touch.QWERTY(42, 54)); err != nil {
		t.Fatal(err)
	}
	if got := f.e.CurrentWord(); got != "" {
		t.Fatalf("retained taps across a resize: %q", got)
	}
}
