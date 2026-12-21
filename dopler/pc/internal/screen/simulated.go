package screen

import (
	"sync"
	"time"

	"dopler/internal/protocol"
)

// Colores de la pantalla simulada (las pruebas los buscan en la tableta).
const (
	SimTopLeft     = 0xE53935
	SimTopRight    = 0x43A047
	SimBottomLeft  = 0x1E88E5
	SimBottomRight = 0xFFFFFF
	SimBox         = 0xFFD54F
	SimDot         = 0x212121
	simInterval    = 33 * time.Millisecond
	simBox         = 48
	simMaxDots     = 20000
)

// SimDesktop es un escritorio de prueba (modo --simular y pruebas): guarda
// los puntos que pinta el lápiz simulado para verlos en la tableta.
type SimDesktop struct {
	mu   sync.Mutex
	dots [][2]int
}

// Draw pinta un punto (coordenadas del escritorio).
func (d *SimDesktop) Draw(x, y int) {
	d.mu.Lock()
	d.dots = append(d.dots, [2]int{x, y})
	if len(d.dots) > simMaxDots {
		d.dots = append(d.dots[:0], d.dots[len(d.dots)-simMaxDots/2:]...)
	}
	d.mu.Unlock()
}

// Open abre una captura de una zona del escritorio simulado.
func (d *SimDesktop) Open(r Rect) (Source, error) { return &Simulated{r: r, desk: d}, nil }

// OpenSimulated abre una pantalla simulada sin puntos.
func OpenSimulated(r Rect) (Source, error) { return (&SimDesktop{}).Open(r) }

// Simulated muestra cuatro cuadrantes de color, una franja con degradado, un
// cuadro que se mueve unas 30 veces por segundo y los puntos del escritorio.
type Simulated struct {
	r     Rect
	desk  *SimDesktop
	last  time.Time
	frame int
	drawn *Image // en qué imagen está pintado el fondo
}

func (s *Simulated) Method() uint8 { return protocol.MethodSimulated }

func (s *Simulated) Cursor() (int, int, bool) {
	return s.r.X + s.r.W/2, s.r.Y + s.r.H/4, true
}

func (s *Simulated) Close() {}

// BoxRect es dónde está el cuadro que se mueve en el cuadro número frame.
func (s *Simulated) BoxRect(frame int) (x, y int) {
	span := max(s.r.W-simBox, 1)
	p := (frame * 8) % (2 * span)
	if p >= span {
		p = 2*span - p
	}
	return p, s.r.H/2 - simBox/2
}

// SimColorAt es el color del fondo simulado en un punto de una zona de w×h
// (sin el cuadro ni los puntos).
func SimColorAt(x, y, w, h int) uint32 {
	if y0 := h * 3 / 4; y >= y0 && y < y0+64 {
		v := uint32(x * 255 / max(w-1, 1))
		return v<<16 | uint32(byte(y))<<8 | (255 - v)
	}
	switch {
	case x < w/2 && y < h/2:
		return SimTopLeft
	case x >= w/2 && y < h/2:
		return SimTopRight
	case x < w/2:
		return SimBottomLeft
	}
	return SimBottomRight
}

func (s *Simulated) background(img *Image) {
	w, h := img.W, img.H
	img.Fill(0, 0, w/2, h/2, SimTopLeft)
	img.Fill(w/2, 0, w-w/2, h/2, SimTopRight)
	img.Fill(0, h/2, w/2, h-h/2, SimBottomLeft)
	img.Fill(w/2, h/2, w-w/2, h-h/2, SimBottomRight)
	// franja con degradado (no es de un solo color: viaja como JPEG)
	y0 := h * 3 / 4
	for y := y0; y < min(y0+64, h); y++ {
		for x := 0; x < w; x++ {
			c := SimColorAt(x, y, w, h)
			o := y*img.Stride + x*4
			img.Pix[o], img.Pix[o+1], img.Pix[o+2], img.Pix[o+3] = byte(c), byte(c>>8), byte(c>>16), 0xFF
		}
	}
}

func (s *Simulated) Next(img *Image, timeout time.Duration) (bool, error) {
	if wait := simInterval - time.Since(s.last); wait > 0 {
		if wait > timeout {
			time.Sleep(timeout)
			return false, nil
		}
		time.Sleep(wait)
	}
	s.last = time.Now()
	if s.drawn != img {
		s.background(img)
		s.drawn = img
	} else {
		// borrar el cuadro anterior devolviendo el fondo de esa zona
		bx, by := s.BoxRect(s.frame)
		for y := by; y < min(by+simBox, img.H); y++ {
			for x := bx; x < min(bx+simBox, img.W); x++ {
				img.Fill(x, y, 1, 1, SimColorAt(x, y, img.W, img.H))
			}
		}
	}
	s.frame++
	bx, by := s.BoxRect(s.frame)
	img.Fill(bx, by, simBox, simBox, SimBox)
	s.desk.mu.Lock()
	for _, d := range s.desk.dots {
		img.Fill(d[0]-s.r.X-2, d[1]-s.r.Y-2, 5, 5, SimDot)
	}
	s.desk.mu.Unlock()
	return true, nil
}
