package dictation

import "testing"

func TestFitSpacing(t *testing.T) {
	tests := []struct {
		name, text, before, after string
		trailing                  bool
		want                      string
	}{
		{name: "joins the word before and a question mark after", text: "brother", before: "Yo whats up", after: "?", trailing: true, want: " brother"},
		{name: "between two words", text: "dedicated to this", before: "How are", after: " ", trailing: true, want: " dedicated to this"},
		{name: "before a word with no space", text: "very", before: "a ", after: "good", trailing: false, want: "very "},
		{name: "after a space at the end", text: "hello", before: "We said ", after: "", trailing: true, want: "hello "},
		{name: "trailing off at the end", text: "hello", before: "We said ", after: "", trailing: false, want: "hello"},
		{name: "empty field", text: "Hello", before: "", after: "", trailing: true, want: "Hello "},
		{name: "quoted phrase", text: `"Hello"`, before: "He said", trailing: true, want: ` "Hello" `},
		{name: "closing quote", text: `"`, before: `"Hello`, want: `"`},
		{name: "possessive", text: "s", before: "John'", trailing: true, want: "s "},
		{name: "after a period", text: "Next", before: "Done.", after: "", trailing: true, want: " Next "},
		{name: "after a comma", text: "and", before: "bread,", after: "", trailing: false, want: " and"},
		{name: "after a newline", text: "Hi", before: "Line\n", after: "", trailing: true, want: "Hi "},
		{name: "text that starts with punctuation", text: ", and so on", before: "apples", after: "", trailing: false, want: ", and so on"},
		{name: "text that starts with a space", text: " hi", before: "say", after: "", trailing: false, want: " hi"},
		{name: "text that ends with a newline", text: "Hi\n", before: "", after: "x", trailing: true, want: "Hi\n"},
		{name: "after an opening bracket", text: "see below", before: "done (", after: ")", trailing: true, want: "see below"},
		{name: "after an opening quote", text: "Hi", before: `He said "`, after: `"`, trailing: true, want: "Hi"},
		{name: "after a closing quote", text: "and", before: `the "foo"`, after: "", trailing: false, want: " and"},
		{name: "after a straight quote at the start", text: "Hi", before: `"`, after: "", trailing: false, want: "Hi"},
		{name: "after a slash", text: "docs", before: "see /", after: "", trailing: false, want: "docs"},
		{name: "before a period", text: "done", before: "all ", after: ".", trailing: true, want: "done"},
		{name: "before an opening bracket", text: "this", before: "see ", after: "(x)", trailing: false, want: "this "},
		{name: "Chinese", text: "你好", before: "我说", after: "。", trailing: true, want: "你好"},
		{name: "Japanese after Latin", text: "こんにちは", before: "Hello", after: "", trailing: false, want: "こんにちは"},
		{name: "only spaces", text: "  ", before: "a", after: "b", trailing: true, want: "  "},
	}
	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			if got := FitSpacing(tc.text, tc.before, tc.after, tc.trailing); got != tc.want {
				t.Fatalf("FitSpacing(%q, %q, %q, %v) = %q, want %q", tc.text, tc.before, tc.after, tc.trailing, got, tc.want)
			}
		})
	}
}
