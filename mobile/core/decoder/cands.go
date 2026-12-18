package decoder

import (
	"strings"

	"github.com/watzon/sayso/mobile/core/lexicon"
)

// Kind is how a candidate explains the taps.
type Kind uint8

const (
	KindWord       Kind = iota // a word whose key the taps spell, perhaps with edits
	KindCompletion             // a longer word the taps start
	KindSplit                  // two words with a missed space between them
	KindPrediction             // a next word, before any tap
)

// Cand is one candidate for the word being typed.
type Cand struct {
	Word, Word2 lexicon.WordID // Word2 is set for a split
	Src         uint8          // SrcMain or SrcPersonal (of Word)
	Kind        Kind
	Edits       uint8
	Spatial     float32 // spatial and edit cost
	LM          float32 // language-model cost
	Total       float32 // Spatial + LMWeight × LM (+ Bonus)
}

const maxCands = 128

// Bonus lets the learner adjust a word's language-model cost, for example
// from the user's own n-grams. Negative is better. Nil for none.
type Bonus interface {
	WordBonus(src uint8, w lexicon.WordID) float32
}

// Literal describes what was typed, as the user sees it.
type Literal struct {
	IsWord  bool           // the typed spelling is a word (main or personal)
	Word    lexicon.WordID // that word
	Src     uint8
	Spatial float32 // spatial cost of the letters as typed
	Total   float32 // Spatial plus its language-model cost (OOVCost if not a word)

	// Capitalized: a spelling of the typed word keeps a capital
	// mid-sentence ("Jim", "NASA").
	Capitalized bool
}

// lmCost is the language-model cost of a word in the current context.
func (d *Decoder) lmCost(src uint8, w lexicon.WordID, b Bonus) float32 {
	var c float32
	if src == SrcMain {
		c = d.models[SrcMain].Cost(&d.ctx, w)
	} else {
		c = d.models[SrcPersonal].Unigram(w)
	}
	if b != nil {
		c += b.WordBonus(src, w)
	}
	return c
}

func (d *Decoder) addCand(c Cand) {
	for i := range d.cands {
		x := &d.cands[i]
		if x.Word == c.Word && x.Word2 == c.Word2 && x.Src == c.Src {
			if c.Total < x.Total {
				*x = c
			}
			return
		}
	}
	if len(d.cands) < cap(d.cands) {
		d.cands = append(d.cands, c)
		return
	}
	// Full: replace the worst if this one is better.
	worst := 0
	for i := range d.cands {
		if d.cands[i].Total > d.cands[worst].Total {
			worst = i
		}
	}
	if c.Total < d.cands[worst].Total {
		d.cands[worst] = c
	}
}

// exactSpatial is the spatial cost of the letters typed, taps i to j.
func (d *Decoder) exactSpatial(i, j int) float32 {
	var s float32
	for k := i; k < j; k++ {
		s += d.taps[k].Cost[d.lit[k]-'a']
	}
	return s
}

// Score finds and ranks the candidates for the word typed so far (best
// first) and describes the literal. It does not allocate.
func (d *Decoder) Score(b Bonus) ([]Cand, Literal) {
	d.cands = d.cands[:0]
	lit := d.literal(b)
	if d.ntaps == 0 || d.over {
		d.scored = true
		return d.cands, lit
	}
	lm := d.P.LMWeight
	for hi, h := range d.beam {
		m := d.models[h.src]
		nd := m.Node(h.node)
		if h.edits <= d.maxEdits(int(h.depth)) {
			for i := uint32(0); i < uint32(nd.TermCount); i++ {
				w := nd.WordLo + i
				if m.Flags(w)&lexicon.FlagNoSuggest != 0 {
					continue
				}
				l := d.lmCost(h.src, w, b)
				d.addCand(Cand{Word: w, Word2: lexicon.NoWord, Src: h.src, Kind: KindWord, Edits: h.edits, Spatial: h.cost, LM: l, Total: h.cost + lm*l})
			}
		}
		// A missed last letter.
		if hi < 8 && h.edits+1 <= d.maxEdits(int(h.depth)+1) {
			for c := nd.FirstChild; c < nd.FirstChild+uint32(nd.ChildCount); c++ {
				cn := m.Node(c)
				for i := uint32(0); i < uint32(cn.TermCount); i++ {
					w := cn.WordLo + i
					l := d.lmCost(h.src, w, b)
					cost := h.cost + d.P.DelCost
					d.addCand(Cand{Word: w, Word2: lexicon.NoWord, Src: h.src, Kind: KindWord, Edits: h.edits + 1, Spatial: cost, LM: l, Total: cost + lm*l})
				}
			}
		}
	}
	d.transpositions(b, !lit.IsWord && d.apos == 0)
	d.splits(b)
	if !lit.IsWord && d.apos == 0 {
		d.spellingCosts(lit.Spatial)
	}
	sortCands(d.cands)
	d.scored = true
	return d.cands, lit
}

