// Package protocol implementa el protocolo binario Doppel v1 (ver protocolo/PROTOCOLO.md).
package protocol

import (
	"bufio"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"math"
)

const (
	Magic          = "DPPL"
	DiscoveryMagic = "DPPD"
	Version        = 1
	DefaultPort    = 47800
	DiscoveryPort  = 47801
	MaxMessage     = 1 << 20
	MaxString      = 1024
	UDPMagic       = 0xD7
	MaxPenBatch    = 64
	MaxTouches     = 10
	PenSampleSize  = 14
	ContactSize    = 8
	Full           = 65535 // valor normalizado máximo de una coordenada
	AllMonitors    = 0xFF
)

// Mensajes tableta → PC.
const (
	MsgHello  = 0x01
	MsgPair   = 0x03
	MsgPen    = 0x10
	MsgTouch  = 0x11
	MsgKeys   = 0x12
	MsgMouse  = 0x13
	MsgConfig = 0x14
	MsgPing   = 0x20
	MsgBye    = 0x30

	MsgScreenStart = 0x15 // pedir la pantalla de la PC (o cambiar cómo se envía)
	MsgScreenStop  = 0x16
	MsgScreenAck   = 0x17 // la tableta ya mostró un cuadro
)

// Mensajes PC → tableta.
const (
	MsgServerHello = 0x80
	MsgPairNeeded  = 0x82
	MsgPaired      = 0x83
	MsgPairFail    = 0x84
	MsgWelcome     = 0x85
	MsgScreens     = 0x86
	MsgUDPOK       = 0x87
	MsgPong        = 0xA0
	MsgNotice      = 0xA2
	MsgError       = 0xFF

	MsgScreenFormat = 0x88 // tamaño de la imagen que viene (empieza un flujo nuevo)
	MsgScreenTile   = 0x89 // un pedazo de la imagen
	MsgScreenFrame  = 0x8A // fin de un cuadro: mostrarlo
	MsgScreenStatus = 0x8B // la pantalla no se puede enviar (o ya se puede)
)

// Tipos de datagrama UDP.
const (
	UDPPen   = 1
	UDPTouch = 2
	UDPProbe = 3
)

// Banderas de una muestra de lápiz.
const (
	PenInRange  = 0x01
	PenContact  = 0x02
	PenBarrel   = 0x04
	PenBarrel2  = 0x08
	PenEraser   = 0x10
	PenCanceled = 0x20
)

// Banderas de un contacto táctil.
const (
	TouchCanceled = 0x01
)

// Banderas de WELCOME.
const (
	WelcomeLocal          = 0x01
	WelcomeNativePressure = 0x02
	WelcomeTouch          = 0x04
	WelcomeScreen         = 0x08 // la PC puede enviar su pantalla
)

// Pantalla duplicada.
const (
	TileJPEG  = 1 // datos: un JPEG
	TileSolid = 2 // datos: u32 color 0xAARRGGBB

	FrameCursorVisible = 0x01

	ScreenOK          = 0
	ScreenUnsupported = 1 // este sistema no puede enviar su pantalla
	ScreenPaused      = 2 // por ahora no se puede (pantalla bloqueada, protegida...)
	ScreenFailed      = 3

	MethodSimulated = 0
	MethodDXGI      = 1 // Desktop Duplication de Windows
	MethodGDI       = 2
)

// Acciones de KEYS.
const (
	KeysTap        = 0
	KeysDown       = 1
	KeysUp         = 2
	KeysReleaseAll = 3
)

// Tipos de MOUSE.
const (
	MouseMove   = 1
	MouseButton = 2
	MouseScroll = 3
)

// Botones de MOUSE.
const (
	ButtonLeft   = 1
	ButtonRight  = 2
	ButtonMiddle = 3
)

// Códigos de ERROR.
const (
	ErrVersion  = 1
	ErrBusy     = 2
	ErrPairing  = 3
	ErrAuth     = 4
	ErrInternal = 5
)

