package voice

import (
	"strings"
	"unicode/utf8"

	"github.com/watzon/sayso/mobile/core/textrules"
)

var marks = map[string]string{
	"comma": ",", "period": ".", "full stop": ".", "question mark": "?", "exclamation mark": "!", "exclamation point": "!",
	"colon": ":", "semicolon": ";", "semi colon": ";", "ellipsis": "…", "new line": "\n", "new paragraph": "\n\n",
	"open quote": "“", "close quote": "”", "end quote": "”", "open parenthesis": "(", "close parenthesis": ")",
	"open parentheses": "(", "close parentheses": ")", "open paren": "(", "close paren": ")", "open bracket": "[", "close bracket": "]",
	"hyphen": "-", "dash": "—", "em dash": "—", "at sign": "@", "hashtag": "#", "hash tag": "#", "percent": "%", "percent sign": "%",
	"dollar sign": "$", "ampersand": "&", "forward slash": "/", "slash": "/",
}

// Curated from the keyboard's CLDR English names and keywords (see
// mobile/tools/emojigen/DATA_SOURCES.md). Search keywords alone are too
// ambiguous for dictation: require an explicit emoji cue on either side.
var emojiAliases = map[string]string{
	"thumbs up": "👍", "thumbs down": "👎", "fire": "🔥", "laughing": "😂", "laughing face": "😂", "crying laughing": "😂",
	"laughing crying": "😂", "tears of joy": "😂", "face with tears of joy": "😂", "crying": "😭", "heart": "❤️", "red heart": "❤️",
	"smiling face": "😊", "smile": "😊", "smiley": "😊", "party popper": "🎉", "party": "🎉", "100": "💯", "one hundred": "💯",
	"hundred points": "💯", "clap": "👏", "clapping hands": "👏", "eyes": "👀", "thinking": "🤔", "thinking face": "🤔",
	"check mark": "✅", "checkmark": "✅", "rocket": "🚀", "skull": "💀", "shrug": "🤷", "heart eyes": "😍", "winking face": "😉",
	"folded hands": "🙏", "praying hands": "🙏", "sparkles": "✨", "wave": "👋", "waving hand": "👋",
}

type speechWord struct {
	gap, text string // Preserve whitespace and case outside a command.
	key       string
	mark      string // Nonempty only for spoken punctuation, not recognizer punctuation.
}

const trailingMarks = ",.;:!?"

func (w speechWord) suffix() string {
	return w.text[len(strings.TrimRight(w.text, trailingMarks)):]
}

// The longest alias is "face with tears of joy" plus the emoji cue.
const maxCommandWords = 6

func commands(text string) []speechWord {
	fields := strings.Fields(text)
	words := make([]speechWord, 0, len(fields))
	for _, field := range fields {
		i := strings.Index(text, field)
		words = append(words, speechWord{gap: text[:i], text: field, key: strings.ToLower(strings.TrimRight(field, trailingMarks))})
		text = text[i+len(field):]
	}
	out := make([]speechWord, 0, len(words))
	for i := 0; i < len(words); {
		w := words[i]
		phrase := ""
		n := 1
		// Longest match wins ("red heart emoji" before "heart emoji").
		for j := i; j < len(words) && j < i+maxCommandWords; j++ {
			if j > i {
				if strings.ContainsAny(words[j].gap, "\r\n") || words[j-1].suffix() != "" {
					break
				}
				phrase += " "
			}
			phrase += words[j].key
			var emoji string
			if name, ok := strings.CutSuffix(phrase, " emoji"); ok {
				emoji = emojiAliases[name]
			} else if name, ok := strings.CutPrefix(phrase, "emoji "); ok {
				emoji = emojiAliases[name]
			}
			if emoji != "" {
				w.text = emoji + words[j].suffix()
				w.key = emoji
				n = j - i + 1
			} else if mark := marks[phrase]; mark != "" && !literalMark(words, i, j, phrase) {
				w.text, w.key, w.mark = mark, mark, mark
				n = j - i + 1
			}
		}
		if len(out) > 0 && w.mark != "" && strings.Contains(".,;:!?…", w.mark) {
			prev := &out[len(out)-1]
			if prev.mark == "" {
				prev.text = strings.TrimRight(prev.text, trailingMarks)
			}
		}
		out = append(out, w)
		i += n
	}
	return out
}

func literalMark(words []speechWord, i, j int, phrase string) bool {
	var prev, next string
	if i > 0 {
		prev = words[i-1].key
	}
	if j+1 < len(words) {
		next = words[j+1].key
	}
	switch phrase {
	case "period":
		if next == "of" || next == "piece" || next == "drama" {
			return true
		}
		switch prev {
		case "long", "short", "brief", "grace", "trial", "waiting", "my", "her":
			return true
		}
	case "dash":
		if next == "to" || next == "for" || next == "of" || next == "into" {
			return true
		}
	case "comma":
		if next == "separated" {
			return true
		}
	default:
		if phrase == "new line" || phrase == "new paragraph" || phrase == "percent" {
			return false
		}
	}
	return prev == "a" || prev == "the" || prev == "an"
}

func render(words []speechWord, before string, d Dictionary) string {
	var b strings.Builder
	capital := textrules.SentenceStart(before)
	join := false
	for i, w := range words {
		first, _ := utf8.DecodeRuneInString(w.text)
		if i > 0 {
			if strings.ContainsAny(w.gap, "\r\n") {
				capital = true
				b.WriteString(w.gap)
			} else if !join && !(w.mark != "" && (attaches(first) || first == '\n')) {
				b.WriteString(w.gap)
			}
		}
		if capital && d.Autocap {
			w.text = textrules.CapitalizeFirst(w.text)
		} else if i == 0 && !capital {
			w.text = lowerFirstWord(w.text, d.Spelling)
		}
		b.WriteString(w.text)
		join = w.mark != "" && (opens(first) || first == '\n')
		if w.mark == "" || !strings.Contains("“”()[]", w.mark) {
			capital = textrules.SentenceStart(w.text)
		}
	}
	return b.String()
}
