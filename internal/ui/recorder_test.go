package ui

import (
	"testing"

	mu "github.com/egoist/mygo/ui"

	"github.com/watzon/sayso/internal/config"
	"github.com/watzon/sayso/internal/i18n"
	"github.com/watzon/sayso/internal/platform"
)

type spyHotkeys struct {
	configs []platform.HotkeyConfig
}

func (s *spyHotkeys) Configure(cfg platform.HotkeyConfig) error {
	s.configs = append(s.configs, cfg)
	return nil
}
func (s *spyHotkeys) SetRecording(bool)                      {}
func (s *spyHotkeys) Start(func(platform.HotkeyEvent)) error { return nil }
func (s *spyHotkeys) Stop() error                            { return nil }

func clickRecorderButton(t *testing.T, tt *mu.Tester, index int) {
	t.Helper()
	var matches []mu.AccessInfo
	changeLabel := i18n.T("settings.common.change")
	recordLabel := i18n.T("settings.common.record_key")
	for _, a := range tt.AccessAll() {
		if a.Role == mu.RoleText || a.Role == mu.RoleNone {
			continue
		}
		if a.Name == changeLabel || a.Name == recordLabel {
			matches = append(matches, a)
		}
	}
	if index >= len(matches) {
		t.Fatalf("recorder button index %d out of range (%d found); texts %q", index, len(matches), tt.Texts())
	}
	b := matches[index].Bounds
	tt.ClickAt(b.X+b.W/2, b.Y+b.H/2)
	tt.Frame()
}

func TestRecorderSettingsCapturesRightControl(t *testing.T) {
	e := newEnv(t)
	spy := &spyHotkeys{}
	e.a.d.Platform = &platform.Services{Hotkeys: spy}
	e.a.cfg.Hotkeys.Toggle = ptr(config.MustHotkey("ctrl+space"))
	e.a.cfg.Hotkeys.PushToTalk = nil
	e.a.OpenSettings(SecDictation)

	tt := mu.NewTester(e.a.HubView, HubWidth, 1400)
	tt.Frame()

	// Recorder order in Settings › Dictation: 0=Toggle, 1=PushToTalk, 2=PasteLast, 3=CycleStyle, 4=Incognito.
	clickRecorderButton(t, tt, 1)
	if e.a.set.recording != "dictation.hotkey.push_to_talk" {
		t.Fatalf("recording = %q, want dictation.hotkey.push_to_talk", e.a.set.recording)
	}
	if len(spy.configs) == 0 || spy.configs[len(spy.configs)-1].Toggle != "" || spy.configs[len(spy.configs)-1].PushToTalk != "" {
		t.Fatalf("global hotkeys were not paused when recording started: %+v", spy.configs)
	}

	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()

	if e.a.set.recording != "" {
		t.Fatalf("still recording after Right Ctrl release: %q", e.a.set.recording)
	}
	if h := e.a.cfg.Hotkeys.PushToTalk; h == nil || *h != config.SoloKey(config.RightControl) {
		t.Fatalf("PushToTalk = %v, want right_control", h)
	}
	if last := spy.configs[len(spy.configs)-1]; last.PushToTalk != "right_control" {
		t.Fatalf("applied PushToTalk = %q, want right_control", last.PushToTalk)
	}
}

