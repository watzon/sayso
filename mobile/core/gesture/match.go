// Package gesture matches a completed swipe against the keyboard lexicons.
package gesture

import (
	"bytes"
	"math"

	"github.com/watzon/sayso/mobile/core/decoder"
	"github.com/watzon/sayso/mobile/core/lexicon"
	"github.com/watzon/sayso/mobile/core/touch"
)

const (
	maxPoints = 512
	samples   = 32
)

type point struct{ x, y float32 }

func (p point) sub(q point) point { return point{p.x - q.x, p.y - q.y} }
func (p point) norm2() float32    { return p.x*p.x + p.y*p.y }
func (p point) length() float32   { return float32(math.Sqrt(float64(p.norm2()))) }

type path struct {
	pts    [samples]point
	center point
	length float32
}

// Sample at equal distances, not times. A pause is evidence for a letter,
// but shouldn't move every subsequent corner along the template.
func (p *path) resample(line []point, distance []float32) {
	p.length = distance[len(line)-1]
	j := 1
	for i := range p.pts {
		at := float32(i) * p.length / (samples - 1)
		for j < len(line)-1 && distance[j] < at {
			j++
		}
		a, b := line[j-1], line[j]
		t := (at - distance[j-1]) / (distance[j] - distance[j-1])
		q := point{a.x + t*(b.x-a.x), a.y + t*(b.y-a.y)}
		p.pts[i] = q
		p.center.x += q.x / samples
		p.center.y += q.y / samples
	}
}

type stroke struct {
	path
	dwell  [8]point
	pauses int
}

func (s *stroke) read(trace []float32, pitch float32) bool {
	if len(trace) < 6 || len(trace) > 3*maxPoints || len(trace)%3 != 0 {
		return false
	}
	var line [maxPoints]point
	var distance [maxPoints]float32
	var anchor point
	var since, prev, reach float32
	n := 0
	for i := 0; i < len(trace); i += 3 {
		p := point{trace[i] / pitch, trace[i+1] / pitch}
		t := trace[i+2]
		if !(p.norm2() < 1e10 && t >= prev && t <= 60000) {
			return false
		}
		prev = t
		if i == 0 || p.sub(anchor).norm2() > .04 {
			anchor, since = p, t
		} else if t-since >= 45 && s.pauses < len(s.dwell) {
			s.dwell[s.pauses] = anchor
			s.pauses++
			since = math.MaxFloat32
		}
		if n > 0 {
			reach = max(reach, p.sub(line[0]).norm2())
			d := p.sub(line[n-1]).length()
			if d < .06 {
				continue
			}
			distance[n] = distance[n-1] + d
		}
		line[n] = p
		n++
	}
	if reach < .65*.65 {
		return false
	}
	s.resample(line[:n], distance[:n])
	return true
}

// Compare both positions (in key pitches) and centered shapes. First and
// second differences penalize wrong directions and misplaced turns.
func (s *stroke) cost(p *path, keys []point) float32 {
	shift := s.center.sub(p.center)
	var location, shape, direction, corner float32
	var prev, delta point
	for i, v := range s.pts {
		diff := v.sub(p.pts[i])
		location += diff.norm2()
		shape += diff.sub(shift).norm2()
		d := diff.sub(prev)
		if i > 0 {
			direction += d.norm2()
		}
		if i > 1 {
			corner += d.sub(delta).norm2()
		}
		prev, delta = diff, d
	}
	end := s.pts[0].sub(keys[0]).norm2() + s.pts[samples-1].sub(keys[len(keys)-1]).norm2()
	cost := 6*end + (13*location+7*shape+8*direction+3*corner)/samples
	for _, pause := range s.dwell[:s.pauses] {
		best := float32(0)
		for j, k := range keys {
			weight := float32(1)
			if j > 0 && k == keys[j-1] {
				weight = 3
			}
			best = max(best, weight*(1-pause.sub(k).norm2()*2))
		}
		cost -= best
	}
	return cost
}

