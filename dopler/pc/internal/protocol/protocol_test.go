package protocol

import (
	"bufio"
	"bytes"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"flag"
	"os"
	"path/filepath"
	"reflect"
	"testing"
)

var update = flag.Bool("update", false, "regenera protocolo/vectores.json")

const vectorsPath = "../../../protocolo/vectores.json"

type vector struct {
	Name   string         `json:"name"`
	Kind   string         `json:"kind"`
	Fields map[string]any `json:"fields"`
	Hex    string         `json:"hex"`
}

func seq(start, n int) []byte {
	b := make([]byte, n)
	for i := range b {
		b[i] = byte(start + i)
	}
	return b
}

func arr16(b []byte) (a [16]byte) { copy(a[:], b); return }
func arr32(b []byte) (a [32]byte) { copy(a[:], b); return }
func arr8(b []byte) (a [8]byte)   { copy(a[:], b); return }

// AuthMAC calcula el HMAC de autenticación tal como lo hace la tableta.
func authMAC(token, nonce [32]byte, device [16]byte) [32]byte {
	m := hmac.New(sha256.New, token[:])
	m.Write([]byte("DPLR-AUTH"))
	m.Write(nonce[:])
	m.Write(device[:])
	var out [32]byte
	copy(out[:], m.Sum(nil))
	return out
}

func penSamples() []PenSample {
	return []PenSample{
		{Index: 1000, TimeUs: 4000000000, X: 0, Y: 65535, Pressure: 0, TiltX: -45, TiltY: 30, Flags: PenInRange, Distance: 255},
		{Index: 1001, TimeUs: 4000004166, X: 32768, Y: 16384, Pressure: 12000, TiltX: 12, TiltY: -7, Flags: PenInRange | PenContact | PenBarrel, Distance: 0},
		{Index: 1002, TimeUs: 4000008333, X: 65535, Y: 1, Pressure: 65535, TiltX: 90, TiltY: -90, Flags: PenInRange | PenContact | PenEraser | PenCanceled, Distance: 0},
	}
}

