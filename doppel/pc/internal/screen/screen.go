// Package screen captura la pantalla de la PC y la convierte en mosaicos para
// mostrarla en la tableta con el menor retraso posible: solo viaja lo que
// cambió, nunca se hacen colas de cuadros y lo que deja de cambiar se reenvía
// después con más calidad.
package screen

import (
	"errors"
	"runtime"
	"sync"
	"time"
)

// Rect es una zona del escritorio en píxeles físicos.
type Rect struct{ X, Y, W, H int }

// Image es una imagen BGRA (el orden de Windows), fila tras fila.
type Image struct {
	W, H   int
	Stride int
	Pix    []byte
}

// NewImage crea una imagen negra de w×h.
func NewImage(w, h int) *Image {
	return &Image{W: w, H: h, Stride: w * 4, Pix: make([]byte, w*h*4)}
}

// At devuelve el color de un píxel como 0xAARRGGBB con alfa 0xFF.
func (m *Image) At(x, y int) uint32 {
	o := y*m.Stride + x*4
	return 0xFF000000 | uint32(m.Pix[o+2])<<16 | uint32(m.Pix[o+1])<<8 | uint32(m.Pix[o])
}

// Fill pinta un rectángulo de un color 0x00RRGGBB.
func (m *Image) Fill(x, y, w, h int, rgb uint32) {
	x0, y0 := max(x, 0), max(y, 0)
	x1, y1 := min(x+w, m.W), min(y+h, m.H)
	if x1 <= x0 || y1 <= y0 {
		return
	}
	b, g, r := byte(rgb), byte(rgb>>8), byte(rgb>>16)
	row := m.Pix[y0*m.Stride+x0*4 : y0*m.Stride+x1*4]
	for i := 0; i < len(row); i += 4 {
		row[i], row[i+1], row[i+2], row[i+3] = b, g, r, 0xFF
	}
	for yy := y0 + 1; yy < y1; yy++ {
		copy(m.Pix[yy*m.Stride+x0*4:yy*m.Stride+x1*4], row)
	}
}

// Source entrega imágenes de una zona del escritorio.
type Source interface {
	// Next espera hasta que haya una imagen nueva o pase timeout, y la deja en
	// img (del tamaño de la zona). Devuelve false si no cambió nada.
	Next(img *Image, timeout time.Duration) (bool, error)
	// Cursor da la posición del cursor del mouse en el escritorio.
	Cursor() (x, y int, visible bool)
	// Method es cómo se captura (protocol.Method*).
	Method() uint8
	Close()
}

// Opener abre una fuente para una zona del escritorio.
type Opener func(r Rect) (Source, error)

var (
	// ErrUnsupported: este sistema no puede enviar su pantalla.
	ErrUnsupported = errors.New("esta PC todavía no puede enviar su pantalla (por ahora solo Windows)")
	// ErrPaused: por ahora no se puede capturar (pantalla de bloqueo, aviso
	// de administrador...). Se reintenta solo.
	ErrPaused = errors.New("la pantalla de la PC está bloqueada o en un aviso de Windows")
	// errLost: hay que volver a abrir la captura (cambió la resolución...).
	errLost = errors.New("se perdió la captura")
)

// downscale reduce src a dst promediando bloques de k×k píxeles.
func downscale(dst, src *Image, k int) {
	n := uint32(k * k)
	parallelRows(dst.H, func(y0, y1 int) {
		for y := y0; y < y1; y++ {
			d := dst.Pix[y*dst.Stride:]
			for x := 0; x < dst.W; x++ {
				var b, g, r uint32
				for dy := 0; dy < k; dy++ {
					s := src.Pix[(y*k+dy)*src.Stride+x*k*4:]
					for dx := 0; dx < k; dx++ {
						b += uint32(s[0])
						g += uint32(s[1])
						r += uint32(s[2])
						s = s[4:]
					}
				}
				d[0], d[1], d[2], d[3] = byte(b/n), byte(g/n), byte(r/n), 0xFF
				d = d[4:]
			}
		}
	})
}

// parallelRows reparte las filas 0..h entre los núcleos.
func parallelRows(h int, f func(y0, y1 int)) {
	parts := min(runtime.GOMAXPROCS(0), max(h/64, 1))
	if parts <= 1 {
		f(0, h)
		return
	}
	var wg sync.WaitGroup
	for i := 0; i < parts; i++ {
		y0, y1 := h*i/parts, h*(i+1)/parts
		wg.Add(1)
		go func() {
			defer wg.Done()
			f(y0, y1)
		}()
	}
	wg.Wait()
}
