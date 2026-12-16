package dictation

import (
	"strings"
	"unicode"
	"unicode/utf8"
)

const (
	// noSpaceAfter are characters that the next word joins: an opening quote
	// or bracket, a path, a mention, a tag.
	noSpaceAfter = openers + `/\@#$_-`
	// noSpaceBefore are characters that join the word before them.
	noSpaceBefore = `,.!?;:…%)]}”’»"'。、，！？；：`
)

// FitSpacing is the text to paste at the caret, given before and after it
// (as platform.CaretReader reads them). It adds a space before text that
// would join the word before ("up" + "brother"), and a space after it that
// keeps it from joining the word after. At the end of the field the space
// after follows trailing (the "add a space after the text" setting); before
// a space or punctuation there is none ("brother" + "?"). Languages that
// write no spaces between words (Chinese, Japanese) get none.
func FitSpacing(text, before, after string, trailing bool) string {
	if strings.TrimSpace(text) == "" {
		return text
	}
	last, _ := utf8.DecodeLastRuneInString(text)
	if spaceBefore(before, text) {
		text = " " + text
	}
	if spaceAfter(last, after, trailing) {
		text += " "
	}
	return text
}

func spaceBefore(before, text string) bool {
	first, width := utf8.DecodeRuneInString(text)
	if before == "" || unicode.IsSpace(first) {
		return false
	}
	if strings.ContainsRune(noSpaceBefore, first) {
		// A pair of straight quotes starts a phrase rather than closing one.
		if (first != '"' && first != '\'') || !strings.ContainsRune(text[width:], first) {
			return false
		}
	}
	prev, w := utf8.DecodeLastRuneInString(before)
	if (prev == '\'' || prev == '’') && text == "s" {
		return false
	}
	if unicode.IsSpace(prev) || strings.ContainsRune(noSpaceAfter, prev) || unspaced(prev) || unspaced(first) {
		return false
	}
	if prev == '"' || prev == '\'' {
		// A straight quote after a space or at the start opens a quote.
		rest := before[:len(before)-w]
		if rest == "" {
			return false
		}
		p, _ := utf8.DecodeLastRuneInString(rest)
		return !unicode.IsSpace(p) && !strings.ContainsRune(openers, p)
	}
	return true
}

func spaceAfter(last rune, after string, trailing bool) bool {
	if unicode.IsSpace(last) {
		return false
	}
	if after == "" {
		return trailing
	}
	next, _ := utf8.DecodeRuneInString(after)
	if unicode.IsSpace(next) || strings.ContainsRune(noSpaceBefore, next) || unspaced(last) || unspaced(next) {
		return false
	}
	return !strings.ContainsRune(noSpaceAfter, last)
}

// unspaced is a character of a script written without spaces between words.
func unspaced(r rune) bool {
	return unicode.In(r, unicode.Han, unicode.Hiragana, unicode.Katakana, unicode.Thai, unicode.Lao, unicode.Khmer, unicode.Myanmar)
}
