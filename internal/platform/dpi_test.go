package platform

import (
	"math"
	"testing"
)

func TestParseXftDPI(t *testing.T) {
	cases := []struct {
		name string
		in   string
		want float64
		ok   bool
	}{
		{"empty", "", 0, false},
		{"unset", "*customization:\t-color\nXft.antialias:\t1\n", 0, false},
		{"ubuntu gnome large text", "*customization:\t-color\nXft.dpi:\t120\nXft.antialias:\t1\n", 120, true},
		{"spaces and float", "  Xft.dpi :  144.5  \r\n", 144.5, true},
		{"comment ignored", "! Xft.dpi: 192\nXft.dpi: 120\n", 120, true},
		{"only comment", "  ! Xft.dpi: 120\n", 0, false},
		{"last valid entry wins", "Xft.dpi: 96\nXft.dpi: 120\n", 120, true},
		{"invalid later entry ignored", "Xft.dpi: 120\nXft.dpi: bogus\n", 120, true},
		{"line continuation", "Xft.dpi:\\\n 132\n", 132, true},
		{"non-matching prefix or suffix", "myXft.dpi: 144\nXft.dpi.extra: 144\n", 0, false},
		{"zero rejected", "Xft.dpi: 0\n", 0, false},
		{"negative rejected", "Xft.dpi: -96\n", 0, false},
		{"nan rejected", "Xft.dpi: NaN\n", 0, false},
		{"inf rejected", "Xft.dpi: +Inf\n", 0, false},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got, ok := ParseXftDPI(tc.in)
			if ok != tc.ok || got != tc.want {
				t.Errorf("ParseXftDPI(%q) = (%v, %v), want (%v, %v)", tc.in, got, ok, tc.want, tc.ok)
			}
		})
	}
}

func TestScaleForX11DPI(t *testing.T) {
	cases := []struct {
		name         string
		dpi          float64
		displayScale float64
		want         float32
	}{
		{"unset dpi", 0, 1, 1},
		{"negative dpi", -120, 1, 1},
		{"nan dpi", math.NaN(), 1, 1},
		{"inf dpi", math.Inf(1), 1, 1},
		{"standard 96 at 100%", 96, 1, 1},
		{"near 96 deadzone", 96.5, 1, 1},
		{"lower than 96 does not shrink", 72, 1, 1},
		{"120 dpi at 100% scale", 120, 1, 1.25},
		{"144 dpi at 100% scale", 144, 1, 1.5},
		{"192 dpi at 100% scale", 192, 1, 2},
		{"192 dpi at 200% hidpi does not double scale", 192, 2, 1},
		{"240 dpi at 200% hidpi with large text", 240, 2, 1.25},
		{"96 dpi at 200% GDK_SCALE=2 does not shrink", 96, 2, 1},
		{"zero display scale defaults to 1", 120, 0, 1.25},
		{"negative display scale defaults to 1", 120, -2, 1.25},
		{"nan display scale defaults to 1", 120, math.NaN(), 1.25},
		{"extreme dpi clamped to 3x", 960, 1, 3},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got := ScaleForX11DPI(tc.dpi, tc.displayScale)
			if got != tc.want {
				t.Errorf("ScaleForX11DPI(%v, %v) = %v, want %v", tc.dpi, tc.displayScale, got, tc.want)
			}
		})
	}
}
