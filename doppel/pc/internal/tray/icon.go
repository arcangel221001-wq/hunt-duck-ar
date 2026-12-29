// Package tray pone a Doppel junto al reloj de Windows (área de
// notificación): icono, menú y avisos. En los otros sistemas los avisos van
// por las notificaciones del escritorio.
package tray

import (
	"image"
	"image/color"
	"math"
)

// Colores del icono de la app de la tableta.
var (
	colorBack   = [3]float64{0x1E, 0x1B, 0x4B}
	colorBody   = [3]float64{0xF5, 0xF3, 0xFF}
	colorCap    = [3]float64{0xA5, 0xB4, 0xFC}
	colorStroke = [3]float64{0xFF, 0x7A, 0x59}
)

// El dibujo usa las coordenadas del icono de Android (108×108); del cuadro
// [viewMin, viewMax] sale el icono.
const viewMin, viewMax = 17.0, 91.0

var strokePath = func() [][2]float64 {
	// M36,73 C44,82 52,64 61,72 S75,82 81,69
	seg := func(p0, p1, p2, p3 [2]float64, out [][2]float64) [][2]float64 {
		for i := 1; i <= 32; i++ {
			t := float64(i) / 32
			u := 1 - t
			out = append(out, [2]float64{
				u*u*u*p0[0] + 3*u*u*t*p1[0] + 3*u*t*t*p2[0] + t*t*t*p3[0],
				u*u*u*p0[1] + 3*u*u*t*p1[1] + 3*u*t*t*p2[1] + t*t*t*p3[1],
			})
		}
		return out
	}
	pts := [][2]float64{{36, 73}}
	pts = seg([2]float64{36, 73}, [2]float64{44, 82}, [2]float64{52, 64}, [2]float64{61, 72}, pts)
	pts = seg([2]float64{61, 72}, [2]float64{70, 80}, [2]float64{75, 82}, [2]float64{81, 69}, pts)
	return pts
}()

func distToSegment(px, py, ax, ay, bx, by float64) float64 {
	dx, dy := bx-ax, by-ay
	t := ((px-ax)*dx + (py-ay)*dy) / (dx*dx + dy*dy)
	t = math.Max(0, math.Min(1, t))
	return math.Hypot(px-(ax+t*dx), py-(ay+t*dy))
}

func inTriangle(px, py float64, t [6]float64) bool {
	s := func(ax, ay, bx, by float64) float64 { return (px-bx)*(ay-by) - (ax-bx)*(py-by) }
	d1 := s(t[0], t[1], t[2], t[3])
	d2 := s(t[2], t[3], t[4], t[5])
	d3 := s(t[4], t[5], t[0], t[1])
	neg := d1 < 0 || d2 < 0 || d3 < 0
	pos := d1 > 0 || d2 > 0 || d3 > 0
	return !(neg && pos)
}

// sample da el color (y si hay algo) en un punto del dibujo.
func sample(x, y float64, stroke float64) ([3]float64, float64) {
	// Fondo: cuadro redondeado que ocupa todo el icono.
	const r = 16.0
	cx := math.Max(viewMin+r, math.Min(viewMax-r, x))
	cy := math.Max(viewMin+r, math.Min(viewMax-r, y))
	if math.Hypot(x-cx, y-cy) > r {
		return [3]float64{}, 0
	}
	c := colorBack
	// Trazo naranja.
	for i := 1; i < len(strokePath); i++ {
		a, b := strokePath[i-1], strokePath[i]
		if distToSegment(x, y, a[0], a[1], b[0], b[1]) <= stroke/2 {
			c = colorStroke
			break
		}
	}
	// Lápiz girado 45° alrededor de (54, 52): se gira el punto al revés.
	const s = math.Sqrt2 / 2
	lx := 54 + (x-54)*s + (y-52)*s
	ly := 52 - (x-54)*s + (y-52)*s
	switch {
	case inTriangle(lx, ly, [6]float64{52, 72, 56, 72, 54, 76}):
		c = colorBack // punta de grafito
	case inTriangle(lx, ly, [6]float64{48, 64, 60, 64, 54, 76}):
		c = colorBody
	case lx >= 48 && lx <= 60 && ly >= 30 && ly <= 64:
		c = colorBody
	case lx >= 48 && lx <= 60 && ly >= 21 && ly <= 30:
		// Goma con las esquinas de arriba redondeadas.
		qx := math.Max(51, math.Min(57, lx))
		if ly >= 24 || math.Hypot(lx-qx, ly-24) <= 3 {
			c = colorCap
		}
	}
	return c, 1
}

// Icon dibuja el icono de Doppel de size×size píxeles.
func Icon(size int) *image.NRGBA {
	img := image.NewNRGBA(image.Rect(0, 0, size, size))
	n := 6 // submuestras por lado (bordes suaves)
	scale := (viewMax - viewMin) / float64(size)
	// En tamaños chicos el trazo se engrosa para que se vea.
	stroke := math.Max(5, 1.6*scale)
	for py := 0; py < size; py++ {
		for px := 0; px < size; px++ {
			var acc [3]float64
			var alpha float64
			for sy := 0; sy < n; sy++ {
				for sx := 0; sx < n; sx++ {
					x := viewMin + (float64(px)+(float64(sx)+0.5)/float64(n))*scale
					y := viewMin + (float64(py)+(float64(sy)+0.5)/float64(n))*scale
					c, a := sample(x, y, stroke)
					for i := range acc {
						acc[i] += c[i] * a
					}
					alpha += a
				}
			}
			if alpha == 0 {
				continue
			}
			img.SetNRGBA(px, py, color.NRGBA{
				R: uint8(math.Round(acc[0] / alpha)),
				G: uint8(math.Round(acc[1] / alpha)),
				B: uint8(math.Round(acc[2] / alpha)),
				A: uint8(math.Round(255 * alpha / float64(n*n))),
			})
		}
	}
	return img
}
