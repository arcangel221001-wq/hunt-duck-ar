package server

import (
	"bytes"
	"encoding/binary"
	"image/jpeg"
	"net"
	"testing"
	"time"

	"dopler/internal/inject"
	"dopler/internal/protocol"
	"dopler/internal/screen"
)

// mirrorHarness es un servidor con la pantalla simulada (como --simular): lo
// que dibuja el lápiz aparece en la imagen.
func mirrorHarness(t *testing.T, extra ...func(*harness, *Options)) *harness {
	return newHarness(t, false, append([]func(*harness, *Options){func(h *harness, o *Options) {
		desk := &screen.SimDesktop{}
		h.sim.OnPen = func(ev inject.PenEvent) {
			if ev.Kind == inject.PenDown || ev.Kind == inject.PenMove {
				desk.Draw(int(ev.X), int(ev.Y))
			}
		}
		o.Screen = desk.Open
	}}, extra...)...)
}

// luma es el brillo de un color (0..255).
func luma(c uint32) int {
	return (299*int(c>>16&0xFF) + 587*int(c>>8&0xFF) + 114*int(c&0xFF)) / 1000
}

// mirror reconstruye en la "tableta" la imagen que manda la PC.
type mirror struct {
	t      *testing.T
	c      *client
	format protocol.ScreenFormat
	img    []uint32 // 0x00RRGGBB
	tiles  int
}

func (m *mirror) at(x, y int) uint32 { return m.img[y*int(m.format.W)+x] }

// frame lee hasta completar un cuadro (los PONG y otros avisos se saltan).
func (m *mirror) frame() protocol.ScreenFrame {
	m.t.Helper()
	for {
		typ, p := m.c.read()
		switch typ {
		case protocol.MsgScreenFormat:
			f, err := protocol.DecodeScreenFormat(p)
			if err != nil {
				m.t.Fatal(err)
			}
			m.format, m.img, m.tiles = f, make([]uint32, int(f.W)*int(f.H)), 0
		case protocol.MsgScreenTile:
			tl, err := protocol.DecodeScreenTile(p)
			if err != nil {
				m.t.Fatal(err)
			}
			if tl.Stream != m.format.Stream {
				m.t.Fatalf("mosaico de otra transmisión")
			}
			m.tiles++
			w := int(m.format.W)
			switch tl.Kind {
			case protocol.TileSolid:
				c := binary.LittleEndian.Uint32(tl.Data) & 0xFFFFFF
				for y := int(tl.Y); y < int(tl.Y+tl.H); y++ {
					for x := int(tl.X); x < int(tl.X+tl.W); x++ {
						m.img[y*w+x] = c
					}
				}
			case protocol.TileJPEG:
				im, err := jpeg.Decode(bytes.NewReader(tl.Data))
				if err != nil {
					m.t.Fatal(err)
				}
				b := im.Bounds()
				for y := 0; y < int(tl.H); y++ {
					for x := 0; x < int(tl.W); x++ {
						r, g, bb, _ := im.At(b.Min.X+x, b.Min.Y+y).RGBA()
						m.img[(int(tl.Y)+y)*w+int(tl.X)+x] = (r>>8)<<16 | (g>>8)<<8 | bb>>8
					}
				}
			}
		case protocol.MsgScreenFrame:
			f, err := protocol.DecodeScreenFrame(p)
			if err != nil {
				m.t.Fatal(err)
			}
			if int(f.Tiles) != m.tiles {
				m.t.Fatalf("el cuadro anuncia %d mosaicos y llegaron %d", f.Tiles, m.tiles)
			}
			m.tiles = 0
			m.c.send(protocol.MsgScreenAck, protocol.EncodeU32(f.Frame))
			return f
		case protocol.MsgScreenStatus:
			st, _ := protocol.DecodeScreenStatus(p)
			if st.Code != protocol.ScreenOK {
				m.t.Fatalf("la PC avisa: %+v", st)
			}
		}
	}
}

func near(a, b uint32, tol int) bool {
	for s := 0; s < 24; s += 8 {
		d := int(a>>s&0xFF) - int(b>>s&0xFF)
		if d < -tol || d > tol {
			return false
		}
	}
	return true
}

