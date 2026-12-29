package screen

import (
	"bytes"
	"encoding/binary"
	"image"
	"image/jpeg"
	"runtime"
	"sync"
	"time"

	"doppel/internal/protocol"
)

const (
	// TileSize es el lado de la cuadrícula. Dentro de cada mosaico solo se
	// manda el rectángulo que cambió (alineado a 16 px, como los bloques JPEG).
	TileSize = 256
	solidQ   = 255 // un color sólido es exacto: nunca hace falta refinarlo
)

// refineAfter es cuánto debe quedarse quieto un mosaico para reenviarlo con
// más calidad (variable para las pruebas).
var refineAfter = 300 * time.Millisecond

// Tile es un rectángulo listo para enviar.
type Tile struct {
	X, Y, W, H int
	Kind       uint8
	Data       []byte
}

// Encoder recuerda lo que ya tiene la tableta y calcula qué mandarle.
type Encoder struct {
	W, H, tile int
	cols, rows int
	have       *Image      // la imagen que ya tiene la tableta (sin pérdidas)
	sentQ      []uint8     // calidad con la que llegó cada mosaico (0 = nunca)
	calm       []time.Time // desde cuándo no cambia cada mosaico
	next       int         // por dónde sigue el refinado (para repartirlo)
}

// NewEncoder prepara un codificador para imágenes de w×h.
func NewEncoder(w, h, tile int) *Encoder {
	cols, rows := (w+tile-1)/tile, (h+tile-1)/tile
	return &Encoder{
		W: w, H: h, tile: tile, cols: cols, rows: rows,
		have:  NewImage(w, h),
		sentQ: make([]uint8, cols*rows),
		calm:  make([]time.Time, cols*rows),
	}
}

type job struct {
	x, y, w, h int
	t          int // índice del mosaico
	q          int
	whole      bool
}

// Encode devuelve los rectángulos que hay que mandar para que la tableta pase
// de lo que tiene a cur. full manda la imagen completa; refine es cuántos
// mosaicos quietos se pueden reenviar con calidad refineQ.
func (e *Encoder) Encode(cur *Image, q, refineQ int, full bool, now time.Time, refine int) []Tile {
	var jobs []job
	dirty := make([]bool, len(e.sentQ))
	for ty := 0; ty < e.rows; ty++ {
		for tx := 0; tx < e.cols; tx++ {
			t := ty*e.cols + tx
			x0, y0 := tx*e.tile, ty*e.tile
			w, h := min(e.tile, e.W-x0), min(e.tile, e.H-y0)
			if full {
				jobs = append(jobs, job{x0, y0, w, h, t, q, true})
			} else if rx, ry, rw, rh, ok := diffRect(cur, e.have, x0, y0, w, h); ok {
				jobs = append(jobs, job{rx, ry, rw, rh, t, q, rw == w && rh == h})
			} else {
				continue
			}
			dirty[t] = true
			e.calm[t] = now
		}
	}
	if !full && refineQ > q {
		n, start := len(e.sentQ), e.next
		for i := 0; i < n && refine > 0; i++ {
			t := (start + i) % n
			if dirty[t] || int(e.sentQ[t]) >= refineQ || now.Sub(e.calm[t]) < refineAfter {
				continue
			}
			tx, ty := t%e.cols, t/e.cols
			x0, y0 := tx*e.tile, ty*e.tile
			jobs = append(jobs, job{x0, y0, min(e.tile, e.W-x0), min(e.tile, e.H-y0), t, refineQ, true})
			refine--
			e.next = t + 1
		}
	}
	if len(jobs) == 0 {
		return nil
	}
	tiles := encodeJobs(cur, jobs)
	for i, j := range jobs {
		copyRect(e.have, cur, j.x, j.y, j.w, j.h)
		q := uint8(j.q)
		if tiles[i].Kind == protocol.TileSolid {
			q = solidQ
		}
		if j.whole {
			e.sentQ[j.t] = q
		} else {
			e.sentQ[j.t] = min(e.sentQ[j.t], q)
		}
	}
	return tiles
}

// Pending dice si hay mosaicos quietos esperando más calidad.
func (e *Encoder) Pending(refineQ int, now time.Time) bool {
	for t, q := range e.sentQ {
		if int(q) < refineQ && now.Sub(e.calm[t]) >= refineAfter {
			return true
		}
	}
	return false
}