// literal describes the typed spelling.
func (d *Decoder) literal(b Bonus) Literal {
	lit := Literal{Word: lexicon.NoWord, Spatial: d.exactSpatial(0, d.ntaps)}
	lit.Total = lit.Spatial + d.P.LMWeight*d.P.OOVCost
	if d.ntaps == 0 || d.over {
		return lit
	}
	var buf [MaxTaps + 8]byte
	typed := d.Typed(buf[:0])
	for src, m := range d.models {
		if m == nil {
			continue
		}
		lo, n := m.Lookup(d.lit[:d.ntaps])
		for i := lo; i < lo+lexicon.WordID(n); i++ {
			if equalFoldASCII(m.Word(i), typed) {
				if m.Flags(i)&(lexicon.FlagProper|lexicon.FlagAllCaps) != 0 {
					lit.Capitalized = true
				}
				l := d.lmCost(uint8(src), i, b)
				t := lit.Spatial + d.P.LMWeight*l
				if !lit.IsWord || t < lit.Total {
					lit.IsWord, lit.Word, lit.Src, lit.Total = true, i, uint8(src), t
				}
			}
		}
	}
	return lit
}

// equalFoldASCII compares a stored spelling with typed lower-case letters
// and apostrophes; accented letters match their plain form.
func equalFoldASCII(word, typed []byte) bool {
	var buf [lexicon.MaxKeyLen * 2]byte
	j := 0
	for i := 0; i < len(word); {
		c := word[i]
		if c >= 0x80 {
			// Fold one accented rune through AppendKey.
			n := 2
			if c >= 0xE0 {
				n = 3
			}
			if i+n > len(word) {
				return false
			}
			k, ok := lexicon.AppendKey(buf[:0], word[i:i+n])
			if !ok || len(k) != 1 || j >= len(typed) || typed[j] != k[0] {
				return false
			}
			i += n
			j++
			continue
		}
		if c >= 'A' && c <= 'Z' {
			c += 'a' - 'A'
		}
		if j >= len(typed) || typed[j] != c {
			return false
		}
		i++
		j++
	}
	return j == len(typed)
}

// transpositions adds words that the typed letters spell with two
// neighbouring letters swapped ("teh" → "the").
func (d *Decoder) transpositions(b Bonus, spelling bool) {
	n := d.ntaps
	if n < 2 {
		return
	}
	var key [MaxTaps]byte
	base := d.exactSpatial(0, n) + d.P.TransCost
	for i := 0; i+1 < n; i++ {
		if d.lit[i] == d.lit[i+1] {
			continue
		}
		copy(key[:n], d.lit[:n])
		key[i], key[i+1] = key[i+1], key[i]
		if spelling && n >= 4 {
			for j := max(0, i-2); j < i; j++ {
				d.slippedSwap(key[:n], i, j, base, b)
			}
		}
		for src, m := range d.models {
			if m == nil {
				continue
			}
			lo, cnt := m.Lookup(key[:n])
			for w := lo; w < lo+lexicon.WordID(cnt); w++ {
				l := d.lmCost(uint8(src), w, b)
				d.addCand(Cand{Word: w, Word2: lexicon.NoWord, Src: uint8(src), Kind: KindWord, Edits: 1, Spatial: base, LM: l, Total: base + d.P.LMWeight*l})
			}
		}
	}
}

// A slip just before a swap can also displace both taps of a double
// letter. Only that stronger pattern is distinctive enough on short words.
func (d *Decoder) slippedSwap(key []byte, i, slip int, base float32, b Bonus) {
	prev := key[slip]
	double := slip == i-1 && prev == key[i]
	if !double && len(key) < d.P.LongWord {
		return
	}
	m := d.Model()
	for j, far := range d.taps[slip].Far {
		ch := byte('a' + j)
		if ch == prev || far > 1.15 || double && d.taps[i+1].Far[j] > 1.15 {
			continue
		}
		key[slip] = ch
		if double {
			key[i] = ch
		}
		lo, count := m.Lookup(key)
		for w := lo; w < lo+lexicon.WordID(count); w++ {
			if m.Flags(w) != 0 {
				continue
			}
			l := d.lmCost(SrcMain, w, b)
			d.addCand(Cand{Word: w, Word2: lexicon.NoWord, Kind: KindWord, Edits: 2, Spatial: base, LM: l, Total: base + d.P.LMWeight*l})
		}
	}
	key[slip], key[i] = prev, d.lit[i+1]
}

