//go:build !linux

package platform

// X11DPI returns 0 on non-Linux platforms.
func X11DPI() float64 { return 0 }
