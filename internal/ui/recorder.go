package ui

import (
	"fmt"
	"log"
	"strings"

	mu "github.com/egoist/mygo/ui"

	"github.com/watzon/sayso/internal/config"
	"github.com/watzon/sayso/internal/i18n"
	"github.com/watzon/sayso/internal/platform"
	"github.com/watzon/sayso/internal/theme"
)

const (
	slotToggle     = "toggle"
	slotPTT        = "push_to_talk"
	slotPasteLast  = "paste_last"
	slotCycleStyle = "cycle_style"
	slotIncognito  = "incognito"
	styleSlotPref  = "style:"
)

func styleSlot(id string) string {
	if id == "" {
		return styleSlotPref
	}
	return styleSlotPref + id
}

func slotAllowsModifiers(slot string) bool {
	return slot == slotToggle || slot == slotPTT
}

// keyCapture turns MyGo InputEvents into a recorded hotkey (a chord, a solo
// modifier, or a side-specific modifier combination) or an Escape cancel.
type keyCapture struct {
	held   config.ModifierSet
	modCap config.ModifierCapture
}

func (k *keyCapture) reset() { *k = keyCapture{} }

// handle consumes key events while a recorder listens. When done is true, h is
// the captured hotkey or nil when Escape cancelled recording.
func (k *keyCapture) handle(ev mu.InputEvent) (h *config.Hotkey, done, used bool) {
	switch ev.Kind {
	case mu.InputKeyDown:
		if m, ok := soloModifierForCode(ev.Code); ok {
			if !ev.Repeat {
				k.held.Insert(m)
				k.modCap.Press(k.held)
			}
			return nil, false, true
		}
		if ev.Key == mu.KeyEscape && ev.Mods == 0 && k.held.IsEmpty() {
			k.reset()
			return nil, true, true
		}
		k.modCap.Clear()
		name, ok := eventKeyName(ev)
		if !ok {
			return nil, false, true
		}
		mods := ev.Mods | modifiersFromSet(k.held)
		if mods == 0 && !isFunctionKey(name) {
			return nil, false, true
		}
		var parts []string
		if mods&mu.Ctrl != 0 {
			parts = append(parts, "ctrl")
		}
		if mods&mu.Alt != 0 {
			parts = append(parts, "opt")
		}
		if mods&mu.Shift != 0 {
			parts = append(parts, "shift")
		}
		if mods&mu.Super != 0 {
			parts = append(parts, "cmd")
		}
		hk, err := config.ParseHotkey(strings.Join(append(parts, name), "+"))
		if err != nil {
			return nil, false, true
		}
		k.reset()
		return &hk, true, true
	case mu.InputKeyUp:
		if m, ok := soloModifierForCode(ev.Code); ok {
			k.held &^= config.ModifierSet(1) << m
			if hk, ok := k.modCap.Release(m); ok {
				k.reset()
				return &hk, true, true
			}
			return nil, false, true
		}
		return nil, false, true
	}
	return nil, false, false
}

func soloModifierForCode(code mu.KeyCode) (config.SoloModifier, bool) {
	switch code {
	case mu.CodeControlLeft:
		return config.LeftControl, true
	case mu.CodeControlRight:
		return config.RightControl, true
	case mu.CodeShiftLeft:
		return config.LeftShift, true
	case mu.CodeShiftRight:
		return config.RightShift, true
	case mu.CodeAltLeft:
		return config.LeftOption, true
	case mu.CodeAltRight:
		return config.RightOption, true
	case mu.CodeSuperLeft:
		return config.LeftCommand, true
	case mu.CodeSuperRight:
		return config.RightCommand, true
	}
	return 0, false
}

func modifiersFromSet(s config.ModifierSet) mu.Modifiers {
	var mods mu.Modifiers
	if s.Contains(config.LeftControl) || s.Contains(config.RightControl) {
		mods |= mu.Ctrl
	}
	if s.Contains(config.LeftOption) || s.Contains(config.RightOption) {
		mods |= mu.Alt
	}
	if s.Contains(config.LeftShift) || s.Contains(config.RightShift) {
		mods |= mu.Shift
	}
	if s.Contains(config.LeftCommand) || s.Contains(config.RightCommand) {
		mods |= mu.Super
	}
	return mods
}

