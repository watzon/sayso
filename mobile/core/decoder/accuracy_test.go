package decoder

import "testing"

func TestCenteredKnownWord(t *testing.T) {
	d := newDecoder(t)
	setContext(t, d, "of")
	typeWord(d, "tie")
	if dec := d.Decide(nil); !dec.Literal.IsWord || dec.Correct {
		t.Fatalf("centered word changed: %+v", dec)
	}
}

func TestSpellingEvidence(t *testing.T) {
	d := newDecoder(t)
	for _, tc := range []struct{ ctx, typed, want string }{
		{"", "hearr", "hear"}, {"", "bookk", "book"}, {"", "thinnk", "think"},
		{"", "peipel", "people"}, {"I", "nrdr", "need"},
		{"", "qzxq", ""}, {"", "pzqpel", ""},
	} {
		setContext(t, d)
		if tc.ctx != "" {
			setContext(t, d, tc.ctx)
		}
		typeWord(d, tc.typed)
		dec := d.Decide(nil)
		got := ""
		if dec.Correct {
			got = wordText(d, dec.Cand)
		}
		if got != tc.want {
			t.Errorf("%q: got %q, want %q (margin %.2f)", tc.typed, got, tc.want, dec.Margin)
		}
	}
}

func TestTwoEditPrefix(t *testing.T) {
	d := newDecoder(t)
	setContext(t, d)
	typeWord(d, "umdrsta")
	var out [3]Suggestion
	n := d.Suggest(nil, out[:])
	if n < 2 || out[0].Flags&SugLiteral == 0 || out[1].Flags&SugCompletion == 0 || wordText(d, out[1].Cand) != "understand" {
		t.Fatalf("suggestions: %+v", out[:n])
	}
}

func TestSpaceEdgeSplit(t *testing.T) {
	d := newDecoder(t)
	setContext(t, d)
	typeWord(d, "onbthe")
	d.Tap(2).Space = 0.6
	if dec := d.Decide(nil); !dec.Correct || dec.Cand.Kind != KindSplit || wordText(d, dec.Cand) != "on the" {
		t.Fatalf("edge split: %+v", dec)
	}
}