// Sistemas operativos.
const (
	OSOther   = 0
	OSWindows = 1
	OSLinux   = 2
	OSMac     = 3
)

// Capacidades de HELLO.
const (
	CapStylus = 0x01
	CapUDP    = 0x02
)

var (
	ErrShort    = errors.New("mensaje incompleto")
	ErrTooLarge = errors.New("mensaje demasiado grande")
	ErrBadMagic = errors.New("firma inválida")
)

// ---------------------------------------------------------------------------
// Escritura y lectura de bajo nivel

// Enc acumula bytes en little-endian.
type Enc struct{ B []byte }

func (e *Enc) U8(v uint8)   { e.B = append(e.B, v) }
func (e *Enc) I8(v int8)    { e.B = append(e.B, byte(v)) }
func (e *Enc) U16(v uint16) { e.B = binary.LittleEndian.AppendUint16(e.B, v) }
func (e *Enc) U32(v uint32) { e.B = binary.LittleEndian.AppendUint32(e.B, v) }
func (e *Enc) I32(v int32)  { e.U32(uint32(v)) }
func (e *Enc) F32(v float32) {
	e.U32(math.Float32bits(v))
}
func (e *Enc) Raw(b []byte) { e.B = append(e.B, b...) }
func (e *Enc) Str(s string) {
	if len(s) > MaxString {
		s = truncateUTF8(s, MaxString)
	}
	e.U16(uint16(len(s)))
	e.B = append(e.B, s...)
}

func truncateUTF8(s string, n int) string {
	if len(s) <= n {
		return s
	}
	for n > 0 && (s[n]&0xC0) == 0x80 { // no cortar a la mitad de un carácter
		n--
	}
	return s[:n]
}

// Dec lee bytes en little-endian. El primer error se recuerda y las lecturas
// siguientes devuelven ceros, así el código que decodifica queda lineal.
type Dec struct {
	B   []byte
	Off int
	Err error
}

func (d *Dec) need(n int) bool {
	if d.Err != nil {
		return false
	}
	if d.Off+n > len(d.B) {
		d.Err = ErrShort
		return false
	}
	return true
}

func (d *Dec) U8() uint8 {
	if !d.need(1) {
		return 0
	}
	v := d.B[d.Off]
	d.Off++
	return v
}
func (d *Dec) I8() int8 { return int8(d.U8()) }
func (d *Dec) U16() uint16 {
	if !d.need(2) {
		return 0
	}
	v := binary.LittleEndian.Uint16(d.B[d.Off:])
	d.Off += 2
	return v
}
func (d *Dec) U32() uint32 {
	if !d.need(4) {
		return 0
	}
	v := binary.LittleEndian.Uint32(d.B[d.Off:])
	d.Off += 4
	return v
}
func (d *Dec) I32() int32   { return int32(d.U32()) }
func (d *Dec) F32() float32 { return math.Float32frombits(d.U32()) }
func (d *Dec) Raw(n int) []byte {
	if !d.need(n) {
		return make([]byte, n)
	}
	v := d.B[d.Off : d.Off+n]
	d.Off += n
	return v
}
func (d *Dec) Str() string {
	n := int(d.U16())
	if d.Err == nil && n > MaxString {
		d.Err = fmt.Errorf("cadena demasiado larga (%d)", n)
		return ""
	}
	return string(d.Raw(n))
}

// Remaining indica cuántos bytes quedan sin leer.
func (d *Dec) Remaining() int { return len(d.B) - d.Off }

// ---------------------------------------------------------------------------
// Marcos TCP

// WriteMessage escribe un mensaje completo con un solo Write (importante para
// que el kernel lo envíe en un solo segmento con TCP_NODELAY).
func WriteMessage(w io.Writer, typ byte, payload []byte) error {
	_, err := w.Write(Frame(typ, payload))
	return err
}

// Frame arma un mensaje completo en memoria (útil para acumular varios).
func Frame(typ byte, payload []byte) []byte {
	return AppendFrame(make([]byte, 0, 5+len(payload)), typ, payload)
}

