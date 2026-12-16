package gesture

import (
	"bytes"
	"math"
	"testing"

	"github.com/watzon/sayso/mobile/core/lexicon"
	"github.com/watzon/sayso/mobile/core/touch"
)

func TestIdenticalPaths(t *testing.T) {
	b := lexicon.Builder{Entries: []lexicon.Entry{{Display: "to", Cost: 4}, {Display: "too", Cost: 5}, {Display: "much", Cost: 6}}, Bigrams: []lexicon.Bigram{{W1: 2, W2: 1, Cost: 1}}}
	var buf bytes.Buffer
	if err := b.Write(&buf); err != nil {
		t.Fatal(err)
	}
	m, err := lexicon.FromBytes(buf.Bytes())
	if err != nil {
		t.Fatal(err)
	}
	l, err := touch.NewLayout(touch.QWERTY(48, 54))
	if err != nil {
		t.Fatal(err)
	}
	x, y := l.Center(l.LetterKey('t'))
	u, v := l.Center(l.LetterKey('o'))
	trace := []float32{x, y, 0, u, v, 100, u, v, 170}
	much, _ := m.Find([]byte("much"), false)
	for _, tc := range []struct {
		prev   lexicon.WordID
		points int
		want   string
	}{{lexicon.NoWord, 2, "to"}, {much, 2, "too"}, {lexicon.NoWord, 3, "too"}} {
		ctx := m.NewContext(lexicon.NoWord, tc.prev)
		top, n := Match(trace[:3*tc.points], l, m, nil, &ctx, nil)
		if n != 2 || string(m.Word(top[0].Word)) != tc.want {
			t.Fatalf("%+v: got %v", tc, top[:n])
		}
	}
}

func TestTraceBoundary(t *testing.T) {
	for _, bad := range [][]float32{nil, {1, 2, 3}, {1, 2, 3, 4, 5, 6, 7}, {1, 2, 3, 1, 2, 100}, {0, 0, 0, float32(math.NaN()), 1, 2}, {1, 1, 10, 5, 2, 9}, make([]float32, 513*3)} {
		var s stroke
		if s.read(bad, 1) {
			t.Fatal("accepted invalid trace")
		}
	}
}

func TestMatchAllocations(t *testing.T) {
	m, err := lexicon.Open("../../models/en-US.sslm")
	if err != nil {
		t.Fatal(err)
	}
	defer m.Close()
	l, err := touch.NewLayout(touch.QWERTY(36, 54))
	if err != nil {
		t.Fatal(err)
	}
	ctx := m.NewContext(lexicon.NoWord, m.BOS())
	var trace []float32
	for i, k := range []byte("hello") {
		x, y := l.Center(l.LetterKey(k))
		trace = append(trace, x, y, float32(i)*80)
	}
	if allocs := testing.AllocsPerRun(20, func() {
		top, n := Match(trace, l, m, nil, &ctx, nil)
		if n == 0 || !bytes.EqualFold(m.Word(top[0].Word), []byte("hello")) {
			t.Fatal("hello was not the first candidate")
		}
	}); allocs != 0 {
		t.Fatalf("%g allocations", allocs)
	}
}
