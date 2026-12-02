package platform

import (
	"os"
	"time"
	"unsafe"
)

type textRange struct{ Start, Length int64 }

const (
	kAXValueCFRangeType = 4
	beforeCursorWindow  = 32
)

// readTextBeforeCursor reads a short slice immediately before the caret in the
// frontmost app's focused text field. It skips secure text fields and never
// reads AXValue.
func readTextBeforeCursor() (string, bool) {
	if bindFocus() != nil {
		return "", false
	}
	pid := frontmostPID()
	if pid <= 0 || pid == int32(os.Getpid()) {
		return "", false
	}
	app := axUIElementCreateApplication(pid)
	if app == 0 {
		return "", false
	}
	defer cfRelease(app)
	axUIElementSetMessagingTimeout(app, axTimeoutSeconds)

	el := focusedTextElement(app)
	if el == 0 {
		return "", false
	}
	defer cfRelease(el)

	if sub := axCopyAttribute(el, "AXSubrole"); sub != 0 {
		defer cfRelease(sub)
		if cfGetTypeID(sub) != cfStringGetTypeID() || goStringFromCF(sub) == "AXSecureTextField" {
			return "", false
		}
	}
	var sel textRange
	if !axValue(el, "AXSelectedTextRange", kAXValueCFRangeType, unsafe.Pointer(&sel)) || sel.Start < 0 {
		return "", false
	}
	if sel.Start == 0 {
		return "", true
	}
	r := textRange{
		Start:  max(0, sel.Start-beforeCursorWindow),
		Length: min(sel.Start, beforeCursorWindow),
	}
	value := axValueCreate(kAXValueCFRangeType, unsafe.Pointer(&r))
	if value == 0 {
		return "", false
	}
	defer cfRelease(value)
	attr := cfString("AXStringForRange")
	defer cfRelease(attr)
	var out uintptr
	if axCopyParameterized(el, attr, value, &out) != 0 || out == 0 {
		return "", false
	}
	defer cfRelease(out)
	if cfGetTypeID(out) != cfStringGetTypeID() {
		return "", false
	}
	return goStringFromCF(out), true
}

func focusedTextElement(app uintptr) uintptr {
	if el := axCopyAttribute(app, "AXFocusedUIElement"); el != 0 {
		return el
	}
	attr := cfString("AXManualAccessibility")
	defer cfRelease(attr)
	axSetAttribute(app, attr, kCFBooleanTrue)
	for range 4 {
		time.Sleep(25 * time.Millisecond)
		if el := axCopyAttribute(app, "AXFocusedUIElement"); el != 0 {
			return el
		}
	}
	return 0
}