func TestRecorderSettingsSoloModifiersCombosChordsAndEscape(t *testing.T) {
	e := newEnv(t)
	spy := &spyHotkeys{}
	e.a.d.Platform = &platform.Services{Hotkeys: spy}
	e.a.cfg.Hotkeys.Toggle = ptr(config.MustHotkey("ctrl+space"))
	e.a.cfg.Hotkeys.PushToTalk = nil
	e.a.OpenSettings(SecDictation)

	tt := mu.NewTester(e.a.HubView, HubWidth, 1400)
	tt.Frame()

	// Left Ctrl solo on Push to talk.
	clickRecorderButton(t, tt, 1)
	tt.CodeDown(mu.Ctrl, mu.CodeControlLeft)
	tt.CodeUp(0, mu.CodeControlLeft)
	tt.Frame()
	if h := e.a.cfg.Hotkeys.PushToTalk; h == nil || *h != config.SoloKey(config.LeftControl) {
		t.Fatalf("Left Ctrl: PushToTalk = %v, want left_control", h)
	}

	// Right Alt solo on Push to talk.
	clickRecorderButton(t, tt, 1)
	tt.CodeDown(mu.Alt, mu.CodeAltRight)
	tt.CodeUp(0, mu.CodeAltRight)
	tt.Frame()
	if h := e.a.cfg.Hotkeys.PushToTalk; h == nil || *h != config.SoloKey(config.RightOption) {
		t.Fatalf("Right Alt: PushToTalk = %v, want right_option", h)
	}

	// Modifier-only combo (Left Ctrl + Left Alt) on Toggle.
	clickRecorderButton(t, tt, 0)
	tt.CodeDown(mu.Ctrl, mu.CodeControlLeft)
	tt.CodeDown(mu.Ctrl|mu.Alt, mu.CodeAltLeft)
	tt.CodeUp(mu.Ctrl, mu.CodeAltLeft)
	tt.CodeUp(0, mu.CodeControlLeft)
	tt.Frame()
	wantCombo := config.MustHotkey("left_control+left_option")
	if h := e.a.cfg.Hotkeys.Toggle; h == nil || *h != wantCombo {
		t.Fatalf("Modifier combo: Toggle = %v, want %v", h, wantCombo)
	}

	// Regular chord (Right Ctrl + K) on Toggle; releasing Right Ctrl afterwards must not overwrite.
	clickRecorderButton(t, tt, 0)
	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.Key(mu.Ctrl, mu.KeyK)
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()
	wantChord := config.MustHotkey("ctrl+k")
	if h := e.a.cfg.Hotkeys.Toggle; h == nil || *h != wantChord {
		t.Fatalf("Chord: Toggle = %v, want %v", h, wantChord)
	}

	// Bare non-F key is ignored while listening; Escape cancels without closing Settings and restores hotkeys.
	clickRecorderButton(t, tt, 0)
	tt.Key(0, mu.KeyA)
	tt.Frame()
	if e.a.set.recording != "dictation.hotkey.toggle" {
		t.Fatalf("bare letter should keep listening, recording = %q", e.a.set.recording)
	}
	tt.Key(0, mu.KeyEscape)
	tt.Frame()
	if e.a.set.recording != "" {
		t.Fatalf("Escape should cancel recording, got %q", e.a.set.recording)
	}
	if !e.a.inSettings {
		t.Fatal("Escape while recording closed Settings")
	}
	if h := e.a.cfg.Hotkeys.Toggle; h == nil || *h != wantChord {
		t.Fatalf("Escape changed Toggle to %v", h)
	}
	if last := spy.configs[len(spy.configs)-1]; last.Toggle != wantChord.String() {
		t.Fatalf("Escape did not restore global hotkeys: %+v", last)
	}
}

func TestRecorderRejectsSoloModifierForChordOnlySlots(t *testing.T) {
	e := newEnv(t)
	e.a.cfg.Hotkeys.Toggle = ptr(config.MustHotkey("ctrl+space"))
	e.a.cfg.Hotkeys.PasteLast = ptr(config.MustHotkey("ctrl+shift+v"))
	e.a.cfg.Hotkeys.CycleStyle = ptr(config.MustHotkey("ctrl+opt+s"))
	e.a.cfg.Hotkeys.Incognito = nil
	e.a.OpenSettings(SecDictation)

	tt := mu.NewTester(e.a.HubView, HubWidth, 1400)
	tt.Frame()

	// PasteLast (index 2): reject Right Ctrl, keep existing chord.
	clickRecorderButton(t, tt, 2)
	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()
	if h := e.a.cfg.Hotkeys.PasteLast; h == nil || *h != config.MustHotkey("ctrl+shift+v") {
		t.Fatalf("PasteLast accepted solo modifier: %v", h)
	}

	// CycleStyle (index 3): reject modifier-only combo, keep existing chord.
	clickRecorderButton(t, tt, 3)
	tt.CodeDown(mu.Ctrl, mu.CodeControlLeft)
	tt.CodeDown(mu.Ctrl|mu.Alt, mu.CodeAltLeft)
	tt.CodeUp(mu.Ctrl, mu.CodeAltLeft)
	tt.CodeUp(0, mu.CodeControlLeft)
	tt.Frame()
	if h := e.a.cfg.Hotkeys.CycleStyle; h == nil || *h != config.MustHotkey("ctrl+opt+s") {
		t.Fatalf("CycleStyle accepted modifier-only combo: %v", h)
	}

	// Incognito (index 4): reject Right Ctrl, then accept regular chord.
	clickRecorderButton(t, tt, 4)
	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()
	if e.a.cfg.Hotkeys.Incognito != nil {
		t.Fatalf("Incognito accepted solo modifier: %v", e.a.cfg.Hotkeys.Incognito)
	}
	clickRecorderButton(t, tt, 4)
	tt.CodeDown(mu.Ctrl, mu.CodeControlLeft)
	tt.CodeDown(mu.Ctrl|mu.Shift, mu.CodeShiftLeft)
	tt.Key(mu.Ctrl|mu.Shift, mu.KeyI)
	tt.CodeUp(mu.Ctrl, mu.CodeShiftLeft)
	tt.CodeUp(0, mu.CodeControlLeft)
	tt.Frame()
	if h := e.a.cfg.Hotkeys.Incognito; h == nil || *h != config.MustHotkey("ctrl+shift+i") {
		t.Fatalf("Incognito chord = %v, want ctrl+shift+i", h)
	}
}

