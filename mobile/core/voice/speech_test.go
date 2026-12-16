package voice

import "testing"

func TestSpokenCommands(t *testing.T) {
	for _, c := range []struct{ raw, before, after, want string }{
		{"um I I like Tuesday actually no Wednesday", "", "", "Um I I like Tuesday actually no Wednesday"},
		{"Hello, comma, world period. ready question mark yes exclamation point wow exclamation mark", "", "", "Hello, world. Ready? Yes! Wow!"},
		{"list colon alpha semicolon beta full stop new paragraph next new line last", "", "", "List: alpha; beta.\n\nNext\nLast"},
		{"open quote hi question mark close quote then open parenthesis aside close parenthesis period", "", "", "“Hi?” Then (aside)."},
		{"well hyphen known dash maybe ellipsis right", "", "", "Well-known — maybe… Right"},
		{"tag at sign alex hashtag launch dollar sign 10 and 50 percent sign", "", "", "Tag @alex #launch $10 and 50%"},
		{"hello period", "", "next", "Hello. "}, {"new paragraph", "one", "two", "\n\n"},
		{"hyphen", "well", "known", "-"}, {"close quote", "“Hello", "there", "” "},
		{"a period of time and a long period of rain", "", "", "A period of time and a long period of rain"},
		{"a comma-separated list", "", "", "A comma-separated list"},
		{"dash to the store and dash to work", "", "", "Dash to the store and dash to work"},
		{"the colon is a punctuation mark", "", "", "The colon is a punctuation mark"},
		{"fire heart thumbs up laughing eyes", "", "", "Fire heart thumbs up laughing eyes"},
		{"fire emoji red heart emoji crying laughing emoji emoji thumbs up", "", "", "🔥 ❤️ 😂 👍"},
		{"omw comma git hub rocket emoji", "I'm", "now", " on my way, GitHub 🚀 "},
		{"notareal emoji and fire-emoji", "", "", "Notareal emoji and fire-emoji"},
	} {
		if got := PostProcess(c.raw, c.before, c.after, testDict()); got != c.want {
			t.Errorf("%q: got %q want %q", c.raw, got, c.want)
		}
	}
}

func TestRambler(t *testing.T) {
	for raw, want := range map[string]string{
		"Um, uh er like I I I think we should go":                              "I think we should go",
		"we we should we should leave on Tuesday actually no Wednesday period": "We should leave on Wednesday.",
		"meet Tuesday, actually, no, Wednesday at 3, wait no 4":                "Meet Wednesday at 4",
		"send to Alex I mean Sam tomorrow":                                     "Send to Sam tomorrow",
		"let's meet on Thursday scratch that on Friday":                        "Let's meet on Friday",
		"buy milk scratch that buy bread":                                      "Buy bread",
		"red scratch that blue":                                                "Blue",
		"Um, I, I was, like, really tired. uh so I slept":                      "I was really tired. So I slept",
		"we can like go now new paragraph er next step":                        "We can go now\n\nNext step",
		"um uh er": "",
		"I like apples. I mean it. I actually agree.": "I like apples. I mean it. I actually agree.",
		"looks like rain and feels like snow":         "Looks like rain and feels like snow",
		"I know what I mean and I like it":            "I know what I mean and I like it",
		"very very good. go. go!":                     "Very very good. Go. Go!",
		"go to the ER now":                            "Go to the ER now",
		"first. wait no more than a minute":           "First. Wait no more than a minute",
		"start new line um uh finish":                 "Start\nFinish",
		"first\num next":                              "First\nNext",
		"I would like some tea":                       "I would like some tea",
		"just like yesterday":                         "Just like yesterday",
		"there is actually no need to wait":           "There is actually no need to wait",
		"can you scratch that itch":                   "Can you scratch that itch",
		"we should wait no longer":                    "We should wait no longer",
		"like I said before":                          "Like I said before",
		"go go. stop stop!":                           "Go. Stop!",
		"meet Tuesday actually no um Wednesday":       "Meet Wednesday",
		"we should like uh meet at 4":                 "We should meet at 4",
		"I had had enough":                            "I had had enough",
		"I actually know what you mean":               "I actually know what you mean",
		"meet Tuesday actually no":                    "Meet Tuesday actually no",
	} {
		if got := PostProcessMode(raw, "", "", testDict(), true); got != want {
			t.Errorf("%q: got %q want %q", raw, got, want)
		}
	}
	if got := PostProcessMode("uh omw to git hub thumbs up emoji", "I'm", "now", testDict(), true); got != " on my way to GitHub 👍 " {
		t.Error(got)
	}
}

func TestEmojiCues(t *testing.T) {
	for alias, emoji := range emojiAliases {
		for _, cue := range []string{alias + " emoji", "emoji " + alias} {
			if got := PostProcess(cue, "", "", Dictionary{}); got != emoji {
				t.Errorf("%s: %q want %q", cue, got, emoji)
			}
		}
		if got := PostProcess(alias, "", "", Dictionary{}); got != alias {
			t.Errorf("uncued %s: %q", alias, got)
		}
	}
}
