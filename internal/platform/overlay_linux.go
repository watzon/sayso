package platform

// KeepOverlayInactive does nothing here: MyGo already makes the overlay a
// layer surface that never asks for the keyboard where the compositor has
// layer shell.
func KeepOverlayInactive(uintptr) {}
