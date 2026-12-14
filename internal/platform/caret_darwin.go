package platform

import (
	"os"
	"unsafe"
)

type textRange struct{ Start, Length int64 }

const (
	kAXValueCFRangeType = 4
	// caretWindow is how many UTF-16 units before the caret are read.
	caretWindow = 32
)

// macCaret reads the text around the caret through Accessibility.
type macCaret struct{ self int32 }

func newMacCaret() *macCaret { return &macCaret{self: int32(os.Getpid())} }

// TextAroundCursor reads a short slice just before the caret of the focused
// element of the app in front, and the character after the selection, with
// AXStringForRange: it never reads AXValue, and it skips secure text fields
// and secure input. It asks once and does not wait: an app that does not
// expose its focused element (a terminal, an Electron app without its
// accessibility tree) gives ok false.
func (m *macCaret) TextAroundCursor() (before, after string, ok bool) {
	if loadDarwin() != nil || bindFocus() != nil || !axIsProcessTrusted() || isSecureEventInputEnabled() {
		return "", "", false
	}
	pid := frontmostPID()
	if pid <= 0 || pid == m.self {
		return "", "", false
	}
	app := axUIElementCreateApplication(pid)
	if app == 0 {
		return "", "", false
	}
	defer cfRelease(app)
	axUIElementSetMessagingTimeout(app, axTimeoutSeconds)

	el := axCopyAttribute(app, "AXFocusedUIElement")
	if el == 0 {
		return "", "", false
	}
	defer cfRelease(el)
	axUIElementSetMessagingTimeout(el, axTimeoutSeconds)

	if sub := axCopyAttribute(el, "AXSubrole"); sub != 0 {
		defer cfRelease(sub)
		if cfGetTypeID(sub) != cfStringGetTypeID() || goStringFromCF(sub) == "AXSecureTextField" {
			return "", "", false
		}
	}
	var sel textRange
	if !axValue(el, "AXSelectedTextRange", kAXValueCFRangeType, unsafe.Pointer(&sel)) || sel.Start < 0 || sel.Length < 0 {
		return "", "", false
	}
	if sel.Start > 0 {
		if before, ok = axStringForRange(el, textRange{Start: max(0, sel.Start-caretWindow), Length: min(sel.Start, caretWindow)}); !ok {
			return "", "", false
		}
	}
	// At the end of the field the range is out of bounds: after stays "".
	after, _ = axStringForRange(el, textRange{Start: sel.Start + sel.Length, Length: 1})
	return before, after, true
}

// axStringForRange is the text of el in r.
func axStringForRange(el uintptr, r textRange) (string, bool) {
	value := axValueCreate(kAXValueCFRangeType, unsafe.Pointer(&r))
	if value == 0 {
		return "", false
	}
	defer cfRelease(value)
	attr := cfString("AXStringForRange")
	defer cfRelease(attr)
	var out uintptr
	if axCopyParameterized(el, attr, value, &out) != kAXErrorSuccess || out == 0 {
		return "", false
	}
	defer cfRelease(out)
	if cfGetTypeID(out) != cfStringGetTypeID() {
		return "", false
	}
	return goStringFromCF(out), true
}
