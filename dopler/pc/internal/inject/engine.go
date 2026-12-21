package inject

import (
	"errors"
	"fmt"
	"math"
	"runtime"
	"sync"
	"sync/atomic"
	"time"

	"dopler/internal/keys"
	"dopler/internal/protocol"
)

// Tiempos del motor.
const (
	PenTimeout        = 500 * time.Millisecond // sin datos de lápiz → sale de rango
	TouchTimeout      = 500 * time.Millisecond // sin cuadros táctiles → se cancelan
	TouchKeepalive    = 100 * time.Millisecond // reinyección de contactos quietos
	MonitorRefresh    = 3 * time.Second
	watchdogTick      = 50 * time.Millisecond
	commandQueueDepth = 2048
)

// Stats son contadores que la consola muestra en vivo.
type Stats struct {
	PenSamples    atomic.Uint64 // muestras inyectadas
	PenDuplicates atomic.Uint64 // muestras repetidas (llegaron por UDP y TCP)
	PenGaps       atomic.Uint64 // muestras que nunca llegaron
	TouchFrames   atomic.Uint64
	Keys          atomic.Uint64
	Errors        atomic.Uint64
	Dropped       atomic.Uint64 // comandos descartados por cola llena
}

type cmdKind int

const (
	cmdBegin cmdKind = iota
	cmdEnd
	cmdPen
	cmdTouch
	cmdKeys
	cmdMouse
	cmdConfig
	cmdSync
)

type command struct {
	kind    cmdKind
	session uint64
	pen     []protocol.PenSample
	touch   protocol.TouchFrame
	keys    protocol.Keys
	mouse   protocol.Mouse
	config  protocol.Config
	done    chan struct{}
}

// Engine recibe comandos de las sesiones y los inyecta desde un solo hilo.
type Engine struct {
	factory Factory
	cmds    chan command
	Stats   Stats

	// OnMonitorsChanged se llama (desde el hilo del motor) cuando cambia la
	// configuración de pantallas.
	OnMonitorsChanged func([]Monitor)
	// OnError recibe errores de inyección (limitados para no saturar la consola).
	OnError func(error)

	ready    chan error
	stopOnce sync.Once
	stop     chan struct{}
	stopped  chan struct{}

	mu       sync.Mutex
	monitors []Monitor
	caps     Caps
	name     string
	area     Monitor // zona del escritorio que cubre la tableta

	// Estado propiedad del hilo del motor.
	plat         Platform
	session      uint64
	cfg          protocol.Config
	pen          penState
	touch        [protocol.MaxTouches]touchSlot
	touchActive  int
	lastPenRx    time.Time
	lastTouchRx  time.Time
	lastTouchInj time.Time
	haveTouchIdx bool
	lastTouchIdx uint32
	held         map[keys.Key]int
	heldButtons  map[int]bool
	target       keys.Target
	lastErr      time.Time
}

type penState struct {
	inRange, contact bool
	eraser           bool
	haveIdx          bool
	lastIdx          uint32
	last             PenEvent
}

type touchSlot struct {
	active bool
	x, y   float64
}

// NewEngine crea el motor; Start lo pone a funcionar.
func NewEngine(f Factory) *Engine {
	return &Engine{
		factory:     f,
		cmds:        make(chan command, commandQueueDepth),
		ready:       make(chan error, 1),
		stop:        make(chan struct{}),
		stopped:     make(chan struct{}),
		held:        map[keys.Key]int{},
		heldButtons: map[int]bool{},
		target:      KeyTarget(),
		cfg:         protocol.DefaultConfig(),
	}
}

// Start arranca el hilo del motor y espera a que la plataforma esté lista.
func (e *Engine) Start() error {
	go e.run()
	return <-e.ready
}

// Stop suelta todo y cierra la plataforma.
func (e *Engine) Stop() {
	e.stopOnce.Do(func() { close(e.stop) })
	<-e.stopped
}

// Name y Caps describen la plataforma activa.
func (e *Engine) Name() string { e.mu.Lock(); defer e.mu.Unlock(); return e.name }
func (e *Engine) Caps() Caps   { e.mu.Lock(); defer e.mu.Unlock(); return e.caps }

// Area devuelve la zona del escritorio que cubre la tableta ahora mismo (el
// monitor elegido, o la parte configurada): es lo que se le muestra.
func (e *Engine) Area() Monitor {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.area
}

// updateArea recalcula la zona (solo desde el hilo del motor).
func (e *Engine) updateArea() {
	a := AreaRect(e.targetRect(), e.cfg)
	e.mu.Lock()
	e.area = a
	e.mu.Unlock()
}

