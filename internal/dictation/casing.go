package dictation

import (
	"regexp"
	"strings"
	"unicode"
	"unicode/utf8"
)

// MidSentenceCase lowercases the first letter of text when before, the text
// just before the caret, ends mid-sentence: an engine capitalizes every
// dictation as a new sentence. It keeps "I" and its contractions, acronyms
// ("API"), mixed case ("GitHub"), single letters other than "A", and the
// Dictionary words and replacement targets in keep.
func MidSentenceCase(text, before string, keep []string) string {
	if !midSentence(before) {
		return text
	}
	rest := strings.TrimLeftFunc(text, unicode.IsSpace)
	if rest == "" {
		return text
	}
	for _, k := range keep {
		k = strings.TrimSpace(k)
		suffix, found := strings.CutPrefix(rest, k)
		if !found || k == "" {
			continue
		}
		next, _ := utf8.DecodeRuneInString(suffix)
		if !unicode.IsLetter(next) && !unicode.IsDigit(next) {
			return text
		}
	}
	if !lowerable(strings.Fields(rest)[0]) {
		return text
	}
	lead := len(text) - len(rest)
	first, width := utf8.DecodeRuneInString(rest)
	return text[:lead] + string(unicode.ToLower(first)) + rest[width:]
}

// lineStart is a line that holds only Markdown: a bullet, a numbered item, a
// task box, a heading, or a quote. What follows starts a sentence.
var lineStart = regexp.MustCompile(`^\s*(?:>\s*)*(?:[-*+]|#{1,6}|\d+[.)])?(?:\s*\[[ xX]\])?$`)

const (
	sentenceEnds = ".!?…。！？"
	openers      = "“‘«„‚([{¿¡"
	closers      = "\"'”’»)]}"
)

// midSentence is true when before ends inside a sentence: there is text on
// the caret's line and it does not end a sentence, open a quote or a
// bracket, or hold only a Markdown marker.
func midSentence(before string) bool {
	line := before[strings.LastIndexAny(before, "\r\n")+1:]
	t := strings.TrimRightFunc(line, unicode.IsSpace)
	if t == "" || lineStart.MatchString(t) {
		return false
	}
	last, w := utf8.DecodeLastRuneInString(t)
	if strings.ContainsRune(openers, last) {
		return false
	}
	if last == '"' || last == '\'' {
		// A straight quote after a space or at the start opens a quote.
		if len(t) == w {
			return false
		}
		prev, _ := utf8.DecodeLastRuneInString(t[:len(t)-w])
		if unicode.IsSpace(prev) || strings.ContainsRune(openers, prev) {
			return false
		}
	}
	// A closing quote or bracket ends what it closes: `"Hi." ` ends a sentence.
	t = strings.TrimRight(t, closers)
	if t == "" {
		return false
	}
	last, _ = utf8.DecodeLastRuneInString(t)
	return !strings.ContainsRune(sentenceEnds, last)
}

// lowerable is true for a word that is capitalized only because it starts a
// sentence: one capital letter followed by lowercase letters, or "A".
func lowerable(word string) bool {
	core := []rune(strings.TrimRightFunc(word, func(r rune) bool { return !unicode.IsLetter(r) && !unicode.IsDigit(r) }))
	if len(core) == 0 || !unicode.IsUpper(core[0]) {
		return false
	}
	if len(core) == 1 {
		return core[0] == 'A'
	}
	if core[0] == 'I' && (core[1] == '\'' || core[1] == '’') {
		return false
	}
	for _, r := range core[1:] {
		if unicode.IsUpper(r) {
			return false
		}
	}
	return true
}

// capitalizesNouns is true for a language that capitalizes every noun, where
// a capital letter mid-sentence is usually right.
func capitalizesNouns(lang string) bool {
	base, _, _ := strings.Cut(strings.ToLower(lang), "-")
	base, _, _ = strings.Cut(base, "_")
	return base == "de" || base == "lb"
}
