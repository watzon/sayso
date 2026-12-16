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
	if n, m := e.dict.count("stop"), e.dict.count("toggle"); n != 1 || m != 0 {
		t.Fatalf("a click on the stop button stopped %d times and toggled %d, want one stop", n, m)
	}
	a.StateChanged(dictation.State{Kind: dictation.StateProcessing})
	settle()
	r, ok = controlBounds(tt, i18n.T("overlay.a11y.stop"))
	if !ok {
		t.Fatalf("no processing pill: %q", tt.Texts())
	}
	tt.ClickAt(r.X+r.W/2, r.Y+r.H/2)
	if n := len(e.dict.calls); n != 1 {
		t.Fatalf("a click while processing reached the controller: %v", e.dict.calls)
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
	if n, m := e.dict.count("stop"), e.dict.count("toggle"); n != 1 || m != 0 {
		t.Fatalf("a click on the recording notch stopped %d times and toggled %d, want one stop", n, m)
	}
}

// machineDictation runs the real dictation machine behind the overlay and
// shows each new state on the app at once, as the controller does.
type machineDictation struct {
	a      *App
	m      *dictation.Machine
	now    uint64
	starts int
}

func (d *machineDictation) ConfirmInsert(dictation.State) { d.handle(dictation.EvConfirmInsert) }

func (d *machineDictation) handle(k dictation.EventKind) {
	for _, fx := range d.m.Handle(dictation.Event{Kind: k}, d.now) {
		if fx.Kind == dictation.FxStartCapture {
			d.starts++
		}
	}
	d.a.StateChanged(d.m.State)
}

func (d *machineDictation) Toggle()          { d.handle(dictation.EvToggle) }
func (d *machineDictation) Stop()            { d.handle(dictation.EvStop) }
func (d *machineDictation) Cancel()          { d.handle(dictation.EvCancel) }
func (d *machineDictation) PushToTalkDown()  { d.handle(dictation.EvPushToTalkDown) }
func (d *machineDictation) PushToTalkUp()    { d.handle(dictation.EvPushToTalkUp) }
func (d *machineDictation) PickStyle(string) {}
func (d *machineDictation) Dismiss()         { d.handle(dictation.EvDismiss) }
func (d *machineDictation) Undo()            { d.handle(dictation.EvUndo) }
func (d *machineDictation) LastText() string { return "" }

// overlayOnMachine is the pill or the notch over the real machine.
func overlayOnMachine(t *testing.T, style config.OverlayStyle) (*App, *machineDictation, *mu.Tester, func()) {
	e := newEnv(t)
	a := e.a
	a.cfg.Overlay.Style = style
	d := &machineDictation{a: a, m: dictation.NewMachine(dictation.DefaultTiming())}
	a.SetDictation(d)
	w, h := PillWindowW, PillWindowH
	if style == config.OverlayNotch {
		w, h = NotchWindowW, NotchWindowH
	}
	tt := mu.NewTester(a.OverlayView, w, h)
	click := func() {
		t.Helper()
		tt.Frame()
		tt.Advance(time.Second)
		for _, name := range []string{i18n.T("overlay.a11y.name"), i18n.T("overlay.a11y.stop"), i18n.T("overlay.a11y.start")} {
			if r, ok := controlBounds(tt, name); ok {
				tt.ClickAt(r.X+r.W/2, r.Y+r.H/2)
				return
			}
		}
		t.Fatalf("no overlay card: %q", tt.Texts())
	}
	return a, d, tt, click
}

var overlayStyles = []config.OverlayStyle{config.OverlayPill, config.OverlayNotch}

// A click on a transient notice such as "Incognito on" starts nothing,
// though the dictation is idle under it.
func TestAClickOnATransientNoticeStartsNoRecording(t *testing.T) {
	for _, style := range overlayStyles {
		t.Run(string(style), func(t *testing.T) {
			a, d, _, click := overlayOnMachine(t, style)
			a.showNotice("Incognito on")
			click()
			if d.starts != 0 || d.m.State.Kind != dictation.StateIdle {
				t.Fatalf("a click on the notice: %d starts, state %v", d.starts, d.m.State.Kind)
			}
		})
	}
}

// A click on the overlay stops a push-to-talk recording while the hotkey is
// held, and the hotkey's later release starts nothing.
func TestAClickStopsAPushToTalkRecording(t *testing.T) {
	for _, style := range overlayStyles {
		t.Run(string(style), func(t *testing.T) {
			_, d, _, click := overlayOnMachine(t, style)
			d.PushToTalkDown()
			d.now = 2000
			click()
			if d.m.State.Kind != dictation.StateProcessing {
				t.Fatalf("a click on the push-to-talk recording left it %v", d.m.State.Kind)
			}
			d.now = 2500
			d.PushToTalkUp()
			if d.starts != 1 || d.m.State.Kind != dictation.StateProcessing {
				t.Fatalf("after the release: %d starts, state %v", d.starts, d.m.State.Kind)
			}
		})
	}
}

// A click on a stop button that still shows after a short recording ended
// leaves the dictation idle and starts no new one.
func TestAStaleStopClickStartsNoRecording(t *testing.T) {
	for _, style := range overlayStyles {
		t.Run(string(style), func(t *testing.T) {
			a, d, tt, click := overlayOnMachine(t, style)
			d.Toggle()
			tt.Frame()
			d.now = 200
			d.m.Handle(dictation.Event{Kind: dictation.EvToggle}, d.now)
			if d.m.State.Kind != dictation.StateIdle || a.state.Kind != dictation.StateRecording {
				t.Fatalf("setup: machine %v, overlay %v", d.m.State.Kind, a.state.Kind)
			}
			click()
			if d.starts != 1 || d.m.State.Kind != dictation.StateIdle {
				t.Fatalf("a stale stop click: %d starts, state %v", d.starts, d.m.State.Kind)
			}
		})
	}
}

// A press on the stop button that outlives the recording, here a short
// push-to-talk the release discards, starts no new one on mouse-up: the
// press stops, as it began on a recording.
func TestAPressBegunOnStopStartsNothingAfterTheRecordingEnds(t *testing.T) {
	for _, style := range overlayStyles {
		t.Run(string(style), func(t *testing.T) {
			_, d, tt, _ := overlayOnMachine(t, style)
			d.PushToTalkDown()
			tt.Frame()
			tt.Advance(time.Second)
			r, ok := controlBounds(tt, i18n.T("overlay.a11y.name"))
			if !ok {
				r, ok = controlBounds(tt, i18n.T("overlay.a11y.stop"))
			}
			if !ok {
				t.Fatalf("no overlay card: %q", tt.Texts())
			}
			x, y := r.X+r.W/2, r.Y+r.H/2
			tt.Press(x, y)
			d.now = 200
			d.PushToTalkUp()
			if d.m.State.Kind != dictation.StateIdle {
				t.Fatalf("setup: the short push-to-talk left %v", d.m.State.Kind)
			}
			tt.Frame()
			tt.Release(x, y)
			tt.Frame()
			if d.starts != 1 || d.m.State.Kind != dictation.StateIdle {
				t.Fatalf("mouse-up after the recording ended: %d starts, state %v", d.starts, d.m.State.Kind)
			}
		})
	}
}
