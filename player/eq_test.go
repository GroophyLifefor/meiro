package player

import (
	"bytes"
	"io"
	"math"
	"testing"
	"time"
)

func TestSetEQChangesFilterWithoutChangingTheDecoder(t *testing.T) {
	p, wav := newTestPlayerWithDuration(t, 10)
	if err := p.Play(wav); err != nil {
		t.Fatal(err)
	}
	waitFor(t, "the decoder to produce audio", func() bool { return p.Position() > 0 })
	if err := p.Preload("next", wav); err != nil {
		t.Fatal(err)
	}
	p.mu.Lock()
	session := p.session
	process := session.cmd.Process
	next := p.next
	preloadedTarget := next.eq.target.Load()
	position := session.played()
	p.mu.Unlock()

	gains := make([]float64, EQBandCount)
	gains[4] = 6
	p.SetEQ(gains)

	p.mu.Lock()
	unchanged := p.session == session && p.session.cmd.Process == process && p.next == next
	updatedPreload := next.eq.target.Load() != preloadedTarget
	p.mu.Unlock()
	if !unchanged {
		t.Fatal("changing EQ replaced the playing or preloaded decoder")
	}
	if !updatedPreload {
		t.Fatal("changing EQ did not update the preloaded stream")
	}
	if !p.Playing() {
		t.Fatal("changing EQ stopped playback")
	}
	waitFor(t, "playback to continue past the EQ change", func() bool { return p.Position() > position+100*time.Millisecond })
	if p.Failure() != "" {
		t.Fatalf("the stream failed after changing EQ: %s", p.Failure())
	}
}

func TestEqualizerShapesTheChosenFrequency(t *testing.T) {
	flat := make([]float64, EQBandCount)
	boosted := make([]float64, EQBandCount)
	boosted[4] = 6 // 500 Hz
	base := sinePCM(500, time.Second)
	nearby := sinePCM(2000, time.Second)
	flatOutput := filteredPCM(t, base, flat)
	boostedOutput := filteredPCM(t, base, boosted)
	nearbyOutput := filteredPCM(t, nearby, boosted)
	if got, want := rmsPCM(boostedOutput), rmsPCM(flatOutput); math.Abs(got-want) > want*0.12 {
		t.Errorf("headroom-compensated 500 Hz RMS = %v, flat = %v", got, want)
	}
	if target, other := rmsPCM(boostedOutput), rmsPCM(nearbyOutput); target < other*1.8 {
		t.Errorf("boosted 500 Hz RMS = %v, 2 kHz RMS = %v, want the selected band to stand out", target, other)
	}
}

func TestEQChangeBlendsAndUpdatesAnExistingReader(t *testing.T) {
	data := make([]byte, sampleRate*channelCount*bytesPerSample)
	eq := newEqualizer(nil)
	reader := newEQReader(bytes.NewReader(data), eq)
	if _, err := io.ReadFull(reader, make([]byte, len(data)/2)); err != nil {
		t.Fatal(err)
	}
	gains := make([]float64, EQBandCount)
	gains[4] = 6
	eq.Set(gains)
	reader.refreshTarget()
	if reader.remaining != eqTransitionFrames {
		t.Fatalf("transition frames = %d, want %d", reader.remaining, eqTransitionFrames)
	}
	reader.process(make([]byte, eqBlockFrames*4))
	if reader.remaining != eqTransitionFrames-eqBlockFrames {
		t.Errorf("transition frames after one block = %d", reader.remaining)
	}
}

func TestStreamArgsLeavesEQOutOfTheDecoder(t *testing.T) {
	args := streamArgs("https://example.invalid/audio", 0, true)
	for _, arg := range args {
		if arg == "-af" {
			t.Fatalf("streamArgs = %v, want EQ to run outside ffmpeg", args)
		}
	}
	if got := args[len(args)-1]; got != "pipe:1" {
		t.Errorf("last argument = %q, want the output pipe", got)
	}
}

func sinePCM(frequency float64, duration time.Duration) []byte {
	frames := int(duration.Seconds() * sampleRate)
	pcm := make([]byte, frames*channelCount*bytesPerSample)
	for i := range frames {
		sample := int16(math.Sin(2*math.Pi*frequency*float64(i)/sampleRate) * 12000)
		for channel := range channelCount {
			offset := (i*channelCount + channel) * bytesPerSample
			pcm[offset], pcm[offset+1] = byte(sample), byte(sample>>8)
		}
	}
	return pcm
}

func filteredPCM(t *testing.T, input []byte, gains []float64) []byte {
	t.Helper()
	output := make([]byte, len(input))
	reader := newEQReader(bytes.NewReader(input), newEqualizer(gains))
	if _, err := io.ReadFull(reader, output); err != nil {
		t.Fatal(err)
	}
	return output
}

