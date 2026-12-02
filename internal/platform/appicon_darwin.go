package platform

// App icons for the badges of Home and History, from Launch Services
// (NSWorkspace iconForFile:), as sayso-platform-macos's app_icon_png.

import (
	"strings"

	"github.com/ebitengine/purego/objc"
)

// nsBitmapImageFileTypePNG is NSBitmapImageFileTypePNG.
const nsBitmapImageFileTypePNG = 4

type macAppIcons struct{}

// AppIconPNG renders the icon of the app with bundleID as a PNG of the
// smallest size at least size px wide, or nil when the app is not found.
func (macAppIcons) AppIconPNG(bundleID string, size int) []byte {
	if bundleID == "" || loadDarwin() != nil {
		return nil
	}
	var out []byte
	withPool(func() {
		ws := class("NSWorkspace").Send(sel("sharedWorkspace"))
		var img objc.ID
		if url := ws.Send(sel("URLForApplicationWithBundleIdentifier:"), nsString(bundleID)); url != 0 {
			img = ws.Send(sel("iconForFile:"), url.Send(sel("path")))
		}
		if img == 0 {
			apps := ws.Send(sel("runningApplications"))
			n := objc.Send[uint64](apps, sel("count"))
			for i := range n {
				app := apps.Send(sel("objectAtIndex:"), i)
				if id := app.Send(sel("bundleIdentifier")); id != 0 && goStringFromCF(uintptr(id)) == bundleID {
					img = app.Send(sel("icon"))
					break
				}
			}
		}
		if img == 0 {
			return
		}
		tiff := img.Send(sel("TIFFRepresentation"))
		if tiff == 0 {
			return
		}
		reps := class("NSBitmapImageRep").Send(sel("imageRepsWithData:"), tiff)
		n := objc.Send[uint64](reps, sel("count"))
		var best, largest objc.ID
		var bestW, largestW int64
		for i := range n {
			rep := reps.Send(sel("objectAtIndex:"), i)
			w := objc.Send[int64](rep, sel("pixelsWide"))
			if w >= int64(size) && (best == 0 || w < bestW) {
				best, bestW = rep, w
			}
			if w > largestW {
				largest, largestW = rep, w
			}
		}
		if best == 0 {
			best = largest
		}
		if best == 0 {
			return
		}
		props := class("NSDictionary").Send(sel("dictionary"))
		out = goBytes(best.Send(sel("representationUsingType:properties:"), uint64(nsBitmapImageFileTypePNG), props))
	})
	return out
}

// AppName is the display name of the installed app with bundleID, as
// NSFileManager displayNameAtPath: gives it, or "" when it is not installed.
func (macAppIcons) AppName(bundleID string) string {
	if bundleID == "" || loadDarwin() != nil {
		return ""
	}
	var name string
	withPool(func() {
		ws := class("NSWorkspace").Send(sel("sharedWorkspace"))
		url := ws.Send(sel("URLForApplicationWithBundleIdentifier:"), nsString(bundleID))
		if url == 0 {
			return
		}
		fm := class("NSFileManager").Send(sel("defaultManager"))
		name = goStringFromCF(uintptr(fm.Send(sel("displayNameAtPath:"), url.Send(sel("path")))))
	})
	return strings.TrimSuffix(name, ".app")
}

// RunningAppBundles returns the bundle IDs of currently open regular GUI apps
// so the UI can preload their icons in the background.
func (macAppIcons) RunningAppBundles() []string {
	if loadDarwin() != nil {
		return nil
	}
	var out []string
	seen := map[string]bool{}
	withPool(func() {
		apps := class("NSWorkspace").Send(sel("sharedWorkspace")).Send(sel("runningApplications"))
		n := objc.Send[uint64](apps, sel("count"))
		for i := range n {
			app := apps.Send(sel("objectAtIndex:"), i)
			// NSApplicationActivationPolicyRegular == 0
			if objc.Send[int64](app, sel("activationPolicy")) != 0 {
				continue
			}
			id := app.Send(sel("bundleIdentifier"))
			if id == 0 {
				continue
			}
			bundle := goStringFromCF(uintptr(id))
			if bundle != "" && !seen[bundle] {
				seen[bundle] = true
				out = append(out, bundle)
			}
		}
	})
	return out
}
