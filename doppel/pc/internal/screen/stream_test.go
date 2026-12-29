package screen

import (
	"bufio"
	"bytes"
	"errors"
	"io"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"doppel/internal/protocol"
)

type wireMsg struct {
	typ     byte
	payload []byte
	write   int64 // en qué envío llegó
}

// wire recoge lo que el transmisor manda a la "tableta".
type wire struct {
	ch     chan wireMsg
	fail   atomic.Bool
	writes atomic.Int64 // envíos (cada uno con uno o más mensajes)
}

func newWire() *wire { return &wire{ch: make(chan wireMsg, 1<<14)} }

// write recibe uno o más mensajes completos, como la conexión real.
func (w *wire) write(b []byte) error {
	if w.fail.Load() {
		return errors.New("conexión cerrada")
	}
	n := w.writes.Add(1)
	r := bufio.NewReader(bytes.NewReader(b))
	for {
		typ, p, err := protocol.ReadMessage(r)
		if err == io.EOF {
			return nil
		}
		if err != nil {
			panic("envío con un mensaje a medias: " + err.Error())
		}
		w.ch <- wireMsg{typ, p, n}
	}
}

func (w *wire) next(t *testing.T, within time.Duration) wireMsg {
	t.Helper()
	select {
	case m := <-w.ch:
		return m
	case <-time.After(within):
		t.Fatalf("no llegó ningún mensaje en %v", within)
	}
	return wireMsg{}
}

func (w *wire) quiet(t *testing.T, d time.Duration) {
	t.Helper()
	select {
	case m := <-w.ch:
		t.Fatalf("no debía llegar nada, llegó el tipo 0x%02X", m.typ)
	case <-time.After(d):
	}
}

// receiver reconstruye la imagen como la tableta.
type receiver struct {
	t      *testing.T
	w      *wire
	format protocol.ScreenFormat
	tb     *fakeTablet
	tiles  []Tile
	frames []protocol.ScreenFrame
	status []protocol.ScreenStatus
	// área cubierta por el primer cuadro de cada transmisión
	firstArea int
}

// frame lee mensajes hasta completar un cuadro y lo devuelve.
func (r *receiver) frame(within time.Duration) (protocol.ScreenFrame, []Tile) {
	r.t.Helper()
	deadline := time.Now().Add(within)
	for {
		m := r.w.next(r.t, time.Until(deadline))
		switch m.typ {
		case protocol.MsgScreenFormat:
			f, err := protocol.DecodeScreenFormat(m.payload)
			if err != nil {
				r.t.Fatal(err)
			}
			r.format, r.tb, r.tiles = f, newFakeTablet(int(f.W), int(f.H)), nil
		case protocol.MsgScreenStatus:
			st, err := protocol.DecodeScreenStatus(m.payload)
			if err != nil {
				r.t.Fatal(err)
			}
			r.status = append(r.status, st)
		case protocol.MsgScreenTile:
			tl, err := protocol.DecodeScreenTile(m.payload)
			if err != nil {
				r.t.Fatal(err)
			}
			if r.tb == nil || tl.Stream != r.format.Stream {
				r.t.Fatalf("mosaico de la transmisión %d antes de su formato (actual %d)", tl.Stream, r.format.Stream)
			}
			r.tiles = append(r.tiles, Tile{X: int(tl.X), Y: int(tl.Y), W: int(tl.W), H: int(tl.H), Kind: tl.Kind, Data: tl.Data})
		case protocol.MsgScreenFrame:
			f, err := protocol.DecodeScreenFrame(m.payload)
			if err != nil {
				r.t.Fatal(err)
			}
			if f.Stream != r.format.Stream {
				r.t.Fatalf("cuadro de la transmisión %d, esperaba %d", f.Stream, r.format.Stream)
			}
			if int(f.Tiles) != len(r.tiles) {
				r.t.Fatalf("el cuadro %d anuncia %d mosaicos y llegaron %d", f.Frame, f.Tiles, len(r.tiles))
			}
			tiles := r.tiles
			r.tb.apply(r.t, tiles)
			r.tiles = nil
			r.frames = append(r.frames, f)
			return f, tiles
		default:
			r.t.Fatalf("mensaje inesperado 0x%02X", m.typ)
		}
	}
}

func area(tiles []Tile) int {
	n := 0
	for _, t := range tiles {
		n += t.W * t.H
	}
	return n
}

