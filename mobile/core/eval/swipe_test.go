package eval

import (
	"cmp"
	"math"
	"math/rand/v2"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/watzon/sayso/mobile/core/engine"
	"github.com/watzon/sayso/mobile/core/lexicon"
	"github.com/watzon/sayso/mobile/core/touch"
)

// Synthetic phone traces: aim error at each key, curved strokes with
// variable speed, sample jitter and low-pass smoothing through turns.
func curvedTrace(l *touch.Layout, key string, r *rand.Rand) []float32 {
	var out []float32
	var ax, ay, ms float64
	pitch := float64(l.Pitch())
	for i, c := range []byte(key) {
		x, y := l.Center(l.LetterKey(c))
		bx := float64(x) + r.NormFloat64()*.18*pitch
		by := float64(y) + r.NormFloat64()*.20*pitch
		if i == 0 {
			out = append(out, float32(bx), float32(by), 0)
			ax, ay = bx, by
			continue
		}
		dx, dy := bx-ax, by-ay
		d := math.Hypot(dx, dy)
		steps := 4 + int(d/pitch*(1+r.Float64()))
		bend := r.NormFloat64() * .14 * pitch / max(d, pitch)
		for j := 1; j <= steps; j++ {
			t := float64(j) / float64(steps)
			u := t * t * (3 - 2*t)
			arc := 4 * t * (1 - t) * bend
			px := ax + dx*u - dy*arc + r.NormFloat64()*.025*pitch
			py := ay + dy*u + dx*arc + r.NormFloat64()*.025*pitch
			ms += 8 + r.Float64()*5
			out = append(out, float32(px), float32(py), float32(ms))
		}
		ax, ay = bx, by
	}
	smooth := slices.Clone(out)
	for j := 3; j < len(out)-3; j += 3 {
		for k := j; k <= j+1; k++ {
			smooth[k] = (out[k-3] + 2*out[k] + out[k+3]) / 4
		}
	}
	return smooth
}

func TestSwipeReplay(t *testing.T) {
	m, err := lexicon.Open("../../models/en-US.sslm")
	if err != nil {
		t.Fatal(err)
	}
	defer m.Close()
	e, err := engine.New(m, "")
	if err != nil {
		t.Fatal(err)
	}
	defer e.Close()
	l, err := touch.NewLayout(touch.QWERTY(36, 54))
	if err != nil {
		t.Fatal(err)
	}
	r := rand.New(rand.NewPCG(135, 741))
	sentences, err := LoadSentences("testdata/heldout-en.txt", 200)
	if err != nil {
		t.Fatal(err)
	}
	for _, set := range []string{"common", "heldout"} {
		var latency []time.Duration
		var first, three, rejected int
		swipe := func(word, key string) {
			trace := curvedTrace(l, key, r)
			start := time.Now()
			a := e.OnSwipe(trace, false)
			latency = append(latency, time.Since(start))
			if a.Kind == engine.ActionNone {
				rejected++
				return
			}
			if strings.EqualFold(strings.TrimSpace(a.Text), word) {
				first++
			}
			for _, s := range e.Suggestions(3) {
				if strings.EqualFold(s.Text, word) {
					three++
					break
				}
			}
		}
		if set == "common" {
			ids := make([]lexicon.WordID, m.WordCount())
			for i := range ids {
				ids[i] = uint32(i)
			}
			slices.SortStableFunc(ids, func(a, b lexicon.WordID) int { return cmp.Compare(m.Unigram(a), m.Unigram(b)) })
			for _, id := range ids {
				key := string(m.AppendKeyOf(nil, id))
				if len(key) < 2 || m.Flags(id)&lexicon.FlagNoSuggest != 0 {
					continue
				}
				e.SetContext("")
				swipe(string(m.Word(id)), key)
				if len(latency) == 500 {
					break
				}
			}
		} else {
			for _, sentence := range sentences {
				e.SetContext("")
				for _, word := range words(sentence) {
					key, ok := lexicon.KeyOf(word)
					if !ok {
						continue
					}
					if len(key) < 2 {
						e.SetContext(e.Before() + " " + word + " ")
						continue
					}
					swipe(word, key)
				}
			}
		}
		slices.Sort(latency)
		n := len(latency)
		if n < 500 {
			t.Fatalf("%s: only %d swipes", set, n)
		}
		t.Logf("%s: %d swipes, %d rejected, top1 %.2f%% top3 %.2f%% p50 %v p95 %v", set, n, rejected, 100*float64(first)/float64(n), 100*float64(three)/float64(n), latency[n/2], latency[n*95/100])
		if first*100 < n*75 || three*100 < n*90 {
			t.Errorf("%s: poor noisy swipe recovery", set)
		}
	}
}
