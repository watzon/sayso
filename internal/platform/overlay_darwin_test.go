package platform

import (
	"testing"

	"github.com/ebitengine/purego/objc"
)

// A panel like MyGo's, which can become the key window.
func keyPanelClass(t *testing.T) objc.Class {
	t.Helper()
	if err := loadDarwin(); err != nil {
		t.Skip(err)
	}
	if c := objc.GetClass("SaysoTestKeyPanel"); c != 0 {
		return c
	}
	yes := func(objc.ID, objc.SEL) bool { return true }
	c, err := objc.RegisterClass("SaysoTestKeyPanel", objc.GetClass("NSPanel"), nil, nil, []objc.MethodDef{
		{Cmd: sel("canBecomeKeyWindow"), Fn: yes},
		{Cmd: sel("canBecomeMainWindow"), Fn: yes},
	})
	if err != nil {
		t.Fatal(err)
	}
	return c
}

// The overlay panel never becomes the key or main window, so a press on it
// leaves the keyboard with the user's app, while another panel of the same
// class still can, also after the overlay is marked twice.
func TestTheOverlayPanelNeverBecomesKey(t *testing.T) {
	panel := keyPanelClass(t)
	// Allocated, never initialized: an NSWindow may be made only on the
	// main thread, and these calls read no window state.
	overlay := objc.ID(panel).Send(sel("alloc"))
	other := objc.ID(panel).Send(sel("alloc"))
	KeepOverlayInactive(uintptr(overlay))
	KeepOverlayInactive(uintptr(overlay))
	for _, s := range []string{"canBecomeKeyWindow", "canBecomeMainWindow"} {
		if objc.Send[bool](overlay, sel(s)) {
			t.Errorf("overlay %s is true", s)
		}
		if !objc.Send[bool](other, sel(s)) {
			t.Errorf("another panel's %s is false", s)
		}
	}
	// The overlay keeps its class: AppKit's KVO on a window fails at
	// dealloc after its class changes.
	if overlay.Class() != panel || other.Class() != panel {
		t.Fatal("a window changed class")
	}
	second := objc.ID(panel).Send(sel("alloc"))
	KeepOverlayInactive(uintptr(second))
	if objc.Send[bool](second, sel("canBecomeKeyWindow")) || !objc.Send[bool](other, sel("canBecomeKeyWindow")) {
		t.Fatal("a second overlay")
	}
}