// Monitors devuelve la última lista de pantallas conocida.
func (e *Engine) Monitors() []Monitor {
	e.mu.Lock()
	defer e.mu.Unlock()
	return append([]Monitor(nil), e.monitors...)
}

func (e *Engine) run() {
	// Windows exige usar el dispositivo sintético desde el hilo que lo creó.
	runtime.LockOSThread()
	defer close(e.stopped)
	plat, err := e.factory()
	if err != nil {
		e.ready <- err
		return
	}
	e.plat = plat
	e.mu.Lock()
	e.name = plat.Name()
	e.caps = plat.Caps()
	e.mu.Unlock()
	e.refreshMonitors(false)
	raiseThreadPriority()
	e.ready <- nil

	tick := time.NewTicker(watchdogTick)
	defer tick.Stop()
	lastMon := time.Now()
	for {
		select {
		case <-e.stop:
			e.releaseAll()
			_ = e.plat.Close()
			return
		case c := <-e.cmds:
			e.handle(c)
		case now := <-tick.C:
			e.watchdog(now)
			if now.Sub(lastMon) >= MonitorRefresh {
				lastMon = now
				e.refreshMonitors(true)
			}
		}
	}
}

func (e *Engine) refreshMonitors(notify bool) {
	ms, err := e.plat.Monitors()
	if err != nil || len(ms) == 0 {
		return
	}
	e.mu.Lock()
	changed := !sameMonitors(ms, e.monitors)
	e.monitors = ms
	e.mu.Unlock()
	e.updateArea()
	if changed && notify && e.OnMonitorsChanged != nil {
		e.OnMonitorsChanged(ms)
	}
}

func sameMonitors(a, b []Monitor) bool {
	if len(a) != len(b) {
		return false
	}
	for i := range a {
		if a[i] != b[i] {
			return false
		}
	}
	return true
}

func (e *Engine) send(c command) {
	select {
	case e.cmds <- c:
	default:
		// Cola llena: algo bloquea la inyección. Para lápiz y táctil es mejor
		// descartar que acumular retraso; las transiciones llegan de nuevo por TCP.
		if c.kind == cmdPen || c.kind == cmdTouch {
			e.Stats.Dropped.Add(1)
			return
		}
		select {
		case e.cmds <- c:
		case <-e.stop:
		}
	}
}

func (e *Engine) sendWait(c command) {
	c.done = make(chan struct{})
	select {
	case e.cmds <- c:
	case <-e.stop:
		return
	}
	select {
	case <-c.done:
	case <-e.stop:
	}
}

// Begin hace que la sesión indicada pase a controlar la entrada (la anterior
// se suelta por completo). Espera a que el motor lo procese.
func (e *Engine) Begin(session uint64) { e.sendWait(command{kind: cmdBegin, session: session}) }

// Sync espera a que el motor procese todo lo enviado antes.
func (e *Engine) Sync() { e.sendWait(command{kind: cmdSync}) }

// End suelta todo lo que la sesión tenía presionado.
func (e *Engine) End(session uint64) { e.sendWait(command{kind: cmdEnd, session: session}) }

// Pen entrega un lote de muestras de lápiz (copia el slice).
func (e *Engine) Pen(session uint64, samples []protocol.PenSample) {
	e.send(command{kind: cmdPen, session: session, pen: append([]protocol.PenSample(nil), samples...)})
}

// Touch entrega un cuadro táctil.
func (e *Engine) Touch(session uint64, f protocol.TouchFrame) {
	e.send(command{kind: cmdTouch, session: session, touch: f})
}

// Keys pulsa, mantiene o suelta una combinación.
func (e *Engine) Keys(session uint64, k protocol.Keys) {
	e.send(command{kind: cmdKeys, session: session, keys: k})
}

// Mouse entrega un evento de mouse (modo touchpad).
func (e *Engine) Mouse(session uint64, m protocol.Mouse) {
	e.send(command{kind: cmdMouse, session: session, mouse: m})
}

// Configure cambia el monitor y la subárea de destino.
func (e *Engine) Configure(session uint64, c protocol.Config) {
	e.send(command{kind: cmdConfig, session: session, config: c})
}

