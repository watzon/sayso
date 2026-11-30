package platform

import (
	"sync"
	"unsafe"

	"github.com/ebitengine/purego"
	"github.com/ebitengine/purego/objc"
)

// KeepOverlayInactive keeps a press on the overlay panel from taking the
// keyboard from the app the user is in. MyGo's panel can become the key
// window and its surface asks for that on a press, so the overlay instance
// is marked and its class answers no for a marked window; other windows of
// the class keep their answer. The window keeps its class: AppKit's KVO on
// a window fails at dealloc after object_setClass. The surface still gets
// the press, as it accepts the first mouse, and the pointer, as a panel
// tracks it always.
func KeepOverlayInactive(window uintptr) {
	if window == 0 || loadDarwin() != nil {
		return
	}
	withPool(func() {
		w := objc.ID(window)
		if objc.Send[bool](w, sel("respondsToSelector:"), sel("setBecomesKeyOnlyIfNeeded:")) {
			w.Send(sel("setBecomesKeyOnlyIfNeeded:"), true)
		}
		if !askMarkedWindows(objc.Send[objc.Class](w, sel("class"))) {
			return
		}
		yes := objc.ID(objc.GetClass("NSNumber")).Send(sel("numberWithBool:"), true)
		objcSetAssociatedObject(w, unsafe.Pointer(&nonKeyMark), yes, objcAssociationRetainNonatomic)
	})
}

const objcAssociationRetainNonatomic = 1

// nonKeyMark's address is the associated-object key of a marked window.
var nonKeyMark byte

func markedNonKey(w objc.ID) bool {
	return objcGetAssociatedObject(w, unsafe.Pointer(&nonKeyMark)) != 0
}

var nonKey struct {
	sync.Mutex
	classes map[objc.Class]bool
}

// askMarkedWindows makes cls answer no to canBecomeKeyWindow and
// canBecomeMainWindow for a marked window, and what it answered before for
// any other. It changes each class once.
func askMarkedWindows(cls objc.Class) bool {
	if cls == 0 {
		return false
	}
	nonKey.Lock()
	defer nonKey.Unlock()
	if ok, done := nonKey.classes[cls]; done {
		return ok
	}
	if nonKey.classes == nil {
		nonKey.classes = map[objc.Class]bool{}
	}
	ok := true
	for _, name := range []string{"canBecomeKeyWindow", "canBecomeMainWindow"} {
		s := sel(name)
		prev := classGetMethodImplementation(cls, s)
		types := methodGetTypeEncoding(classGetInstanceMethod(cls, s))
		if prev == 0 || types == "" {
			ok = false
			break
		}
		imp := objc.NewIMP(func(self objc.ID, cmd objc.SEL) bool {
			if markedNonKey(self) {
				return false
			}
			r, _, _ := purego.SyscallN(uintptr(prev), uintptr(self), uintptr(cmd))
			return r&0xff != 0
		})
		classReplaceMethod(cls, s, imp, types)
	}
	nonKey.classes[cls] = ok
	return ok
}
