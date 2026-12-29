package server

import (
	"bufio"
	"fmt"
	"net"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"doppel/internal/config"
	"doppel/internal/inject"
	"doppel/internal/keys"
	"doppel/internal/protocol"
)

type harness struct {
	srv  *Server
	sim  *inject.Sim
	eng  *inject.Engine
	cfg  *config.Config
	mu   sync.Mutex
	pins []string
	logs []string
}

func (h *harness) logText() string {
	h.mu.Lock()
	defer h.mu.Unlock()
	return strings.Join(h.logs, "\n")
}

func newHarness(t *testing.T, remote bool, extra ...func(*harness, *Options)) *harness {
	t.Helper()
	h := &harness{sim: inject.NewSim(nil)}
	opts := Options{
		Port: -1, Name: "PC de prueba", AppVersion: "test",
		Logf: func(f string, a ...any) {
			h.mu.Lock()
			h.logs = append(h.logs, fmt.Sprintf(f, a...))
			h.mu.Unlock()
		},
		OnPIN: func(pin, dev string) {
			h.mu.Lock()
			h.pins = append(h.pins, pin)
			h.mu.Unlock()
		},
	}
	for _, f := range extra {
		f(h, &opts) // antes de arrancar: puede cambiar los monitores simulados
	}
	h.eng = inject.NewEngine(func() (inject.Platform, error) { return h.sim, nil })
	if err := h.eng.Start(); err != nil {
		t.Fatal(err)
	}
	cfg, err := config.Load(filepath.Join(t.TempDir(), "config.json"))
	if err != nil {
		t.Fatal(err)
	}
	h.cfg = cfg
	opts.Config, opts.Engine = cfg, h.eng
	h.srv = New(opts)
	h.srv.opts.Port = 0
	h.srv.remoteLoopback = remote
	if err := h.srv.Start(0); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		h.srv.Close()
		h.eng.Stop()
	})
	return h
}

func (h *harness) pinCount() int {
	h.mu.Lock()
	defer h.mu.Unlock()
	return len(h.pins)
}

func (h *harness) lastPIN() string {
	h.mu.Lock()
	defer h.mu.Unlock()
	if len(h.pins) == 0 {
		return ""
	}
	return h.pins[len(h.pins)-1]
}

type client struct {
	t     *testing.T
	conn  net.Conn
	r     *bufio.Reader
	hello protocol.ServerHello
	dev   [16]byte
}

func dial(t *testing.T, h *harness, dev byte) *client {
	t.Helper()
	conn, err := net.Dial("tcp", net.JoinHostPort("127.0.0.1", itoa(h.srv.Port())))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { conn.Close() })
	c := &client{t: t, conn: conn, r: bufio.NewReader(conn)}
	for i := range c.dev {
		c.dev[i] = dev
	}
	typ, p := c.read()
	if typ != protocol.MsgServerHello {
		t.Fatalf("esperaba SERVER_HELLO, llegó %#x", typ)
	}
	if c.hello, err = protocol.DecodeServerHello(p); err != nil {
		t.Fatal(err)
	}
	if c.hello.ServerID != h.cfg.ID() || c.hello.Name != "PC de prueba" {
		t.Fatalf("server hello: %+v", c.hello)
	}
	return c
}

func itoa(n int) string { return strconv.Itoa(n) }

func (c *client) read() (byte, []byte) {
	c.t.Helper()
	_ = c.conn.SetReadDeadline(time.Now().Add(3 * time.Second))
	typ, p, err := protocol.ReadMessage(c.r)
	if err != nil {
		c.t.Fatalf("lectura: %v", err)
	}
	return typ, p
}

func (c *client) send(typ byte, p []byte) {
	c.t.Helper()
	if err := protocol.WriteMessage(c.conn, typ, p); err != nil {
		c.t.Fatal(err)
	}
}

func (c *client) sendHello(token *[32]byte) {
	h := protocol.Hello{Version: 1, DeviceID: c.dev, Name: "Tab\x07 de prueba", WidthPx: 2560, HeightPx: 1600,
		WidthMM: 250, HeightMM: 156, RefreshHz: 120, Caps: protocol.CapStylus | protocol.CapUDP}
	if token != nil {
		h.AuthKind = 1
		h.HMAC = AuthMAC(*token, c.hello.Nonce, c.dev)
	}
	c.send(protocol.MsgHello, h.Encode())
}

