// Package server atiende a la tableta: sesión TCP, ruta rápida UDP,
// descubrimiento en la red y emparejamiento con PIN.
package server

import (
	"bufio"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"errors"
	"fmt"
	"io"
	"math/big"
	"net"
	"runtime"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"doppel/internal/config"
	"doppel/internal/inject"
	"doppel/internal/protocol"
	"doppel/internal/screen"
)

// Tiempos de la sesión.
const (
	HelloTimeout   = 10 * time.Second
	PairTimeout    = 3 * time.Minute
	IdleTimeout    = 6 * time.Second
	WriteTimeout   = 3 * time.Second
	PINLifetime    = 5 * time.Minute
	PairAttempts   = 3
	maxFailsMinute = 10
)

// SessionInfo describe una tableta conectada.
type SessionInfo struct {
	ID        uint64
	Device    string
	Addr      string
	Local     bool // por USB (adb reverse)
	UDP       bool
	RefreshHz float32
	Stylus    bool
	WidthMM   float32
	HeightMM  float32
}

// Options configura el servidor.
type Options struct {
	Port       int
	Name       string
	AppVersion string
	DisableUDP bool
	Config     *config.Config
	Engine     *inject.Engine
	// Screen abre la captura de pantalla para mostrarla en la tableta (nil si
	// esta PC no puede).
	Screen screen.Opener

	Logf           func(format string, args ...any)
	OnPIN          func(pin, device string)
	OnConnected    func(SessionInfo)
	OnDisconnected func(SessionInfo, string)
}

// Server es el servidor de Doppel.
type Server struct {
	opts Options
	ln   net.Listener
	udp  *net.UDPConn
	disc *net.UDPConn

	cur    atomic.Pointer[session]
	nextID atomic.Uint64
	pair   pairing
	closed chan struct{}
	once   sync.Once
	wg     sync.WaitGroup

	UDPPackets atomic.Uint64
	RTTMicros  atomic.Uint32

	// remoteLoopback hace que las pruebas traten 127.0.0.1 como red (para
	// ejercitar el PIN, el HMAC y el UDP sin otra máquina).
	remoteLoopback bool
}

type session struct {
	id       uint64
	conn     net.Conn
	wmu      sync.Mutex
	remoteIP net.IP
	udpToken [8]byte
	udpOK    atomic.Bool // ya se avisó a la tableta que su UDP llega
	info     SessionInfo
	once     sync.Once
	screen   atomic.Pointer[screen.Streamer]
}

// New crea el servidor (todavía sin escuchar).
func New(opts Options) *Server {
	if opts.Port == 0 {
		opts.Port = protocol.DefaultPort
	}
	if opts.Logf == nil {
		opts.Logf = func(string, ...any) {}
	}
	return &Server{opts: opts, closed: make(chan struct{})}
}

// Port devuelve el puerto TCP real (útil cuando se pidió el 0 en pruebas).
func (s *Server) Port() int { return s.ln.Addr().(*net.TCPAddr).Port }

// UDPPort devuelve el puerto UDP real (0 si está desactivado).
func (s *Server) UDPPort() int {
	if s.udp == nil {
		return 0
	}
	return s.udp.LocalAddr().(*net.UDPAddr).Port
}

// DiscoveryPort devuelve el puerto real de descubrimiento (0 si no hay).
func (s *Server) DiscoveryPort() int {
	if s.disc == nil {
		return 0
	}
	return s.disc.LocalAddr().(*net.UDPAddr).Port
}

