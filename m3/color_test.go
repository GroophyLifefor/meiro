package m3

import (
	"testing"

	"github.com/egoist/mygo/ui"
)

// Whatever hue the slider is on, text stays readable on the primary colour and
// the primary colour on the surface.
func TestEveryHueKeepsItsContrast(t *testing.T) {
	for _, style := range Styles() {
		for hue := range 360 {
			for _, dark := range []bool{false, true} {
				s := NewScheme(NewPalettes(FromHue(float64(hue)), style), dark)
				for name, ratio := range map[string]float64{
					"on primary":   Contrast(s.Primary, s.OnPrimary),
					"on surface":   Contrast(s.Primary, s.Surface),
					"on container": Contrast(s.PrimaryContainer, s.OnPrimaryContainer),
				} {
					if ratio < 4.5 {
						t.Errorf("%s, hue %d, dark %v: %s is %.2f", style, hue, dark, name, ratio)
					}
				}
			}
		}
	}
}

// The hue slider has no step: neighbouring hues take nearly the same tones and
// chroma, all the way around.
func TestAccentsMoveSmoothlyWithTheHue(t *testing.T) {
	for hue := range 360 {
		a, b := accentOf(float64(hue)), accentOf(float64((hue+1)%360))
		for name, d := range map[string]float64{
			"light tone": a.light - b.light, "dark tone": a.dark - b.dark, "on dark tone": a.onDark - b.onDark,
			"light chroma": 10 * (a.lightChroma - b.lightChroma), "dark chroma": 10 * (a.darkChroma - b.darkChroma), "container chroma": 10 * (a.container - b.container),
		} {
			if d > 1.7 || d < -1.7 {
				t.Errorf("hue %d: the %s steps by %.2f", hue, name, d)
			}
		}
	}
}

// The Pink and the Red swatch are promises: the interface wears that very
// colour wherever text can be read on it.
func TestThePinkAndTheRedSwatchAreThemselves(t *testing.T) {
	pink, red := ui.RGB(0xf4, 0x8f, 0xb1), ui.RGB(0x80, 0x0f, 0x2f)
	if got := NewScheme(NewPalettes(pink, TonalSpot), true).Primary; got != pink {
		t.Errorf("the pink came out as %v in a dark theme", got)
	}
	palettes := NewPalettes(red, TonalSpot)
	if got := NewScheme(palettes, false).Primary; got != red {
		t.Errorf("the red came out as %v in a light theme", got)
	}
	if got := NewScheme(palettes, true).PrimaryContainer; got != red {
		t.Errorf("the red's container came out as %v in a dark theme", got)
	}
}
