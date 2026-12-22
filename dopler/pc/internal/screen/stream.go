package screen

import (
	"errors"
	"math"
	"runtime"
	"sync"
	"sync/atomic"
	"time"

	"dopler/internal/protocol"
)

const (
	// maxInFlight: cuadros enviados sin acuse. Con más, la red haría cola y el
	// retraso crecería; con 2 se aprovecha la red sin acumular.
	maxInFlight = 2
	// ackTimeout: si la tableta deja de responder, no esperar para siempre.
	ackTimeout = 2 * time.Second
	// idleWait: cada cuánto se revisa todo aunque no cambie nada (cursor,
	// refinado, cambio de monitor).
	idleWait   = 50 * time.Millisecond
	areaCheck  = 250 * time.Millisecond
	refineTile = 4 // mosaicos refinados por cuadro (solo con la red libre)
	// flushAt: los mensajes de un cuadro se juntan y salen en envíos de hasta
	// este tamaño. Por el cable USB (adb) cada envío pequeño cuesta casi lo
	// mismo que uno grande; por Wi-Fi también ahorra paquetes.
	flushAt = 256 << 10
	// keepBuf: tamaño máximo del búfer que se guarda para el cuadro siguiente.
	keepBuf = 1 << 20

	DefaultQuality = 80
)

// retryAfter: espera antes de reintentar abrir la captura (variable para las
// pruebas).
var retryAfter = time.Second

// streamSeq numera las transmisiones de todo el programa: la tableta descarta
// lo que no sea de la última que anunció.
var streamSeq atomic.Uint32

// Params es lo que pidió la tableta.
type Params struct {
	MaxW, MaxH int
	FPS        int
	Quality    int
}

// Streamer envía la pantalla a una tableta.
type Streamer struct {
	open  Opener
	area  func() Rect
	write func(frames []byte) error
	logf  func(string, ...any)
	buf   []byte // mensajes del cuadro en armado (solo del hilo de envío)

	mu        sync.Mutex
	params    Params
	restart   bool
	areaDirty bool
	running   bool
	stopping  bool

	wake chan struct{}
	acks chan uint32
	stop chan struct{}
	done chan struct{}

	frames, tiles, bytes atomic.Int64
	lastCode             uint8 // solo del hilo de envío
}

// Stats da los cuadros, mosaicos y bytes de imagen enviados hasta ahora.
func (s *Streamer) Stats() (frames, tiles, bytes int64) {
	return s.frames.Load(), s.tiles.Load(), s.bytes.Load()
}

// NewStreamer prepara el envío. area da la zona del escritorio que cubre el
// lápiz; write escribe en la sesión uno o más mensajes ya armados
// (protocol.AppendFrame) y no debe guardar el búfer al volver.
func NewStreamer(open Opener, area func() Rect, write func(frames []byte) error, logf func(string, ...any)) *Streamer {
	if logf == nil {
		logf = func(string, ...any) {}
	}
	return &Streamer{
		open: open, area: area, write: write, logf: logf,
		wake: make(chan struct{}, 1),
		acks: make(chan uint32, 64),
		stop: make(chan struct{}),
		done: make(chan struct{}),
	}
}

// Start empieza a enviar, o cambia los parámetros y reenvía la imagen completa.
func (s *Streamer) Start(p Params) {
	if p.Quality <= 0 || p.Quality > 100 {
		p.Quality = DefaultQuality
	}
	s.mu.Lock()
	s.params = p
	s.restart = true
	start := !s.running && !s.stopping
	s.running = true
	s.mu.Unlock()
	if start {
		go s.run()
	}
	s.poke()
}

// AreaChanged avisa que pudo cambiar la zona (otro monitor): se revisa ya,
// sin esperar a la revisión periódica.
func (s *Streamer) AreaChanged() {
	s.mu.Lock()
	s.areaDirty = true
	s.mu.Unlock()
	s.poke()
}

func (s *Streamer) takeAreaDirty() bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	d := s.areaDirty
	s.areaDirty = false
	return d
}

// Ack registra que la tableta ya mostró el cuadro.
func (s *Streamer) Ack(frame uint32) {
	select {
	case s.acks <- frame:
	default:
	}
}