// Start abre los puertos. El descubrimiento es opcional: si su puerto está
// ocupado se avisa y se sigue.
func (s *Server) Start(discoveryPort int) error {
	ln, err := net.Listen("tcp", fmt.Sprintf(":%d", s.opts.Port))
	if err != nil {
		return fmt.Errorf("no se pudo abrir el puerto TCP %d (¿ya está abierto Doppel, o el programa viejo «Dopler»?): %w", s.opts.Port, err)
	}
	s.ln = ln
	if !s.opts.DisableUDP {
		// La ruta rápida usa el mismo número que el TCP. Si ese puerto UDP está
		// ocupado o reservado (Windows reserva rangos enteros), se usa otro libre:
		// la tableta toma el puerto UDP del WELCOME.
		port := s.Port()
		u, err := net.ListenUDP("udp", &net.UDPAddr{Port: port})
		if err != nil {
			if u, err = net.ListenUDP("udp", &net.UDPAddr{}); err == nil {
				s.opts.Logf("Aviso: el puerto UDP %d no está disponible; la ruta rápida usará el %d",
					port, u.LocalAddr().(*net.UDPAddr).Port)
			}
		}
		if err == nil {
			_ = u.SetReadBuffer(1 << 20)
			s.udp = u
		} else {
			s.opts.Logf("Aviso: sin ruta UDP (%v); todo irá por TCP", err)
		}
	}
	if discoveryPort >= 0 {
		if d, err := net.ListenUDP("udp", &net.UDPAddr{Port: discoveryPort}); err == nil {
			s.disc = d
		} else {
			s.opts.Logf("Aviso: la tableta no podrá encontrar esta PC sola (%v); escribe la IP a mano", err)
		}
	}
	if s.opts.Engine != nil {
		s.opts.Engine.OnMonitorsChanged = s.monitorsChanged
	}
	s.wg.Add(1)
	go s.acceptLoop()
	if s.udp != nil {
		s.wg.Add(1)
		go s.udpLoop()
	}
	if s.disc != nil {
		s.wg.Add(1)
		go s.discoveryLoop()
	}
	return nil
}

// Close cierra todo y suelta la entrada.
func (s *Server) Close() {
	s.once.Do(func() {
		close(s.closed)
		s.ln.Close()
		if s.udp != nil {
			s.udp.Close()
		}
		if s.disc != nil {
			s.disc.Close()
		}
		if cur := s.cur.Load(); cur != nil {
			cur.close()
		}
	})
	s.wg.Wait()
}

// Current devuelve la sesión activa, si hay.
func (s *Server) Current() (SessionInfo, bool) {
	if c := s.cur.Load(); c != nil {
		return c.info, true
	}
	return SessionInfo{}, false
}

func (s *Server) acceptLoop() {
	defer s.wg.Done()
	for {
		conn, err := s.ln.Accept()
		if err != nil {
			select {
			case <-s.closed:
				return
			default:
			}
			if ne, ok := err.(net.Error); ok && ne.Timeout() {
				continue
			}
			time.Sleep(50 * time.Millisecond)
			continue
		}
		if tc, ok := conn.(*net.TCPConn); ok {
			_ = tc.SetNoDelay(true)
			_ = tc.SetKeepAlive(true)
			_ = tc.SetKeepAlivePeriod(5 * time.Second)
		}
		s.wg.Add(1)
		go func() {
			defer s.wg.Done()
			s.handle(conn)
		}()
	}
}

func (ss *session) send(typ byte, payload []byte) error {
	return ss.write(protocol.Frame(typ, payload))
}

// write manda uno o más mensajes ya armados en un solo envío.
func (ss *session) write(frames []byte) error {
	ss.wmu.Lock()
	defer ss.wmu.Unlock()
	_ = ss.conn.SetWriteDeadline(time.Now().Add(WriteTimeout))
	_, err := ss.conn.Write(frames)
	if err != nil {
		// Un mensaje a medias rompe el orden de todo lo que sigue: se cierra.
		ss.close()
	}
	return err
}

// stopScreen deja de mandar la pantalla (espera a que termine el envío).
func (ss *session) stopScreen() {
	if st := ss.screen.Swap(nil); st != nil {
		st.Stop()
	}
}

// ScreenStats da cuadros, mosaicos y bytes de pantalla enviados a la tableta
// actual (ok es false si no se está enviando).
func (s *Server) ScreenStats() (frames, tiles, bytes int64, ok bool) {
	if c := s.cur.Load(); c != nil {
		if st := c.screen.Load(); st != nil {
			frames, tiles, bytes = st.Stats()
			return frames, tiles, bytes, true
		}
	}
	return 0, 0, 0, false
}

