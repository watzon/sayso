package dictation

import "testing"

func TestMidSentenceCase(t *testing.T) {
	tests := []struct {
		name, text, before, want string
		keep                     []string
	}{
		{name: "mid-sentence", text: "Probably ship this", before: "We should ", want: "probably ship this"},
		{name: "after a comma", text: "And then deploy", before: "First build, ", want: "and then deploy"},
		{name: "no space before the caret", text: "Probably", before: "We should", want: "probably"},
		{name: "leading space kept", text: " Probably", before: "We should", want: " probably"},
		{name: "after a colon", text: "Three things", before: "Note: ", want: "three things"},
		{name: "after a closing quote mid-sentence", text: "Is a word", before: `The word "foo" `, want: "is a word"},
		{name: "after a closing bracket mid-sentence", text: "Then we go", before: "Build (fast) ", want: "then we go"},

		{name: "empty field", text: "Hello world", before: "", want: "Hello world"},
		{name: "only spaces", text: "Hello", before: "   ", want: "Hello"},
		{name: "after a period", text: "Next sentence", before: "Done. ", want: "Next sentence"},
		{name: "after a period, no space", text: "Next", before: "Done.", want: "Next"},
		{name: "after a question mark", text: "Yes please", before: "Ready? ", want: "Yes please"},
		{name: "after an ellipsis", text: "Anyway", before: "Well… ", want: "Anyway"},
		{name: "after a CJK full stop", text: "Hello", before: "完了。", want: "Hello"},
		{name: "after a newline", text: "New paragraph", before: "Line one\n", want: "New paragraph"},
		{name: "after a newline and indent", text: "New paragraph", before: "Line one\n    ", want: "New paragraph"},
		{name: "after a closing quote after a period", text: "Then", before: `He said "Hi." `, want: "Then"},
		{name: "after a curly closing quote after a period", text: "Then", before: "He said “Hi.” ", want: "Then"},
		{name: "after a closing bracket after a period", text: "Then", before: "Fine (really.) ", want: "Then"},
		{name: "after an opening straight quote", text: "Hello there", before: `He said "`, want: "Hello there"},
		{name: "after an opening curly quote", text: "Hello there", before: "He said “", want: "Hello there"},
		{name: "after an opening bracket", text: "See below", before: "Done (", want: "See below"},
		{name: "after a straight quote at the start", text: "Hello", before: `"`, want: "Hello"},

		{name: "Markdown bullet", text: "Buy milk", before: "- ", want: "Buy milk"},
		{name: "Markdown bullet after text", text: "Buy milk", before: "List:\n* ", want: "Buy milk"},
		{name: "Markdown plus bullet", text: "Buy milk", before: "+ ", want: "Buy milk"},
		{name: "Markdown numbered item", text: "Buy milk", before: "  2) ", want: "Buy milk"},
		{name: "Markdown task", text: "Buy milk", before: "- [ ] ", want: "Buy milk"},
		{name: "Markdown heading", text: "Overview", before: "## ", want: "Overview"},
		{name: "Markdown quote", text: "Quoted", before: "> ", want: "Quoted"},
		{name: "Markdown quote in a bullet", text: "Quoted", before: "> - ", want: "Quoted"},
		{name: "dash mid-sentence", text: "Which is fine", before: "It broke - ", want: "which is fine"},

		{name: "I", text: "I think so", before: "Yes, ", want: "I think so"},
		{name: "I'm", text: "I'm on it", before: "Sure, ", want: "I'm on it"},
		{name: "I’ll with a curly apostrophe", text: "I’ll go", before: "Sure, ", want: "I’ll go"},
		{name: "single letter A", text: "A pen", before: "Hand me ", want: "a pen"},
		{name: "single letter A with a comma", text: "A, b, and c", before: "Options ", want: "a, b, and c"},
		{name: "other single letters", text: "B is next", before: "Plan ", want: "B is next"},
		{name: "acronym", text: "API key", before: "Pass the ", want: "API key"},
		{name: "mixed case", text: "GitHub Actions", before: "Run on ", want: "GitHub Actions"},
		{name: "already lowercase", text: "already lower", before: "This is ", want: "already lower"},
		{name: "number first", text: "3 apples", before: "I want ", want: "3 apples"},
		{name: "Cyrillic", text: "Потом", before: "Сначала ", want: "потом"},
		{name: "Dictionary word kept", text: "Sayso rocks", before: "I think ", keep: []string{"Sayso"}, want: "Sayso rocks"},
		{name: "Dictionary phrase kept", text: "Acme Corp said", before: "Then ", keep: []string{"Acme Corp"}, want: "Acme Corp said"},
		{name: "other Dictionary words do not count", text: "Then Sayso", before: "And ", keep: []string{"Sayso"}, want: "then Sayso"},
		{name: "empty text", text: "", before: "We ", want: ""},
		{name: "only spaces in text", text: "  ", before: "We ", want: "  "},
	}
	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			if got := MidSentenceCase(tc.text, tc.before, tc.keep); got != tc.want {
				t.Fatalf("MidSentenceCase(%q, %q) = %q, want %q", tc.text, tc.before, got, tc.want)
			}
		})
	}
}

func TestCapitalizesNouns(t *testing.T) {
	for lang, want := range map[string]bool{"de": true, "de-AT": true, "DE_ch": true, "lb": true, "en": false, "auto": false, "": false, "nl": false} {
		if got := capitalizesNouns(lang); got != want {
			t.Errorf("capitalizesNouns(%q) = %v", lang, got)
		}
	}
}