// encodeJobs codifica en paralelo; el resultado sigue el orden de jobs.
func encodeJobs(img *Image, jobs []job) []Tile {
	out := make([]Tile, len(jobs))
	workers := min(runtime.GOMAXPROCS(0), len(jobs))
	var wg sync.WaitGroup
	var mu sync.Mutex
	next := 0
	for w := 0; w < workers; w++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			var rgba *image.RGBA
			for {
				mu.Lock()
				i := next
				next++
				mu.Unlock()
				if i >= len(jobs) {
					return
				}
				j := jobs[i]
				t := Tile{X: j.x, Y: j.y, W: j.w, H: j.h}
				if c, ok := solidColor(img, j.x, j.y, j.w, j.h); ok {
					t.Kind = protocol.TileSolid
					t.Data = binary.LittleEndian.AppendUint32(nil, c)
				} else {
					if rgba == nil || rgba.Rect.Dx() < j.w || rgba.Rect.Dy() < j.h {
						rgba = image.NewRGBA(image.Rect(0, 0, max(j.w, TileSize), max(j.h, TileSize)))
					}
					sub := toRGBA(rgba, img, j.x, j.y, j.w, j.h)
					var b bytes.Buffer
					b.Grow(j.w * j.h / 4)
					_ = jpeg.Encode(&b, sub, &jpeg.Options{Quality: j.q})
					t.Kind = protocol.TileJPEG
					t.Data = b.Bytes()
				}
				out[i] = t
			}
		}()
	}
	wg.Wait()
	return out
}

// toRGBA copia un rectángulo BGRA a dst (RGBA) y devuelve la parte usada.
func toRGBA(dst *image.RGBA, src *Image, x, y, w, h int) *image.RGBA {
	for yy := 0; yy < h; yy++ {
		s := src.Pix[(y+yy)*src.Stride+x*4 : (y+yy)*src.Stride+(x+w)*4]
		d := dst.Pix[yy*dst.Stride : yy*dst.Stride+w*4]
		for i := 0; i < len(s); i += 4 {
			d[i], d[i+1], d[i+2], d[i+3] = s[i+2], s[i+1], s[i], 0xFF
		}
	}
	return dst.SubImage(image.Rect(0, 0, w, h)).(*image.RGBA)
}

// solidColor dice si el rectángulo es de un solo color (sin mirar el alfa).
func solidColor(m *Image, x, y, w, h int) (uint32, bool) {
	o := y*m.Stride + x*4
	b, g, r := m.Pix[o], m.Pix[o+1], m.Pix[o+2]
	for yy := 0; yy < h; yy++ {
		row := m.Pix[(y+yy)*m.Stride+x*4 : (y+yy)*m.Stride+(x+w)*4]
		for i := 0; i < len(row); i += 4 {
			if row[i] != b || row[i+1] != g || row[i+2] != r {
				return 0, false
			}
		}
	}
	return 0xFF000000 | uint32(r)<<16 | uint32(g)<<8 | uint32(b), true
}

// diffRect busca, dentro del mosaico (x0,y0,w,h), el rectángulo donde a y b
// son distintas, alineado a 16 píxeles.
func diffRect(a, b *Image, x0, y0, w, h int) (rx, ry, rw, rh int, ok bool) {
	top, bottom := -1, -1
	for y := 0; y < h; y++ {
		if !bytes.Equal(a.Pix[(y0+y)*a.Stride+x0*4:(y0+y)*a.Stride+(x0+w)*4], b.Pix[(y0+y)*b.Stride+x0*4:(y0+y)*b.Stride+(x0+w)*4]) {
			if top < 0 {
				top = y
			}
			bottom = y
		}
	}
	if top < 0 {
		return 0, 0, 0, 0, false
	}
	left, right := w, -1
	for y := top; y <= bottom; y++ {
		ra := a.Pix[(y0+y)*a.Stride+x0*4 : (y0+y)*a.Stride+(x0+w)*4]
		rb := b.Pix[(y0+y)*b.Stride+x0*4 : (y0+y)*b.Stride+(x0+w)*4]
		for x := 0; x < left; x++ {
			if !samePixel(ra, rb, x) {
				left = x
				break
			}
		}
		for x := w - 1; x > right; x-- {
			if !samePixel(ra, rb, x) {
				right = x
				break
			}
		}
	}
	l, t := left&^15, top&^15
	r, btm := min((right+16)&^15, w), min((bottom+16)&^15, h)
	return x0 + l, y0 + t, r - l, btm - t, true
}

func samePixel(a, b []byte, x int) bool {
	i := x * 4
	return a[i] == b[i] && a[i+1] == b[i+1] && a[i+2] == b[i+2] && a[i+3] == b[i+3]
}

func copyRect(dst, src *Image, x, y, w, h int) {
	for yy := y; yy < y+h; yy++ {
		copy(dst.Pix[yy*dst.Stride+x*4:yy*dst.Stride+(x+w)*4], src.Pix[yy*src.Stride+x*4:yy*src.Stride+(x+w)*4])
	}
}