// Stop deja de enviar y espera a que termine.
func (s *Streamer) Stop() {
	s.mu.Lock()
	if s.stopping {
		s.mu.Unlock()
		return
	}
	s.stopping = true
	running := s.running
	s.mu.Unlock()
	close(s.stop)
	if running {
		<-s.done
	}
}

func (s *Streamer) poke() {
	select {
	case s.wake <- struct{}{}:
	default:
	}
}

func (s *Streamer) stopped() bool {
	select {
	case <-s.stop:
		return true
	default:
		return false
	}
}

// sleep espera d, o menos si hay que parar o algo cambió.
func (s *Streamer) sleep(d time.Duration) {
	t := time.NewTimer(d)
	defer t.Stop()
	select {
	case <-s.stop:
	case <-s.wake:
	case <-t.C:
	}
}

func (s *Streamer) takeRestart() (Params, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	r := s.restart
	s.restart = false
	return s.params, r
}

func (s *Streamer) restartPending() bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.restart
}

var errSend = errors.New("no se pudo enviar")

// send escribe un mensaje suelto.
func (s *Streamer) send(typ byte, payload []byte) error {
	return s.write(protocol.Frame(typ, payload))
}

func (s *Streamer) status(code uint8, msg string) error {
	if code == s.lastCode {
		return nil
	}
	s.lastCode = code
	st := protocol.ScreenStatus{Code: code, Message: msg}
	if err := s.send(protocol.MsgScreenStatus, st.Encode()); err != nil {
		return errSend
	}
	if code != protocol.ScreenOK {
		s.logf("Pantalla: %s", msg)
	}
	return nil
}

func (s *Streamer) run() {
	defer close(s.done)
	// La captura de Windows usa objetos del sistema: mejor siempre el mismo hilo.
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	var frame uint32
	for !s.stopped() {
		rect := s.area()
		if rect.W <= 0 || rect.H <= 0 {
			if s.status(protocol.ScreenFailed, "No se encontró ninguna pantalla en la PC") != nil {
				return
			}
			s.sleep(retryAfter)
			continue
		}
		src, err := s.open(rect)
		if err != nil {
			code := uint8(protocol.ScreenFailed)
			switch {
			case errors.Is(err, ErrUnsupported):
				code = protocol.ScreenUnsupported
			case errors.Is(err, ErrPaused):
				code = protocol.ScreenPaused
			}
			if s.status(code, err.Error()) != nil {
				return
			}
			s.sleep(retryAfter)
			continue
		}
		err = s.session(src, rect, streamSeq.Add(1), &frame)
		src.Close()
		switch {
		case errors.Is(err, errSend):
			return
		case errors.Is(err, ErrPaused):
			if s.status(protocol.ScreenPaused, err.Error()) != nil {
				return
			}
			s.sleep(retryAfter / 2)
		case err != nil && !errors.Is(err, errLost):
			if s.status(protocol.ScreenFailed, "No se pudo capturar la pantalla: "+err.Error()) != nil {
				return
			}
			s.sleep(retryAfter)
		}
	}
}

// ScaleFor elige entre cuánto dividir la zona para no mandar una imagen mucho
// más grande que la tableta (menos datos = menos retraso). Se divide en cuanto
// la imagen es ~1.35 veces la que cabe: un monitor 4K se manda a 1920×1080 a
// una tableta de 2560×1600, salvo que la tableta pida más (calidad «Nítida»).
func ScaleFor(srcW, srcH, maxW, maxH int) int {
	if maxW <= 0 || maxH <= 0 {
		return 1
	}
	r := math.Min(float64(srcW)/float64(maxW), float64(srcH)/float64(maxH))
	return min(max(int(r+0.65), 1), 8)
}