// screenArea es la zona del escritorio que se muestra en la tableta: la
// misma que cubre el lápiz.
func (s *Server) screenArea() screen.Rect {
	a := s.opts.Engine.Area()
	return screen.Rect{X: a.X, Y: a.Y, W: a.W, H: a.H}
}

func (ss *session) close() { ss.once.Do(func() { ss.conn.Close() }) }

func remoteIP(c net.Conn) net.IP {
	if a, ok := c.RemoteAddr().(*net.TCPAddr); ok {
		return a.IP
	}
	return nil
}

func osCode() uint8 {
	switch runtime.GOOS {
	case "windows":
		return protocol.OSWindows
	case "linux":
		return protocol.OSLinux
	case "darwin":
		return protocol.OSMac
	}
	return protocol.OSOther
}

// AuthMAC es el HMAC que la tableta debe presentar.
func AuthMAC(token, nonce [32]byte, device [16]byte) [32]byte {
	m := hmac.New(sha256.New, token[:])
	m.Write([]byte("DPPL-AUTH"))
	m.Write(nonce[:])
	m.Write(device[:])
	var out [32]byte
	copy(out[:], m.Sum(nil))
	return out
}

func (s *Server) handle(conn net.Conn) {
	ss := &session{id: s.nextID.Add(1), conn: conn, remoteIP: remoteIP(conn)}
	defer ss.close()
	local := ss.remoteIP != nil && ss.remoteIP.IsLoopback() && !s.remoteLoopback

	var nonce [32]byte
	if _, err := rand.Read(nonce[:]); err != nil {
		return
	}
	hello := protocol.ServerHello{
		Version: protocol.Version, ServerID: s.opts.Config.ID(), Name: s.opts.Name,
		OS: osCode(), AppVersion: s.opts.AppVersion, Nonce: nonce,
	}
	if err := ss.send(protocol.MsgServerHello, hello.Encode()); err != nil {
		return
	}
	r := bufio.NewReaderSize(conn, 64<<10)
	_ = conn.SetReadDeadline(time.Now().Add(HelloTimeout))
	typ, payload, err := protocol.ReadMessage(r)
	if err != nil || typ != protocol.MsgHello {
		return
	}
	h, err := protocol.DecodeHello(payload)
	if err != nil {
		_ = ss.send(protocol.MsgError, protocol.EncodeError(protocol.ErrInternal, "saludo inválido"))
		return
	}
	if h.Version != protocol.Version {
		msg := fmt.Sprintf("Versiones incompatibles (tableta v%d, PC v%d): actualiza la app y el programa de la PC.", h.Version, protocol.Version)
		_ = ss.send(protocol.MsgError, protocol.EncodeError(protocol.ErrVersion, msg))
		s.opts.Logf("Rechazada %s: %s", conn.RemoteAddr(), msg)
		return
	}
	name := sanitize(h.Name)
	ss.info = SessionInfo{
		ID: ss.id, Device: name, Addr: conn.RemoteAddr().String(), Local: local,
		RefreshHz: h.RefreshHz, Stylus: h.Caps&protocol.CapStylus != 0, WidthMM: h.WidthMM, HeightMM: h.HeightMM,
	}

	authorized := local
	if !authorized && h.AuthKind == 1 {
		if tok, ok := s.opts.Config.Token(h.DeviceID); ok {
			want := AuthMAC(tok, nonce, h.DeviceID)
			authorized = subtle.ConstantTimeCompare(want[:], h.HMAC[:]) == 1
		}
	}
	if !authorized {
		if !s.pairFlow(ss, r, h.DeviceID, name) {
			return
		}
	} else if !local {
		s.opts.Config.Seen(h.DeviceID, name)
	}

	// La sesión nueva toma el control; la anterior (si había) se cierra.
	if _, err := rand.Read(ss.udpToken[:]); err != nil {
		return
	}
	if old := s.cur.Swap(ss); old != nil {
		_ = old.send(protocol.MsgNotice, protocol.EncodeStr("Otra tableta tomó el control de esta PC."))
		old.close()
	}
	eng := s.opts.Engine
	eng.Begin(ss.id)
	defer func() {
		ss.close() // primero: un envío de pantalla bloqueado termina ya
		ss.stopScreen()
		s.cur.CompareAndSwap(ss, nil)
		eng.End(ss.id)
	}()

	udpPort := 0
	if s.udp != nil && !local {
		udpPort = s.UDPPort()
		ss.info.UDP = h.Caps&protocol.CapUDP != 0
	}
	caps := eng.Caps()
	w := protocol.Welcome{UDPToken: ss.udpToken, UDPPort: uint16(udpPort), Selected: 0}
	if local {
		w.Flags |= protocol.WelcomeLocal
	}
	if caps.NativePen {
		w.Flags |= protocol.WelcomeNativePressure
	}
	if caps.Touch {
		w.Flags |= protocol.WelcomeTouch
	}
	if s.opts.Screen != nil {
		w.Flags |= protocol.WelcomeScreen
	}
	w.Monitors, w.Selected = monitorsForWire(eng.Monitors())
	if err := ss.send(protocol.MsgWelcome, w.Encode()); err != nil {
		return
	}
	if s.opts.OnConnected != nil {
		s.opts.OnConnected(ss.info)
	}
	reason := s.loop(ss, r)
	if s.opts.OnDisconnected != nil {
		s.opts.OnDisconnected(ss.info, reason)
	}
}

