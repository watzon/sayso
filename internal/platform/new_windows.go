package platform

// New returns the Windows services.
func New() (*Services, error) {
	return &Services{
		Audio:       &windowsAudio{},
		Meter:       &windowsAudio{},
		LiveMic:     &windowsAudio{},
		Hotkeys:     newWindowsHotkeys(),
		Inserter:    windowsInserter{},
		Context:     windowsContext{},
		Permissions: windowsPermissions{},
		Sounds:      &windowsSounds{},
		Media:       &windowsMedia{},
		LoginItem:   windowsLoginItem{},
		Dock:        windowsDock{},
		AppIcons:    noopAppIcons{},
		Focus:       newWindowsFocus(),
		Caret:       windowsCaret{},
	}, nil
}

// Windows does not yet expose surrounding text to dictation.
type windowsCaret struct{}

func (windowsCaret) TextAroundCursor() (string, string, bool) { return "", "", false }
