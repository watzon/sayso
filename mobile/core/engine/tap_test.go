package engine

import "testing"

func TestTapCorrections(t *testing.T) {
	for _, p := range []struct{ before, in, want string }{
		{"I am ", "form", "from"},
		{"Where are you ", "form", "from"},
		{"the ", "form", "form"},
		{"in the ", "form", "form"},
		{"I need a ", "form", "form"},
		{"I come ", "form", "from"},
		{"", "recieve", "receive"},
		{"", "definately", "definitely"},
		{"", "tommorow", "tomorrow"},
		{"", "teh", "the"},
		{"", "hellp", "hello"},
		{"I think ", "its", "it's"},
		{"I like ", "its", "its"},
		{"", "dont", "don't"},
		{"", "cant", "can't"},
		{"", "wont", "won't"},
		{"", "didnt", "didn't"},
		{"", "doesnt", "doesn't"},
		{"", "inmy", "in my"},
		{"", "ofthe", "of the"},
		{"", "alot", "a lot"},
		{"", "goingto", "going to"},
		{"", "wantto", "want to"},
		{"", "Tommorow", "Tomorrow"},
	} {
		t.Run(p.before+p.in, func(t *testing.T) {
			f := newField(t, "")
			f.e.SetContext(p.before)
			f.text = p.before
			f.typeText(p.in)
			d := f.e.Diagnostics(3)
			f.tap(' ')
			if f.text != p.before+p.want+" " {
				t.Errorf("got %q want %q literal %.2f %v", f.text, p.want, d.LiteralTotal, d.Cands)
				return
			}
			if p.in != p.want {
				f.backspace()
				f.check(p.before + p.in)
				f.tap(' ')
				f.check(p.before + p.in + " ")
			}
		})
	}
}
func TestTapDictionaryPriority(t *testing.T) {
	f := newField(t, "")
	for _, w := range []string{"form", "dont", "alot", "teh", "recieve"} {
		f.e.AddWord(w)
	}
	f.typeText("I am form dont alot teh recieve ")
	f.check("I am form dont alot teh recieve ")
	if err := f.e.AddReplacement("dont", "do not", false); err != nil {
		t.Fatal(err)
	}
	f.typeText("dont ")
	f.check("I am form dont alot teh recieve do not ")
	f.backspace()
	f.tap(' ')
	f.check("I am form dont alot teh recieve dont ")
}
func TestTapLearnsPreviousWord(t *testing.T) {
	f := newField(t, "")
	f.typeText("hello world ")
	if f.e.learn.Bigram("hello", "world") < 0.9 || f.e.learn.Bigram("world", "world") != 0 {
		t.Fatal("wrong word pair")
	}
}
func TestTapPrivateHistory(t *testing.T) {
	f := newField(t, "")
	f.e.SetFlags(FlagPrivacy)
	f.typeText("private words ")
	if f.e.histN != 0 || len(f.e.pending) > 0 || f.e.learn.Bigram("private", "words") != 0 {
		t.Fatal("retained private history")
	}
}
func TestAdaptiveOppositeRows(t *testing.T) {
	f := newField(t, "")
	l := f.e.layout
	for range 8 {
		for _, c := range []byte("eat") {
			x, y := l.Center(l.LetterKey(c))
			dx := float32(.22)
			if c == 'a' {
				dx = -dx
			}
			f.e.OnTouch(x+dx*l.Pitch(), y, false)
		}
		f.e.TypeChar(' ')
	}
	f.tap('t')
	x, _ := f.e.learn.KeyOffset(l.LetterKey('a'))
	if x > -.1 {
		t.Fatalf("home row lost its leftward bias: %v", x)
	}
}
func TestPersonalPrediction(t *testing.T) {
	f := newField(t, "")
	f.e.AddWord("Zorblax")
	for range 3 {
		f.typeText("hello Zorblax ")
	}
	f.e.SetContext("hello ")
	s := f.e.Suggestions(3)
	for _, v := range s {
		if v.Text == "Zorblax" {
			return
		}
	}
	t.Fatalf("missing personal next word: %v", s)
}

func TestPrivacyTransitionDropsCompositionAndUndo(t *testing.T) {
	f := newField(t, "")
	f.typeText("hello there ")
	f.e.SetFlags(FlagPrivacy)
	if f.e.histN != 0 || len(f.e.pending) != 0 {
		t.Fatal("public history crossed into private field")
	}
	f.typeText("teh secret")
	f.e.SetFlags(0)
	if f.e.CurrentWord() != "" || len(f.e.before) != 0 || f.e.lastValid || f.e.histN != 0 || len(f.e.pending) != 0 {
		t.Fatal("private composition crossed into public field")
	}
	if a := f.e.Backspace(); a.Kind != ActionNone {
		t.Fatalf("stale undo: %+v", a)
	}
}