func monitorsForWire(ms []inject.Monitor) ([]protocol.Monitor, uint8) {
	out := make([]protocol.Monitor, 0, len(ms))
	sel := uint8(0)
	for i, m := range ms {
		if m.Primary {
			sel = uint8(i)
		}
		out = append(out, protocol.Monitor{X: int32(m.X), Y: int32(m.Y), W: int32(m.W), H: int32(m.H), Primary: m.Primary, Name: m.Name})
	}
	return out, sel
}

func (s *Server) monitorsChanged(ms []inject.Monitor) {
	cur := s.cur.Load()
	if cur == nil {
		return
	}
	wire, sel := monitorsForWire(ms)
	sc := protocol.Screens{Selected: sel, Monitors: wire}
	go func() { _ = cur.send(protocol.MsgScreens, sc.Encode()) }()
	s.opts.Logf("Cambió la configuración de pantallas (%d)", len(ms))
}

// loop atiende los mensajes de una sesión aceptada hasta que se cierra.
func (s *Server) loop(ss *session, r *bufio.Reader) string {
	eng := s.opts.Engine
	var samples []protocol.PenSample
	for {
		_ = ss.conn.SetReadDeadline(time.Now().Add(IdleTimeout))
		typ, payload, err := protocol.ReadMessage(r)
		if err != nil {
			select {
			case <-s.closed:
				return "el servidor se cerró"
			default:
			}
			if errors.Is(err, io.EOF) {
				return "la tableta cerró la conexión"
			}
			if ne, ok := err.(net.Error); ok && ne.Timeout() {
				return "sin respuesta de la tableta"
			}
			if s.cur.Load() != ss {
				return "otra tableta tomó el control"
			}
			return "conexión perdida"
		}
		switch typ {
		case protocol.MsgPen:
			if samples, err = protocol.DecodePenBatch(payload, samples[:0]); err == nil {
				eng.Pen(ss.id, samples)
			}
		case protocol.MsgTouch:
			if f, err := protocol.DecodeTouchFrame(payload); err == nil {
				eng.Touch(ss.id, f)
			}
		case protocol.MsgKeys:
			if k, err := protocol.DecodeKeys(payload); err == nil {
				eng.Keys(ss.id, k)
			}
		case protocol.MsgMouse:
			if m, err := protocol.DecodeMouse(payload); err == nil {
				eng.Mouse(ss.id, m)
			}
		case protocol.MsgConfig:
			if c, err := protocol.DecodeConfig(payload); err == nil {
				eng.Configure(ss.id, c)
				if st := ss.screen.Load(); st != nil {
					// Otro monitor: la imagen cambia en cuanto el motor lo aplica.
					go func() { eng.Sync(); st.AreaChanged() }()
				}
			}
		case protocol.MsgScreenStart:
			p, err := protocol.DecodeScreenStart(payload)
			if err != nil || s.opts.Screen == nil {
				continue
			}
			st := ss.screen.Load()
			if st == nil {
				st = screen.NewStreamer(s.opts.Screen, s.screenArea, ss.write, s.opts.Logf)
				ss.screen.Store(st)
			}
			eng.Sync() // que ya cuente el CONFIG que la tableta mandó antes
			st.Start(screen.Params{MaxW: int(p.MaxW), MaxH: int(p.MaxH), FPS: int(p.FPS), Quality: int(p.Quality)})
		case protocol.MsgScreenStop:
			ss.stopScreen()
		case protocol.MsgScreenAck:
			if f, err := protocol.DecodeU32(payload); err == nil {
				if st := ss.screen.Load(); st != nil {
					st.Ack(f)
				}
			}
		case protocol.MsgPing:
			if p, err := protocol.DecodePing(payload); err == nil {
				if p.LastRTTUs > 0 {
					s.RTTMicros.Store(p.LastRTTUs)
				}
				_ = ss.send(protocol.MsgPong, protocol.EncodeU32(p.Seq))
			}
		case protocol.MsgBye:
			return "la tableta se desconectó"
		}
	}
}

