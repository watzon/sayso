package platform

import (
	"strings"
	"unicode"
	"unicode/utf8"
)

// adjustMidSentenceCase lowercases the leading letter of text when the cursor
// is mid-sentence (non-empty text before the cursor on the same line that does
// not end with sentence-ending punctuation). Single-letter "I", contractions
// like "I'm", acronyms ("API"), and CamelCase ("GitHub") are preserved.
func adjustMidSentenceCase(text, before string) string {
	trimmed := strings.TrimRightFunc(before, unicode.IsSpace)
	if trimmed == "" || strings.ContainsAny(before[len(trimmed):], "\r\n") {
		return text
	}
	prev, _ := utf8.DecodeLastRuneInString(trimmed)
	if strings.ContainsRune(".!?。！？", prev) {
		return text
	}

	lead := len(text) - len(strings.TrimLeftFunc(text, unicode.IsSpace))
	rest := text[lead:]
	if rest == "" {
		return text
	}
	word := strings.Fields(rest)[0]
	if !shouldLowercaseMidSentence(word) {
		return text
	}
	first, width := utf8.DecodeRuneInString(rest)
	return text[:lead] + string(unicode.ToLower(first)) + rest[width:]
}

func shouldLowercaseMidSentence(word string) bool {
	trimmed := strings.TrimRight(word, ".,!?:;")
	runes := []rune(trimmed)
	if len(runes) < 2 {
		return false
	}
	if !unicode.IsUpper(runes[0]) || !unicode.In(runes[0], unicode.Latin) {
		return false
	}
	if runes[0] == 'I' && (runes[1] == '\'' || runes[1] == '’') {
		return false
	}
	for _, r := range runes[1:] {
		if unicode.IsUpper(r) {
			return false
		}
	}
	return true
}
