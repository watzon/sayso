package eval

import (
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/watzon/sayso/mobile/core/engine"
	"github.com/watzon/sayso/mobile/core/lexicon"
)

// TestTypingScenarios measures cold-start commits and top-three suggestions on
// the shipped model. Each prompt is independent; the held-out replay tests
// measure noisy typing over longer sessions with learning enabled.
func TestTypingScenarios(t *testing.T) {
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
	e.SetFlags(engine.FlagPrivacy)
	l := e.Decoder().Touch().L
	type prompt struct{ before, typed, want string }
	groups := []struct {
		name    string
		minHits int
		prompts []prompt
	}{
		{"swap", 6, []prompt{
			{"", "teh", "the"},
			{"I need ", "teh", "the"},
			{"I would ", "liek", "like"},
			{"Where are you ", "form", "from"},
			{"I am ", "form", "from"},
			{"Did you ", "recieve", "receive"},
			{"", "recieve", "receive"},
			{"It was ", "greta", "great"},
		}},
		{"spelling", 4, []prompt{
			{"", "tommorow", "tomorrow"},
			{"See you ", "tommorow", "tomorrow"},
			{"", "definately", "definitely"},
			{"I will ", "definately", "definitely"},
			{"I ", "beleive", "believe"},
		}},
		{"fat-finger", 5, []prompt{
			{"I ", "wanr", "want"},
			{"", "hellp", "hello"},
			{"good ", "morninh", "morning"},
			{"I ", "thibk", "think"},
			{"my ", "fruend", "friend"},
			{"see you ", "tomirrow", "tomorrow"},
			{"", "thabks", "thanks"},
			{"a ", "messsge", "message"},
		}},
		{"contraction", 11, []prompt{
			{"I ", "dont", "don't"},
			{"", "im", "I'm"},
			{"", "ive", "I've"},
			{"I ", "cant", "can't"},
			{"I ", "wont", "won't"},
			{"", "youre", "you're"},
			{"", "thats", "that's"},
			{"we ", "didnt", "didn't"},
			{"he ", "doesnt", "doesn't"},
			{"I think ", "its", "it's"},
			{"", "its", "it's"},
		}},
		{"split", 7, []prompt{
			{"", "inmy", "in my"},
			{"", "ofthe", "of the"},
			{"", "goingto", "going to"},
			{"", "wantto", "want to"},
			{"", "alot", "a lot"},
			{"I'm ", "goingto", "going to"},
			{"I ", "wantto", "want to"},
		}},
		{"preserve", 9, []prompt{
			{"fill out the ", "form", "form"},
			{"", "form", "form"},
			{"the ", "form", "form"},
			{"I like ", "its", "its"},
			{"the dog wagged ", "its", "its"},
			{"", "into", "into"},
			{"", "another", "another"},
			{"", "well", "well"},
			{"", "were", "were"},
		}},
		{"prefix", 6, []prompt{
			{"good ", "m", "morning"},
			{"happy ", "b", "birthday"},
			{"I don't ", "k", "know"},
			{"thank ", "y", "you"},
			{"I love ", "y", "you"},
			{"see you ", "t", "tomorrow"},
			{"see you ", "l", "later"},
			{"have a ", "g", "good"},
			{"I want to ", "beau", "beautiful"},
			{"the United ", "s", "States"},
		}},
		{"next", 5, []prompt{
			{"good ", "", "morning"},
			{"happy ", "", "birthday"},
			{"I don't ", "", "know"},
			{"thank ", "", "you"},
			{"I want ", "", "to"},
			{"see you ", "", "tomorrow"},
			{"see you ", "", "later"},
			{"have a ", "", "good"},
			{"a lot ", "", "of"},
			{"the United ", "", "States"},
		}},
	}
	var taps, strip []time.Duration
	for _, g := range groups {
		hits := 0
		for repeat := range 20 {
			for _, p := range g.prompts {
				e.SetContext("")
				e.SetContext(p.before)
				for _, c := range []byte(p.typed) {
					x, y := l.Center(l.LetterKey(c))
					start := time.Now()
					e.OnTouch(x, y, false)
					taps = append(taps, time.Since(start))
				}
				start := time.Now()
				sug := e.Suggestions(3)
				strip = append(strip, time.Since(start))
				if repeat != 0 {
					continue
				}
				if g.name == "prefix" || g.name == "next" {
					if slices.ContainsFunc(sug, func(s engine.Suggestion) bool { return strings.EqualFold(s.Text, p.want) }) {
						hits++
					} else {
						t.Logf("%v: %v", p, sug)
					}
				} else {
					d := e.Diagnostics(3)
					a := e.TypeChar(' ')
					got := p.typed
					if a.Kind == engine.ActionReplace {
						got = strings.TrimSuffix(a.Text, " ")
					}
					if got == p.want {
						hits++
					} else {
						t.Logf("%v: %q known=%t cost=%.1f margin=%.1f %v", p, got, d.LiteralIsWord, d.LiteralTotal, d.Margin, d.Cands)
					}
				}
			}
		}
		t.Logf("%s: %d/%d", g.name, hits, len(g.prompts))
		if hits < g.minHits {
			t.Errorf("%s: need %d hits", g.name, g.minHits)
		}
	}
	for name, ds := range map[string][]time.Duration{"tap": taps, "strip": strip} {
		slices.Sort(ds)
		t.Logf("%s n=%d p50=%v p95=%v", name, len(ds), ds[len(ds)/2], ds[len(ds)*95/100])
	}
}