func (s *Server) udpLoop() {
	defer s.wg.Done()
	buf := make([]byte, 4096)
	var samples []protocol.PenSample
	for {
		n, addr, err := s.udp.ReadFromUDP(buf)
		if err != nil {
			select {
			case <-s.closed:
				return
			default:
				continue
			}
		}
		kind, tok, payload, err := protocol.DecodeUDP(buf[:n])
		if err != nil {
			continue
		}
		ss := s.cur.Load()
		if ss == nil || subtle.ConstantTimeCompare(tok[:], ss.udpToken[:]) != 1 || !addr.IP.Equal(ss.remoteIP) {
			continue
		}
		if !ss.udpOK.Load() && ss.udpOK.CompareAndSwap(false, true) {
			// La tableta usa UDP como ruta principal solo tras esta confirmación.
			go func() { _ = ss.send(protocol.MsgUDPOK, nil) }()
		}
		switch kind {
		case protocol.UDPPen:
			if samples, err = protocol.DecodePenBatch(payload, samples[:0]); err == nil {
				s.opts.Engine.Pen(ss.id, samples)
			}
		case protocol.UDPTouch:
			if f, err := protocol.DecodeTouchFrame(payload); err == nil {
				s.opts.Engine.Touch(ss.id, f)
			}
		}
		// Se cuenta ya entregado al motor (las pruebas esperan a este número).
		s.UDPPackets.Add(1)
	}
}

func (s *Server) discoveryLoop() {
	defer s.wg.Done()
	ann := protocol.Announce{
		TCPPort: uint16(s.Port()), OS: osCode(), ServerID: s.opts.Config.ID(),
		Name: s.opts.Name, AppVersion: s.opts.AppVersion,
	}
	reply := ann.Encode()
	buf := make([]byte, 512)
	oldApps := map[string]time.Time{} // tabletas con la app «Dopler»: cuándo se avisó
	for {
		n, addr, err := s.disc.ReadFromUDP(buf)
		if err != nil {
			select {
			case <-s.closed:
				return
			default:
				continue
			}
		}
		switch {
		case protocol.IsDiscoveryQuery(buf[:n]):
			_, _ = s.disc.WriteToUDP(reply, addr)
		case protocol.IsOldDiscoveryQuery(buf[:n]):
			// La app vieja busca cada pocos segundos: se avisa una vez por hora.
			ip := addr.IP.String()
			if last, ok := oldApps[ip]; !ok || time.Since(last) > time.Hour {
				oldApps[ip] = time.Now()
				s.opts.Logf("Wi-Fi: la tableta %s busca esta PC con la app vieja «Dopler». Instala Doppel desde Google Play en ella (la app ahora se llama Doppel).", ip)
			}
		}
	}
}