func TestStreamerSendsTheScreen(t *testing.T) {
	// Sin refinado: aquí se mide que cada cuadro lleve solo lo que cambió. Con
	// 6 mosaicos, un cuadro con refinado (hasta 4 mosaicos enteros) pasa de
	// media pantalla, y llega en cuanto la prueba tarda más que refineAfter
	// (en la CI, con -race). TestStreamerRefinesStillTiles lo prueba aparte.
	old := refineAfter
	refineAfter = time.Hour
	defer func() { refineAfter = old }()
	desk := &SimDesktop{}
	w := newWire()
	st := NewStreamer(desk.Open, func() Rect { return Rect{X: 0, Y: 0, W: 640, H: 360} }, w.write, t.Logf)
	st.Start(Params{MaxW: 1280, MaxH: 800, FPS: 60, Quality: 80})
	defer st.Stop()

	r := &receiver{t: t, w: w}
	f, tiles := r.frame(2 * time.Second)
	if r.format.W != 640 || r.format.H != 360 || r.format.Scale != 1 || r.format.Tile != TileSize ||
		r.format.Method != protocol.MethodSimulated || r.format.SrcW != 640 || r.format.SrcH != 360 {
		t.Fatalf("formato inesperado: %+v", r.format)
	}
	if area(tiles) != 640*360 {
		t.Fatalf("el primer cuadro debe traer la imagen completa: %d de %d píxeles", area(tiles), 640*360)
	}
	if f.Flags&protocol.FrameCursorVisible == 0 || f.CursorX != 320 || f.CursorY != 90 {
		t.Fatalf("cursor inesperado: %+v", f)
	}
	// Formato + 6 mosaicos + fin de cuadro = 8 mensajes en 2 envíos (por el
	// cable USB, adb cobra por envío). Un tercero puede ser el cuadro siguiente.
	if n := w.writes.Load(); n > 3 {
		t.Fatalf("el primer cuadro salió en %d envíos: debe ir junto", n)
	}
	st.Ack(f.Frame)
	desk.Draw(500, 300)
	for i := 0; i < 6; i++ {
		f, tiles = r.frame(2 * time.Second)
		if area(tiles) >= 640*360/2 {
			t.Fatalf("el cuadro %d mandó %d píxeles: solo debe ir lo que cambió", f.Frame, area(tiles))
		}
		st.Ack(f.Frame)
	}
	for _, p := range [][2]int{{10, 10}, {630, 10}, {10, 350}, {630, 350}, {320, 280}} {
		got := r.tb.img.At(p[0], p[1]) & 0xFFFFFF
		if want := SimColorAt(p[0], p[1], 640, 360); colorDist(got, want) > 24 {
			t.Fatalf("en %v la tableta tiene %06X y la PC %06X", p, got, want)
		}
	}
	if got := r.tb.img.At(500, 300) & 0xFFFFFF; colorDist(got, SimDot) > 40 {
		t.Fatalf("no llegó el punto pintado por el lápiz: %06X", got)
	}
	frames, ntiles, bytes := st.Stats()
	if frames < 7 || ntiles < 7 || bytes == 0 {
		t.Fatalf("contadores: %d cuadros, %d mosaicos, %d bytes", frames, ntiles, bytes)
	}
}

// Con la red libre, los mosaicos que se quedan quietos se reenvían enteros con
// más calidad. Aquí son los de la fila de abajo: el cuadro que se mueve va por
// la de arriba.
func TestStreamerRefinesStillTiles(t *testing.T) {
	old := refineAfter
	refineAfter = 50 * time.Millisecond
	defer func() { refineAfter = old }()
	w := newWire()
	st := NewStreamer(OpenSimulated, func() Rect { return Rect{W: 640, H: 360} }, w.write, t.Logf)
	st.Start(Params{MaxW: 1280, MaxH: 800, FPS: 60, Quality: 60})
	defer st.Stop()

	r := &receiver{t: t, w: w}
	f, _ := r.frame(2 * time.Second)
	st.Ack(f.Frame)
	refined := map[int]bool{} // X de los mosaicos de abajo que volvieron
	deadline := time.Now().Add(5 * time.Second)
	for len(refined) < 3 {
		if time.Now().After(deadline) {
			t.Fatalf("no se refinaron los mosaicos quietos de abajo (volvieron %v)", refined)
		}
		f, tiles := r.frame(2 * time.Second)
		for _, tl := range tiles {
			if tl.Y == TileSize && tl.H == 360-TileSize && tl.W == min(TileSize, 640-tl.X) {
				refined[tl.X] = true
			}
		}
		st.Ack(f.Frame)
	}
	for _, p := range [][2]int{{10, 300}, {400, 300}, {630, 350}} {
		got := r.tb.img.At(p[0], p[1]) & 0xFFFFFF
		if want := SimColorAt(p[0], p[1], 640, 360); colorDist(got, want) > 24 {
			t.Fatalf("en %v la tableta tiene %06X y la PC %06X", p, got, want)
		}
	}
}