// AppendFrame agrega un mensaje completo (largo, tipo y carga) al final de dst.
func AppendFrame(dst []byte, typ byte, payload []byte) []byte {
	dst = binary.LittleEndian.AppendUint32(dst, uint32(1+len(payload)))
	dst = append(dst, typ)
	return append(dst, payload...)
}

// ReadMessage lee un mensaje. El payload devuelto es un búfer nuevo.
func ReadMessage(r *bufio.Reader) (typ byte, payload []byte, err error) {
	var hdr [5]byte
	if _, err = io.ReadFull(r, hdr[:]); err != nil {
		return 0, nil, err
	}
	n := binary.LittleEndian.Uint32(hdr[:4])
	if n == 0 {
		return 0, nil, ErrShort
	}
	if n > MaxMessage {
		return 0, nil, ErrTooLarge
	}
	payload = make([]byte, n-1)
	if _, err = io.ReadFull(r, payload); err != nil {
		return 0, nil, err
	}
	return hdr[4], payload, nil
}

// ---------------------------------------------------------------------------
// Saludo

type ServerHello struct {
	Version    uint16
	ServerID   [16]byte
	Name       string
	OS         uint8
	AppVersion string
	Nonce      [32]byte
}

func (m *ServerHello) Encode() []byte {
	var e Enc
	e.Raw([]byte(Magic))
	e.U16(m.Version)
	e.Raw(m.ServerID[:])
	e.Str(m.Name)
	e.U8(m.OS)
	e.Str(m.AppVersion)
	e.Raw(m.Nonce[:])
	return e.B
}

func DecodeServerHello(p []byte) (m ServerHello, err error) {
	d := Dec{B: p}
	if string(d.Raw(4)) != Magic && d.Err == nil {
		return m, ErrBadMagic
	}
	m.Version = d.U16()
	copy(m.ServerID[:], d.Raw(16))
	m.Name = d.Str()
	m.OS = d.U8()
	m.AppVersion = d.Str()
	copy(m.Nonce[:], d.Raw(32))
	return m, d.Err
}

type Hello struct {
	Version   uint16
	DeviceID  [16]byte
	Name      string
	WidthPx   uint16
	HeightPx  uint16
	WidthMM   float32
	HeightMM  float32
	RefreshHz float32
	Caps      uint32
	AuthKind  uint8
	HMAC      [32]byte
}

func (m *Hello) Encode() []byte {
	var e Enc
	e.Raw([]byte(Magic))
	e.U16(m.Version)
	e.Raw(m.DeviceID[:])
	e.Str(m.Name)
	e.U16(m.WidthPx)
	e.U16(m.HeightPx)
	e.F32(m.WidthMM)
	e.F32(m.HeightMM)
	e.F32(m.RefreshHz)
	e.U32(m.Caps)
	e.U8(m.AuthKind)
	if m.AuthKind == 1 {
		e.Raw(m.HMAC[:])
	}
	return e.B
}

func DecodeHello(p []byte) (m Hello, err error) {
	d := Dec{B: p}
	if string(d.Raw(4)) != Magic && d.Err == nil {
		return m, ErrBadMagic
	}
	m.Version = d.U16()
	if d.Err == nil && m.Version != Version {
		// Con otra versión el resto del mensaje puede tener otro formato:
		// devolvemos solo la versión para poder responder con un error claro.
		return m, nil
	}
	copy(m.DeviceID[:], d.Raw(16))
	m.Name = d.Str()
	m.WidthPx = d.U16()
	m.HeightPx = d.U16()
	m.WidthMM = d.F32()
	m.HeightMM = d.F32()
	m.RefreshHz = d.F32()
	m.Caps = d.U32()
	m.AuthKind = d.U8()
	if m.AuthKind == 1 {
		copy(m.HMAC[:], d.Raw(32))
	}
	return m, d.Err
}

// ---------------------------------------------------------------------------
// Monitores y bienvenida

type Monitor struct {
	X, Y, W, H int32
	Primary    bool
	Name       string
}