// ---------------------------------------------------------------------------
// Emparejamiento

type pairing struct {
	mu      sync.Mutex
	pin     string
	device  [16]byte
	created time.Time
	fails   []time.Time
}

func randomPIN() (string, error) {
	n, err := rand.Int(rand.Reader, big.NewInt(1_000_000))
	if err != nil {
		return "", err
	}
	return fmt.Sprintf("%06d", n.Int64()), nil
}

// start devuelve el PIN vigente para el dispositivo (o uno nuevo).
func (p *pairing) start(device [16]byte) (pin string, fresh bool, err error) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.pin != "" && p.device == device && time.Since(p.created) < PINLifetime {
		return p.pin, false, nil
	}
	pin, err = randomPIN()
	if err != nil {
		return "", false, err
	}
	p.pin, p.device, p.created = pin, device, time.Now()
	return pin, true, nil
}

func (p *pairing) blocked() bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	cut := time.Now().Add(-time.Minute)
	kept := p.fails[:0]
	for _, t := range p.fails {
		if t.After(cut) {
			kept = append(kept, t)
		}
	}
	p.fails = kept
	return len(p.fails) >= maxFailsMinute
}

// check compara en tiempo constante; un acierto consume el PIN.
func (p *pairing) check(device [16]byte, pin string) bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	ok := p.pin != "" && p.device == device && time.Since(p.created) < PINLifetime &&
		subtle.ConstantTimeCompare([]byte(p.pin), []byte(strings.TrimSpace(pin))) == 1
	if ok {
		p.pin = ""
	} else {
		p.fails = append(p.fails, time.Now())
	}
	return ok
}

func (p *pairing) reset() {
	p.mu.Lock()
	p.pin = ""
	p.mu.Unlock()
}

func (s *Server) pairFlow(ss *session, r *bufio.Reader, device [16]byte, name string) bool {
	if s.pair.blocked() {
		_ = ss.send(protocol.MsgError, protocol.EncodeError(protocol.ErrPairing, "Demasiados intentos. Espera un minuto."))
		return false
	}
	pin, _, err := s.pair.start(device)
	if err != nil {
		return false
	}
	if s.opts.OnPIN != nil {
		s.opts.OnPIN(pin, name)
	}
	attempts := PairAttempts
	if err := ss.send(protocol.MsgPairNeeded, []byte{byte(attempts)}); err != nil {
		return false
	}
	for attempts > 0 {
		_ = ss.conn.SetReadDeadline(time.Now().Add(PairTimeout))
		typ, payload, err := protocol.ReadMessage(r)
		if err != nil {
			return false
		}
		if typ == protocol.MsgBye {
			return false
		}
		if typ != protocol.MsgPair {
			continue
		}
		got, err := protocol.DecodeStr(payload)
		if err != nil {
			return false
		}
		if s.pair.check(device, got) {
			tok, err := s.opts.Config.Pair(device, name)
			if err != nil {
				s.opts.Logf("No se pudo guardar el emparejamiento: %v", err)
			}
			if err := ss.send(protocol.MsgPaired, tok[:]); err != nil {
				return false
			}
			s.opts.Logf("Tableta emparejada: %s", name)
			return true
		}
		attempts--
		msg := "PIN incorrecto."
		if attempts == 0 {
			msg = "PIN incorrecto. Vuelve a conectar para obtener un PIN nuevo."
			s.pair.reset()
		}
		_ = ss.send(protocol.MsgPairFail, protocol.EncodePairFail(uint8(attempts), msg))
		if s.pair.blocked() {
			return false
		}
	}
	return false
}

// sanitize quita caracteres de control del nombre de la tableta antes de
// mostrarlo en la consola.
func sanitize(s string) string {
	var b strings.Builder
	for _, r := range s {
		if r >= 0x20 && r != 0x7f {
			b.WriteRune(r)
		}
	}
	out := []rune(strings.TrimSpace(b.String()))
	if len(out) == 0 {
		return "Tableta"
	}
	if len(out) > 48 {
		out = out[:48]
	}
	return string(out)
}
