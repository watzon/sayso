package platform

import (
	"math"
	"strconv"
	"strings"
)

const (
	x11BaselineDPI = 96.0
	minX11UIScale  = 1.01
	maxX11UIScale  = 3.0
)

// ParseXftDPI reads the Xft.dpi entry from an X11 RESOURCE_MANAGER string.
// Following Xrm precedence, when Xft.dpi appears more than once, the last
// valid entry wins.
func ParseXftDPI(resources string) (float64, bool) {
	if resources == "" {
		return 0, false
	}
	// Normalize CRLF and join Xrm backslash-continued lines.
	resources = strings.ReplaceAll(resources, "\r\n", "\n")
	lines := strings.Split(resources, "\n")

	var (
		dpi   float64
		found bool
		cur   strings.Builder
	)
	process := func(line string) {
		trimmed := strings.TrimSpace(line)
		if trimmed == "" || strings.HasPrefix(trimmed, "!") {
			return
		}
		key, val, ok := strings.Cut(trimmed, ":")
		if !ok {
			return
		}
		if strings.TrimSpace(key) != "Xft.dpi" {
			return
		}
		v, err := strconv.ParseFloat(strings.TrimSpace(val), 64)
		if err != nil || math.IsNaN(v) || math.IsInf(v, 0) || v <= 0 {
			return
		}
		dpi = v
		found = true
	}

	for _, raw := range lines {
		if strings.HasSuffix(raw, `\`) {
			cur.WriteString(strings.TrimSuffix(raw, `\`))
			continue
		}
		if cur.Len() > 0 {
			cur.WriteString(raw)
			process(cur.String())
			cur.Reset()
		} else {
			process(raw)
		}
	}
	if cur.Len() > 0 {
		process(cur.String())
	}
	return dpi, found
}

// ScaleForX11DPI computes the additional UI zoom factor needed on Linux X11
// when Xft.dpi exceeds the display's integer scale factor (for example,
// Xft.dpi: 120 at 100% display scale -> 1.25x, while Xft.dpi: 192 at 200%
// display scale -> 1.0x so HiDPI setups are not double-scaled).
func ScaleForX11DPI(dpi, displayScale float64) float32 {
	if dpi <= 0 || math.IsNaN(dpi) || math.IsInf(dpi, 0) {
		return 1
	}
	if displayScale <= 0 || math.IsNaN(displayScale) || math.IsInf(displayScale, 0) {
		displayScale = 1
	}
	scale := (dpi / x11BaselineDPI) / displayScale
	if scale < minX11UIScale {
		return 1
	}
	if scale > maxX11UIScale {
		scale = maxX11UIScale
	}
	return float32(scale)
}
