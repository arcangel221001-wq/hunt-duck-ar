package tray

import (
	"image/png"
	"os"
	"path/filepath"
	"testing"
)

func TestIcon(t *testing.T) {
	for _, size := range []int{16, 20, 24, 32, 48, 256} {
		img := Icon(size)
		if b := img.Bounds(); b.Dx() != size || b.Dy() != size {
			t.Fatalf("%d: %v", size, b)
		}
		// Esquinas transparentes (cuadro redondeado), centro opaco.
		if a := img.NRGBAAt(0, 0).A; a > 40 {
			t.Errorf("%d: esquina con alfa %d", size, a)
		}
		if a := img.NRGBAAt(size/2, size/2).A; a != 255 {
			t.Errorf("%d: centro con alfa %d", size, a)
		}
		// Hay fondo índigo, lápiz claro y trazo naranja.
		var back, light, orange int
		for y := 0; y < size; y++ {
			for x := 0; x < size; x++ {
				c := img.NRGBAAt(x, y)
				switch {
				case c.A < 200:
				case c.R < 0x40 && c.B > 0x30 && c.B < 0x70:
					back++
				case c.R > 0xE0 && c.G > 0xE0 && c.B > 0xE0:
					light++
				case c.R > 0xE0 && c.G > 0x60 && c.G < 0x95 && c.B < 0x70:
					orange++
				}
			}
		}
		if back == 0 || light == 0 || orange == 0 {
			t.Errorf("%d: fondo %d, lápiz %d, trazo %d", size, back, light, orange)
		}
		if dir := os.Getenv("DOPLER_ICON_DIR"); dir != "" {
			f, err := os.Create(filepath.Join(dir, "icono-"+itoa(size)+".png"))
			if err != nil {
				t.Fatal(err)
			}
			if err := png.Encode(f, img); err != nil {
				t.Fatal(err)
			}
			f.Close()
		}
	}
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	var b []byte
	for ; n > 0; n /= 10 {
		b = append([]byte{byte('0' + n%10)}, b...)
	}
	return string(b)
}
