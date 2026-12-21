package screen

import (
	"bytes"
	"encoding/binary"
	"image/jpeg"
	"math/rand"
	"testing"
	"time"

	"dopler/internal/protocol"
)

// fakeTablet hace con los mosaicos lo mismo que la tableta.
type fakeTablet struct{ img *Image }

func newFakeTablet(w, h int) *fakeTablet { return &fakeTablet{NewImage(w, h)} }

func (tb *fakeTablet) apply(t *testing.T, tiles []Tile) {
	t.Helper()
	for _, tl := range tiles {
		if tl.X < 0 || tl.Y < 0 || tl.X+tl.W > tb.img.W || tl.Y+tl.H > tb.img.H || tl.W <= 0 || tl.H <= 0 {
			t.Fatalf("mosaico fuera de la imagen: %+v en %dx%d", tl, tb.img.W, tb.img.H)
		}
		switch tl.Kind {
		case protocol.TileSolid:
			tb.img.Fill(tl.X, tl.Y, tl.W, tl.H, binary.LittleEndian.Uint32(tl.Data)&0xFFFFFF)
		case protocol.TileJPEG:
			m, err := jpeg.Decode(bytes.NewReader(tl.Data))
			if err != nil {
				t.Fatalf("JPEG inválido en %+v: %v", tl, err)
			}
			b := m.Bounds()
			if b.Dx() != tl.W || b.Dy() != tl.H {
				t.Fatalf("JPEG de %dx%d para un mosaico de %dx%d", b.Dx(), b.Dy(), tl.W, tl.H)
			}
			for y := 0; y < tl.H; y++ {
				for x := 0; x < tl.W; x++ {
					r, g, bb, _ := m.At(b.Min.X+x, b.Min.Y+y).RGBA()
					tb.img.Fill(tl.X+x, tl.Y+y, 1, 1, (r>>8)<<16|(g>>8)<<8|bb>>8)
				}
			}
		default:
			t.Fatalf("tipo de mosaico desconocido %d", tl.Kind)
		}
	}
}

// meanDiff es la diferencia media por canal entre dos imágenes.
func meanDiff(a, b *Image) float64 {
	var sum, n int
	for y := 0; y < a.H; y++ {
		for x := 0; x < a.W; x++ {
			ca, cb := a.At(x, y), b.At(x, y)
			for s := 0; s < 24; s += 8 {
				d := int(ca>>s&0xFF) - int(cb>>s&0xFF)
				if d < 0 {
					d = -d
				}
				sum += d
				n++
			}
		}
	}
	return float64(sum) / float64(n)
}

func noise(img *Image, x, y, w, h int, seed int64) {
	r := rand.New(rand.NewSource(seed))
	for yy := y; yy < y+h; yy++ {
		for xx := x; xx < x+w; xx++ {
			img.Fill(xx, yy, 1, 1, uint32(r.Intn(1<<24)))
		}
	}
}

func testImage() *Image {
	img := NewImage(600, 300) // 3×2 mosaicos; los del borde miden 88 y 44
	img.Fill(0, 0, 600, 300, 0x336699)
	img.Fill(512, 256, 88, 44, 0xFF0000)
	noise(img, 300, 20, 120, 100, 1) // dentro del mosaico (1,0)
	return img
}

func TestEncoderFirstFrameCoversEverything(t *testing.T) {
	img := testImage()
	e := NewEncoder(img.W, img.H, TileSize)
	tiles := e.Encode(img, 85, 95, true, time.Now(), 0)
	if len(tiles) != 6 {
		t.Fatalf("esperaba 6 mosaicos, llegaron %d", len(tiles))
	}
	cover := make([]int, img.W*img.H)
	for _, tl := range tiles {
		for y := tl.Y; y < tl.Y+tl.H; y++ {
			for x := tl.X; x < tl.X+tl.W; x++ {
				cover[y*img.W+x]++
			}
		}
	}
	for i, c := range cover {
		if c != 1 {
			t.Fatalf("el píxel %d,%d está cubierto %d veces", i%img.W, i/img.W, c)
		}
	}
	solid := 0
	for _, tl := range tiles {
		if tl.Kind == protocol.TileSolid {
			solid++
		}
	}
	if solid != 5 {
		t.Fatalf("esperaba 5 mosaicos sólidos (solo uno tiene ruido), hubo %d", solid)
	}
	tb := newFakeTablet(img.W, img.H)
	tb.apply(t, tiles)
	if got := tb.img.At(550, 280); got != 0xFFFF0000 {
		t.Fatalf("mosaico sólido inexacto: %08X", got)
	}
	if got := tb.img.At(10, 10); got != 0xFF336699 {
		t.Fatalf("fondo inexacto: %08X", got)
	}
	if d := meanDiff(tb.img, img); d > 12 {
		t.Fatalf("la imagen reconstruida se aleja demasiado: %.1f", d)
	}
}

