package platform

import (
	"os"
	"strings"

	"github.com/jezek/xgb"
	"github.com/jezek/xgb/xproto"
)

// shouldReadX11DPI reports whether the UI is running on X11 (or explicitly
// forced onto X11 via GDK_BACKEND) so Xft.dpi should be consulted. On native
// Wayland sessions, XWayland's RESOURCE_MANAGER belongs to XWayland scaling
// rather than native GTK Wayland windows.
func shouldReadX11DPI(getenv func(string) string) bool {
	s := detectSession(getenv)
	if !s.hasX11 {
		return false
	}
	if s.kind == sessionX11 {
		return true
	}
	if s.kind == sessionWayland {
		for _, part := range strings.Split(getenv("GDK_BACKEND"), ",") {
			if p := strings.TrimSpace(part); p != "" {
				return strings.EqualFold(p, "x11")
			}
		}
	}
	return false
}

// X11DPI reads Xft.dpi from the X11 root window's RESOURCE_MANAGER property.
// It returns 0 when not running on X11, when Xft.dpi is unset, or on error.
func X11DPI() float64 {
	if !shouldReadX11DPI(os.Getenv) {
		return 0
	}
	raw, ok := x11ResourceManager()
	if !ok {
		return 0
	}
	dpi, ok := ParseXftDPI(raw)
	if !ok {
		return 0
	}
	return dpi
}

// x11ResourceManager reads the root window's RESOURCE_MANAGER property via X11.
func x11ResourceManager() (string, bool) {
	conn, err := xgb.NewConn()
	if err != nil {
		return "", false
	}
	defer conn.Close()

	root := xproto.Setup(conn).DefaultScreen(conn).Root
	// Read in 32-bit word chunks up to 1 MiB so large color schemes do not truncate Xft.dpi.
	const chunkWords = 16384 // 64 KiB
	const maxBytes = 1 << 20 // 1 MiB
	var (
		buf    []byte
		offset uint32
	)
	for len(buf) < maxBytes {
		r, err := xproto.GetProperty(conn, false, root, xproto.AtomResourceManager, xproto.AtomString, offset, chunkWords).Reply()
		if err != nil || r == nil || r.Format != 8 {
			return "", false
		}
		buf = append(buf, r.Value...)
		if r.BytesAfter == 0 || len(r.Value) == 0 {
			break
		}
		offset += uint32(len(r.Value) / 4)
	}
	if len(buf) == 0 {
		return "", false
	}
	return string(buf), true
}
