package platform

import "testing"

func TestAdjustMidSentenceCase(t *testing.T) {
	tests := []struct {
		name   string
		text   string
		before string
		want   string
	}{
		{
			name:   "mid-sentence lowercases first letter",
			text:   "Probably ship this",
			before: "We should ",
			want:   "probably ship this",
		},
		{
			name:   "mid-sentence after comma",
			text:   "And then deploy",
			before: "First build, ",
			want:   "and then deploy",
		},
		{
			name:   "start of empty field keeps capitalization",
			text:   "Hello world",
			before: "",
			want:   "Hello world",
		},
		{
			name:   "after period keeps capitalization",
			text:   "Next sentence",
			before: "Done. ",
			want:   "Next sentence",
		},
		{
			name:   "after question mark keeps capitalization",
			text:   "Yes please",
			before: "Ready? ",
			want:   "Yes please",
		},
		{
			name:   "after newline keeps capitalization",
			text:   "New paragraph",
			before: "Line one\n",
			want:   "New paragraph",
		},
		{
			name:   "preserves single letter I",
			text:   "I think so",
			before: "Yes, ",
			want:   "I think so",
		},
		{
			name:   "preserves I contractions",
			text:   "I'm on it",
			before: "Sure, ",
			want:   "I'm on it",
		},
		{
			name:   "preserves acronyms",
			text:   "API key",
			before: "Pass the ",
			want:   "API key",
		},
		{
			name:   "preserves CamelCase",
			text:   "GitHub Actions",
			before: "Run on ",
			want:   "GitHub Actions",
		},
		{
			name:   "already lowercase unchanged",
			text:   "already lower",
			before: "This is ",
			want:   "already lower",
		},
	}

	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			if got := adjustMidSentenceCase(tc.text, tc.before); got != tc.want {
				t.Fatalf("adjustMidSentenceCase(%q, %q) = %q, want %q", tc.text, tc.before, got, tc.want)
			}
		})
	}
}
