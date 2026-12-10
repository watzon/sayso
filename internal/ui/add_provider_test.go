package ui

import (
	"image"
	"image/png"
	"math"
	"os"
	"path/filepath"
	"strings"
	"testing"

	mu "github.com/egoist/mygo/ui"

	"github.com/watzon/sayso/internal/config"
	"github.com/watzon/sayso/internal/i18n"
)

// addProviderEnv opens Settings › Providers on the Add form, with the
// Claude CLI at claude ("" is not installed).
func addProviderEnv(t *testing.T, claude string, providers ...config.Provider) (*testEnv, *mu.Tester) {
	t.Helper()
	e := newEnv(t)
	e.a.detectClaude = func() string { return claude }
	e.a.cfg.AI.Providers = providers
	e.a.OpenSettings(SecProviders)
	tt := e.hub(t)
	if len(providers) > 0 {
		press(t, tt, i18n.T("settings.providers.add_a_provider"))
		tt.Frame()
	}
	return e, tt
}

// planCardInfo is the Add form's card of a subscription: the last control with its
// name, after the list row of a provider with the same name.
func planCardInfo(t *testing.T, tt *mu.Tester, name string) mu.AccessInfo {
	t.Helper()
	var hit *mu.AccessInfo
	for _, a := range tt.AccessAll() {
		if a.Name == name && a.Role != mu.RoleText && a.Role != mu.RoleNone {
			a := a
			hit = &a
		}
	}
	if hit == nil {
		t.Fatalf("no card %q; texts %q", name, tt.Texts())
	}
	return *hit
}

func TestAddClaudeCodeWhenInstalled(t *testing.T) {
	e, tt := addProviderEnv(t, "/opt/bin/claude")
	if !tt.HasText(i18n.T("settings.providers.start_claude")) || !tt.HasText(strings.ToUpper(i18n.T("settings.providers.tag_found"))) {
		t.Fatalf("Claude Code card: %q", tt.Texts())
	}
	e.a.cfg.AI.Enabled = false
	pressLast(t, tt, "Claude Code")
	tt.Frame()
	ai := e.a.cfg.AI
	if len(ai.Providers) != 1 {
		t.Fatalf("providers %+v", ai.Providers)
	}
	pr := ai.Providers[0]
	if pr.ID != "claude-code" || pr.Name != "Claude Code" || pr.Kind != config.KindClaudeCLI || derefOr(pr.Path, "") != "/opt/bin/claude" || derefOr(pr.Model, "") != "haiku" {
		t.Errorf("provider %+v", pr)
	}
	if !ai.Enabled || derefOr(ai.DefaultProvider, "") != "claude-code" || e.a.set.provSel != "claude-code" {
		t.Errorf("enabled %v, default %v, selected %q", ai.Enabled, ai.DefaultProvider, e.a.set.provSel)
	}
	if !hasControl(tt, i18n.T("settings.providers.remove_named", "name", "Claude Code")) {
		t.Errorf("the right pane does not show Claude Code: %q", tt.Texts())
	}
}

func TestAddClaudeCodeWhenMissing(t *testing.T) {
	e, tt := addProviderEnv(t, "")
	if !tt.HasText(i18n.T("settings.providers.gallery_claude_missing")) {
		t.Fatalf("no missing line: %q", tt.Texts())
	}
	if c := planCardInfo(t, tt, "Claude Code"); !c.Disabled {
		t.Error("the Claude Code card takes clicks without Claude Code")
	}
	pressLast(t, tt, "Claude Code")
	tt.Frame()
	if len(e.a.cfg.AI.Providers) != 0 {
		t.Errorf("added %+v", e.a.cfg.AI.Providers)
	}
}

