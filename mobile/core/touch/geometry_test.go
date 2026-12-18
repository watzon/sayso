package touch

import "testing"

func TestWideSpaceTarget(t *testing.T) {
	l, err := NewLayout(QWERTY(38.4, 56))
	if err != nil {
		t.Fatal(err)
	}
	m := NewModel(l, DefaultParams)
	sp, n := l.Space(), l.LetterKey('n')
	x, y := l.Center(sp)
	nx, _ := l.Center(n)
	edge := l.Keys[sp].Y
	p := flatPrior()
	p.Letter['n'-'a'] = 0
	if r := m.Resolve(x+55, y-8, p); r.Key != sp || !r.Core {
		t.Errorf("right thumb: %+v", r)
	}
	var d Dist
	m.Spatial(nx, edge, &d)
	if abs(d.Space-d.Cost['n'-'a']) > .001 {
		t.Errorf("shared edge: space %.3f n %.3f", d.Space, d.Cost['n'-'a'])
	}
	if m.LogLik(sp, x+55, y-8) != m.LogLik(sp, x, y-8) {
		t.Error("thumb penalized away from midpoint")
	}
	m.Spatial(l.Keys[sp].X+l.Keys[sp].W+l.Pitch(), y, &d)
	if d.Space < 6 {
		t.Errorf("space extends past bar: %.3f", d.Space)
	}
	m.SetOffset(n, 0, 8)
	if r := m.Resolve(nx, edge+5, nil); r.Key != sp {
		t.Errorf("overlap: %+v", r)
	}
}

func TestVisibleCentersStayAnchored(t *testing.T) {
	l, m := qwerty(t)
	p := flatPrior()
	p.Letter['w'-'a'] = 0
	for i := range l.Keys {
		m.SetOffset(i, -.3*kw, 0)
	}
	x, y := center(l, 'q')
	if r := m.Resolve(x, y, p); r.Key != l.LetterKey('q') || !r.Core {
		t.Fatalf("visible center: %+v", r)
	}
}

func TestModeratePriorPreservesBorder(t *testing.T) {
	l, m := qwerty(t)
	p := flatPrior()
	p.Letter['q'-'a'] += 2
	w := l.Keys[l.LetterKey('w')]
	if r := m.Resolve(w.X+4, w.Y+w.H/2, p); r.Key != l.LetterKey('w') {
		t.Errorf("moderate prior took w: %+v", r)
	}
}