func (e *Engine) handle(c command) {
	defer func() {
		if c.done != nil {
			close(c.done)
		}
	}()
	switch c.kind {
	case cmdBegin:
		e.releaseAll()
		e.session = c.session
		e.pen = penState{}
		e.haveTouchIdx = false
		e.cfg = protocol.DefaultConfig()
		e.cfg.Monitor = uint8(e.primaryIndex())
		e.updateArea()
		return
	case cmdEnd:
		if c.session == e.session {
			e.releaseAll()
			e.session = 0
		}
		return
	case cmdSync:
		return
	}
	if c.session != e.session || e.session == 0 {
		return // comando de una sesión vieja
	}
	now := time.Now()
	switch c.kind {
	case cmdPen:
		e.lastPenRx = now
		for _, s := range c.pen {
			if e.pen.haveIdx && int32(s.Index-e.pen.lastIdx) <= 0 {
				e.Stats.PenDuplicates.Add(1)
				continue
			}
			if e.pen.haveIdx && s.Index-e.pen.lastIdx > 1 {
				e.Stats.PenGaps.Add(uint64(s.Index - e.pen.lastIdx - 1))
			}
			e.pen.haveIdx = true
			e.pen.lastIdx = s.Index
			e.applyPen(s)
			e.Stats.PenSamples.Add(1)
		}
	case cmdTouch:
		e.lastTouchRx = now
		if e.haveTouchIdx && int32(c.touch.Index-e.lastTouchIdx) <= 0 {
			return
		}
		e.haveTouchIdx = true
		e.lastTouchIdx = c.touch.Index
		e.applyTouch(c.touch)
		e.Stats.TouchFrames.Add(1)
	case cmdKeys:
		e.applyKeys(c.keys)
	case cmdMouse:
		e.applyMouse(c.mouse)
	case cmdConfig:
		e.cfg = c.config
		e.updateArea()
	}
}

// primaryIndex devuelve el índice del monitor principal. Solo el hilo del
// motor escribe e.monitors, así que aquí se puede leer sin candado.
func (e *Engine) primaryIndex() int {
	for i, m := range e.monitors {
		if m.Primary {
			return i
		}
	}
	return 0
}

// target devuelve el rectángulo destino de la configuración actual.
func (e *Engine) targetRect() Monitor {
	ms := e.monitors
	if e.cfg.Monitor == protocol.AllMonitors || int(e.cfg.Monitor) >= len(ms) {
		if e.cfg.Monitor != protocol.AllMonitors && len(ms) > 0 {
			// El monitor elegido ya no existe: usar el principal.
			for _, m := range ms {
				if m.Primary {
					return m
				}
			}
			return ms[0]
		}
		return Union(ms)
	}
	return ms[e.cfg.Monitor]
}

// MapPoint convierte coordenadas normalizadas a píxeles del escritorio.
func (e *Engine) mapPoint(nx, ny uint16) (float64, float64) {
	return MapPoint(e.targetRect(), e.cfg, nx, ny)
}

// MapPoint es la conversión pura (exportada para pruebas).
func MapPoint(r Monitor, cfg protocol.Config, nx, ny uint16) (float64, float64) {
	const full = float64(protocol.Full)
	ux := (float64(cfg.X0) + (float64(cfg.X1)-float64(cfg.X0))*float64(nx)/full) / full
	uy := (float64(cfg.Y0) + (float64(cfg.Y1)-float64(cfg.Y0))*float64(ny)/full) / full
	x := float64(r.X) + ux*float64(max(r.W-1, 0))
	y := float64(r.Y) + uy*float64(max(r.H-1, 0))
	return x, y
}

// AreaRect es la zona del escritorio que cubren las coordenadas 0..Full de la
// configuración (la misma cuenta que MapPoint).
func AreaRect(r Monitor, cfg protocol.Config) Monitor {
	x0, y0 := MapPoint(r, cfg, 0, 0)
	x1, y1 := MapPoint(r, cfg, protocol.Full, protocol.Full)
	out := r
	out.X, out.Y = int(math.Round(min(x0, x1))), int(math.Round(min(y0, y1)))
	out.W = int(math.Round(max(x0, x1))) - out.X + 1
	out.H = int(math.Round(max(y0, y1))) - out.Y + 1
	if r.W <= 0 || r.H <= 0 {
		out.W, out.H = 0, 0
	}
	return out
}

func (e *Engine) emitPen(ev PenEvent) {
	if err := e.plat.Pen(ev); err != nil {
		e.reportErr(fmt.Errorf("lápiz (%v): %w", ev.Kind, err))
	}
}

func (e *Engine) applyPen(s protocol.PenSample) {
	x, y := e.mapPoint(s.X, s.Y)
	ev := PenEvent{
		X: x, Y: y,
		Pressure: float64(s.Pressure) / float64(protocol.Full),
		TiltX:    clampTilt(int(s.TiltX)),
		TiltY:    clampTilt(int(s.TiltY)),
		Barrel:   s.Barrel(),
		Barrel2:  s.Barrel2(),
		Eraser:   s.Eraser(),
	}
	e.stepPen(ev, s.InRange(), s.Contact(), s.Canceled())
}