func rmsPCM(pcm []byte) float64 {
	start := sampleRate / 5 * channelCount * bytesPerSample
	var sum float64
	count := 0
	for offset := start; offset+1 < len(pcm); offset += bytesPerSample {
		sample := int16(uint16(pcm[offset]) | uint16(pcm[offset+1])<<8)
		value := float64(sample) / 32768
		sum += value * value
		count++
	}
	return math.Sqrt(sum / float64(count))
}

// loudTone is a tone just under the loudest level a file can hold.
func loudTone(frequency, seconds float64) []byte {
	pcm := make([]byte, 0, int(seconds*sampleRate)*4)
	for i := range int(seconds * sampleRate) {
		v := int16(math.Round(32767 * 0.99 * math.Sin(2*math.Pi*frequency*float64(i)/sampleRate)))
		pcm = append(pcm, byte(v), byte(uint16(v)>>8), byte(v), byte(uint16(v)>>8))
	}
	return pcm
}

// loudest is the highest sample of the left channel from a moment on.
func loudest(pcm []byte, from float64) int {
	peak := 0
	for i := int(from*sampleRate) * 4; i+1 < len(pcm); i += 4 {
		v := int(int16(uint16(pcm[i]) | uint16(pcm[i+1])<<8))
		peak = max(peak, v, -v)
	}
	return peak
}

func TestEqualizerNeverRaisesALoudTone(t *testing.T) {
	curves := map[string][]float64{
		"bass boost": {7.5, 7, 5.5, 3.5, 1, 0, 0, 0, 0, 0},
		"vocal":      {-2, -1.5, 0, 2.5, 4.5, 4.5, 3, 1.5, 0, -1},
		"rock":       {5.5, 4.5, 3.5, 1.5, -1.5, -1.5, 1.5, 4, 5, 5.5},
		"all up":     {12, 12, 12, 12, 12, 12, 12, 12, 12, 12},
		"one up":     {0, 0, 0, 0, 12, 0, 0, 0, 0, 0},
	}
	for name, gains := range curves {
		highest := 0
		for _, frequency := range []float64{31, 40, 62, 90, 125, 250, 500, 700, 1000, 4000, 10000} {
			reader := newEQReader(bytes.NewReader(loudTone(frequency, 0.6)), newEqualizer(gains))
			out, err := io.ReadAll(reader)
			if err != nil {
				t.Fatal(err)
			}
			// Past the start of the tone, which is not a tone yet.
			peak := loudest(out, 0.4)
			highest = max(highest, peak)
			// A clipped tone sits at the limit, a full one just under it.
			if peak > 32767 || clipped(out) > 0 {
				t.Errorf("%s: %v Hz clips (%d samples)", name, frequency, clipped(out))
			}
		}
		if highest < 28000 {
			t.Errorf("%s: loudest tone reaches %d, turned down more than it needs", name, highest)
		}
	}
}

// clipped counts runs of three samples at the limit, which a whole tone under
// it never has, in the settled part.
func clipped(pcm []byte) int {
	count, run := 0, 0
	for i := int(0.4*sampleRate) * 4; i+1 < len(pcm); i += 4 {
		v := int16(uint16(pcm[i]) | uint16(pcm[i+1])<<8)
		if v == math.MaxInt16 || v == math.MinInt16 {
			run++
			if run >= 3 {
				count++
			}
		} else {
			run = 0
		}
	}
	return count
}

func TestEqualizerDoesNotSwellWhileItChanges(t *testing.T) {
	cut := []float64{-12, -12, -12, 0, 0, 0, 0, 0, 0, 0}
	low := []float64{12, 12, 12, 0, 0, 0, 0, 0, 0, 0}
	one := []float64{0, 0, 0, 0, 12, 0, 0, 0, 0, 0}
	for name, change := range map[string][2][]float64{"on": {nil, low}, "off": {low, nil}, "cut to low": {cut, low}, "cut to one": {cut, one}} {
		for _, frequency := range []float64{31, 45, 62, 125, 500, 1000} {
			eq := newEqualizer(change[0])
			reader := newEQReader(bytes.NewReader(loudTone(frequency, 1)), eq)
			before := make([]byte, sampleRate/2*4)
			if _, err := io.ReadFull(reader, before); err != nil {
				t.Fatal(err)
			}
			eq.Set(change[1])
			after, err := io.ReadAll(reader)
			if err != nil {
				t.Fatal(err)
			}
			settled := max(loudest(before, 0.3), loudest(after, 0.3))
			if peak := loudest(after, 0); float64(peak) > float64(settled)*1.2 {
				t.Errorf("%s at %v Hz: swells to %d, settles at %d", name, frequency, peak, settled)
			}
		}
	}
}