func encodeMonitors(e *Enc, selected uint8, mons []Monitor) {
	e.U8(selected)
	if len(mons) > 255 {
		mons = mons[:255]
	}
	e.U8(uint8(len(mons)))
	for _, m := range mons {
		e.I32(m.X)
		e.I32(m.Y)
		e.I32(m.W)
		e.I32(m.H)
		var f uint8
		if m.Primary {
			f |= 1
		}
		e.U8(f)
		e.Str(m.Name)
	}
}

func decodeMonitors(d *Dec) (selected uint8, mons []Monitor) {
	selected = d.U8()
	n := int(d.U8())
	for i := 0; i < n && d.Err == nil; i++ {
		var m Monitor
		m.X = d.I32()
		m.Y = d.I32()
		m.W = d.I32()
		m.H = d.I32()
		m.Primary = d.U8()&1 != 0
		m.Name = d.Str()
		mons = append(mons, m)
	}
	return
}

type Welcome struct {
	UDPToken [8]byte
	UDPPort  uint16
	Flags    uint8
	Selected uint8
	Monitors []Monitor
}

func (m *Welcome) Encode() []byte {
	var e Enc
	e.Raw(m.UDPToken[:])
	e.U16(m.UDPPort)
	e.U8(m.Flags)
	encodeMonitors(&e, m.Selected, m.Monitors)
	return e.B
}

func DecodeWelcome(p []byte) (m Welcome, err error) {
	d := Dec{B: p}
	copy(m.UDPToken[:], d.Raw(8))
	m.UDPPort = d.U16()
	m.Flags = d.U8()
	m.Selected, m.Monitors = decodeMonitors(&d)
	return m, d.Err
}

type Screens struct {
	Selected uint8
	Monitors []Monitor
}

func (m *Screens) Encode() []byte {
	var e Enc
	encodeMonitors(&e, m.Selected, m.Monitors)
	return e.B
}

func DecodeScreens(p []byte) (m Screens, err error) {
	d := Dec{B: p}
	m.Selected, m.Monitors = decodeMonitors(&d)
	return m, d.Err
}

// ---------------------------------------------------------------------------
// Emparejamiento y avisos

func EncodeStr(s string) []byte {
	var e Enc
	e.Str(s)
	return e.B
}

func DecodeStr(p []byte) (string, error) {
	d := Dec{B: p}
	s := d.Str()
	return s, d.Err
}

func EncodePairFail(attempts uint8, msg string) []byte {
	var e Enc
	e.U8(attempts)
	e.Str(msg)
	return e.B
}

func DecodePairFail(p []byte) (attempts uint8, msg string, err error) {
	d := Dec{B: p}
	attempts = d.U8()
	msg = d.Str()
	return attempts, msg, d.Err
}

func EncodeError(code uint16, msg string) []byte {
	var e Enc
	e.U16(code)
	e.Str(msg)
	return e.B
}

func DecodeError(p []byte) (code uint16, msg string, err error) {
	d := Dec{B: p}
	code = d.U16()
	msg = d.Str()
	return code, msg, d.Err
}

// ---------------------------------------------------------------------------
// Lápiz

type PenSample struct {
	Index    uint32
	TimeUs   uint32
	X, Y     uint16
	Pressure uint16
	TiltX    int8
	TiltY    int8
	Flags    uint8
	Distance uint8
}

func (s PenSample) InRange() bool  { return s.Flags&(PenInRange|PenContact) != 0 }
func (s PenSample) Contact() bool  { return s.Flags&PenContact != 0 }
func (s PenSample) Barrel() bool   { return s.Flags&PenBarrel != 0 }
func (s PenSample) Barrel2() bool  { return s.Flags&PenBarrel2 != 0 }
func (s PenSample) Eraser() bool   { return s.Flags&PenEraser != 0 }
func (s PenSample) Canceled() bool { return s.Flags&PenCanceled != 0 }