// session envía una zona hasta que cambie la zona, los parámetros o falle.
func (s *Streamer) session(src Source, rect Rect, stream uint32, frame *uint32) error {
	p, _ := s.takeRestart()
	k := ScaleFor(rect.W, rect.H, p.MaxW, p.MaxH)
	w, h := max(rect.W/k, 1), max(rect.H/k, 1)
	raw := NewImage(rect.W, rect.H)
	cur := raw
	if k > 1 {
		cur = NewImage(w, h)
	}
	f := protocol.ScreenFormat{
		Stream: stream, W: uint16(w), H: uint16(h), Tile: TileSize, Scale: uint8(k), Method: src.Method(),
		SrcX: int32(rect.X), SrcY: int32(rect.Y), SrcW: int32(rect.W), SrcH: int32(rect.H),
	}
	if err := s.send(protocol.MsgScreenFormat, f.Encode()); err != nil {
		return errSend
	}
	enc := NewEncoder(w, h, TileSize)
	q := p.Quality
	refineQ := min(q+12, 95)
	var minGap time.Duration
	if p.FPS > 0 {
		minGap = time.Second / time.Duration(p.FPS)
	}
	sent, acked := *frame, *frame
	full, have := true, false
	var lastSend, lastAck, lastArea time.Time
	lastAck = time.Now()
	type cursor struct {
		x, y int32
		vis  bool
	}
	var lastCur cursor
	for {
		if s.stopped() {
			return nil
		}
		if s.restartPending() {
			return errLost // reabrir con los parámetros nuevos (y mandar todo)
		}
		now := time.Now()
		if s.takeAreaDirty() || now.Sub(lastArea) >= areaCheck {
			lastArea = now
			if s.area() != rect {
				return errLost
			}
		}
		// Acuses que llegaron.
	drain:
		for {
			select {
			case a := <-s.acks:
				if a > acked && a <= sent {
					acked, lastAck = a, now
				}
			default:
				break drain
			}
		}
		if sent-acked >= maxInFlight {
			if now.Sub(lastAck) > ackTimeout {
				acked, lastAck = sent, now
				continue
			}
			t := time.NewTimer(idleWait)
			select {
			case a := <-s.acks:
				if a > acked && a <= sent {
					acked, lastAck = a, time.Now()
				}
			case <-s.stop:
			case <-s.wake:
			case <-t.C:
			}
			t.Stop()
			continue
		}
		if minGap > 0 {
			if d := minGap - now.Sub(lastSend); d > 0 {
				s.sleep(d)
				continue
			}
		}
		changed, err := src.Next(raw, idleWait)
		if err != nil {
			return err
		}
		now = time.Now()
		if changed {
			have = true
			if s.lastCode != protocol.ScreenOK {
				if s.status(protocol.ScreenOK, "") != nil {
					return errSend
				}
			}
			if k > 1 {
				downscale(cur, raw, k)
			}
		}
		if !have {
			continue
		}
		budget := 0
		if sent == acked {
			budget = refineTile // solo con la red libre
		}
		var tiles []Tile
		if changed || full || (budget > 0 && enc.Pending(refineQ, now)) {
			tiles = enc.Encode(cur, q, refineQ, full, now, budget)
		}
		full = false
		cx, cy, vis := src.Cursor()
		c := cursor{int32((cx - rect.X) / k), int32((cy - rect.Y) / k), vis}
		if len(tiles) == 0 && c == lastCur {
			continue
		}
		*frame++
		// Todo el cuadro junto: pocos envíos grandes en vez de uno por mosaico.
		buf := s.buf[:0]
		for _, t := range tiles {
			m := protocol.ScreenTile{Stream: stream, Frame: *frame, X: uint16(t.X), Y: uint16(t.Y), W: uint16(t.W), H: uint16(t.H), Kind: t.Kind, Data: t.Data}
			buf = m.AppendFrame(buf)
			if len(buf) >= flushAt {
				if err := s.write(buf); err != nil {
					return errSend
				}
				buf = buf[:0]
			}
			s.bytes.Add(int64(len(t.Data)))
		}
		fm := protocol.ScreenFrame{Stream: stream, Frame: *frame, Tiles: uint16(len(tiles)), CursorX: c.x, CursorY: c.y}
		if c.vis {
			fm.Flags |= protocol.FrameCursorVisible
		}
		buf = protocol.AppendFrame(buf, protocol.MsgScreenFrame, fm.Encode())
		if err := s.write(buf); err != nil {
			return errSend
		}
		if cap(buf) <= keepBuf {
			s.buf = buf[:0]
		} else {
			s.buf = nil
		}
		s.frames.Add(1)
		s.tiles.Add(int64(len(tiles)))
		sent, lastSend, lastCur = *frame, now, c
		if sent-acked == 1 {
			lastAck = now // el reloj del acuse corre desde que hay algo pendiente
		}
	}
}