func TestClaudeCodeWhileLooking(t *testing.T) {
	probes := map[string]claudeProbe{
		"initial probe": {running: true},
		"re-probe":      {done: true, running: true, path: "/old/bin/claude"},
	}
	for name, probe := range probes {
		t.Run(name, func(t *testing.T) {
			e := newEnv(t)
			e.a.claude = probe
			e.a.set.provSel = addProviderSel
			e.a.inSettings, e.a.section, e.a.page = true, SecProviders, PageSettings
			tt := e.hub(t)
			if !tt.HasText(i18n.T("settings.general.checking")) {
				t.Errorf("no checking line: %q", tt.Texts())
			}
			if tt.HasText(i18n.T("settings.providers.gallery_claude_missing")) || tt.HasText(strings.ToUpper(i18n.T("settings.providers.tag_found"))) {
				t.Errorf("Claude Code is called missing or found before the search ends: %q", tt.Texts())
			}
			if !planCardInfo(t, tt, "Claude Code").Disabled {
				t.Error("the Claude Code card takes clicks while looking")
			}
			pressLast(t, tt, "Claude Code")
			tt.Frame()
			e.a.addClaudeCode()
			if len(e.a.cfg.AI.Providers) != 0 {
				t.Errorf("added %+v", e.a.cfg.AI.Providers)
			}
		})
	}
}

func TestConfiguredClaudeCodeStaysSelectableWhileLooking(t *testing.T) {
	e := newEnv(t)
	e.a.claude = claudeProbe{running: true}
	e.a.cfg.AI.Providers = []config.Provider{{ID: "claude-cli", Name: "Claude CLI", Kind: config.KindClaudeCLI, Path: ptr("/usr/bin/claude")}}
	e.a.set.provSel = addProviderSel
	e.a.inSettings, e.a.section, e.a.page = true, SecProviders, PageSettings
	tt := e.hub(t)
	if !tt.HasText(strings.ToUpper(i18n.T("settings.providers.tag_added"))) {
		t.Fatalf("no Added tag: %q", tt.Texts())
	}
	if planCardInfo(t, tt, "Claude Code").Disabled {
		t.Error("the added Claude Code card is disabled while looking")
	}
	pressLast(t, tt, "Claude Code")
	tt.Frame()
	if n := len(e.a.cfg.AI.Providers); n != 1 || e.a.set.provSel != "claude-cli" {
		t.Errorf("%d providers, selected %q", n, e.a.set.provSel)
	}
}

func TestAddSubscriptionsKeepOneEach(t *testing.T) {
	e, tt := addProviderEnv(t, "/opt/bin/claude",
		config.Provider{ID: "claude-cli", Name: "Claude CLI", Kind: config.KindClaudeCLI, Path: ptr("/usr/bin/claude")},
		config.Provider{ID: "chatgpt", Name: "ChatGPT", Kind: config.KindChatGPT})
	if !tt.HasText(strings.ToUpper(i18n.T("settings.providers.tag_added"))) {
		t.Fatalf("no Added tag: %q", tt.Texts())
	}
	pressLast(t, tt, "Claude Code")
	tt.Frame()
	if n := len(e.a.cfg.AI.Providers); n != 2 || e.a.set.provSel != "claude-cli" {
		t.Errorf("Claude Code: %d providers, selected %q", n, e.a.set.provSel)
	}
	press(t, tt, i18n.T("settings.providers.add_a_provider"))
	tt.Frame()
	pressLast(t, tt, "ChatGPT")
	tt.Frame()
	if n := len(e.a.cfg.AI.Providers); n != 2 || e.a.set.provSel != "chatgpt" {
		t.Errorf("ChatGPT: %d providers, selected %q", n, e.a.set.provSel)
	}
}

func TestAddClaudeCodeBesideAnotherKindNamedSo(t *testing.T) {
	e, tt := addProviderEnv(t, "/opt/bin/claude",
		config.Provider{ID: "claude-code", Name: "Proxy", Kind: config.KindOpenAICompatible, BaseURL: "http://localhost:9/v1"})
	pressLast(t, tt, "Claude Code")
	pr, ok := e.a.cfg.AI.Provider("claude-code-2")
	if !ok || pr.Kind != config.KindClaudeCLI || len(e.a.cfg.AI.Providers) != 2 {
		t.Errorf("providers %+v", e.a.cfg.AI.Providers)
	}
}