func TestEncoderSendsOnlyWhatChanged(t *testing.T) {
	img := testImage()
	e := NewEncoder(img.W, img.H, TileSize)
	now := time.Now()
	tb := newFakeTablet(img.W, img.H)
	tb.apply(t, e.Encode(img, 85, 95, true, now, 0))

	if tiles := e.Encode(img, 85, 95, false, now, 0); tiles != nil {
		t.Fatalf("sin cambios no debe mandar nada, mandó %d", len(tiles))
	}

	img.Fill(300, 140, 10, 10, 0x00FF00) // dentro del mosaico (1,0), sobre fondo liso
	tiles := e.Encode(img, 85, 95, false, now, 0)
	if len(tiles) != 1 {
		t.Fatalf("esperaba 1 mosaico, llegaron %d", len(tiles))
	}
	got := tiles[0]
	// 300..309 y 140..149 dentro del mosaico que empieza en 256: alineado a 16
	if got.X != 288 || got.Y != 128 || got.W != 32 || got.H != 32 {
		t.Fatalf("rectángulo %d,%d %dx%d; esperaba 288,128 32x32", got.X, got.Y, got.W, got.H)
	}
	tb.apply(t, tiles)
	if c := tb.img.At(305, 145); c&0xFFFFFF != 0x00FF00 && meanDiff(tb.img, img) > 12 {
		t.Fatalf("el cambio no llegó: %08X", c)
	}

	// Un cambio en la esquina de cuatro mosaicos manda cuatro rectángulos.
	img.Fill(250, 250, 12, 12, 0xFFFFFF)
	tiles = e.Encode(img, 85, 95, false, now, 0)
	if len(tiles) != 4 {
		t.Fatalf("esperaba 4 mosaicos, llegaron %d", len(tiles))
	}
	area := 0
	for _, tl := range tiles {
		area += tl.W * tl.H
	}
	if area > 4*16*16 {
		t.Fatalf("se mandó de más: %d píxeles para un cambio de 12×12", area)
	}
	tb.apply(t, tiles)
	if d := meanDiff(tb.img, img); d > 12 {
		t.Fatalf("la imagen reconstruida se aleja demasiado: %.1f", d)
	}
}

func TestEncoderRefinesStillTiles(t *testing.T) {
	img := NewImage(512, 256)
	noise(img, 0, 0, 512, 256, 2) // dos mosaicos con ruido
	e := NewEncoder(img.W, img.H, TileSize)
	t0 := time.Now()
	first := e.Encode(img, 40, 90, true, t0, 0)
	if e.Pending(90, t0.Add(100*time.Millisecond)) {
		t.Fatal("no debe refinar antes de que el mosaico se quede quieto")
	}
	if !e.Pending(90, t0.Add(refineAfter)) {
		t.Fatal("debería haber mosaicos esperando más calidad")
	}
	if tiles := e.Encode(img, 40, 90, false, t0.Add(100*time.Millisecond), 4); tiles != nil {
		t.Fatalf("refinó antes de tiempo: %d mosaicos", len(tiles))
	}
	later := t0.Add(400 * time.Millisecond)
	tiles := e.Encode(img, 40, 90, false, later, 1)
	if len(tiles) != 1 || tiles[0].W != 256 || tiles[0].H != 256 {
		t.Fatalf("esperaba 1 mosaico completo refinado, llegaron %+v", len(tiles))
	}
	if len(tiles[0].Data) <= len(first[tiles[0].X/256].Data) {
		t.Fatalf("el refinado no tiene más calidad: %d bytes contra %d", len(tiles[0].Data), len(first[0].Data))
	}
	// Un mosaico que cambia no se refina hasta que vuelve a quedarse quieto.
	img.Fill(300, 10, 8, 8, 0)
	tiles = e.Encode(img, 40, 90, false, later, 4)
	if len(tiles) != 1 || tiles[0].X != 288 {
		t.Fatalf("esperaba solo el cambio del segundo mosaico, llegaron %d", len(tiles))
	}
	if tiles := e.Encode(img, 40, 90, false, later.Add(100*time.Millisecond), 4); tiles != nil {
		t.Fatalf("refinó un mosaico que acaba de cambiar")
	}
	tiles = e.Encode(img, 40, 90, false, later.Add(refineAfter), 4)
	if len(tiles) != 1 || tiles[0].X != 256 || tiles[0].W != 256 {
		for _, tl := range tiles {
			t.Logf("%d,%d %dx%d", tl.X, tl.Y, tl.W, tl.H)
		}
		t.Fatalf("esperaba el segundo mosaico refinado, llegaron %d", len(tiles))
	}
	if e.Pending(90, later.Add(time.Hour)) {
		t.Fatal("ya no debería quedar nada por refinar")
	}
	if tiles := e.Encode(img, 40, 90, false, later.Add(time.Hour), 4); tiles != nil {
		t.Fatalf("mandó %d mosaicos sin nada que mejorar", len(tiles))
	}
}

func TestSolidTilesAreNeverRefined(t *testing.T) {
	img := NewImage(300, 300)
	img.Fill(0, 0, 300, 300, 0x123456)
	e := NewEncoder(img.W, img.H, TileSize)
	t0 := time.Now()
	e.Encode(img, 40, 90, true, t0, 0)
	if e.Pending(90, t0.Add(time.Hour)) {
		t.Fatal("un color sólido ya es exacto: no hay que refinarlo")
	}
}