func TestRecorderOnboardingCapturesRightControlAndCombos(t *testing.T) {
	e := newEnv(t)
	e.a.cfg.Hotkeys.Toggle = ptr(config.MustHotkey("ctrl+space"))
	e.a.cfg.Hotkeys.PushToTalk = nil
	e.a.goToStep(stepHotkeys)
	tt := onboardingTester(e)
	tt.Frame()

	press(t, tt, i18n.T("onboarding.hotkeys.record_key"))
	tt.Frame()
	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()
	if h := e.a.cfg.Hotkeys.PushToTalk; h == nil || *h != config.SoloKey(config.RightControl) {
		t.Fatalf("Onboarding PTT = %v, want right_control", h)
	}

	// Toggle: Left Ctrl + Left Alt combo.
	press(t, tt, i18n.T("onboarding.hotkeys.change_toggle"))
	tt.Frame()
	tt.CodeDown(mu.Ctrl, mu.CodeControlLeft)
	tt.CodeDown(mu.Ctrl|mu.Alt, mu.CodeAltLeft)
	tt.CodeUp(mu.Ctrl, mu.CodeAltLeft)
	tt.CodeUp(0, mu.CodeControlLeft)
	tt.Frame()
	wantCombo := config.MustHotkey("left_control+left_option")
	if h := e.a.cfg.Hotkeys.Toggle; h == nil || *h != wantCombo {
		t.Fatalf("Onboarding Toggle = %v, want %v", h, wantCombo)
	}
}

func TestRecorderStyleEditorRejectsSoloModifierAndAcceptsChord(t *testing.T) {
	e := newEnv(t)
	e.a.SetPage(PageStyles)
	e.a.editStyle(nil)

	tt := mu.NewTester(e.a.HubView, HubWidth, 1400)
	tt.Frame()

	press(t, tt, i18n.T("settings.common.record_key"))
	tt.Frame()
	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()
	if e.a.sty.draft.hotkey != nil {
		t.Fatalf("Style hotkey accepted solo modifier: %v", e.a.sty.draft.hotkey)
	}

	// Escape cancels recording without closing the style editor drawer.
	press(t, tt, i18n.T("settings.common.record_key"))
	tt.Frame()
	tt.Key(0, mu.KeyEscape)
	tt.Frame()
	if !e.a.sty.editing {
		t.Fatal("Escape while recording closed style editor")
	}

	// Clicking a text input (Name) while recording ends recording and lets typing work.
	press(t, tt, i18n.T("settings.common.record_key"))
	tt.Frame()
	press(t, tt, i18n.T("styles.editor.name"))
	tt.Type("Memo")
	tt.Frame()
	if e.a.set.recording != "" {
		t.Fatalf("clicking Name field left recording active: %q", e.a.set.recording)
	}
	if e.a.sty.draft.name != "Memo" {
		t.Fatalf("typing into Name field after recording: got %q, want %q", e.a.sty.draft.name, "Memo")
	}

	// Regular chord succeeds.
	press(t, tt, i18n.T("settings.common.record_key"))
	tt.Frame()
	tt.Key(mu.Ctrl|mu.Alt, mu.KeyE)
	tt.Frame()
	if h := e.a.sty.draft.hotkey; h == nil || *h != config.MustHotkey("ctrl+opt+e") {
		t.Fatalf("Style hotkey = %v, want ctrl+opt+e", h)
	}
}

