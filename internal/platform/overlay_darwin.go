package platform

import "github.com/ebitengine/purego/objc"

// KeepOverlayInactive keeps a press on the overlay panel from taking the
// keyboard from the app the user is in: the panel becomes the key window
// only for a view that asks for it, and the overlay has none.
func KeepOverlayInactive(window uintptr) {
	if window == 0 || loadDarwin() != nil {
		return
	}
	withPool(func() {
		w := objc.ID(window)
		if objc.Send[bool](w, sel("respondsToSelector:"), sel("setBecomesKeyOnlyIfNeeded:")) {
			w.Send(sel("setBecomesKeyOnlyIfNeeded:"), true)
		}
	})
}