// EncodePenBatch codifica muestras con índices consecutivos.
func EncodePenBatch(samples []PenSample) ([]byte, error) {
	if len(samples) == 0 || len(samples) > MaxPenBatch {
		return nil, fmt.Errorf("lote de lápiz con %d muestras", len(samples))
	}
	var e Enc
	e.B = make([]byte, 0, 5+len(samples)*PenSampleSize)
	e.U32(samples[0].Index)
	e.U8(uint8(len(samples)))
	for i, s := range samples {
		if s.Index != samples[0].Index+uint32(i) {
			return nil, errors.New("índices de lápiz no consecutivos")
		}
		e.U32(s.TimeUs)
		e.U16(s.X)
		e.U16(s.Y)
		e.U16(s.Pressure)
		e.I8(s.TiltX)
		e.I8(s.TiltY)
		e.U8(s.Flags)
		e.U8(s.Distance)
	}
	return e.B, nil
}

// DecodePenBatch decodifica un lote en dst (que se reutiliza).
func DecodePenBatch(p []byte, dst []PenSample) ([]PenSample, error) {
	d := Dec{B: p}
	first := d.U32()
	n := int(d.U8())
	if d.Err != nil {
		return dst[:0], d.Err
	}
	if n == 0 || n > MaxPenBatch {
		return dst[:0], fmt.Errorf("lote de lápiz con %d muestras", n)
	}
	if d.Remaining() < n*PenSampleSize {
		return dst[:0], ErrShort
	}
	dst = dst[:0]
	for i := 0; i < n; i++ {
		var s PenSample
		s.Index = first + uint32(i)
		s.TimeUs = d.U32()
		s.X = d.U16()
		s.Y = d.U16()
		s.Pressure = d.U16()
		s.TiltX = d.I8()
		s.TiltY = d.I8()
		s.Flags = d.U8()
		s.Distance = d.U8()
		dst = append(dst, s)
	}
	return dst, d.Err
}

// ---------------------------------------------------------------------------
// Táctil

type TouchContact struct {
	ID    uint8
	Flags uint8
	X, Y  uint16
	Size  uint8 // cuartos de milímetro
}

type TouchFrame struct {
	Index    uint32
	TimeUs   uint32
	Contacts []TouchContact
}

func (f *TouchFrame) Encode() ([]byte, error) {
	if len(f.Contacts) > MaxTouches {
		return nil, fmt.Errorf("cuadro táctil con %d contactos", len(f.Contacts))
	}
	var e Enc
	e.U32(f.Index)
	e.U32(f.TimeUs)
	e.U8(uint8(len(f.Contacts)))
	for _, c := range f.Contacts {
		e.U8(c.ID)
		e.U8(c.Flags)
		e.U16(c.X)
		e.U16(c.Y)
		e.U8(c.Size)
		e.U8(0)
	}
	return e.B, nil
}

func DecodeTouchFrame(p []byte) (f TouchFrame, err error) {
	d := Dec{B: p}
	f.Index = d.U32()
	f.TimeUs = d.U32()
	n := int(d.U8())
	if d.Err != nil {
		return f, d.Err
	}
	if n > MaxTouches {
		return f, fmt.Errorf("cuadro táctil con %d contactos", n)
	}
	if d.Remaining() < n*ContactSize {
		return f, ErrShort
	}
	f.Contacts = make([]TouchContact, n)
	seen := uint16(0)
	for i := range f.Contacts {
		c := &f.Contacts[i]
		c.ID = d.U8()
		c.Flags = d.U8()
		c.X = d.U16()
		c.Y = d.U16()
		c.Size = d.U8()
		d.U8()
		if c.ID >= MaxTouches {
			return f, fmt.Errorf("id de contacto inválido %d", c.ID)
		}
		if seen&(1<<c.ID) != 0 {
			return f, fmt.Errorf("id de contacto repetido %d", c.ID)
		}
		seen |= 1 << c.ID
	}
	return f, d.Err
}

// ---------------------------------------------------------------------------
// Teclas, mouse, configuración, ping

type Keys struct {
	Action uint8
	Chord  string
}

