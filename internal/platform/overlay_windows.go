package platform

var procSetWindowLongPtrW = user32.NewProc("SetWindowLongPtrW")

// KeepOverlayInactive keeps a press on the overlay from activating it, so
// the foreground window keeps the keyboard and gets the dictation.
func KeepOverlayInactive(hwnd uintptr) {
	if hwnd == 0 {
		return
	}
	index := gwlExStyle
	ex, _, _ := procGetWindowLongPtrW.Call(hwnd, uintptr(index))
	procSetWindowLongPtrW.Call(hwnd, uintptr(index), ex|wsExNoActivate)
}