func TestScreenMirroring(t *testing.T) {
	h := mirrorHarness(t)
	c := dial(t, h, 1)
	c.sendHello(nil)
	w := c.expectWelcome()
	if w.Flags&protocol.WelcomeScreen == 0 {
		t.Fatalf("la PC debería anunciar que puede enviar su pantalla: %+v", w)
	}
	c.send(protocol.MsgConfig, (&protocol.Config{Monitor: 0, X1: protocol.Full, Y1: protocol.Full}).Encode())
	c.send(protocol.MsgScreenStart, (&protocol.ScreenStart{MaxW: 1280, MaxH: 800, FPS: 60, Quality: 80}).Encode())

	m := &mirror{t: t, c: c}
	f := m.frame()
	if m.format.W != 960 || m.format.H != 540 || m.format.Scale != 2 || m.format.SrcW != 1920 || m.format.SrcH != 1080 ||
		m.format.Method != protocol.MethodSimulated {
		t.Fatalf("formato: %+v", m.format)
	}
	if f.CursorX != 480 || f.CursorY != 135 {
		t.Fatalf("cursor en %d,%d; esperaba 480,135", f.CursorX, f.CursorY)
	}
	for _, p := range [][3]uint32{{20, 20, screen.SimTopLeft}, {940, 20, screen.SimTopRight}, {20, 520, screen.SimBottomLeft}, {940, 520, screen.SimBottomRight}} {
		if got := m.at(int(p[0]), int(p[1])); !near(got, p[2], 16) {
			t.Fatalf("en %d,%d la tableta ve %06X y la PC tiene %06X", p[0], p[1], got, p[2])
		}
	}

	// Lo que dibuja el lápiz aparece en la imagen (centro de la pantalla). Se
	// mira el brillo: el JPEG mezcla el color de un punto tan chico con el
	// del fondo, pero no su oscuridad.
	c.send(protocol.MsgPen, penBatch(t, 0, protocol.PenInRange, protocol.PenInRange|protocol.PenContact, protocol.PenInRange|protocol.PenContact))
	deadline := time.Now().Add(3 * time.Second)
	for luma(m.at(479, 269)) > 70 {
		if time.Now().After(deadline) {
			t.Fatalf("el trazo no apareció en la tableta: %06X", m.at(479, 269))
		}
		m.frame()
	}

	// Al parar ya no llega nada más de la pantalla.
	c.send(protocol.MsgScreenStop, nil)
	c.send(protocol.MsgPing, (&protocol.Ping{Seq: 9}).Encode())
	for {
		typ, p := c.read()
		if typ == protocol.MsgPong {
			if seq, _ := protocol.DecodeU32(p); seq == 9 {
				break
			}
		}
	}
	_ = c.conn.SetReadDeadline(time.Now().Add(300 * time.Millisecond))
	if typ, _, err := protocol.ReadMessage(c.r); err == nil {
		t.Fatalf("después de parar llegó el mensaje 0x%02X", typ)
	} else if ne, ok := err.(net.Error); !ok || !ne.Timeout() {
		t.Fatalf("lectura: %v", err)
	}
	if _, _, _, ok := h.srv.ScreenStats(); ok {
		t.Fatal("la transmisión debería haber terminado")
	}

	// Se puede volver a pedir, y cerrar la conexión a mitad no cuelga nada.
	c.send(protocol.MsgScreenStart, (&protocol.ScreenStart{MaxW: 1920, MaxH: 1080, FPS: 120, Quality: 70}).Encode())
	m.frame()
	if m.format.Scale != 1 || m.format.W != 1920 {
		t.Fatalf("formato: %+v", m.format)
	}
	if frames, _, bytes, ok := h.srv.ScreenStats(); !ok || frames < 1 || bytes == 0 {
		t.Fatalf("estadísticas: %d cuadros, %d bytes, %v", frames, bytes, ok)
	}
	c.conn.Close()
	waitFor(t, func() bool { _, ok := h.srv.Current(); return !ok })
}

func TestScreenFollowsTheChosenMonitor(t *testing.T) {
	h := mirrorHarness(t, func(h *harness, _ *Options) {
		h.sim.Mons = append(h.sim.Mons, inject.Monitor{X: 1920, Y: -200, W: 1280, H: 1024, Name: "Segundo"})
	})
	c := dial(t, h, 1)
	c.sendHello(nil)
	if w := c.expectWelcome(); len(w.Monitors) != 2 {
		t.Fatalf("monitores: %+v", w.Monitors)
	}
	c.send(protocol.MsgScreenStart, (&protocol.ScreenStart{MaxW: 2560, MaxH: 1600, FPS: 60, Quality: 80}).Encode())
	m := &mirror{t: t, c: c}
	m.frame()
	if m.format.SrcX != 0 || m.format.SrcW != 1920 {
		t.Fatalf("debería empezar en el monitor principal: %+v", m.format)
	}
	c.send(protocol.MsgConfig, (&protocol.Config{Monitor: 1, X1: protocol.Full, Y1: protocol.Full}).Encode())
	start := time.Now()
	for m.format.SrcX != 1920 {
		if time.Since(start) > 2*time.Second {
			t.Fatalf("la imagen no cambió de monitor: %+v", m.format)
		}
		m.frame()
	}
	if m.format.SrcY != -200 || m.format.SrcW != 1280 || m.format.SrcH != 1024 {
		t.Fatalf("formato del segundo monitor: %+v", m.format)
	}
	t.Logf("cambio de monitor en %v", time.Since(start))
}

func TestNoScreenWithoutCapture(t *testing.T) {
	h := newHarness(t, false)
	c := dial(t, h, 1)
	c.sendHello(nil)
	if w := c.expectWelcome(); w.Flags&protocol.WelcomeScreen != 0 {
		t.Fatal("sin captura no debe anunciar la pantalla")
	}
	c.send(protocol.MsgScreenStart, (&protocol.ScreenStart{MaxW: 100, MaxH: 100}).Encode())
	c.send(protocol.MsgPing, (&protocol.Ping{Seq: 3}).Encode())
	if typ, _ := c.read(); typ != protocol.MsgPong {
		t.Fatalf("esperaba PONG, llegó 0x%02X", typ)
	}
}