func (m *Keys) Encode() []byte {
	var e Enc
	e.U8(m.Action)
	e.Str(m.Chord)
	return e.B
}

func DecodeKeys(p []byte) (m Keys, err error) {
	d := Dec{B: p}
	m.Action = d.U8()
	m.Chord = d.Str()
	return m, d.Err
}

type Mouse struct {
	Kind   uint8
	Button uint8
	State  uint8
	A, B   float32
}

func (m *Mouse) Encode() []byte {
	var e Enc
	e.U8(m.Kind)
	e.U8(m.Button)
	e.U8(m.State)
	e.U8(0)
	e.F32(m.A)
	e.F32(m.B)
	return e.B
}

func DecodeMouse(p []byte) (m Mouse, err error) {
	d := Dec{B: p}
	m.Kind = d.U8()
	m.Button = d.U8()
	m.State = d.U8()
	d.U8()
	m.A = d.F32()
	m.B = d.F32()
	if d.Err == nil && (isBad(m.A) || isBad(m.B)) {
		return m, errors.New("valor de mouse inválido")
	}
	return m, d.Err
}

func isBad(f float32) bool {
	return math.IsNaN(float64(f)) || math.IsInf(float64(f), 0) || math.Abs(float64(f)) > 1e6
}

type Config struct {
	Monitor        uint8
	X0, Y0, X1, Y1 uint16
}

// DefaultConfig usa todo el monitor principal.
func DefaultConfig() Config { return Config{Monitor: 0, X1: Full, Y1: Full} }

func (m *Config) Encode() []byte {
	var e Enc
	e.U8(m.Monitor)
	e.U8(0)
	e.U16(m.X0)
	e.U16(m.Y0)
	e.U16(m.X1)
	e.U16(m.Y1)
	return e.B
}

func DecodeConfig(p []byte) (m Config, err error) {
	d := Dec{B: p}
	m.Monitor = d.U8()
	d.U8()
	m.X0 = d.U16()
	m.Y0 = d.U16()
	m.X1 = d.U16()
	m.Y1 = d.U16()
	if d.Err == nil && (m.X1 <= m.X0 || m.Y1 <= m.Y0) {
		return m, errors.New("subárea vacía")
	}
	return m, d.Err
}

type Ping struct {
	Seq       uint32
	LastRTTUs uint32
}

func (m *Ping) Encode() []byte {
	var e Enc
	e.U32(m.Seq)
	e.U32(m.LastRTTUs)
	return e.B
}

func DecodePing(p []byte) (m Ping, err error) {
	d := Dec{B: p}
	m.Seq = d.U32()
	m.LastRTTUs = d.U32()
	return m, d.Err
}

func EncodeU32(v uint32) []byte {
	var e Enc
	e.U32(v)
	return e.B
}

func DecodeU32(p []byte) (uint32, error) {
	d := Dec{B: p}
	v := d.U32()
	return v, d.Err
}

// ---------------------------------------------------------------------------
// UDP

func EncodeUDP(kind byte, token [8]byte, payload []byte) []byte {
	b := make([]byte, 0, 10+len(payload))
	b = append(b, UDPMagic, kind)
	b = append(b, token[:]...)
	return append(b, payload...)
}

func DecodeUDP(p []byte) (kind byte, token [8]byte, payload []byte, err error) {
	if len(p) < 10 {
		return 0, token, nil, ErrShort
	}
	if p[0] != UDPMagic {
		return 0, token, nil, ErrBadMagic
	}
	copy(token[:], p[2:10])
	return p[1], token, p[10:], nil
}

// ---------------------------------------------------------------------------
// Descubrimiento

func EncodeDiscoveryQuery() []byte {
	return append([]byte(DiscoveryMagic), 1, 1)
}

func IsDiscoveryQuery(p []byte) bool { return isQuery(p, DiscoveryMagic) }

// OldDiscoveryMagic es la firma de la búsqueda de la app con el nombre
// anterior de Doppel («Dopler»), que no puede usar este protocolo.
const OldDiscoveryMagic = "DPLD"

