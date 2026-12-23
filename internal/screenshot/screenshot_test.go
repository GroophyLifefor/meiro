package screenshot

import (
	"bytes"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"hash/crc32"
	"image"
	"image/color"
	"image/gif"
	"image/jpeg"
	"image/png"
	"math/rand/v2"
	"os"
	"path/filepath"
	"testing"
)

var thumb = image.Pt(88, 120)

func pngOf(t *testing.T, img image.Image) []byte {
	t.Helper()
	var out bytes.Buffer
	if err := png.Encode(&out, img); err != nil {
		t.Fatal(err)
	}
	return out.Bytes()
}

func fill(w, h int, at func(x, y int) color.Color) *image.RGBA {
	img := image.NewRGBA(image.Rect(0, 0, w, h))
	for y := range h {
		for x := range w {
			img.Set(x, y, at(x, y))
		}
	}
	return img
}

func decode(t *testing.T, data []byte) image.Image {
	t.Helper()
	img, err := jpeg.Decode(bytes.NewReader(data))
	if err != nil {
		t.Fatalf("the prepared picture is not a JPEG: %v", err)
	}
	return img
}

// near says the pixel is close to the colour, as JPEG keeps it.
func near(img image.Image, x, y int, want color.RGBA) bool {
	r, g, b, _ := img.At(x, y).RGBA()
	off := func(a uint32, b uint8) int { return max(int(a>>8)-int(b), int(b)-int(a>>8)) }
	return off(r, want.R) < 30 && off(g, want.G) < 30 && off(b, want.B) < 30
}

var (
	red  = color.RGBA{220, 20, 20, 255}
	blue = color.RGBA{20, 20, 220, 255}
)

func TestPrepareShrinksToTheLongestSide(t *testing.T) {
	for _, c := range []struct{ w, h, wantW, wantH int }{
		{3840, 2160, 2000, 1125},
		{1000, 4000, 500, 2000},
		{640, 480, 640, 480}, // never enlarged
		{5000, 1, 2000, 1},
	} {
		pic, err := Prepare(pngOf(t, fill(c.w, c.h, func(int, int) color.Color { return red })), thumb)
		if err != nil {
			t.Fatalf("%dx%d: %v", c.w, c.h, err)
		}
		if got := decode(t, pic.JPEG).Bounds().Size(); got != image.Pt(c.wantW, c.wantH) {
			t.Errorf("%dx%d became %v, want %dx%d", c.w, c.h, got, c.wantW, c.wantH)
		}
		if got := pic.Thumb.Bounds().Size(); got != thumb {
			t.Errorf("%dx%d: the thumbnail is %v", c.w, c.h, got)
		}
	}
}

func TestPrepareKeepsNoiseUnderTheLimit(t *testing.T) {
	r := rand.New(rand.NewPCG(1, 2))
	img := image.NewRGBA(image.Rect(0, 0, 2000, 2000))
	for i := range img.Pix {
		img.Pix[i] = uint8(r.UintN(256)) | uint8(i&3/3*255)
	}
	pic, err := Prepare(pngOf(t, img), thumb)
	if err != nil {
		t.Fatal(err)
	}
	if len(pic.JPEG) > MaxBytes {
		t.Errorf("%d bytes, over the limit", len(pic.JPEG))
	}
	if side := decode(t, pic.JPEG).Bounds().Dx(); side >= MaxSide || side < 500 {
		t.Errorf("the noise was made %d pixels wide", side)
	}
}

func TestPrepareDrawsTransparencyOverWhite(t *testing.T) {
	pic, err := Prepare(pngOf(t, image.NewNRGBA(image.Rect(0, 0, 50, 50))), thumb)
	if err != nil {
		t.Fatal(err)
	}
	if !near(decode(t, pic.JPEG), 25, 25, color.RGBA{255, 255, 255, 255}) {
		t.Error("a transparent picture is not white")
	}
}

// exifJPEG is img as a camera held in the orientation saves it, with the place
// it was taken in its EXIF data.
func exifJPEG(t *testing.T, img image.Image, order binary.AppendByteOrder, orientation uint16) []byte {
	t.Helper()
	var plain bytes.Buffer
	if err := jpeg.Encode(&plain, img, nil); err != nil {
		t.Fatal(err)
	}
	mark := "II"
	if order.String() == "BigEndian" {
		mark = "MM"
	}
	tiff := order.AppendUint16([]byte(mark), 42)
	tiff = order.AppendUint32(tiff, 8)
	tiff = order.AppendUint16(tiff, 2)
	for _, tag := range []uint16{0x0100, 0x0112} { // a width, then the orientation
		tiff = order.AppendUint16(tiff, tag)
		tiff = order.AppendUint16(tiff, 3)
		tiff = order.AppendUint32(tiff, 1)
		tiff = order.AppendUint16(tiff, orientation)
		tiff = order.AppendUint16(tiff, 0)
	}
	tiff = append(tiff, "GPS-SECRET"...)
	body := append([]byte("Exif\x00\x00"), tiff...)
	out := append([]byte{}, plain.Bytes()[:2]...)
	out = append(out, 0xff, 0xe1)
	out = binary.BigEndian.AppendUint16(out, uint16(len(body)+2))
	out = append(out, body...)
	return append(out, plain.Bytes()[2:]...)
}

