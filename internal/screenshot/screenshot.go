// Package screenshot makes the pictures a user attaches to their feedback
// ready to send: smaller, and saved again as JPEG, which also leaves behind
// what a photo says of where it was taken.
package screenshot

import (
	"bytes"
	"errors"
	"fmt"
	"image"
	"image/color"
	"image/draw"
	"image/jpeg"
	_ "image/png" // Prepare
	"io"
	"os"

	xdraw "golang.org/x/image/draw"
	_ "golang.org/x/image/webp" // Prepare
)

const (
	// MaxSide is the longest a side of a sent picture is, in pixels, and
	// quality what it is compressed with.
	MaxSide = 2000
	quality = 85
	// MaxBytes is the largest a sent picture is.
	MaxBytes = 2_000_000
	// maxSource and maxPixels are the largest file that is read and the
	// largest picture that is decoded: a small file can unpack to one that
	// fills the memory.
	maxSource = 60 << 20
	maxPixels = 64_000_000
)

// The reasons a picture is turned down, worded to follow its name.
var (
	ErrFormat   = errors.New("is not a JPEG, PNG or WebP image")
	ErrTooLarge = errors.New("is too large")
	ErrBroken   = errors.New("could not be read")
)

// Picture is a picture ready to send.
type Picture struct {
	JPEG []byte
	// Thumb is the middle of the picture at the size asked for.
	Thumb *image.RGBA
}

// ReadFile reads a picture's file, unless it is larger than any picture
// Prepare takes.
func ReadFile(path string) ([]byte, error) {
	// Asked before opening: opening a pipe waits for its other end.
	info, err := os.Stat(path)
	if err != nil {
		return nil, fmt.Errorf("%w: %w", ErrBroken, err)
	}
	if !info.Mode().IsRegular() {
		return nil, ErrFormat
	}
	file, err := os.Open(path)
	if err != nil {
		return nil, fmt.Errorf("%w: %w", ErrBroken, err)
	}
	defer file.Close()
	data, err := io.ReadAll(io.LimitReader(file, maxSource+1))
	if err != nil {
		return nil, fmt.Errorf("%w: %w", ErrBroken, err)
	}
	if len(data) > maxSource {
		return nil, ErrTooLarge
	}
	return data, nil
}

// Prepare shrinks a JPEG, PNG or WebP picture to what the server takes, and
// makes a thumbnail of the size thumb. It decodes and scales, which takes a
// while: call it off the main thread.
func Prepare(data []byte, thumb image.Point) (Picture, error) {
	config, format, err := image.DecodeConfig(bytes.NewReader(data))
	if errors.Is(err, image.ErrFormat) {
		return Picture{}, ErrFormat
	}
	if err != nil {
		return Picture{}, fmt.Errorf("%w: %w", ErrBroken, err)
	}
	// Other packages of the app register more formats than these.
	switch format {
	case "jpeg", "png", "webp":
	default:
		return Picture{}, ErrFormat
	}
	if config.Width <= 0 || config.Height <= 0 {
		return Picture{}, ErrBroken
	}
	if config.Width > maxPixels/config.Height {
		return Picture{}, ErrTooLarge
	}
	img, _, err := image.Decode(bytes.NewReader(data))
	if err != nil {
		return Picture{}, fmt.Errorf("%w: %w", ErrBroken, err)
	}
	turned := 1
	if format == "jpeg" {
		turned = orientation(data)
	}
	b := img.Bounds()
	// A picture that is still too many bytes at the longest side allowed, as
	// noise is, is made smaller until it fits.
	for side := min(MaxSide, max(b.Dx(), b.Dy())); ; side = side * 3 / 4 {
		small := upright(shrink(img, side), turned)
		var out bytes.Buffer
		if err := jpeg.Encode(&out, small, &jpeg.Options{Quality: quality}); err != nil {
			return Picture{}, fmt.Errorf("%w: %w", ErrBroken, err)
		}
		if out.Len() <= MaxBytes {
			return Picture{JPEG: out.Bytes(), Thumb: cover(small, thumb)}, nil
		}
	}
}

// shrink draws img with its longest side at most side pixels, over white,
// since a JPEG has no transparency.
func shrink(img image.Image, side int) *image.RGBA {
	b := img.Bounds()
	w, h := b.Dx(), b.Dy()
	if longest := max(w, h); longest > side {
		w, h = max(w*side/longest, 1), max(h*side/longest, 1)
	}
	dst := image.NewRGBA(image.Rect(0, 0, w, h))
	draw.Draw(dst, dst.Bounds(), image.NewUniform(color.White), image.Point{}, draw.Src)
	if w == b.Dx() && h == b.Dy() {
		draw.Draw(dst, dst.Bounds(), img, b.Min, draw.Over)
	} else {
		xdraw.CatmullRom.Scale(dst, dst.Bounds(), img, b, xdraw.Over, nil)
	}
	return dst
}

// cover scales the middle of img to fill size, cropping what does not fit.
func cover(img *image.RGBA, size image.Point) *image.RGBA {
	b := img.Bounds()
	w, h := b.Dx(), max(b.Dx()*size.Y/size.X, 1)
	if h > b.Dy() {
		w, h = max(b.Dy()*size.X/size.Y, 1), b.Dy()
	}
	from := image.Rect(0, 0, w, h).Add(image.Pt((b.Dx()-w)/2, (b.Dy()-h)/2))
	dst := image.NewRGBA(image.Rectangle{Max: size})
	xdraw.CatmullRom.Scale(dst, dst.Bounds(), img, from, xdraw.Src, nil)
	return dst
}