func isFunctionKey(name string) bool {
	if len(name) < 2 || name[0] != 'f' {
		return false
	}
	for i := 1; i < len(name); i++ {
		if name[i] < '0' || name[i] > '9' {
			return false
		}
	}
	return true
}

func (a *App) pauseHotkeys() {
	if a.d.Platform == nil || a.d.Platform.Hotkeys == nil || a.hotkeysPaused {
		return
	}
	a.hotkeysPaused = true
	if err := a.d.Platform.Hotkeys.Configure(platform.HotkeyConfig{StyleHotkeys: map[string]string{}}); err != nil {
		log.Printf("hotkeys: %v", err)
	}
}

func (a *App) resumeHotkeys() {
	if !a.hotkeysPaused || a.set.recording != "" || a.onb.keys.slot != "" {
		return
	}
	a.hotkeysPaused = false
	a.applyHotkeys()
}

func (a *App) startSettingsRecording(key string) {
	a.set.recording = key
	a.set.recCap.reset()
	a.set.recFocus = true
	a.set.recHadFocus = false
	if a.onb.keys.slot != "" {
		a.cancelRecording()
	}
	a.pauseHotkeys()
	a.invalidate()
}

func (a *App) cancelSettingsRecording() {
	if a.set.recording == "" {
		return
	}
	a.set.recording = ""
	a.set.recCap.reset()
	a.set.recFocus = false
	a.set.recHadFocus = false
	a.resumeHotkeys()
	a.invalidate()
}

func (a *App) validateRecordedHotkey(slot string, h config.Hotkey) string {
	if _, modOnly := h.ModifierKeys(); modOnly && !slotAllowsModifiers(slot) {
		return i18n.T("settings.recorder.solo_only_push_to_talk",
			"keys", hotkeyWords(h),
			"example", hotkeyWords(config.ToggleDefault()))
	}
	if other := hotkeyClash(&a.cfg, slot, h); other != "" {
		return i18n.T("settings.recorder.used_by", "keys", hotkeyWords(h), "action", other)
	}
	return ""
}

func (a *App) finishSettingsRecording(slot string, h *config.Hotkey, set func(*config.Hotkey), note *string) {
	a.set.recording = ""
	a.set.recCap.reset()
	a.set.recFocus = false
	a.set.recHadFocus = false
	if h == nil {
		a.resumeHotkeys()
		a.invalidate()
		return
	}
	if msg := a.validateRecordedHotkey(slot, *h); msg != "" {
		if note != nil {
			*note = msg
		}
		a.resumeHotkeys()
		a.invalidate()
		return
	}
	if note != nil {
		*note = ""
	}
	set(h)
	a.resumeHotkeys()
	a.invalidate()
}

// mountKeyCapture mounts an invisible focusable box that receives raw modifier
// and regular key events while a recorder listens.
func (a *App) mountKeyCapture(c *mu.Context, key string, cap *keyCapture, needsFocus, hadFocus *bool, onDone func(*config.Hotkey)) {
	if *hadFocus && c.FocusTakesText() {
		*hadFocus = false
		cap.reset()
		onDone(nil)
		return
	}
	box := mu.Box(a.k(c, key)).Absolute().Size(0, 0).Focusable().FocusRing(false).AccessHidden(true).AutoFocus().HandleInput(func(ev mu.InputEvent) bool {
		h, done, used := cap.handle(ev)
		if done {
			onDone(h)
		}
		return used
	})
	if *hadFocus && !box.Focused() {
		*hadFocus = false
		cap.reset()
	}
	if *needsFocus || !box.Focused() {
		*needsFocus = false
		box.Focus(mu.FocusOptions{PreventScroll: true})
	}
	if box.Focused() {
		*hadFocus = true
	}
}