// stepPen aplica la máquina de estados del lápiz y genera solo secuencias
// válidas: entra → (baja → mueve* → sube)* → sale.
func (e *Engine) stepPen(ev PenEvent, inRange, contact, canceled bool) {
	st := &e.pen
	if st.inRange && inRange && st.eraser != ev.Eraser {
		// Cambio de punta (lápiz ↔ borrador): hay que salir y volver a entrar.
		e.penOut(false)
	}
	if !inRange {
		// Al salir se conserva la punta con la que se entró (la muestra fuera
		// de rango puede no traer la bandera de borrador).
		ev.Eraser = st.eraser
		if st.contact {
			up := ev
			up.Kind, up.Pressure, up.Canceled = PenUp, 0, canceled
			e.emitPen(up)
			st.contact = false
		}
		if st.inRange {
			leave := ev
			leave.Kind, leave.Pressure = PenLeave, 0
			e.emitPen(leave)
			st.inRange = false
		}
		st.last = ev
		return
	}
	if !st.inRange {
		enter := ev
		enter.Kind, enter.Pressure = PenEnter, 0
		e.emitPen(enter)
		st.inRange = true
		st.eraser = ev.Eraser
	}
	switch {
	case contact && !st.contact:
		ev.Kind = PenDown
		st.contact = true
	case contact:
		ev.Kind = PenMove
	case st.contact:
		ev.Kind, ev.Canceled = PenUp, canceled
		ev.Pressure = 0
		st.contact = false
	default:
		ev.Kind = PenHover
		ev.Pressure = 0
	}
	e.emitPen(ev)
	st.last = ev
}

// penOut levanta y saca el lápiz de rango en su última posición.
func (e *Engine) penOut(canceled bool) {
	st := &e.pen
	ev := st.last
	ev.Pressure = 0
	if st.contact {
		ev.Kind, ev.Canceled = PenUp, canceled
		e.emitPen(ev)
		st.contact = false
	}
	if st.inRange {
		ev.Kind, ev.Canceled = PenLeave, false
		e.emitPen(ev)
		st.inRange = false
	}
}

func clampTilt(v int) int { return max(-90, min(90, v)) }

func (e *Engine) applyTouch(f protocol.TouchFrame) {
	var present [protocol.MaxTouches]bool
	pts := make([]TouchPoint, 0, protocol.MaxTouches)
	for _, c := range f.Contacts {
		id := int(c.ID)
		present[id] = true
		x, y := e.mapPoint(c.X, c.Y)
		slot := &e.touch[id]
		if c.Flags&protocol.TouchCanceled != 0 {
			if slot.active {
				pts = append(pts, TouchPoint{Slot: id, State: TouchCancel, X: slot.x, Y: slot.y})
				slot.active = false
				e.touchActive--
			}
			continue
		}
		st := TouchMove
		if !slot.active {
			st = TouchDown
			slot.active = true
			e.touchActive++
		}
		slot.x, slot.y = x, y
		pts = append(pts, TouchPoint{Slot: id, State: st, X: x, Y: y})
	}
	for id := range e.touch {
		slot := &e.touch[id]
		if slot.active && !present[id] {
			pts = append(pts, TouchPoint{Slot: id, State: TouchUp, X: slot.x, Y: slot.y})
			slot.active = false
			e.touchActive--
		}
	}
	e.injectTouch(pts)
}

func (e *Engine) injectTouch(pts []TouchPoint) {
	if len(pts) == 0 {
		return
	}
	e.lastTouchInj = time.Now()
	if err := e.plat.Touch(pts); err != nil {
		e.reportErr(fmt.Errorf("táctil: %w", err))
	}
}

// cancelTouches cancela todos los contactos activos.
func (e *Engine) cancelTouches() {
	var pts []TouchPoint
	for id := range e.touch {
		if e.touch[id].active {
			pts = append(pts, TouchPoint{Slot: id, State: TouchCancel, X: e.touch[id].x, Y: e.touch[id].y})
			e.touch[id].active = false
		}
	}
	e.touchActive = 0
	e.injectTouch(pts)
}