// noiseSource cambia toda la imagen en cada cuadro (lo peor para la red).
type noiseSource struct{ seed int64 }

func (s *noiseSource) Next(img *Image, timeout time.Duration) (bool, error) {
	time.Sleep(5 * time.Millisecond)
	s.seed++
	noise(img, 0, 0, img.W, img.H, s.seed)
	return true, nil
}
func (s *noiseSource) Cursor() (int, int, bool) { return 0, 0, false }
func (s *noiseSource) Method() uint8            { return protocol.MethodSimulated }
func (s *noiseSource) Close()                   {}

// Un cuadro de varios MB sale en envíos de ~256 KB, cada uno con mensajes
// completos (la «tableta» de prueba falla si recibe uno a medias).
func TestStreamerSplitsBigFramesInWholeMessages(t *testing.T) {
	w := newWire()
	open := func(Rect) (Source, error) { return &noiseSource{}, nil }
	st := NewStreamer(open, func() Rect { return Rect{W: 1280, H: 720} }, w.write, t.Logf)
	st.Start(Params{MaxW: 1280, MaxH: 720, FPS: 60, Quality: 95})
	defer st.Stop()
	// Los mensajes del primer cuadro y en qué envíos llegaron.
	writes := map[int64]bool{}
	size, px := 0, 0
	for {
		m := w.next(t, 5*time.Second)
		switch m.typ {
		case protocol.MsgScreenTile:
			tl, err := protocol.DecodeScreenTile(m.payload)
			if err != nil {
				t.Fatal(err)
			}
			size += len(tl.Data)
			px += int(tl.W) * int(tl.H)
			writes[m.write] = true
			continue
		case protocol.MsgScreenFrame:
			writes[m.write] = true
		default:
			continue
		}
		break
	}
	if px != 1280*720 {
		t.Fatalf("el primer cuadro debe traer la imagen completa: %d píxeles", px)
	}
	if size < 2*flushAt || len(writes) < 2 || len(writes) > size/flushAt+2 {
		t.Fatalf("cuadro de %d bytes en %d envíos", size, len(writes))
	}
}

func colorDist(a, b uint32) int {
	d := 0
	for s := 0; s < 24; s += 8 {
		x := int(a>>s&0xFF) - int(b>>s&0xFF)
		if x < 0 {
			x = -x
		}
		d = max(d, x)
	}
	return d
}

func TestStreamerNeverQueuesMoreThanTwoFrames(t *testing.T) {
	w := newWire()
	st := NewStreamer(OpenSimulated, func() Rect { return Rect{W: 320, H: 200} }, w.write, t.Logf)
	st.Start(Params{MaxW: 320, MaxH: 200, FPS: 120, Quality: 70})
	defer st.Stop()
	r := &receiver{t: t, w: w}
	r.frame(2 * time.Second)
	f2, _ := r.frame(2 * time.Second)
	// Sin acuses de la tableta, no sale nada más (la red no hace cola).
	w.quiet(t, 400*time.Millisecond)
	st.Ack(f2.Frame)
	f3, _ := r.frame(time.Second)
	if f3.Frame != f2.Frame+1 {
		t.Fatalf("esperaba el cuadro %d, llegó %d", f2.Frame+1, f3.Frame)
	}
}

func TestStreamerRestartsWithNewParams(t *testing.T) {
	w := newWire()
	st := NewStreamer(OpenSimulated, func() Rect { return Rect{W: 640, H: 360} }, w.write, t.Logf)
	st.Start(Params{MaxW: 1280, MaxH: 720, FPS: 60})
	defer st.Stop()
	r := &receiver{t: t, w: w}
	f, _ := r.frame(2 * time.Second)
	first := r.format
	st.Ack(f.Frame)

	st.Start(Params{MaxW: 320, MaxH: 180, FPS: 60, Quality: 90})
	var tiles []Tile
	for i := 0; i < 20 && f.Stream == first.Stream; i++ {
		f, tiles = r.frame(2 * time.Second)
		st.Ack(f.Frame)
	}
	if f.Stream <= first.Stream || r.format.Scale != 2 || r.format.W != 320 || r.format.H != 180 {
		t.Fatalf("formato nuevo inesperado: %+v (antes %+v)", r.format, first)
	}
	if r.format.SrcW != 640 || r.format.SrcH != 360 {
		t.Fatalf("la zona del escritorio no cambió y debería seguir siendo 640×360: %+v", r.format)
	}
	// El primer cuadro de la transmisión nueva trae la imagen completa.
	if area(tiles) != 320*180 {
		t.Fatalf("el primer cuadro nuevo trae %d de %d píxeles", area(tiles), 320*180)
	}
	if got := r.tb.img.At(10, 10) & 0xFFFFFF; colorDist(got, SimTopLeft) > 24 {
		t.Fatalf("la imagen nueva no llegó: %06X", got)
	}
}