// recorder draws a recorder for a hotkey in slot. set gets the new hotkey, or
// nil for Clear.
func (a *App) recorder(c *mu.Context, p theme.Colors, key, slot, name string, hk *config.Hotkey, set func(*config.Hotkey), note *string) {
	if a.set.recording == key && a.set.recHadFocus && c.FocusTakesText() {
		a.cancelSettingsRecording()
	}
	listening := a.set.recording == key
	mu.Row(c).Gap(8).AlignItems(mu.Center).Children(func() {
		debossed(mu.Row(c).Height(36).PaddingStart(4).PaddingEnd(12).Gap(10).Radius(10).AlignItems(mu.Center), p).Children(func() {
			switch {
			case listening:
				uiText(c, i18n.T("settings.common.press_keys"), 13, 500, p.Accent).PaddingStart(8)
			case hk == nil:
				uiText(c, i18n.T("onboarding.hotkeys.no_key"), 13, 400, p.Graphite).PaddingStart(8)
			default:
				keycaps(c, p, hk.Keycaps(), false)
			}
			label := i18n.T("settings.common.change")
			if hk == nil {
				label = i18n.T("settings.common.record_key")
			}
			if listening {
				label = i18n.T("onboarding.hotkeys.cancel")
			}
			if a.link(c, p, key, label, 13, 600, "") {
				if listening {
					a.cancelSettingsRecording()
				} else {
					if note != nil {
						*note = ""
					}
					a.startSettingsRecording(key)
				}
			}
		})
		if hk != nil && !listening && a.button(c, p, key+".clear", i18n.T("settings.common.clear"), bopt{kind: btnGhost}) {
			if note != nil {
				*note = ""
			}
			set(nil)
		}
		if a.set.recording == key {
			a.mountKeyCapture(c, key+".capture", &a.set.recCap, &a.set.recFocus, &a.set.recHadFocus, func(h *config.Hotkey) {
				a.finishSettingsRecording(slot, h, set, note)
			})
		}
	})
}

var namedKeys = map[mu.Key]string{
	mu.KeySpace: "space", mu.KeyEnter: "return", mu.KeyTab: "tab", mu.KeyBackspace: "delete", mu.KeyEscape: "esc",
	mu.KeyLeft: "left", mu.KeyRight: "right", mu.KeyUp: "up", mu.KeyDown: "down",
	mu.KeyHome: "home", mu.KeyEnd: "end", mu.KeyPageUp: "pageup", mu.KeyPageDown: "pagedown",
	mu.KeyMinus: "-", mu.KeyEqual: "=", mu.KeyComma: ",", mu.KeyPeriod: ".", mu.KeySlash: "/",
	mu.KeySemicolon: ";", mu.KeyQuote: "'", mu.KeyBracketLeft: "[", mu.KeyBracketRight: "]",
	mu.KeyBackslash: "\\", mu.KeyBackquote: "`",
}

func eventKeyName(ev mu.InputEvent) (string, bool) {
	if ev.Key != mu.KeyUnknown {
		if n, ok := keyName(ev.Key); ok {
			return n, true
		}
	}
	if ev.Code >= mu.CodeF13 && ev.Code <= mu.CodeF20 {
		return fmt.Sprintf("f%d", 13+int(ev.Code-mu.CodeF13)), true
	}
	if ev.PhysicalKey != mu.KeyUnknown {
		return keyName(ev.PhysicalKey)
	}
	return "", false
}

// keyName is the config name of a key.
func keyName(k mu.Key) (string, bool) {
	if n, ok := namedKeys[k]; ok {
		return n, true
	}
	letters := []mu.Key{mu.KeyA, mu.KeyB, mu.KeyC, mu.KeyD, mu.KeyE, mu.KeyF, mu.KeyG, mu.KeyH, mu.KeyI, mu.KeyJ, mu.KeyK, mu.KeyL, mu.KeyM,
		mu.KeyN, mu.KeyO, mu.KeyP, mu.KeyQ, mu.KeyR, mu.KeyS, mu.KeyT, mu.KeyU, mu.KeyV, mu.KeyW, mu.KeyX, mu.KeyY, mu.KeyZ}
	for i, l := range letters {
		if k == l {
			return string(rune('a' + i)), true
		}
	}
	digits := []mu.Key{mu.Key0, mu.Key1, mu.Key2, mu.Key3, mu.Key4, mu.Key5, mu.Key6, mu.Key7, mu.Key8, mu.Key9}
	for i, d := range digits {
		if k == d {
			return string(rune('0' + i)), true
		}
	}
	fkeys := []mu.Key{mu.KeyF1, mu.KeyF2, mu.KeyF3, mu.KeyF4, mu.KeyF5, mu.KeyF6, mu.KeyF7, mu.KeyF8, mu.KeyF9, mu.KeyF10, mu.KeyF11, mu.KeyF12}
	for i, f := range fkeys {
		if k == f {
			return fmt.Sprintf("f%d", i+1), true
		}
	}
	return "", false
}
