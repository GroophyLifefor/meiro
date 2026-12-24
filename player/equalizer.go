package player

import (
	"io"
	"math"
	"math/cmplx"
	"sync/atomic"
)

const (
	eqTransitionFrames = sampleRate / 20
	eqBlockFrames      = 32
	eqPeakPoints       = 200
)

type biquad struct {
	b0, b1, b2 float64
	a1, a2     float64
}

// eqLevels is each band's gain and what the whole is turned down by, in dB.
type eqLevels struct {
	bands [EQBandCount]float64
	cut   float64
}

type eqConfig struct {
	levels eqLevels
	bands  [EQBandCount]biquad
	gain   float64
}

func newEQConfig(levels eqLevels) *eqConfig {
	config := &eqConfig{levels: levels, gain: math.Pow(10, -levels.cut/20)}
	for i, gain := range levels.bands {
		config.bands[i] = peakingEQ(EQFrequencies[i], gain)
	}
	return config
}

// equalizer is shared by the decoder's reader and the control thread. The
// latter publishes immutable targets; the reader owns all filter state.
type equalizer struct {
	target atomic.Pointer[eqConfig]
}

func newEqualizer(gains []float64) *equalizer {
	e := &equalizer{}
	e.Set(gains)
	return e
}

func (e *equalizer) Set(gains []float64) {
	var levels eqLevels
	if len(gains) == EQBandCount {
		copy(levels.bands[:], gains)
		levels.cut = curvePeak(newEQConfig(levels).bands)
	}
	e.target.Store(newEQConfig(levels))
}

// curvePeak is the most the filters together raise any audible frequency, in
// dB. Neighbouring bands add up, so it is above the highest band: turned down
// by that band alone, a loud track would clip.
func curvePeak(bands [EQBandCount]biquad) float64 {
	peak := 0.0
	for i := range eqPeakPoints + 1 {
		frequency := 20 * math.Pow(1000, float64(i)/eqPeakPoints)
		sum := 0.0
		for _, band := range bands {
			sum += band.db(frequency)
		}
		peak = max(peak, sum)
	}
	return peak
}

// db is what the filter does to a tone of the frequency.
func (b biquad) db(frequency float64) float64 {
	w := 2 * math.Pi * frequency / sampleRate
	z := cmplx.Exp(complex(0, -w))
	top := complex(b.b0, 0) + complex(b.b1, 0)*z + complex(b.b2, 0)*z*z
	bottom := 1 + complex(b.a1, 0)*z + complex(b.a2, 0)*z*z
	return 20 * math.Log10(cmplx.Abs(top/bottom))
}

func peakingEQ(frequency, gainDB float64) biquad {
	if gainDB == 0 {
		return biquad{b0: 1}
	}
	a := math.Pow(10, gainDB/40)
	w := 2 * math.Pi * frequency / sampleRate
	alpha := math.Sin(w) / (2 * 1.4)
	cos := math.Cos(w)
	a0 := 1 + alpha/a
	return biquad{
		b0: (1 + alpha*a) / a0,
		b1: (-2 * cos) / a0,
		b2: (1 - alpha*a) / a0,
		a1: (-2 * cos) / a0,
		a2: (1 - alpha/a) / a0,
	}
}

type filterState struct {
	z1, z2 [channelCount]float64
}

// eqReader filters decoded PCM as it reaches the audio device. A change to
// the target blends over 50 ms, so moving a slider neither restarts decoding
// nor puts a click in the sound. It blends in decibels: blended coefficients
// swell on the way.
type eqReader struct {
	reader io.Reader
	eq     *equalizer

	config    *eqConfig
	from      eqLevels
	current   *eqConfig
	remaining int
	states    [EQBandCount]filterState

	pending []byte
	ready   []byte
	scratch [32 * 1024]byte
	readErr error
}

func newEQReader(reader io.Reader, eq *equalizer) *eqReader {
	config := eq.target.Load()
	return &eqReader{reader: reader, eq: eq, config: config, current: config}
}

func (r *eqReader) Read(out []byte) (int, error) {
	if len(out) == 0 {
		return 0, nil
	}
	if len(r.ready) > 0 {
		return r.readReady(out)
	}
	wanted := min(max(len(out)-len(out)%4, 4), len(r.scratch))
	for len(r.pending) < wanted && r.readErr == nil {
		need := min(wanted-len(r.pending)+3, len(r.scratch))
		n, err := r.reader.Read(r.scratch[:need])
		r.pending = append(r.pending, r.scratch[:n]...)
		if err != nil {
			r.readErr = err
		}
		if n == 0 && err == nil {
			return 0, nil
		}
	}
	n := min(len(r.pending), wanted)
	n -= n % 4
	if n > 0 {
		r.refreshTarget()
		r.process(r.pending[:n])
	} else if r.readErr != nil {
		n = min(len(r.pending), len(out))
	}
	r.ready = r.pending[:n]
	r.pending = r.pending[n:]
	return r.readReady(out)
}

func (r *eqReader) readReady(out []byte) (int, error) {
	n := copy(out, r.ready)
	r.ready = r.ready[n:]
	if n == 0 {
		if r.readErr != nil {
			return 0, r.readErr
		}
		return 0, nil
	}
	return n, nil
}

func (r *eqReader) refreshTarget() {
	target := r.eq.target.Load()
	if target == r.config {
		return
	}
	r.config = target
	r.remaining = eqTransitionFrames
	r.from = r.current.levels
}

// blended is the levels the blend has reached.
func (r *eqReader) blended() eqLevels {
	to := r.config.levels
	left := float64(r.remaining) / eqTransitionFrames
	levels := eqLevels{cut: to.cut + (r.from.cut-to.cut)*left}
	for i := range levels.bands {
		levels.bands[i] = to.bands[i] + (r.from.bands[i]-to.bands[i])*left
	}
	return levels
}

func (r *eqReader) process(pcm []byte) {
	for frame := 0; frame < len(pcm)/4; {
		frames := min(eqBlockFrames, len(pcm)/4-frame)
		if r.remaining > 0 {
			frames = min(frames, r.remaining)
			r.remaining -= frames
			r.current = r.config
			if r.remaining > 0 {
				r.current = newEQConfig(r.blended())
			}
		}
		for i := range frames {
			for channel := range channelCount {
				offset := (frame+i)*4 + channel*2
				sample := int16(uint16(pcm[offset]) | uint16(pcm[offset+1])<<8)
				value := float64(sample) / 32768
				for band, coeff := range r.current.bands {
					state := &r.states[band]
					output := coeff.b0*value + state.z1[channel]
					state.z1[channel] = coeff.b1*value - coeff.a1*output + state.z2[channel]
					state.z2[channel] = coeff.b2*value - coeff.a2*output
					value = output
				}
				value *= r.current.gain
				scaled := int(math.Round(value * 32768))
				scaled = min(max(scaled, math.MinInt16), math.MaxInt16)
				pcm[offset], pcm[offset+1] = byte(scaled), byte(scaled>>8)
			}
		}
		frame += frames
	}
}