func TestDiffRect(t *testing.T) {
	a, b := NewImage(256, 256), NewImage(256, 256)
	if _, _, _, _, ok := diffRect(a, b, 0, 0, 256, 256); ok {
		t.Fatal("imágenes iguales no tienen diferencia")
	}
	b.Fill(17, 33, 1, 1, 0xFFFFFF)
	b.Fill(40, 34, 1, 1, 0xFFFFFF)
	x, y, w, h, ok := diffRect(a, b, 0, 0, 256, 256)
	if !ok || x != 16 || y != 32 || w != 32 || h != 16 {
		t.Fatalf("diffRect = %d,%d %dx%d %v; esperaba 16,32 32x16", x, y, w, h, ok)
	}
	b.Fill(250, 255, 1, 1, 0xFFFFFF)
	x, y, w, h, _ = diffRect(a, b, 0, 0, 256, 256)
	if x != 16 || y != 32 || w != 240 || h != 224 {
		t.Fatalf("diffRect = %d,%d %dx%d; esperaba 16,32 240x224", x, y, w, h)
	}
	// Mosaico del borde, más chico que 16 px.
	a2, b2 := NewImage(20, 10), NewImage(20, 10)
	b2.Fill(19, 9, 1, 1, 1)
	x, y, w, h, _ = diffRect(a2, b2, 16, 0, 4, 10)
	if x != 16 || y != 0 || w != 4 || h != 10 {
		t.Fatalf("borde: %d,%d %dx%d; esperaba 16,0 4x10", x, y, w, h)
	}
}

func TestDownscale(t *testing.T) {
	src := NewImage(4, 2)
	src.Fill(0, 0, 2, 2, 0x000000)
	src.Fill(1, 0, 1, 1, 0xFFFFFF)
	src.Fill(2, 0, 2, 2, 0x204060)
	dst := NewImage(2, 1)
	downscale(dst, src, 2)
	if got := dst.At(0, 0); got != 0xFF3F3F3F {
		t.Fatalf("promedio = %08X; esperaba FF3F3F3F", got)
	}
	if got := dst.At(1, 0); got != 0xFF204060 {
		t.Fatalf("promedio = %08X; esperaba FF204060", got)
	}
}

func TestScaleFor(t *testing.T) {
	cases := []struct{ sw, sh, mw, mh, want int }{
		{1920, 1080, 2560, 1600, 1},
		{2560, 1440, 1920, 1200, 1},
		{3840, 2160, 2560, 1600, 2}, // 4K a una Tab S: 1920×1080
		{3840, 2160, 3840, 2400, 1}, // «Nítida» pide más
		{3840, 2160, 1920, 1200, 2},
		{7680, 4320, 1280, 800, 6},
		{30000, 20000, 640, 400, 8},
		{1920, 1080, 0, 0, 1},
	}
	for _, c := range cases {
		if got := ScaleFor(c.sw, c.sh, c.mw, c.mh); got != c.want {
			t.Errorf("ScaleFor(%d×%d → %d×%d) = %d; esperaba %d", c.sw, c.sh, c.mw, c.mh, got, c.want)
		}
	}
}

func TestSimulatedChangesOnlyTheBox(t *testing.T) {
	desk := &SimDesktop{}
	src, _ := desk.Open(Rect{X: 100, Y: 50, W: 640, H: 360})
	img := NewImage(640, 360)
	if ok, err := src.Next(img, time.Second); !ok || err != nil {
		t.Fatalf("Next = %v, %v", ok, err)
	}
	for _, p := range [][2]int{{10, 10}, {630, 10}, {10, 350}, {630, 350}, {320, 280}, {5, 275}} {
		if got, want := img.At(p[0], p[1])&0xFFFFFF, SimColorAt(p[0], p[1], 640, 360); got != want {
			t.Fatalf("fondo en %v = %06X; esperaba %06X", p, got, want)
		}
	}
	e := NewEncoder(640, 360, TileSize)
	e.Encode(img, 80, 90, true, time.Now(), 0)
	desk.Draw(100+400, 50+60) // coordenadas del escritorio
	src.Next(img, time.Second)
	if got := img.At(400, 60) & 0xFFFFFF; got != SimDot {
		t.Fatalf("el punto del lápiz no se pintó: %06X", got)
	}
	tiles := e.Encode(img, 80, 90, false, time.Now(), 0)
	if len(tiles) == 0 || len(tiles) > 3 {
		t.Fatalf("el cuadro y el punto deberían cambiar 1 a 3 mosaicos, cambiaron %d", len(tiles))
	}
	for _, tl := range tiles {
		if tl.W*tl.H > 128*128 {
			t.Fatalf("se mandó una zona demasiado grande para un cambio pequeño: %+v", tl)
		}
	}
}

func BenchmarkEncodeFullHD(b *testing.B) {
	img := NewImage(1920, 1080)
	noise(img, 0, 0, 1920, 1080, 3)
	b.ResetTimer()
	for i := 0; i < b.N; i++ {
		e := NewEncoder(1920, 1080, TileSize)
		e.Encode(img, 80, 92, true, time.Now(), 0)
	}
}
