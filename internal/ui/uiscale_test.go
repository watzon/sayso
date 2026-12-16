package ui

import (
	"testing"
	"time"

	"github.com/egoist/mygo"
	mu "github.com/egoist/mygo/ui"

	"github.com/watzon/sayso/internal/config"
	"github.com/watzon/sayso/internal/i18n"
)

func TestUIScaleZoomsHubContent(t *testing.T) {
	e := newEnv(t)
	tt1 := mu.NewTester(e.a.HubView, HubWidth, HubHeight)
	tt1.Frame()
	home1 := mustBounds(t, tt1, i18n.T("hub.nav.home"))

	e.a.SetUIScale(1.25)
	tt2 := mu.NewTester(e.a.HubView, scaleDim(HubWidth, 1.25), scaleDim(HubHeight, 1.25))
	tt2.Frame()
	home2 := mustBounds(t, tt2, i18n.T("hub.nav.home"))

	ratio := home2.H / home1.H
	if ratio < 1.20 || ratio > 1.30 {
		t.Errorf("scaled nav height ratio = %.3f (1x=%.1f, 1.25x=%.1f), want ~1.25", ratio, home1.H, home2.H)
	}
}

func TestUIScaleMultipliesOverlayZoom(t *testing.T) {
	e := newEnv(t)
	e.a.cfg.Overlay.IdlePill = true
	e.a.cfg.Overlay.Size = config.OverlayMedium

	tt1 := mu.NewTester(e.a.OverlayView, PillWindowW, PillWindowH)
	tt1.Frame()
	tt1.Advance(time.Second)
	w1 := inkWidth(tt1)

	e.a.SetUIScale(1.25)
	tt2 := mu.NewTester(e.a.OverlayView, scaleDim(PillWindowW, 1.25), scaleDim(PillWindowH, 1.25))
	tt2.Frame()
	tt2.Advance(time.Second)
	w2 := inkWidth(tt2)

	if w2 <= w1 {
		t.Fatalf("overlay pill width at 1.25x UI scale = %d, want > 1x width %d", w2, w1)
	}
	ratio := float64(w2) / float64(w1)
	if ratio < 1.15 || ratio > 1.35 {
		t.Errorf("overlay pill width ratio = %.3f (1x=%d, 1.25x=%d), want ~1.25", ratio, w1, w2)
	}
}

func TestDesktopRefreshUIScaleAndWindowSizing(t *testing.T) {
	d, l := fakeDesktop(t)
	l.screens = []mygo.Display{{
		ID:          1,
		Primary:     true,
		ScaleFactor: 1,
		Bounds:      mygo.Rectangle{X: 0, Y: 0, Width: 2560, Height: 1440},
		WorkArea:    mygo.Rectangle{X: 0, Y: 27, Width: 2560, Height: 1413},
	}}
	dpi := 120.0
	d.x11DPI = func() float64 { return dpi }

	if !d.refreshUIScale() {
		t.Fatal("refreshUIScale reported no change for Xft.dpi 120 at 100% scale")
	}
	if got := d.a.uiScaleFactor(); got != 1.25 {
		t.Fatalf("uiScaleFactor = %v, want 1.25", got)
	}

	opts, ok := d.windowOptions(WinWhatsNew)
	if !ok {
		t.Fatal("windowOptions(WinWhatsNew) returned false")
	}
	if opts.Width != scaleDim(WhatsNewW, 1.25) || opts.Height != scaleDim(WhatsNewH, 1.25) {
		t.Errorf("WhatsNew size = %dx%d, want %dx%d", opts.Width, opts.Height, scaleDim(WhatsNewW, 1.25), scaleDim(WhatsNewH, 1.25))
	}

	pw, ph := d.popoverSize()
	if pw != scaleDim(PopoverW, 1.25) || ph != scaleDim(PopoverH, 1.25) {
		t.Errorf("popoverSize = %dx%d, want %dx%d", pw, ph, scaleDim(PopoverW, 1.25), scaleDim(PopoverH, 1.25))
	}

	ow, oh := d.overlaySize()
	baseW, baseH := OverlayWindowSize(d.a.cfg.Overlay)
	if ow != scaleDim(baseW, 1.25) || oh != scaleDim(baseH, 1.25) {
		t.Errorf("overlaySize = %dx%d, want %dx%d", ow, oh, scaleDim(baseW, 1.25), scaleDim(baseH, 1.25))
	}

	// Switching to a 200% HiDPI display with Xft.dpi 192 must not double-scale.
	l.screens[0].ScaleFactor = 2
	dpi = 192.0
	d.displaysChanged()
	if got := d.a.uiScaleFactor(); got != 1 {
		t.Fatalf("uiScaleFactor on 200%% HiDPI = %v, want 1", got)
	}
	opts, _ = d.windowOptions(WinWhatsNew)
	if opts.Width != WhatsNewW || opts.Height != WhatsNewH {
		t.Errorf("WhatsNew size on 200%% HiDPI = %dx%d, want %dx%d", opts.Width, opts.Height, WhatsNewW, WhatsNewH)
	}
}