// splits adds two-word readings: a space left out ("ofthe"), or a tap on a
// bottom-row letter that was meant for the space bar ("ofbthe").
func (d *Decoder) splits(b Bonus) {
	n := d.ntaps
	if n < 3 {
		return
	}
	m := d.models[SrcMain]
	try := func(leftEnd, rightStart int, spatial float32) {
		left, right := d.lit[:leftEnd], d.lit[rightStart:n]
		if !splitPart(left) || !splitPart(right) {
			return
		}
		lo1, n1 := m.Lookup(left)
		lo2, n2 := m.Lookup(right)
		if n1 == 0 || n2 == 0 {
			return
		}
		// The most probable spelling of each half.
		w1, w2 := lo1, lo2
		l1 := m.Cost(&d.ctx, w1)
		c2 := m.NewContext(d.ctx.W2, w1)
		l2 := m.Cost(&c2, w2)
		if b != nil {
			l1 += b.WordBonus(SrcMain, w1)
		}
		cost := spatial + d.P.SplitCost
		d.addCand(Cand{Word: w1, Word2: w2, Src: SrcMain, Kind: KindSplit, Edits: 1, Spatial: cost, LM: l1 + l2, Total: cost + d.P.LMWeight*(l1+l2)})
	}
	all := d.exactSpatial(0, n)
	for i := 1; i < n; i++ {
		try(i, i, all)
	}
	for j := 1; j+1 < n; j++ {
		if s := d.taps[j].Space; s < 6 {
			try(j, j+1, all-d.taps[j].Cost[d.lit[j]-'a']+s)
		}
	}
}

// splitPart: one-letter halves only as "a" or "i".
func splitPart(k []byte) bool {
	return len(k) > 1 || (len(k) == 1 && (k[0] == 'a' || k[0] == 'i'))
}

// Spelling errors are not necessarily slips onto nearby keys. Discount
// only attested words, keeping the normal runner-up and strict-mode gates.
func (d *Decoder) spellingCosts(base float32) {
	typed := d.lit[:d.ntaps]
	var buf [MaxTaps * 2]byte
	for i := range d.cands {
		c := &d.cands[i]
		if c.Src != SrcMain {
			continue
		}
		m := d.Model()
		flags := m.Flags(c.Word)
		if flags&(lexicon.FlagUnseen|lexicon.FlagNoAutocorrect|lexicon.FlagNoSuggest) != 0 {
			continue
		}
		cost := c.Spatial
		switch {
		case c.Kind == KindSplit:
			ctx := m.NewContext(d.ctx.W2, c.Word)
			if m.Order(&ctx, c.Word2) > 1 {
				cost -= 2
			}
		case c.Edits == 0 && flags&lexicon.FlagContraction != 0 && c.Spatial == base:
			cost -= 2
		case d.ntaps >= 4 && c.Edits > 0:
			key := m.AppendKeyOf(buf[:0], c.Word)
			j := 0
			for j < min(len(key), len(typed)) && key[j] == typed[j] {
				j++
			}
			switch {
			case len(key)+1 == len(typed) && flags&lexicon.FlagContraction == 0 &&
				j > 0 && typed[j] == typed[j-1] && string(key[j:]) == string(typed[j+1:]) &&
				(j == len(key) || len(typed) >= d.P.LongWord || j >= 2 && typed[j-2] == typed[j]):
				cost = min(cost, base+2)
			case len(key) != len(typed) || d.ntaps < 5:
				continue
			case j < len(key) && d.taps[j].Far[key[j]-'a'] <= 1.1 && string(key[j+1:]) == string(typed[j+1:]):
				cost -= 0.75
			case d.ntaps < d.P.LongWord:
				continue
			case j+1 < len(key) && key[j] == typed[j+1] && key[j+1] == typed[j] && string(key[j+2:]) == string(typed[j+2:]):
				cost = min(cost, base+2)
			case j < len(key) && isVowel(key[j]) && isVowel(typed[j]) && string(key[j+1:]) == string(typed[j+1:]):
				cost = min(cost, base+3)
			case c.Edits == 2 && sameRuns(key, typed):
				cost = min(cost, base+5)
			}
		}
		c.Total += cost - c.Spatial
		c.Spatial = cost
	}
}

func isVowel(b byte) bool { return b == 'a' || b == 'e' || b == 'i' || b == 'o' || b == 'u' }

// sameRuns allows a misplaced double letter (tommorow / tomorrow).
func sameRuns(a, b []byte) bool {
	for len(a) > 0 && len(b) > 0 {
		ch := a[0]
		if ch != b[0] {
			return false
		}
		for len(a) > 0 && a[0] == ch {
			a = a[1:]
		}
		for len(b) > 0 && b[0] == ch {
			b = b[1:]
		}
	}
	return len(a) == len(b)
}