// IsOldDiscoveryQuery dice si una tableta con la app «Dopler» busca la PC.
func IsOldDiscoveryQuery(p []byte) bool { return isQuery(p, OldDiscoveryMagic) }

func isQuery(p []byte, magic string) bool {
	return len(p) >= 6 && string(p[:4]) == magic && p[4] == 1 && p[5] == 1
}

type Announce struct {
	TCPPort    uint16
	OS         uint8
	ServerID   [16]byte
	Name       string
	AppVersion string
}

func (a *Announce) Encode() []byte {
	var e Enc
	e.Raw([]byte(DiscoveryMagic))
	e.U8(1)
	e.U8(2)
	e.U16(a.TCPPort)
	e.U8(a.OS)
	e.Raw(a.ServerID[:])
	e.Str(a.Name)
	e.Str(a.AppVersion)
	return e.B
}

func DecodeAnnounce(p []byte) (a Announce, err error) {
	d := Dec{B: p}
	if string(d.Raw(4)) != DiscoveryMagic || d.U8() != 1 || d.U8() != 2 {
		if d.Err != nil {
			return a, d.Err
		}
		return a, ErrBadMagic
	}
	a.TCPPort = d.U16()
	a.OS = d.U8()
	copy(a.ServerID[:], d.Raw(16))
	a.Name = d.Str()
	a.AppVersion = d.Str()
	return a, d.Err
}

// ---------------------------------------------------------------------------
// Pantalla duplicada

// ScreenStart pide la pantalla. MaxW×MaxH es el tamaño en píxeles con el que
// la tableta la va a mostrar: la PC no manda una imagen mucho más grande.
type ScreenStart struct {
	MaxW, MaxH uint16
	FPS        uint8 // cuadros por segundo como máximo (0 = los del monitor)
	Quality    uint8 // calidad JPEG 1..100 (0 = la de la PC)
	Flags      uint8
}

func (m *ScreenStart) Encode() []byte {
	var e Enc
	e.U16(m.MaxW)
	e.U16(m.MaxH)
	e.U8(m.FPS)
	e.U8(m.Quality)
	e.U8(m.Flags)
	e.U8(0)
	return e.B
}

func DecodeScreenStart(p []byte) (m ScreenStart, err error) {
	d := Dec{B: p}
	m.MaxW = d.U16()
	m.MaxH = d.U16()
	m.FPS = d.U8()
	m.Quality = d.U8()
	m.Flags = d.U8()
	d.U8()
	if d.Err == nil && (m.MaxW == 0 || m.MaxH == 0 || m.Quality > 100) {
		return m, errors.New("pedido de pantalla inválido")
	}
	return m, d.Err
}

// ScreenFormat anuncia un flujo nuevo: el tamaño de la imagen y qué parte del
// escritorio muestra. Los mosaicos y cuadros de otro flujo se descartan.
type ScreenFormat struct {
	Stream     uint32
	W, H       uint16 // tamaño de la imagen enviada
	Tile       uint16 // lado de la cuadrícula de mosaicos
	Scale      uint8  // la imagen es el escritorio dividido entre Scale
	Method     uint8  // cómo se captura (informativo)
	SrcX, SrcY int32  // zona del escritorio, en píxeles
	SrcW, SrcH int32
}

func (m *ScreenFormat) Encode() []byte {
	var e Enc
	e.U32(m.Stream)
	e.U16(m.W)
	e.U16(m.H)
	e.U16(m.Tile)
	e.U8(m.Scale)
	e.U8(m.Method)
	e.I32(m.SrcX)
	e.I32(m.SrcY)
	e.I32(m.SrcW)
	e.I32(m.SrcH)
	return e.B
}