// Match returns up to three candidates, lowest cost first. It borrows the
// trace (x,y,relative milliseconds) and uses only stack scratch space.
func Match(trace []float32, l *touch.Layout, main, personal *lexicon.Model, ctx *lexicon.Context, bonus decoder.Bonus) (top [3]decoder.Cand, n int) {
	var s stroke
	if !s.read(trace, l.Pitch()) {
		return
	}
	var centers [26]point
	var available [26]bool
	for i := range centers {
		if k := l.LetterKey('a' + byte(i)); k >= 0 {
			x, y := l.Center(k)
			centers[i] = point{x / l.Pitch(), y / l.Pitch()}
			available[i] = true
		}
	}
	models := [2]*lexicon.Model{main, personal}
	for src, m := range models {
		if m == nil {
			continue
		}
		// The trie stores words in prefix order: each root child starts
		// a contiguous range. Skip entire ranges outside the start radius.
		root := m.Node(0)
		hi := m.BOS()
		for i := int(root.ChildCount) - 1; i >= 0; i-- {
			node := m.Node(root.FirstChild + uint32(i))
			end := hi
			hi = node.WordLo
			start := node.Char - 'a'
			if start >= 26 || !available[start] || s.pts[0].sub(centers[start]).norm2() > 1.21 {
				continue
			}
			for id := hi; id < end; id++ {
				if m.Flags(id)&lexicon.FlagNoSuggest != 0 {
					continue
				}
				var buf [lexicon.MaxKeyLen]byte
				key := m.AppendKeyOf(buf[:0], id)
				if len(key) < 2 || len(key) > len(buf) || s.pts[samples-1].sub(centers[key[len(key)-1]-'a']).norm2() > 1.21 {
					continue
				}
				spatial, ok := s.template(key, &centers, &available)
				if !ok {
					continue
				}
				lm := m.Unigram(id)
				if src == decoder.SrcMain {
					lm = .25*lm + .75*m.Cost(ctx, id)
				} else {
					lm -= 2
				}
				if bonus != nil {
					lm += bonus.WordBonus(uint8(src), id)
				}
				c := decoder.Cand{Word: id, Word2: lexicon.NoWord, Src: uint8(src), Spatial: spatial, LM: lm, Total: spatial + lm}
				n = insert(&top, n, c, models)
			}
		}
	}
	return
}

// A personal spelling and the model spelling should occupy one slot.
func insert(top *[3]decoder.Cand, n int, c decoder.Cand, models [2]*lexicon.Model) int {
	if n == len(top) && c.Total >= top[n-1].Total {
		return n
	}
	at := 0
	for i, current := range top[:n] {
		if bytes.EqualFold(models[current.Src].Word(current.Word), models[c.Src].Word(c.Word)) {
			if current.Total <= c.Total {
				return n
			}
			copy(top[i:], top[i+1:n])
			n--
			break
		}
		if current.Total <= c.Total {
			at++
		}
	}
	copy(top[at+1:], top[at:])
	top[at] = c
	return min(n+1, len(top))
}

func (s *stroke) template(key []byte, centers *[26]point, available *[26]bool) (float32, bool) {
	var keys, line [lexicon.MaxKeyLen]point
	var distance [lexicon.MaxKeyLen]float32
	n := 0
	for i, c := range key {
		if !available[c-'a'] {
			return 0, false
		}
		v := centers[c-'a']
		keys[i] = v
		if n > 0 {
			if line[n-1] == v {
				continue
			}
			distance[n] = distance[n-1] + v.sub(line[n-1]).length()
			if distance[n] > 1.55*s.length+1.5 {
				return 0, false
			}
		}
		line[n] = v
		n++
	}
	if n < 2 || s.length > distance[n-1]*1.45+1.5 {
		return 0, false
	}
	var p path
	p.resample(line[:n], distance[:n])
	cost := s.cost(&p, keys[:len(key)])
	return cost, cost < 35
}