func sortCands(c []Cand) {
	for i := 1; i < len(c); i++ {
		for j := i; j > 0 && c[j].Total < c[j-1].Total; j-- {
			c[j], c[j-1] = c[j-1], c[j]
		}
	}
}

// Decision is what committing the word should do.
type Decision struct {
	Correct bool // replace the typed word with Cand
	Cand    Cand
	Literal Literal
	// Margin is how much better Cand scored than the bar it had to clear:
	// the literal when it is a word, else the second candidate. Negative
	// when it did not clear it.
	Margin float32
}

// Decide says whether to autocorrect the word typed so far. The engine
// applies the learner's vetoes on top. It does not allocate.
func (d *Decoder) Decide(b Bonus) Decision {
	cands, lit := d.Score(b)
	dec := Decision{Literal: lit}
	if len(cands) == 0 {
		return dec
	}
	var buf [MaxTaps + 8]byte
	typed := d.Typed(buf[:0])
	// An explicit possessive need not have its own dictionary entry.
	if !lit.IsWord && strings.HasSuffix(string(typed), "'s") {
		return dec
	}
	best := -1
	for i := range cands {
		if !d.sameAsTyped(&cands[i], typed) {
			best = i
			break
		}
		if i == 0 {
			// What was typed scores best: nothing to correct.
			dec.Cand, dec.Margin = cands[0], -1
			return dec
		}
	}
	if best < 0 {
		return dec
	}
	c := cands[best]
	dec.Cand = c
	if c.Total > d.P.MaxCandCost {
		dec.Margin = d.P.MaxCandCost - c.Total
		return dec
	}
	if c.Kind == KindWord && d.models[c.Src].Flags(c.Word)&lexicon.FlagNoAutocorrect != 0 {
		dec.Margin = -1
		return dec
	}
	if lit.IsWord {
		if lit.Src == SrcPersonal || c.Kind == KindSplit {
			return dec
		}
		dec.Margin = lit.Total - c.Total - d.P.MarginKnown
		m := d.Model()
		if d.apos == 0 && c.Src == SrcMain && m.Flags(lit.Word) == 0 &&
			m.Flags(c.Word)&lexicon.FlagContraction == 0 && d.centeredSubstitution(c.Word) {
			dec.Margin = -1
			return dec
		}
		// A real-word swap needs explicit contextual evidence; never
		// replace an isolated "form" on unigram frequency alone.
		if c.Src == SrcMain && string(typed) == "form" && string(m.Word(c.Word)) == "from" && d.ctx.W2 != m.BOS() && m.Order(&d.ctx, c.Word) > m.Order(&d.ctx, lit.Word) {
			dec.Margin += 3
		}
		if d.protected(&lit) {
			dec.Margin -= d.P.ProtectMargin
		}
	} else {
		second := float32(1e9)
		for i := best + 1; i < len(cands); i++ {
			if !sameWords(&cands[i], &c) {
				second = cands[i].Total
				break
			}
		}
		dec.Margin = min(second-c.Total-d.P.MarginGap, lit.Total-c.Total)
	}
	dec.Margin -= d.P.ExtraMargin
	dec.Correct = dec.Margin >= 0
	return dec
}

// A single substitution on a confidently hit key needs more than context.
func (d *Decoder) centeredSubstitution(w lexicon.WordID) bool {
	var buf [MaxTaps]byte
	key := d.Model().AppendKeyOf(buf[:0], w)
	if d.ntaps < 3 || len(key) != d.ntaps {
		return false
	}
	differences := 0
	for i, ch := range key {
		if d.taps[i].Far[d.lit[i]-'a'] > 0.3 {
			return false
		}
		if ch != d.lit[i] {
			differences++
		}
	}
	return differences == 1
}

// protected reports whether the user marked the typed word's form: an
// apostrophe, or a capital they typed on a name or an acronym of two or
// more letters. A typed capital on a common word ("Ill" for "I'll") does
// not count: people press shift for "I" and land on its neighbours.
func (d *Decoder) protected(lit *Literal) bool {
	return d.apos != 0 || (d.userCase && lit.Capitalized && d.ntaps >= 2)
}

func sameWords(a, b *Cand) bool { return a.Word == b.Word && a.Word2 == b.Word2 && a.Src == b.Src }

// sameAsTyped reports whether a candidate is spelled as typed (ignoring case).
func (d *Decoder) sameAsTyped(c *Cand, typed []byte) bool {
	return c.Kind == KindWord && equalFoldASCII(d.models[c.Src].Word(c.Word), typed)
}