func buildVectors(t *testing.T) []vector {
	t.Helper()
	var vs []vector
	add := func(name, kind string, fields map[string]any, b []byte) {
		vs = append(vs, vector{Name: name, Kind: kind, Fields: fields, Hex: hex.EncodeToString(b)})
	}

	sh := ServerHello{Version: 1, ServerID: arr16(seq(0, 16)), Name: "PC-Estudio ñ", OS: OSWindows, AppVersion: "1.0.0", Nonce: arr32(seq(0x20, 32))}
	add("server_hello", "server_hello", map[string]any{
		"version": 1, "serverId": hex.EncodeToString(sh.ServerID[:]), "name": sh.Name, "os": 1,
		"appVersion": sh.AppVersion, "nonce": hex.EncodeToString(sh.Nonce[:]),
	}, sh.Encode())

	h := Hello{Version: 1, DeviceID: arr16(seq(0xA0, 16)), Name: "Galaxy Tab S9", WidthPx: 2560, HeightPx: 1600,
		WidthMM: 249.0, HeightMM: 155.625, RefreshHz: 120, Caps: CapStylus | CapUDP, AuthKind: 0}
	helloFields := func(m Hello) map[string]any {
		return map[string]any{
			"version": 1, "deviceId": hex.EncodeToString(m.DeviceID[:]), "name": m.Name,
			"widthPx": int(m.WidthPx), "heightPx": int(m.HeightPx), "widthMm": float64(m.WidthMM),
			"heightMm": float64(m.HeightMM), "refreshHz": float64(m.RefreshHz), "caps": int(m.Caps),
			"authKind": int(m.AuthKind),
		}
	}
	add("hello_sin_auth", "hello", helloFields(h), h.Encode())

	token := arr32(bytes.Repeat([]byte{0x55}, 32))
	h2 := h
	h2.AuthKind = 1
	h2.HMAC = authMAC(token, sh.Nonce, h2.DeviceID)
	f := helloFields(h2)
	f["token"] = hex.EncodeToString(token[:])
	f["nonce"] = hex.EncodeToString(sh.Nonce[:])
	f["hmac"] = hex.EncodeToString(h2.HMAC[:])
	add("hello_con_hmac", "hello", f, h2.Encode())

	w := Welcome{UDPToken: arr8(seq(1, 8)), UDPPort: 47800, Flags: WelcomeNativePressure | WelcomeTouch, Selected: 0,
		Monitors: []Monitor{
			{X: 0, Y: 0, W: 1920, H: 1080, Primary: true, Name: "Monitor 1"},
			{X: -2560, Y: -200, W: 2560, H: 1440, Primary: false, Name: "DELL U2720Q"},
		}}
	monFields := func(ms []Monitor) []any {
		var out []any
		for _, m := range ms {
			out = append(out, map[string]any{"x": int(m.X), "y": int(m.Y), "w": int(m.W), "h": int(m.H), "primary": m.Primary, "name": m.Name})
		}
		return out
	}
	add("welcome", "welcome", map[string]any{
		"udpToken": hex.EncodeToString(w.UDPToken[:]), "udpPort": int(w.UDPPort), "flags": int(w.Flags),
		"selected": int(w.Selected), "monitors": monFields(w.Monitors),
	}, w.Encode())

	sc := Screens{Selected: AllMonitors, Monitors: w.Monitors[:1]}
	add("screens", "screens", map[string]any{"selected": 255, "monitors": monFields(sc.Monitors)}, sc.Encode())

	ps := penSamples()
	pb, err := EncodePenBatch(ps)
	if err != nil {
		t.Fatal(err)
	}
	var samples []any
	for _, s := range ps {
		samples = append(samples, map[string]any{
			"index": int(s.Index), "timeUs": int64(s.TimeUs), "x": int(s.X), "y": int(s.Y), "pressure": int(s.Pressure),
			"tiltX": int(s.TiltX), "tiltY": int(s.TiltY), "flags": int(s.Flags), "distance": int(s.Distance),
		})
	}
	add("lote_lapiz", "pen_batch", map[string]any{"samples": samples}, pb)

	tf := TouchFrame{Index: 77, TimeUs: 123456, Contacts: []TouchContact{
		{ID: 0, Flags: 0, X: 100, Y: 200, Size: 40},
		{ID: 3, Flags: TouchCanceled, X: 65535, Y: 0, Size: 255},
	}}
	tb, err := tf.Encode()
	if err != nil {
		t.Fatal(err)
	}
	var contacts []any
	for _, c := range tf.Contacts {
		contacts = append(contacts, map[string]any{"id": int(c.ID), "flags": int(c.Flags), "x": int(c.X), "y": int(c.Y), "size": int(c.Size)})
	}
	add("cuadro_tactil", "touch_frame", map[string]any{"index": 77, "timeUs": 123456, "contacts": contacts}, tb)

	tf0 := TouchFrame{Index: 78, TimeUs: 130000}
	tb0, _ := tf0.Encode()
	add("cuadro_tactil_vacio", "touch_frame", map[string]any{"index": 78, "timeUs": 130000, "contacts": []any{}}, tb0)

	k := Keys{Action: KeysTap, Chord: "mod+shift+z"}
	add("teclas", "keys", map[string]any{"action": 0, "chord": k.Chord}, k.Encode())

	ms := Mouse{Kind: MouseScroll, Button: 0, State: 0, A: 1.5, B: -0.25}
	add("mouse_rueda", "mouse", map[string]any{"kind": 3, "button": 0, "state": 0, "a": 1.5, "b": -0.25}, ms.Encode())

	cfg := Config{Monitor: 1, X0: 0, Y0: 1000, X1: 65535, Y1: 60000}
	add("config", "config", map[string]any{"monitor": 1, "x0": 0, "y0": 1000, "x1": 65535, "y1": 60000}, cfg.Encode())

	pg := Ping{Seq: 42, LastRTTUs: 3500}
	add("ping", "ping", map[string]any{"seq": 42, "lastRttUs": 3500}, pg.Encode())

	add("udp_lapiz", "udp", map[string]any{"udpKind": 1, "token": hex.EncodeToString(w.UDPToken[:]), "payload": hex.EncodeToString(pb)},
		EncodeUDP(UDPPen, w.UDPToken, pb))

	an := Announce{TCPPort: 47800, OS: OSLinux, ServerID: arr16(seq(0x10, 16)), Name: "mi-pc", AppVersion: "1.0.0"}
	add("anuncio", "announce", map[string]any{"tcpPort": 47800, "os": 2, "serverId": hex.EncodeToString(an.ServerID[:]),
		"name": an.Name, "appVersion": an.AppVersion}, an.Encode())

	add("consulta_descubrimiento", "discovery_query", map[string]any{}, EncodeDiscoveryQuery())
	add("pair_fail", "pair_fail", map[string]any{"attempts": 2, "message": "PIN incorrecto"}, EncodePairFail(2, "PIN incorrecto"))
	add("error", "error", map[string]any{"code": 2, "message": "Ocupado"}, EncodeError(ErrBusy, "Ocupado"))
	add("pair", "str", map[string]any{"value": "123456"}, EncodeStr("123456"))
	add("marco_ping", "frame", map[string]any{"type": MsgPing, "payload": hex.EncodeToString(pg.Encode())}, Frame(MsgPing, pg.Encode()))

	ss := ScreenStart{MaxW: 2560, MaxH: 1440, FPS: 120, Quality: 80, Flags: 1}
	add("pantalla_pedir", "screen_start", map[string]any{"maxW": 2560, "maxH": 1440, "fps": 120, "quality": 80, "flags": 1}, ss.Encode())
	add("pantalla_acuse", "screen_ack", map[string]any{"frame": 4000000123}, EncodeU32(4000000123))
	sf := ScreenFormat{Stream: 3, W: 1920, H: 1080, Tile: 256, Scale: 2, Method: MethodDXGI, SrcX: -3840, SrcY: -200, SrcW: 3840, SrcH: 2160}
	add("pantalla_formato", "screen_format", map[string]any{"stream": 3, "w": 1920, "h": 1080, "tile": 256, "scale": 2, "method": 1,
		"srcX": -3840, "srcY": -200, "srcW": 3840, "srcH": 2160}, sf.Encode())
	jt := ScreenTile{Stream: 3, Frame: 9, X: 256, Y: 512, W: 256, H: 64, Kind: TileJPEG, Data: []byte{0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0xFF, 0xD9}}
	add("pantalla_mosaico_jpeg", "screen_tile", map[string]any{"stream": 3, "frame": 9, "x": 256, "y": 512, "w": 256, "h": 64, "kind": 1,
		"data": hex.EncodeToString(jt.Data)}, jt.Encode())
	st := ScreenTile{Stream: 3, Frame: 10, X: 1792, Y: 1024, W: 128, H: 56, Kind: TileSolid, Data: EncodeU32(0xFF336699)}
	add("pantalla_mosaico_solido", "screen_tile", map[string]any{"stream": 3, "frame": 10, "x": 1792, "y": 1024, "w": 128, "h": 56, "kind": 2,
		"data": hex.EncodeToString(st.Data)}, st.Encode())
	fr := ScreenFrame{Stream: 3, Frame: 10, Tiles: 2, CursorX: -5, CursorY: 700, Flags: FrameCursorVisible}
	add("pantalla_cuadro", "screen_frame", map[string]any{"stream": 3, "frame": 10, "tiles": 2, "cursorX": -5, "cursorY": 700, "flags": 1}, fr.Encode())
	sst := ScreenStatus{Code: ScreenPaused, Message: "La pantalla de la PC está bloqueada"}
	add("pantalla_estado", "screen_status", map[string]any{"code": 2, "message": sst.Message}, sst.Encode())
	return vs
}