func TestPrepareTurnsAPhotoUprightAndDropsItsPlace(t *testing.T) {
	// The top left corner is red; where it ends up tells how it was turned.
	img := fill(80, 40, func(x, y int) color.Color {
		if x < 20 && y < 20 {
			return red
		}
		return blue
	})
	for orientation, want := range map[uint16]struct{ size, red image.Point }{
		1: {image.Pt(80, 40), image.Pt(5, 5)},
		2: {image.Pt(80, 40), image.Pt(75, 5)},
		3: {image.Pt(80, 40), image.Pt(75, 35)},
		4: {image.Pt(80, 40), image.Pt(5, 35)},
		5: {image.Pt(40, 80), image.Pt(5, 5)},
		6: {image.Pt(40, 80), image.Pt(35, 5)},
		7: {image.Pt(40, 80), image.Pt(35, 75)},
		8: {image.Pt(40, 80), image.Pt(5, 75)},
	} {
		for _, order := range []binary.AppendByteOrder{binary.LittleEndian, binary.BigEndian} {
			data := exifJPEG(t, img, order, orientation)
			pic, err := Prepare(data, thumb)
			if err != nil {
				t.Fatal(err)
			}
			got := decode(t, pic.JPEG)
			if got.Bounds().Size() != want.size || !near(got, want.red.X, want.red.Y, red) {
				t.Errorf("orientation %d (%s): %v, red corner not at %v", orientation, order, got.Bounds().Size(), want.red)
			}
			if bytes.Contains(pic.JPEG, []byte("GPS-SECRET")) {
				t.Errorf("orientation %d: the EXIF data was kept", orientation)
			}
		}
	}
}

// tinyWebP is a 1x1 lossy WebP.
const tinyWebP = "UklGRiQAAABXRUJQVlA4IBgAAAAwAQCdASoBAAEAAwA0JaQAA3AA/vuUAAA="

func TestPrepareTakesWebP(t *testing.T) {
	data, err := base64.StdEncoding.DecodeString(tinyWebP)
	if err != nil {
		t.Fatal(err)
	}
	pic, err := Prepare(data, thumb)
	if err != nil {
		t.Fatal(err)
	}
	if got := decode(t, pic.JPEG).Bounds().Size(); got != image.Pt(1, 1) {
		t.Errorf("size = %v", got)
	}
}

func TestPrepareTurnsDownWhatItCannotSend(t *testing.T) {
	whole := pngOf(t, fill(60, 60, func(x, y int) color.Color { return color.RGBA{uint8(x * y), uint8(x), uint8(y), 255} }))
	// A header that promises a picture that would not fit in memory.
	huge := bytes.Clone(whole)
	binary.BigEndian.PutUint32(huge[16:], 60_000)
	binary.BigEndian.PutUint32(huge[20:], 60_000)
	binary.BigEndian.PutUint32(huge[29:], crc32.ChecksumIEEE(huge[12:29]))
	var gifData bytes.Buffer
	if err := gif.Encode(&gifData, fill(4, 4, func(int, int) color.Color { return red }), nil); err != nil {
		t.Fatal(err)
	}
	for name, c := range map[string]struct {
		data []byte
		want error
	}{
		"text":      {[]byte("not a picture"), ErrFormat},
		"empty":     {nil, ErrFormat},
		"gif":       {gifData.Bytes(), ErrFormat},
		"truncated": {whole[:len(whole)/2], ErrBroken},
		"huge":      {huge, ErrTooLarge},
	} {
		if _, err := Prepare(c.data, thumb); !errors.Is(err, c.want) {
			t.Errorf("%s: %v, want %v", name, err, c.want)
		}
	}
}

func TestReadFileGuardsAgainstHugeAndMissingFiles(t *testing.T) {
	dir := t.TempDir()
	small, huge := filepath.Join(dir, "small.png"), filepath.Join(dir, "huge.png")
	if err := os.WriteFile(small, []byte("data"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(huge, nil, 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.Truncate(huge, maxSource+1); err != nil {
		t.Fatal(err)
	}
	if data, err := ReadFile(small); err != nil || string(data) != "data" {
		t.Errorf("small = %q, %v", data, err)
	}
	if _, err := ReadFile(huge); !errors.Is(err, ErrTooLarge) {
		t.Errorf("huge: %v", err)
	}
	if _, err := ReadFile(filepath.Join(dir, "gone.png")); !errors.Is(err, ErrBroken) {
		t.Errorf("gone: %v", err)
	}
	if _, err := ReadFile(dir); !errors.Is(err, ErrFormat) {
		t.Errorf("a folder: %v", err)
	}
}
