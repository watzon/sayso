package decoder

import (
	"testing"

	"github.com/watzon/sayso/mobile/core/touch"
)

func TestContextAfterFirstTap(t *testing.T) {
	d := newDecoder(t)
	for _, tc := range []struct {
		before, prefix string
		want, other    byte
	}{
		{"good", "m", 'o', 'a'},
		{"how", "m", 'a', 'o'},
		{"thank", "yo", 'u', 'r'},
	} {
		setContext(t, d, tc.before)
		typeWord(d, tc.prefix)
		var p touch.Prior
		d.NextPrior(&p)
		if !p.Valid || p.Letter[tc.want-'a'] <= p.Letter[tc.other-'a'] {
			t.Errorf("%s %s: want %c above %c, got %.2f vs %.2f", tc.before, tc.prefix, tc.want, tc.other, p.Letter[tc.want-'a'], p.Letter[tc.other-'a'])
		}
	}
}