func TestVectors(t *testing.T) {
	vs := buildVectors(t)
	data, err := json.MarshalIndent(vs, "", "  ")
	if err != nil {
		t.Fatal(err)
	}
	data = append(data, '\n')
	if *update {
		if err := os.WriteFile(vectorsPath, data, 0o644); err != nil {
			t.Fatal(err)
		}
		t.Logf("escrito %s", filepath.Clean(vectorsPath))
		return
	}
	disk, err := os.ReadFile(vectorsPath)
	if err != nil {
		t.Fatalf("no se pudo leer %s (ejecuta go test -run TestVectors -update): %v", vectorsPath, err)
	}
	// Git en Windows puede convertir los finales de línea a CRLF al descargar.
	disk = bytes.ReplaceAll(disk, []byte("\r\n"), []byte("\n"))
	if !bytes.Equal(disk, data) {
		t.Fatalf("protocolo/vectores.json no coincide con la codificación actual; regenera con -update")
	}
}

func TestRoundTrips(t *testing.T) {
	sh := ServerHello{Version: 1, ServerID: arr16(seq(0, 16)), Name: "ñandú", OS: OSMac, AppVersion: "9", Nonce: arr32(seq(5, 32))}
	if got, err := DecodeServerHello(sh.Encode()); err != nil || !reflect.DeepEqual(got, sh) {
		t.Fatalf("server hello: %+v %v", got, err)
	}
	h := Hello{Version: 1, DeviceID: arr16(seq(9, 16)), Name: "tab", WidthPx: 1, HeightPx: 2, WidthMM: 3, HeightMM: 4, RefreshHz: 90, Caps: 1, AuthKind: 1, HMAC: arr32(seq(1, 32))}
	if got, err := DecodeHello(h.Encode()); err != nil || !reflect.DeepEqual(got, h) {
		t.Fatalf("hello: %+v %v", got, err)
	}
	w := Welcome{UDPToken: arr8(seq(1, 8)), UDPPort: 1, Flags: 7, Selected: 2, Monitors: []Monitor{{X: -1, Y: -2, W: 3, H: 4, Primary: true, Name: "x"}}}
	if got, err := DecodeWelcome(w.Encode()); err != nil || !reflect.DeepEqual(got, w) {
		t.Fatalf("welcome: %+v %v", got, err)
	}
	ps := penSamples()
	b, _ := EncodePenBatch(ps)
	got, err := DecodePenBatch(b, nil)
	if err != nil || !reflect.DeepEqual(got, ps) {
		t.Fatalf("pen: %+v %v", got, err)
	}
	tf := TouchFrame{Index: 5, TimeUs: 6, Contacts: []TouchContact{{ID: 9, X: 1, Y: 2, Size: 3}}}
	tb, _ := tf.Encode()
	if g, err := DecodeTouchFrame(tb); err != nil || !reflect.DeepEqual(g, tf) {
		t.Fatalf("touch: %+v %v", g, err)
	}
	an := Announce{TCPPort: 5, OS: 1, ServerID: arr16(seq(3, 16)), Name: "n", AppVersion: "v"}
	if g, err := DecodeAnnounce(an.Encode()); err != nil || !reflect.DeepEqual(g, an) {
		t.Fatalf("announce: %+v %v", g, err)
	}
	ss := ScreenStart{MaxW: 1, MaxH: 2, FPS: 3, Quality: 100, Flags: 5}
	if g, err := DecodeScreenStart(ss.Encode()); err != nil || g != ss {
		t.Fatalf("screen start: %+v %v", g, err)
	}
	sf := ScreenFormat{Stream: 7, W: 1, H: 2, Tile: 64, Scale: 3, Method: MethodGDI, SrcX: -9, SrcY: 8, SrcW: 7, SrcH: 6}
	if g, err := DecodeScreenFormat(sf.Encode()); err != nil || g != sf {
		t.Fatalf("screen format: %+v %v", g, err)
	}
	tl := ScreenTile{Stream: 1, Frame: 2, X: 3, Y: 4, W: 5, H: 6, Kind: TileJPEG, Data: []byte{9, 8, 7}}
	if g, err := DecodeScreenTile(tl.Encode()); err != nil || !reflect.DeepEqual(g, tl) {
		t.Fatalf("screen tile: %+v %v", g, err)
	}
	fr := ScreenFrame{Stream: 1, Frame: 2, Tiles: 3, CursorX: -4, CursorY: 5, Flags: 1}
	if g, err := DecodeScreenFrame(fr.Encode()); err != nil || g != fr {
		t.Fatalf("screen frame: %+v %v", g, err)
	}
	stt := ScreenStatus{Code: ScreenUnsupported, Message: "ñ"}
	if g, err := DecodeScreenStatus(stt.Encode()); err != nil || g != stt {
		t.Fatalf("screen status: %+v %v", g, err)
	}
}

