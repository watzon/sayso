package ui

import (
	"runtime"
	"testing"
	"time"

	"github.com/egoist/mygo"
	mu "github.com/egoist/mygo/ui"

	"github.com/watzon/sayso/internal/config"
	"github.com/watzon/sayso/internal/dictation"
	"github.com/watzon/sayso/internal/i18n"
)

// While recording, the overlay takes the mouse over its card as it does at
// rest, so that hovering the pill shows the stop button and a click on it
// stops (Rust overlay: only the card takes the mouse, in every state).
func TestRecordingOverlayTakesTheMouseOverItsCard(t *testing.T) {
	d, _, ov := overlayDesktop(t, sideBySide)
	card := mu.Rect{X: 100, Y: 200, W: 300, H: 56}
	d.SetOverlayInputRegion(card)
	for _, k := range []dictation.StateKind{dictation.StateRecording, dictation.StateProcessing, dictation.StateIdle} {
		setState(d, k)
		if !ov.visible || ov.ignoring {
			t.Fatalf("state %v: visible %v, ignoring the mouse %v", k, ov.visible, ov.ignoring)
		}
		want := []mygo.Rectangle{{X: 100, Y: 200, Width: 300, Height: 56}}
		if len(ov.region) != 1 || ov.region[0] != want[0] {
			t.Fatalf("state %v: input region %v, want the card %v", k, ov.region, want)
		}
	}
}

// On macOS the overlay is a nonactivating panel: a plain window's surface
// tracks the pointer only while Sayso is active, and a press on it would
// activate Sayso. Elsewhere it stays a plain window, which MyGo makes an
// overlay layer on Linux.
func TestOverlayWindowIsAPanelOnMac(t *testing.T) {
	o := overlayOptions(PillWindowW, PillWindowH, nil)
	if o.Panel != (runtime.GOOS == "darwin") {
		t.Fatalf("Panel %v on %s", o.Panel, runtime.GOOS)
	}
	if !o.AlwaysOnTop || !o.SkipTaskbar || !o.Frameless || !o.Transparent || !o.Hidden {
		t.Fatalf("overlay options %+v", o)
	}
}

// overlayKeys are the keys the overlay shows in a fresh frame.
func overlayKeys(a *App, tt *mu.Tester) map[string]bool {
	a.keys = nil
	tt.Frame()
	return a.keys
}

// The recording pill shows its pulsing dot at rest and a stop button under
// the pointer; a click stops the recording once, and a click while it
// processes starts nothing.
func TestRecordingPillHoverShowsStopAndAClickStops(t *testing.T) {
	e := newEnv(t)
	a := e.a
	a.cfg.Overlay.IdlePill = true
	tt := mu.NewTester(a.OverlayView, PillWindowW, PillWindowH)
	settle := func() { tt.Frame(); tt.Advance(time.Second) }
	a.StateChanged(dictation.State{Kind: dictation.StateRecording, Trigger: dictation.TriggerToggle})
	settle()
	if k := overlayKeys(a, tt); !k["overlay.dot"] || k["overlay.stop"] {
		t.Fatalf("recording pill at rest: keys %v", k)
	}
	r, ok := controlBounds(tt, i18n.T("overlay.a11y.stop"))
	if !ok {
		t.Fatalf("no stop control: %q", tt.Texts())
	}
	tt.Move(r.X+r.W/2, r.Y+r.H/2)
	settle()
	if k := overlayKeys(a, tt); !k["overlay.stop"] || k["overlay.dot"] {
		t.Fatalf("hovered recording pill: keys %v", k)
	}
	r, _ = controlBounds(tt, i18n.T("overlay.a11y.stop"))
	tt.ClickAt(r.X+r.W/2, r.Y+r.H/2)
	if n := e.dict.count("toggle"); n != 1 {
		t.Fatalf("a click on the stop button toggled %d times, want 1", n)
	}
	a.StateChanged(dictation.State{Kind: dictation.StateProcessing})
	settle()
	r, ok = controlBounds(tt, i18n.T("overlay.a11y.stop"))
	if !ok {
		t.Fatalf("no processing pill: %q", tt.Texts())
	}
	tt.ClickAt(r.X+r.W/2, r.Y+r.H/2)
	if n := e.dict.count("toggle"); n != 1 {
		t.Fatalf("a click while processing toggled: %d toggles", n)
	}
	tt.Move(0, 0)
	settle()
	if k := overlayKeys(a, tt); k["overlay.stop"] || k["overlay.dot"] {
		t.Fatalf("processing pill shows the recording's well: keys %v", k)
	}
}

// A click on the notch while it shows a notice starts no new dictation, as
// a click on the pill does not (Rust is_pill: only idle and recording).
func TestNotchClickOnANoticeStartsNothing(t *testing.T) {
	e := newEnv(t)
	a := e.a
	a.cfg.Overlay.Style = config.OverlayNotch
	tt := mu.NewTester(a.OverlayView, NotchWindowW, NotchWindowH)
	settle := func() { tt.Frame(); tt.Advance(time.Second) }
	a.StateChanged(dictation.State{Kind: dictation.StateShowing, Notice: dictation.Notice{Kind: dictation.NoticeInserted}})
	settle()
	press(t, tt, i18n.T("overlay.a11y.name"))
	a.StateChanged(dictation.State{Kind: dictation.StateProcessing})
	settle()
	press(t, tt, i18n.T("overlay.a11y.name"))
	if n := e.dict.count("toggle"); n != 0 {
		t.Fatalf("clicks on the notch's notice and processing toggled %d times", n)
	}
	a.StateChanged(dictation.State{Kind: dictation.StateRecording, Trigger: dictation.TriggerToggle})
	settle()
	press(t, tt, i18n.T("overlay.a11y.name"))
	if n := e.dict.count("toggle"); n != 1 {
		t.Fatalf("a click on the recording notch toggled %d times, want 1", n)
	}
}