func TestAddChatGPT(t *testing.T) {
	e, tt := addProviderEnv(t, "")
	pressLast(t, tt, "ChatGPT")
	tt.Frame()
	ai := e.a.cfg.AI
	pr, ok := ai.Provider("chatgpt")
	if !ok || pr.Kind != config.KindChatGPT || pr.Name != "ChatGPT" || len(ai.Providers) != 1 {
		t.Fatalf("providers %+v", ai.Providers)
	}
	if !ai.Enabled || derefOr(ai.DefaultProvider, "") != "chatgpt" || e.a.set.provSel != "chatgpt" {
		t.Errorf("enabled %v, default %v, selected %q", ai.Enabled, ai.DefaultProvider, e.a.set.provSel)
	}
	if !hasControl(tt, i18n.T("settings.providers.sign_in")) {
		t.Errorf("no sign-in for the new ChatGPT provider: %q", tt.Texts())
	}
}

func TestAddProviderSubscriptionsComeFirst(t *testing.T) {
	_, tt := addProviderEnv(t, "/opt/bin/claude")
	claude, chatGPT := planCardInfo(t, tt, "Claude Code"), planCardInfo(t, tt, "ChatGPT")
	name, _ := controlBounds(tt, i18n.T("settings.providers.name"))
	add, _ := controlBounds(tt, i18n.T("settings.providers.add_provider"))
	if claude.Bounds.Y != chatGPT.Bounds.Y {
		t.Errorf("the cards are not side by side: %v %v", claude.Bounds, chatGPT.Bounds)
	}
	if claude.Bounds.Y+claude.Bounds.H >= name.Y {
		t.Errorf("the cards %v are not above the fields %v", claude.Bounds, name)
	}
	if add.Y+add.H > HubHeight-48 {
		t.Errorf("Add provider %v is below the fold of %d", add, HubHeight)
	}
}

// TestProviderLogosShowInBothThemes looks at the logo tiles of the cards:
// openai.svg is black, and must not vanish on a dark sheet.
// SAYSO_SHOTS=1 also saves the form to /tmp/sayso-add-provider-<theme>.png.
func TestProviderLogosShowInBothThemes(t *testing.T) {
	for _, mode := range []config.ThemeMode{config.ThemeLight, config.ThemeDark} {
		e, tt := addProviderEnv(t, "/opt/bin/claude")
		e.a.cfg.Appearance.Theme = mode
		tt.Frame()
		img := tt.Image()
		k := float32(img.Bounds().Dx()) / HubWidth
		for _, name := range []string{"Claude Code", "ChatGPT"} {
			b := planCardInfo(t, tt, name).Bounds
			tile := image.Rect(int((b.X+14)*k), int((b.Y+(b.H-40)/2)*k), int((b.X+54)*k), int((b.Y+(b.H+40)/2)*k))
			if got := markContrast(img, tile); got < 0.3 {
				t.Errorf("%s: the %s logo has contrast %.2f on its tile", mode, name, got)
			}
		}
		if os.Getenv("SAYSO_SHOTS") != "" {
			savePNG(t, filepath.Join("/tmp", "sayso-add-provider-"+string(mode)+".png"), img)
		}
	}
}

// markContrast is the largest luminance difference between the middle of a
// tile, where the mark is, and the tile's own paper near its corner.
func markContrast(img *image.RGBA, tile image.Rectangle) float64 {
	inset := tile.Dx() / 6
	paper := lum(img, tile.Min.X+inset, tile.Min.Y+inset)
	mid := tile.Inset(tile.Dx() / 5)
	best := 0.0
	for y := mid.Min.Y; y < mid.Max.Y; y++ {
		for x := mid.Min.X; x < mid.Max.X; x++ {
			best = math.Max(best, math.Abs(lum(img, x, y)-paper))
		}
	}
	return best
}

func lum(img *image.RGBA, x, y int) float64 {
	c := img.RGBAAt(x, y)
	return (0.2126*float64(c.R) + 0.7152*float64(c.G) + 0.0722*float64(c.B)) / 255
}

func savePNG(t *testing.T, path string, img image.Image) {
	t.Helper()
	f, err := os.Create(path)
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	if err := png.Encode(f, img); err != nil {
		t.Fatal(err)
	}
}