func TestScreenValidation(t *testing.T) {
	bad := [][]byte{
		(&ScreenStart{MaxW: 0, MaxH: 10, Quality: 80}).Encode(),
		(&ScreenStart{MaxW: 10, MaxH: 10, Quality: 101}).Encode(),
	}
	for i, b := range bad {
		if _, err := DecodeScreenStart(b); err == nil {
			t.Errorf("ScreenStart %d debía fallar", i)
		}
	}
	if _, err := DecodeScreenFormat((&ScreenFormat{W: 10, H: 10, Tile: 0, Scale: 1}).Encode()); err == nil {
		t.Error("un formato sin mosaico debía fallar")
	}
	for _, tl := range []ScreenTile{
		{W: 0, H: 4, Kind: TileJPEG, Data: []byte{1}},
		{W: 4, H: 4, Kind: TileSolid, Data: []byte{1, 2, 3}},
		{W: 4, H: 4, Kind: TileJPEG},
	} {
		if _, err := DecodeScreenTile(tl.Encode()); err == nil {
			t.Errorf("mosaico %+v debía fallar", tl)
		}
	}
	if _, err := DecodeScreenTile(make([]byte, ScreenTileHeader-1)); err == nil {
		t.Error("un mosaico cortado debía fallar")
	}
}