func (c *client) expectWelcome() protocol.Welcome {
	c.t.Helper()
	typ, p := c.read()
	if typ != protocol.MsgWelcome {
		c.t.Fatalf("esperaba WELCOME, llegó %#x %q", typ, p)
	}
	w, err := protocol.DecodeWelcome(p)
	if err != nil {
		c.t.Fatal(err)
	}
	return w
}

func waitFor(t *testing.T, cond func() bool) {
	t.Helper()
	deadline := time.Now().Add(3 * time.Second)
	for time.Now().Before(deadline) {
		if cond() {
			return
		}
		time.Sleep(5 * time.Millisecond)
	}
	t.Fatal("tiempo agotado esperando la condición")
}

func penBatch(t *testing.T, first uint32, flags ...uint8) []byte {
	var ss []protocol.PenSample
	for i, f := range flags {
		ss = append(ss, protocol.PenSample{Index: first + uint32(i), X: 32768, Y: 32768, Pressure: 32768, Flags: f})
	}
	b, err := protocol.EncodePenBatch(ss)
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func TestLocalUSBSessionNeedsNoPIN(t *testing.T) {
	h := newHarness(t, false)
	c := dial(t, h, 1)
	c.sendHello(nil)
	w := c.expectWelcome()
	if w.Flags&protocol.WelcomeLocal == 0 || w.UDPPort != 0 {
		t.Fatalf("una conexión USB no usa UDP: %+v", w)
	}
	if len(w.Monitors) != 1 || w.Monitors[0].W != 1920 || !w.Monitors[0].Primary {
		t.Fatalf("monitores: %+v", w.Monitors)
	}
	c.send(protocol.MsgPen, penBatch(t, 0, protocol.PenInRange, protocol.PenInRange|protocol.PenContact, protocol.PenInRange))
	c.send(protocol.MsgKeys, (&protocol.Keys{Action: protocol.KeysTap, Chord: "mod+z"}).Encode())
	c.send(protocol.MsgPing, (&protocol.Ping{Seq: 7, LastRTTUs: 1500}).Encode())
	typ, p := c.read()
	if seq, _ := protocol.DecodeU32(p); typ != protocol.MsgPong || seq != 7 {
		t.Fatalf("pong: %#x %d", typ, seq)
	}
	h.eng.Sync()
	got := strings.Join(h.sim.Take(), "\n")
	mod := "Ctrl"
	if inject.KeyTarget() == keys.TargetMac {
		mod = "Cmd"
	}
	for _, want := range []string{"lápiz entra 960,540", "lápiz baja 960,540 p=0.50", "lápiz sube 960,540", "↓" + mod + " ↓Z ↑Z ↑" + mod} {
		if !strings.Contains(got, want) {
			t.Fatalf("falta %q en:\n%s", want, got)
		}
	}
	if h.srv.RTTMicros.Load() != 1500 {
		t.Fatalf("rtt = %d", h.srv.RTTMicros.Load())
	}
	if h.pinCount() != 0 {
		t.Fatal("no debió pedir PIN por USB")
	}
	// Al cerrar la conexión se suelta todo (aquí el lápiz quedó en rango).
	c.send(protocol.MsgPen, penBatch(t, 3, protocol.PenInRange|protocol.PenContact))
	h.eng.Sync()
	h.sim.Take()
	c.conn.Close()
	waitFor(t, func() bool {
		ev := strings.Join(h.sim.Take(), "\n")
		return strings.Contains(ev, "lápiz sube 960,540 cancelado")
	})
}

func TestPairingThenHMACAndUDP(t *testing.T) {
	h := newHarness(t, true)
	c := dial(t, h, 2)
	c.sendHello(nil)
	typ, p := c.read()
	if typ != protocol.MsgPairNeeded || p[0] != PairAttempts {
		t.Fatalf("esperaba PAIR_NEEDED: %#x %v", typ, p)
	}
	pin := h.lastPIN()
	if len(pin) != 6 {
		t.Fatalf("PIN mostrado: %q", pin)
	}
	wrong := "000000"
	if pin == wrong {
		wrong = "111111"
	}
	c.send(protocol.MsgPair, protocol.EncodeStr(wrong))
	typ, p = c.read()
	if att, _, _ := protocol.DecodePairFail(p); typ != protocol.MsgPairFail || att != PairAttempts-1 {
		t.Fatalf("PIN incorrecto: %#x %d", typ, att)
	}
	c.send(protocol.MsgPair, protocol.EncodeStr(" "+pin+" "))
	typ, p = c.read()
	if typ != protocol.MsgPaired || len(p) != 32 {
		t.Fatalf("esperaba PAIRED: %#x", typ)
	}
	var token [32]byte
	copy(token[:], p)
	w := c.expectWelcome()
	if w.UDPPort == 0 || w.Flags&protocol.WelcomeLocal != 0 {
		t.Fatalf("una conexión de red debe ofrecer UDP: %+v\nregistro del servidor:\n%s", w, h.logText())
	}
	if devs := h.cfg.List(); len(devs) != 1 || devs[0].Name != "Tab de prueba" {
		t.Fatalf("tabletas guardadas: %+v", devs)
	}

	// Lápiz por UDP con el token correcto (y uno falso que debe ignorarse).
	u, err := net.Dial("udp", net.JoinHostPort("127.0.0.1", itoa(int(w.UDPPort))))
	if err != nil {
		t.Fatal(err)
	}
	defer u.Close()
	var bad [8]byte
	_, _ = u.Write(protocol.EncodeUDP(protocol.UDPPen, bad, penBatch(t, 50, protocol.PenInRange)))
	_, _ = u.Write(protocol.EncodeUDP(protocol.UDPPen, w.UDPToken, penBatch(t, 100, protocol.PenInRange)))
	waitFor(t, func() bool { return h.srv.UDPPackets.Load() == 1 })
	if typ, _ := c.read(); typ != protocol.MsgUDPOK {
		t.Fatalf("esperaba UDP_OK, llegó %#x", typ)
	}
	h.eng.Sync()
	if got := h.sim.Take(); len(got) != 2 || got[0] != "lápiz entra 960,540" {
		t.Fatalf("UDP: %v", got)
	}
	tf := protocol.TouchFrame{Index: 1, Contacts: []protocol.TouchContact{{ID: 0, X: 0, Y: 0}}}
	tb, _ := tf.Encode()
	_, _ = u.Write(protocol.EncodeUDP(protocol.UDPTouch, w.UDPToken, tb))
	waitFor(t, func() bool { return h.srv.UDPPackets.Load() == 2 })
	h.eng.Sync()
	if got := h.sim.Take(); len(got) != 1 || got[0] != "táctil 0:baja@0,0" {
		t.Fatalf("táctil UDP: %v", got)
	}
	c.send(protocol.MsgBye, nil)
	c.conn.Close()

	// Segunda conexión: entra con HMAC, sin PIN.
	c2 := dial(t, h, 2)
	c2.sendHello(&token)
	c2.expectWelcome()
	nPins := h.pinCount()

	// Un HMAC falso cae en emparejamiento.
	c3 := dial(t, h, 2)
	fake := token
	fake[0] ^= 1
	c3.sendHello(&fake)
	if typ, _ := c3.read(); typ != protocol.MsgPairNeeded {
		t.Fatalf("HMAC falso aceptado: %#x", typ)
	}
	if h.pinCount() != nPins+1 {
		t.Fatal("debió mostrar un PIN para el HMAC falso")
	}
}

func TestPairingRunsOutOfAttempts(t *testing.T) {
	h := newHarness(t, true)
	c := dial(t, h, 3)
	c.sendHello(nil)
	c.read()
	for i := PairAttempts - 1; i >= 0; i-- {
		c.send(protocol.MsgPair, protocol.EncodeStr("abc"))
		typ, p := c.read()
		att, _, _ := protocol.DecodePairFail(p)
		if typ != protocol.MsgPairFail || int(att) != i {
			t.Fatalf("intento: %#x %d", typ, att)
		}
	}
	_ = c.conn.SetReadDeadline(time.Now().Add(2 * time.Second))
	if _, _, err := protocol.ReadMessage(c.r); err == nil {
		t.Fatal("la conexión debió cerrarse")
	}
}

func TestTakeoverAndVersionMismatch(t *testing.T) {
	h := newHarness(t, false)
	a := dial(t, h, 4)
	a.sendHello(nil)
	a.expectWelcome()
	a.send(protocol.MsgKeys, (&protocol.Keys{Action: protocol.KeysDown, Chord: "shift"}).Encode())
	h.eng.Sync()
	waitFor(t, func() bool { return len(h.sim.Snapshot()) > 0 })
	h.sim.Take()

	b := dial(t, h, 5)
	b.sendHello(nil)
	b.expectWelcome()
	typ, p := a.read()
	if msg, _ := protocol.DecodeStr(p); typ != protocol.MsgNotice || !strings.Contains(msg, "tomó el control") {
		t.Fatalf("aviso a la sesión anterior: %#x %q", typ, msg)
	}
	waitFor(t, func() bool { return strings.Contains(strings.Join(h.sim.Snapshot(), "|"), "↑Shift") })

	old := dial(t, h, 6)
	old.send(protocol.MsgHello, append([]byte(protocol.Magic), 9, 0))
	typ, p = old.read()
	code, msg, _ := protocol.DecodeError(p)
	if typ != protocol.MsgError || code != protocol.ErrVersion || !strings.Contains(msg, "actualiza") {
		t.Fatalf("versión: %#x %d %q", typ, code, msg)
	}
}

func TestDiscovery(t *testing.T) {
	h := newHarness(t, false)
	u, err := net.Dial("udp", net.JoinHostPort("127.0.0.1", itoa(h.srv.DiscoveryPort())))
	if err != nil {
		t.Fatal(err)
	}
	defer u.Close()
	_, _ = u.Write(protocol.EncodeDiscoveryQuery())
	_ = u.SetReadDeadline(time.Now().Add(2 * time.Second))
	buf := make([]byte, 512)
	n, err := u.Read(buf)
	if err != nil {
		t.Fatal(err)
	}
	a, err := protocol.DecodeAnnounce(buf[:n])
	if err != nil || int(a.TCPPort) != h.srv.Port() || a.Name != "PC de prueba" || a.ServerID != h.cfg.ID() {
		t.Fatalf("anuncio: %+v %v", a, err)
	}
}

// Una tableta con la app vieja («Dopler») busca la PC: no se le responde (no
// podría conectarse), pero se avisa una sola vez qué instalar.
func TestDiscoveryFromOldApp(t *testing.T) {
	h := newHarness(t, false)
	u, err := net.Dial("udp", net.JoinHostPort("127.0.0.1", itoa(h.srv.DiscoveryPort())))
	if err != nil {
		t.Fatal(err)
	}
	defer u.Close()
	for i := 0; i < 3; i++ {
		_, _ = u.Write([]byte{'D', 'P', 'L', 'D', 1, 1})
	}
	_ = u.SetReadDeadline(time.Now().Add(500 * time.Millisecond))
	if n, err := u.Read(make([]byte, 512)); err == nil {
		t.Fatalf("se le respondió a la app vieja (%d bytes)", n)
	}
	want := "la tableta 127.0.0.1 busca esta PC con la app vieja «Dopler». Instala Doppel desde Google Play"
	if got := strings.Count(h.logText(), want); got != 1 {
		t.Fatalf("avisos: %d\n%s", got, h.logText())
	}
}

func TestParseADBDevices(t *testing.T) {
	out := "* daemon started successfully\nList of devices attached\n" +
		"R52T30ABCDE    device usb:1-1 product:gts9wifi model:SM_X710 device:gts9wifi transport_id:1\n" +
		"emulator-5554  unauthorized usb:2-1 transport_id:2\n\n"
	ds := ParseDevices(out)
	if len(ds) != 2 || ds[0].Serial != "R52T30ABCDE" || ds[0].State != "device" || ds[0].Model != "SM X710" || ds[1].State != "unauthorized" {
		t.Fatalf("adb devices: %+v", ds)
	}
}

// Si el puerto UDP con el número del TCP está ocupado (o Windows lo tiene
// reservado), la ruta rápida usa otro puerto y el WELCOME lo anuncia.
func TestUDPFallsBackWhenPortTaken(t *testing.T) {
	for attempt := 0; attempt < 5; attempt++ {
		busy, err := net.ListenUDP("udp", &net.UDPAddr{})
		if err != nil {
			t.Fatal(err)
		}
		port := busy.LocalAddr().(*net.UDPAddr).Port
		var mu sync.Mutex
		var logs []string
		srv := New(Options{Port: port, Name: "PC", AppVersion: "test", Logf: func(f string, a ...any) {
			mu.Lock()
			logs = append(logs, fmt.Sprintf(f, a...))
			mu.Unlock()
		}})
		if err := srv.Start(-1); err != nil {
			busy.Close() // el TCP con ese número también estaba ocupado: se prueba otro
			continue
		}
		got := srv.UDPPort()
		srv.Close()
		busy.Close()
		mu.Lock()
		defer mu.Unlock()
		if got == 0 || got == port {
			t.Fatalf("con el UDP %d ocupado la ruta rápida quedó en %d\n%s", port, got, strings.Join(logs, "\n"))
		}
		if len(logs) != 1 || !strings.Contains(logs[0], fmt.Sprintf("usará el %d", got)) {
			t.Fatalf("aviso esperado sobre el puerto %d: %q", got, logs)
		}
		return
	}
	t.Skip("no se encontró un puerto TCP libre para la prueba")
}