func DecodeScreenFormat(p []byte) (m ScreenFormat, err error) {
	d := Dec{B: p}
	m.Stream = d.U32()
	m.W = d.U16()
	m.H = d.U16()
	m.Tile = d.U16()
	m.Scale = d.U8()
	m.Method = d.U8()
	m.SrcX = d.I32()
	m.SrcY = d.I32()
	m.SrcW = d.I32()
	m.SrcH = d.I32()
	if d.Err == nil && (m.W == 0 || m.H == 0 || m.Tile == 0 || m.Scale == 0) {
		return m, errors.New("formato de pantalla inválido")
	}
	return m, d.Err
}

// ScreenTile es un rectángulo de la imagen.
type ScreenTile struct {
	Stream, Frame uint32
	X, Y, W, H    uint16
	Kind          uint8
	Data          []byte
}

// ScreenTileHeader es el tamaño de la carga de SCREEN_TILE antes de los datos.
const ScreenTileHeader = 17

func (m *ScreenTile) Encode() []byte {
	return m.appendPayload(make([]byte, 0, ScreenTileHeader+len(m.Data)))
}

// AppendFrame agrega el mensaje SCREEN_TILE completo al final de dst, sin
// copias intermedias de los datos (así se juntan los mosaicos de un cuadro
// en un solo envío).
func (m *ScreenTile) AppendFrame(dst []byte) []byte {
	dst = binary.LittleEndian.AppendUint32(dst, uint32(1+ScreenTileHeader+len(m.Data)))
	dst = append(dst, MsgScreenTile)
	return m.appendPayload(dst)
}

func (m *ScreenTile) appendPayload(dst []byte) []byte {
	e := Enc{B: dst}
	e.U32(m.Stream)
	e.U32(m.Frame)
	e.U16(m.X)
	e.U16(m.Y)
	e.U16(m.W)
	e.U16(m.H)
	e.U8(m.Kind)
	e.Raw(m.Data)
	return e.B
}

func DecodeScreenTile(p []byte) (m ScreenTile, err error) {
	d := Dec{B: p}
	m.Stream = d.U32()
	m.Frame = d.U32()
	m.X = d.U16()
	m.Y = d.U16()
	m.W = d.U16()
	m.H = d.U16()
	m.Kind = d.U8()
	if d.Err != nil {
		return m, d.Err
	}
	m.Data = p[ScreenTileHeader:]
	switch {
	case m.W == 0 || m.H == 0:
		return m, errors.New("mosaico vacío")
	case m.Kind == TileSolid && len(m.Data) != 4:
		return m, errors.New("mosaico de color sólido inválido")
	case m.Kind == TileJPEG && len(m.Data) == 0:
		return m, errors.New("mosaico sin imagen")
	}
	return m, nil
}

// ScreenFrame cierra un cuadro: ya se enviaron sus Tiles mosaicos y la tableta
// puede mostrarlo. Lleva la posición del cursor en píxeles de la imagen.
type ScreenFrame struct {
	Stream, Frame    uint32
	Tiles            uint16
	CursorX, CursorY int32
	Flags            uint8
}

func (m *ScreenFrame) Encode() []byte {
	var e Enc
	e.U32(m.Stream)
	e.U32(m.Frame)
	e.U16(m.Tiles)
	e.I32(m.CursorX)
	e.I32(m.CursorY)
	e.U8(m.Flags)
	e.U8(0)
	return e.B
}

func DecodeScreenFrame(p []byte) (m ScreenFrame, err error) {
	d := Dec{B: p}
	m.Stream = d.U32()
	m.Frame = d.U32()
	m.Tiles = d.U16()
	m.CursorX = d.I32()
	m.CursorY = d.I32()
	m.Flags = d.U8()
	d.U8()
	return m, d.Err
}

// ScreenStatus dice por qué no llega la pantalla (Code distinto de ScreenOK).
type ScreenStatus struct {
	Code    uint8
	Message string
}

func (m *ScreenStatus) Encode() []byte {
	var e Enc
	e.U8(m.Code)
	e.Str(m.Message)
	return e.B
}

func DecodeScreenStatus(p []byte) (m ScreenStatus, err error) {
	d := Dec{B: p}
	m.Code = d.U8()
	m.Message = d.Str()
	return m, d.Err
}