func TestFramesOverStream(t *testing.T) {
	var buf bytes.Buffer
	_ = WriteMessage(&buf, MsgPing, []byte{1, 2, 3})
	_ = WriteMessage(&buf, MsgBye, nil)
	r := bufio.NewReader(&buf)
	typ, p, err := ReadMessage(r)
	if err != nil || typ != MsgPing || !bytes.Equal(p, []byte{1, 2, 3}) {
		t.Fatalf("primer mensaje: %x %x %v", typ, p, err)
	}
	typ, p, err = ReadMessage(r)
	if err != nil || typ != MsgBye || len(p) != 0 {
		t.Fatalf("segundo mensaje: %x %x %v", typ, p, err)
	}
}

func TestRejectsMalformed(t *testing.T) {
	// Lotes truncados, vacíos o enormes no deben causar pánico.
	ps := penSamples()
	b, _ := EncodePenBatch(ps)
	for i := 0; i < len(b); i++ {
		if _, err := DecodePenBatch(b[:i], nil); err == nil {
			t.Fatalf("lote truncado a %d bytes aceptado", i)
		}
	}
	if _, err := DecodePenBatch([]byte{0, 0, 0, 0, 200}, nil); err == nil {
		t.Fatal("lote de 200 muestras aceptado")
	}
	if _, err := EncodePenBatch([]PenSample{{Index: 1}, {Index: 3}}); err == nil {
		t.Fatal("índices no consecutivos aceptados")
	}
	dup := TouchFrame{Contacts: []TouchContact{{ID: 1}, {ID: 1}}}
	db, _ := dup.Encode()
	if _, err := DecodeTouchFrame(db); err == nil {
		t.Fatal("ids repetidos aceptados")
	}
	bad := TouchFrame{Contacts: []TouchContact{{ID: 12}}}
	bb, _ := bad.Encode()
	if _, err := DecodeTouchFrame(bb); err == nil {
		t.Fatal("id fuera de rango aceptado")
	}
	var big bytes.Buffer
	big.Write([]byte{0xff, 0xff, 0xff, 0x7f, 1})
	if _, _, err := ReadMessage(bufio.NewReader(&big)); err != ErrTooLarge {
		t.Fatalf("mensaje gigante: %v", err)
	}
	if _, err := DecodeConfig((&Config{X0: 5, X1: 5, Y1: 9}).Encode()); err == nil {
		t.Fatal("subárea vacía aceptada")
	}
	if _, err := DecodeHello([]byte("XXXX")); err == nil {
		t.Fatal("firma inválida aceptada")
	}
	// Versión futura: se devuelve sin error para poder contestar con ErrVersion.
	if m, err := DecodeHello(append([]byte(Magic), 2, 0)); err != nil || m.Version != 2 {
		t.Fatalf("versión futura: %+v %v", m, err)
	}
}

func FuzzDecoders(f *testing.F) {
	pb, _ := EncodePenBatch(penSamples())
	f.Add(pb)
	f.Add((&Welcome{Monitors: []Monitor{{Name: "a"}}}).Encode())
	f.Fuzz(func(t *testing.T, b []byte) {
		_, _ = DecodePenBatch(b, nil)
		_, _ = DecodeTouchFrame(b)
		_, _ = DecodeHello(b)
		_, _ = DecodeServerHello(b)
		_, _ = DecodeWelcome(b)
		_, _ = DecodeAnnounce(b)
		_, _ = DecodeMouse(b)
		_, _ = DecodeConfig(b)
		_, _, _, _ = DecodeUDP(b)
	})
}

// Los mosaicos se agregan al búfer del cuadro tal como los arma Frame.
func TestAppendFrame(t *testing.T) {
	m := ScreenTile{Stream: 7, Frame: 9, X: 256, Y: 512, W: 64, H: 32, Kind: TileJPEG, Data: []byte{1, 2, 3, 4, 5}}
	buf := AppendFrame([]byte("antes"), MsgScreenStop, nil)
	buf = m.AppendFrame(buf)
	want := append(append([]byte("antes"), Frame(MsgScreenStop, nil)...), Frame(MsgScreenTile, m.Encode())...)
	if !bytes.Equal(buf, want) {
		t.Fatalf("AppendFrame:\n%x\n%x", buf, want)
	}
}