func TestKeyCaptureAllSidedModifiersAndEdgeCases(t *testing.T) {
	cases := []struct {
		code mu.KeyCode
		mods mu.Modifiers
		want config.SoloModifier
	}{
		{mu.CodeControlLeft, mu.Ctrl, config.LeftControl},
		{mu.CodeControlRight, mu.Ctrl, config.RightControl},
		{mu.CodeShiftLeft, mu.Shift, config.LeftShift},
		{mu.CodeShiftRight, mu.Shift, config.RightShift},
		{mu.CodeAltLeft, mu.Alt, config.LeftOption},
		{mu.CodeAltRight, mu.Alt, config.RightOption},
		{mu.CodeSuperLeft, mu.Super, config.LeftCommand},
		{mu.CodeSuperRight, mu.Super, config.RightCommand},
	}
	for _, tc := range cases {
		var cap keyCapture
		if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyDown, Code: tc.code, Mods: tc.mods}); done || h != nil || !used {
			t.Fatalf("%v down: got (%v, %v, %v), want (nil, false, true)", tc.want, h, done, used)
		}
		// Auto-repeat while holding the modifier must not cancel capture.
		if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyDown, Code: tc.code, Mods: tc.mods, Repeat: true}); done || h != nil || !used {
			t.Fatalf("%v repeat: got (%v, %v, %v), want (nil, false, true)", tc.want, h, done, used)
		}
		h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyUp, Code: tc.code})
		if !done || !used || h == nil || *h != config.SoloKey(tc.want) {
			t.Fatalf("%v up: got (%v, %v, %v), want (%v, true, true)", tc.want, h, done, used, config.SoloKey(tc.want))
		}
	}

	// Bare function keys (F8 and F13) work without modifiers.
	var cap keyCapture
	if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyDown, Key: mu.KeyF8}); !done || !used || h == nil || *h != config.MustHotkey("f8") {
		t.Fatalf("F8: got (%v, %v, %v)", h, done, used)
	}
	if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyDown, Code: mu.CodeF13}); !done || !used || h == nil || *h != config.MustHotkey("f13") {
		t.Fatalf("F13: got (%v, %v, %v)", h, done, used)
	}

	// Bare non-F keys are consumed without finishing.
	for _, k := range []mu.Key{mu.KeyA, mu.KeySpace, mu.KeyEnter, mu.KeyTab} {
		if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyDown, Key: k}); done || h != nil || !used {
			t.Fatalf("bare %v: got (%v, %v, %v), want (nil, false, true)", k, h, done, used)
		}
	}

	// Modified Escape records a chord; bare Escape cancels.
	if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyDown, Key: mu.KeyEscape, Mods: mu.Alt}); !done || !used || h == nil || *h != config.MustHotkey("opt+esc") {
		t.Fatalf("Alt+Esc: got (%v, %v, %v)", h, done, used)
	}
	if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputKeyDown, Key: mu.KeyEscape}); !done || !used || h != nil {
		t.Fatalf("bare Esc: got (%v, %v, %v), want (nil, true, true)", h, done, used)
	}

	// Non-key events are ignored.
	if h, done, used := cap.handle(mu.InputEvent{Kind: mu.InputPointerDown}); done || h != nil || used {
		t.Fatalf("pointer event: got (%v, %v, %v), want (nil, false, false)", h, done, used)
	}
}

func TestRecorderSettingsNavigationBlurAndClashes(t *testing.T) {
	e := newEnv(t)
	spy := &spyHotkeys{}
	e.a.d.Platform = &platform.Services{Hotkeys: spy}
	e.a.cfg.Hotkeys.Toggle = ptr(config.MustHotkey("left_control+left_option"))
	e.a.cfg.Hotkeys.PushToTalk = nil
	e.a.OpenSettings(SecDictation)

	tt := mu.NewTester(e.a.HubView, HubWidth, 1400)
	tt.Frame()

	// Overlapping modifier-only PushToTalk (left_control) clashes with Toggle (left_control+left_option).
	clickRecorderButton(t, tt, 1)
	tt.CodeDown(mu.Ctrl, mu.CodeControlLeft)
	tt.CodeUp(0, mu.CodeControlLeft)
	tt.Frame()
	if e.a.cfg.Hotkeys.PushToTalk != nil {
		t.Fatalf("overlapping PushToTalk was saved: %v", e.a.cfg.Hotkeys.PushToTalk)
	}
	if e.a.set.recNote == "" {
		t.Fatal("expected clash note banner")
	}

	// Blur while holding Right Ctrl resets capture so refocus + release does not spuriously capture.
	clickRecorderButton(t, tt, 1)
	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.Frame()
	tt.SetFocused(false)
	tt.Frame()
	tt.SetFocused(true)
	tt.Frame()
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()
	if e.a.set.recording != "dictation.hotkey.push_to_talk" || e.a.cfg.Hotkeys.PushToTalk != nil {
		t.Fatalf("blur did not reset capture: recording=%q ptt=%v", e.a.set.recording, e.a.cfg.Hotkeys.PushToTalk)
	}

	// Navigating away from Settings › Dictation cancels recording and resumes hotkeys.
	e.a.OpenSettings(SecGeneral)
	if e.a.set.recording != "" {
		t.Fatalf("navigation did not cancel recording: %q", e.a.set.recording)
	}
	if last := spy.configs[len(spy.configs)-1]; last.Toggle != "left_control+left_option" {
		t.Fatalf("navigation did not restore global hotkeys: %+v", last)
	}
}