func (e *Engine) applyKeys(k protocol.Keys) {
	if k.Action == protocol.KeysReleaseAll {
		e.releaseKeys()
		return
	}
	ks, err := keys.Parse(k.Chord, e.target)
	if err != nil {
		e.reportErr(err)
		return
	}
	var evs []KeyEvent
	switch k.Action {
	case protocol.KeysTap:
		for _, key := range ks {
			evs = append(evs, KeyEvent{Key: key, Down: true})
		}
		for i := len(ks) - 1; i >= 0; i-- {
			// Si la tecla también está "mantenida" no la soltamos.
			if e.held[ks[i]] == 0 {
				evs = append(evs, KeyEvent{Key: ks[i], Down: false})
			}
		}
	case protocol.KeysDown:
		for _, key := range ks {
			e.held[key]++
			if e.held[key] == 1 {
				evs = append(evs, KeyEvent{Key: key, Down: true})
			}
		}
	case protocol.KeysUp:
		for i := len(ks) - 1; i >= 0; i-- {
			key := ks[i]
			if e.held[key] == 0 {
				continue
			}
			e.held[key]--
			if e.held[key] == 0 {
				delete(e.held, key)
				evs = append(evs, KeyEvent{Key: key, Down: false})
			}
		}
	default:
		return
	}
	if len(evs) == 0 {
		return
	}
	e.Stats.Keys.Add(1)
	if err := e.plat.Keys(evs); err != nil {
		e.reportErr(fmt.Errorf("teclas %q: %w", k.Chord, err))
	}
}

func (e *Engine) releaseKeys() {
	if len(e.held) == 0 {
		return
	}
	var evs []KeyEvent
	// Primero las teclas normales y al final los modificadores.
	for k := range e.held {
		if !k.IsModifier() {
			evs = append(evs, KeyEvent{Key: k, Down: false})
		}
	}
	for k := range e.held {
		if k.IsModifier() {
			evs = append(evs, KeyEvent{Key: k, Down: false})
		}
	}
	e.held = map[keys.Key]int{}
	if err := e.plat.Keys(evs); err != nil {
		e.reportErr(fmt.Errorf("soltar teclas: %w", err))
	}
}

func (e *Engine) applyMouse(m protocol.Mouse) {
	var ev MouseEvent
	switch m.Kind {
	case protocol.MouseMove:
		ev = MouseEvent{Kind: MouseMove, DX: float64(m.A), DY: float64(m.B)}
	case protocol.MouseButton:
		if m.Button < protocol.ButtonLeft || m.Button > protocol.ButtonMiddle {
			return
		}
		down := m.State != 0
		if e.heldButtons[int(m.Button)] == down {
			return // ya estaba así
		}
		e.heldButtons[int(m.Button)] = down
		ev = MouseEvent{Kind: MouseButton, Button: int(m.Button), Down: down}
	case protocol.MouseScroll:
		ev = MouseEvent{Kind: MouseScroll, DY: float64(m.A), DX: float64(m.B)}
	default:
		return
	}
	if err := e.plat.Mouse(ev); err != nil {
		e.reportErr(fmt.Errorf("mouse: %w", err))
	}
}

func (e *Engine) releaseButtons() {
	for b, down := range e.heldButtons {
		if down {
			_ = e.plat.Mouse(MouseEvent{Kind: MouseButton, Button: b, Down: false})
		}
	}
	e.heldButtons = map[int]bool{}
}

// releaseAll suelta lápiz, dedos, teclas y botones.
func (e *Engine) releaseAll() {
	e.penOut(true)
	e.cancelTouches()
	e.releaseKeys()
	e.releaseButtons()
}

func (e *Engine) watchdog(now time.Time) {
	if e.pen.inRange && now.Sub(e.lastPenRx) > PenTimeout {
		e.penOut(false)
	}
	if e.touchActive > 0 {
		if now.Sub(e.lastTouchRx) > TouchTimeout {
			e.cancelTouches()
		} else if now.Sub(e.lastTouchInj) >= TouchKeepalive {
			var pts []TouchPoint
			for id := range e.touch {
				if e.touch[id].active {
					pts = append(pts, TouchPoint{Slot: id, State: TouchMove, X: e.touch[id].x, Y: e.touch[id].y})
				}
			}
			e.injectTouch(pts)
		}
	}
}

func (e *Engine) reportErr(err error) {
	e.Stats.Errors.Add(1)
	now := time.Now()
	if now.Sub(e.lastErr) < 2*time.Second {
		return
	}
	e.lastErr = now
	if e.OnError != nil {
		e.OnError(err)
	}
}

// ErrUnsupported indica que la plataforma no sabe hacer algo.
var ErrUnsupported = errors.New("no disponible en este sistema")

// round redondea al entero más cercano (para coordenadas de píxel).
func round(v float64) int32 { return int32(math.Round(v)) }