func TestStreamerFollowsTheMonitor(t *testing.T) {
	var cur atomic.Value
	cur.Store(Rect{W: 640, H: 360})
	w := newWire()
	st := NewStreamer(OpenSimulated, func() Rect { return cur.Load().(Rect) }, w.write, t.Logf)
	st.Start(Params{MaxW: 1280, MaxH: 720})
	defer st.Stop()
	r := &receiver{t: t, w: w}
	f, _ := r.frame(2 * time.Second)
	st.Ack(f.Frame)

	cur.Store(Rect{X: 640, Y: -100, W: 320, H: 240})
	changed := time.Now()
	st.AreaChanged()
	for r.format.SrcX != 640 {
		f, _ = r.frame(time.Second)
		st.Ack(f.Frame)
	}
	if d := time.Since(changed); d > 300*time.Millisecond {
		t.Fatalf("tardó %v en cambiar de monitor", d)
	}
	if r.format.SrcY != -100 || r.format.W != 320 || r.format.H != 240 {
		t.Fatalf("formato inesperado: %+v", r.format)
	}
}

func TestStreamerReportsUnsupported(t *testing.T) {
	old := retryAfter
	retryAfter = 20 * time.Millisecond
	defer func() { retryAfter = old }()
	w := newWire()
	var opens atomic.Int32
	open := func(Rect) (Source, error) { opens.Add(1); return nil, ErrUnsupported }
	st := NewStreamer(open, func() Rect { return Rect{W: 100, H: 100} }, w.write, t.Logf)
	st.Start(Params{MaxW: 100, MaxH: 100})
	m := w.next(t, time.Second)
	if m.typ != protocol.MsgScreenStatus {
		t.Fatalf("esperaba un estado, llegó 0x%02X", m.typ)
	}
	s, _ := protocol.DecodeScreenStatus(m.payload)
	if s.Code != protocol.ScreenUnsupported || s.Message == "" {
		t.Fatalf("estado inesperado: %+v", s)
	}
	// Sigue reintentando, pero el aviso no se repite.
	w.quiet(t, 150*time.Millisecond)
	if opens.Load() < 2 {
		t.Fatalf("debería reintentar: %d intentos", opens.Load())
	}
	done := make(chan struct{})
	go func() { st.Stop(); close(done) }()
	select {
	case <-done:
	case <-time.After(time.Second):
		t.Fatal("Stop no terminó")
	}
}

// pausedSource falla como la pantalla de bloqueo de Windows las primeras veces.
func TestStreamerResumesAfterPause(t *testing.T) {
	old := retryAfter
	retryAfter = 20 * time.Millisecond
	defer func() { retryAfter = old }()
	var mu sync.Mutex
	fails := 2
	open := func(r Rect) (Source, error) {
		mu.Lock()
		defer mu.Unlock()
		if fails > 0 {
			fails--
			return nil, ErrPaused
		}
		return OpenSimulated(r)
	}
	w := newWire()
	st := NewStreamer(open, func() Rect { return Rect{W: 200, H: 100} }, w.write, t.Logf)
	st.Start(Params{MaxW: 200, MaxH: 100})
	defer st.Stop()
	r := &receiver{t: t, w: w}
	r.frame(2 * time.Second)
	if len(r.status) != 2 || r.status[0].Code != protocol.ScreenPaused || r.status[1].Code != protocol.ScreenOK {
		t.Fatalf("estados: %+v; esperaba pausa y luego bien", r.status)
	}
}

func TestStreamerStopsWhenTheConnectionFails(t *testing.T) {
	w := newWire()
	st := NewStreamer(OpenSimulated, func() Rect { return Rect{W: 200, H: 100} }, w.write, t.Logf)
	st.Start(Params{MaxW: 200, MaxH: 100})
	r := &receiver{t: t, w: w}
	r.frame(2 * time.Second)
	w.fail.Store(true)
	select {
	case <-st.done:
	case <-time.After(2 * time.Second):
		t.Fatal("el transmisor siguió vivo con la conexión cerrada")
	}
	st.Stop() // no debe colgarse
	st.Start(Params{MaxW: 200, MaxH: 100})
	st.Stop()
}