func TestRecorderClickOutsideRetainsCaptureAndEditDoesNotRearmHotkeys(t *testing.T) {
	e := newEnv(t)
	spy := &spyHotkeys{}
	e.a.d.Platform = &platform.Services{Hotkeys: spy}
	e.a.cfg.Hotkeys.Toggle = ptr(config.MustHotkey("ctrl+space"))
	e.a.cfg.Hotkeys.PushToTalk = nil
	e.a.OpenSettings(SecDictation)

	tt := mu.NewTester(e.a.HubView, HubWidth, 1400)
	tt.Frame()

	// Start recording Push to talk, click blank space, then press Escape:
	// Escape must still cancel recording and restore global hotkeys.
	clickRecorderButton(t, tt, 1)
	tt.ClickAt(HubWidth-20, 40)
	tt.Frame()
	tt.Key(0, mu.KeyEscape)
	tt.Frame()
	if e.a.set.recording != "" {
		t.Fatalf("Escape after clicking blank space left recording active: %q", e.a.set.recording)
	}
	if last := spy.configs[len(spy.configs)-1]; last.Toggle != "ctrl+space" {
		t.Fatalf("hotkeys not restored after Escape: %+v", last)
	}

	// Start recording Push to talk, click blank space, then press Right Ctrl:
	// Right Ctrl must still be captured cleanly.
	clickRecorderButton(t, tt, 1)
	tt.ClickAt(HubWidth-20, 40)
	tt.Frame()
	tt.CodeDown(mu.Ctrl, mu.CodeControlRight)
	tt.CodeUp(0, mu.CodeControlRight)
	tt.Frame()
	if h := e.a.cfg.Hotkeys.PushToTalk; h == nil || *h != config.SoloKey(config.RightControl) {
		t.Fatalf("Right Ctrl after clicking blank space: PushToTalk = %v, want right_control", h)
	}

	// Cancel button and switching to another recorder still work while focus is retained.
	clickRecorderButton(t, tt, 1)
	press(t, tt, i18n.T("onboarding.hotkeys.cancel"))
	tt.Frame()
	if e.a.set.recording != "" {
		t.Fatalf("Cancel button did not stop recording: %q", e.a.set.recording)
	}
	clickRecorderButton(t, tt, 1)
	clickRecorderButton(t, tt, 0)
	if e.a.set.recording != "dictation.hotkey.toggle" {
		t.Fatalf("switching recorder failed: recording = %q", e.a.set.recording)
	}
	// Changing another hotkey setting (Cancel mode) while recording must NOT re-arm global hotkeys.
	before := len(spy.configs)
	press(t, tt, i18n.T("settings.dictation.cancel_single"))
	tt.Frame()
	if e.a.cfg.Hotkeys.Cancel != config.CancelSingleEscape {
		t.Fatalf("Cancel mode did not update: %v", e.a.cfg.Hotkeys.Cancel)
	}
	if len(spy.configs) != before {
		t.Fatalf("editing cancel mode re-armed global hotkeys mid-recording: %+v", spy.configs[before:])
	}
	// Once recording ends, the updated cancel mode and bindings are applied together.
	tt.Key(0, mu.KeyEscape)
	tt.Frame()
	if last := spy.configs[len(spy.configs)-1]; last.Toggle != "ctrl+space" || last.CancelMode != string(config.CancelSingleEscape) {
		t.Fatalf("ending recording did not apply deferred settings: %+v", last)
	}
}
