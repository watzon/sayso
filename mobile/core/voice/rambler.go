package voice

import (
	"strings"

	"github.com/watzon/sayso/mobile/core/textrules"
)

// cleanSpeech only edits the current utterance. A sentence, line break or
// spoken mark fences off earlier words from subsequent corrections.
func cleanSpeech(words []speechWord) []speechWord {
	words = withoutFillers(words)
	out := words[:0]
	start := 0
	for i := 0; i < len(words); i++ {
		w := words[i]
		if strings.ContainsAny(w.gap, "\r\n") {
			start = len(out)
		}
		clause := out[start:]
		if len(clause) > 0 && i+2 < len(words) && correction(clause, words[i:i+3]) {
			i += 2
			w = words[i]
			// A repeated anchor restarts the short phrase ("on Thursday ...
			// on Friday"); otherwise replace just the last word.
			cut := len(out) - 1
			for j := cut - 1; j >= start && j >= len(out)-4; j-- {
				if out[j].key == w.key {
					cut = j
					break
				}
			}
			w.gap = out[cut].gap
			out = out[:cut]
		}
		out = append(out, w)
		if n := repeated(out[start:]); n > 0 {
			out = out[:len(out)-n]
			last := &out[len(out)-1]
			last.text = strings.TrimSuffix(last.text, ",") + w.suffix()
		}
		if w.mark != "" || textrules.SentenceStart(w.text) {
			start = len(out)
		}
	}
	return out
}

func withoutFillers(words []speechWord) []speechWord {
	out := words[:0]
	start := 0
	for i, w := range words {
		if strings.ContainsAny(w.gap, "\r\n") {
			start = len(out)
		}
		clause := out[start:]
		if filler(w, clause, words[i+1:]) {
			if len(clause) > 0 {
				last := &out[len(out)-1]
				last.text = strings.TrimSuffix(last.text, ",")
				if textrules.SentenceStart(w.text) {
					last.text += w.suffix()
					start = len(out)
				}
			}
			if i+1 < len(words) && strings.ContainsAny(w.gap, "\r\n") {
				words[i+1].gap = w.gap
			}
			continue
		}

		out = append(out, w)
		if w.mark != "" || textrules.SentenceStart(w.text) {
			start = len(out)
		}
	}
	return out
}

func filler(w speechWord, clause, rest []speechWord) bool {
	switch w.key {
	case "um", "uh", "er", "umm", "uhh":
		return strings.TrimRight(w.text, trailingMarks) != "ER"
	case "like":
		if len(clause) == 0 {
			if len(rest) > 1 && rest[1].key == "said" {
				return false
			}
			return len(rest) > 0 && (strings.HasSuffix(w.text, ",") || rest[0].key == "i" || rest[0].key == "we")
		}
		prev := clause[len(clause)-1]
		if strings.HasSuffix(prev.text, ",") && strings.HasSuffix(w.text, ",") {
			return true
		}
		switch prev.key {
		case "can", "could", "should", "will", "and", "so":
			return true
		}
	}
	return false
}

func correction(clause, cue []speechWord) bool {
	for _, w := range cue {
		if w.mark != "" || strings.ContainsAny(w.gap, "\r\n") {
			return false
		}
	}
	if textrules.SentenceStart(cue[0].text) || textrules.SentenceStart(cue[1].text) {
		return false
	}
	switch cue[0].key + " " + cue[1].key {
	case "actually no":
		switch clause[len(clause)-1].key {
		case "there's", "is", "was", "are", "were", "have", "has", "had", "it's", "and", "but":
			return false
		}
		return true
	case "wait no":
		return cue[2].key != "more" && cue[2].key != "longer"
	case "no wait":
		return cue[2].key != "time"
	case "scratch that":
		return cue[2].key != "itch"
	case "i mean":
		switch clause[len(clause)-1].key {
		case "what", "when", "that", "and", "but", "if", "do", "did", "does", "say", "know":
			return false
		}
		switch cue[2].key {
		case "it", "that", "to", "what", "i", "we", "you", "the", "this":
			return false
		}
		return true
	}
	return false
}

// repeated finds a stutter of one to three words, not deliberate emphasis.
func repeated(words []speechWord) int {
	for n := min(3, len(words)/2); n > 0; n-- {
		tail := words[len(words)-2*n:]
		if n == 1 {
			switch tail[0].key {
			case "very", "really", "so", "had", "that", "no", "bye":
				return 0
			}
		}
		match := true
		for i := 0; i < n; i++ {
			if tail[i].key != tail[i+n].key || !firstWord.MatchString(tail[i].key) {
				match = false
				break
			}
		}
		if match {
			return n
		}
	}
	return 0
}
