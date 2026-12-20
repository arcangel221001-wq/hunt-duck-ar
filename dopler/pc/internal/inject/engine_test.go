package inject

import (
	"reflect"
	"strings"
	"testing"
	"time"

	"dopler/internal/keys"
	"dopler/internal/protocol"
)

func newTestEngine(t *testing.T) (*Engine, *Sim) {
	t.Helper()
	sim := NewSim(nil)
	sim.Mons = []Monitor{
		{X: 0, Y: 0, W: 1921, H: 1081, Primary: true, Name: "A"},
		{X: 1921, Y: 0, W: 1001, H: 501, Name: "B"},
	}
	e := NewEngine(func() (Platform, error) { return sim, nil })
	if err := e.Start(); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(e.Stop)
	e.Begin(1)
	return e, sim
}

func pen(idx uint32, x, y, p uint16, flags uint8) protocol.PenSample {
	return protocol.PenSample{Index: idx, X: x, Y: y, Pressure: p, Flags: flags}
}

const (
	H = protocol.PenInRange
	C = protocol.PenInRange | protocol.PenContact
)

func expect(t *testing.T, sim *Sim, want ...string) {
	t.Helper()
	got := sim.Take()
	if len(got) == 0 && len(want) == 0 {
		return
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("eventos:\n  %s\nquería:\n  %s", strings.Join(got, "\n  "), strings.Join(want, "\n  "))
	}
}

func TestPenStroke(t *testing.T) {
	e, sim := newTestEngine(t)
	full := uint16(protocol.Full)
	e.Pen(1, []protocol.PenSample{
		pen(10, 0, 0, 0, H),
		pen(11, full/2, full/2, 0, H),
		pen(12, full/2, full/2, full/2, C),
		pen(13, full, full, full, C),
		pen(14, full, full, 0, H),
		pen(15, full, full, 0, 0),
	})
	e.Sync()
	expect(t, sim,
		"lápiz entra 0,0",
		"lápiz hover 0,0",
		"lápiz hover 960,540",
		"lápiz baja 960,540 p=0.50",
		"lápiz mueve 1920,1080 p=1.00",
		"lápiz sube 1920,1080",
		"lápiz sale 1920,1080",
	)
	if n := e.Stats.PenSamples.Load(); n != 6 {
		t.Fatalf("muestras = %d", n)
	}
}

func TestPenDuplicatesAndLoss(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Pen(1, []protocol.PenSample{pen(1, 0, 0, 0, H), pen(2, 0, 0, 100, C)})
	// La misma muestra llega otra vez (copia por TCP) y luego se pierde la 3 (levantar).
	e.Pen(1, []protocol.PenSample{pen(2, 0, 0, 100, C)})
	e.Pen(1, []protocol.PenSample{pen(4, 0, 0, 0, 0)})
	e.Sync()
	expect(t, sim,
		"lápiz entra 0,0",
		"lápiz hover 0,0",
		"lápiz baja 0,0 p=0.00",
		"lápiz sube 0,0",
		"lápiz sale 0,0",
	)
	if d, g := e.Stats.PenDuplicates.Load(), e.Stats.PenGaps.Load(); d != 1 || g != 1 {
		t.Fatalf("duplicadas=%d huecos=%d", d, g)
	}
}

func TestPenTouchWithoutHoverAndEraserSwitch(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Pen(1, []protocol.PenSample{
		pen(1, 0, 0, 65535, C), // toca sin hover previo
		pen(2, 0, 0, 0, H),
		pen(3, 0, 0, 0, H|protocol.PenEraser), // cambia a borrador en el aire
		pen(4, 0, 0, 65535, C|protocol.PenEraser|protocol.PenBarrel),
	})
	e.Sync()
	expect(t, sim,
		"lápiz entra 0,0",
		"lápiz baja 0,0 p=1.00",
		"lápiz sube 0,0",
		"lápiz sale 0,0",
		"lápiz entra 0,0 borrador",
		"lápiz hover 0,0 borrador",
		"lápiz baja 0,0 p=1.00 botón borrador",
	)
}

func TestPenWatchdog(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Pen(1, []protocol.PenSample{pen(1, 0, 0, 0, H), pen(2, 0, 0, 3000, C)})
	e.Sync()
	sim.Take()
	time.Sleep(PenTimeout + 4*watchdogTick)
	e.Sync()
	expect(t, sim, "lápiz sube 0,0", "lápiz sale 0,0")
}

func TestCanceledStroke(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Pen(1, []protocol.PenSample{pen(1, 0, 0, 0, H), pen(2, 0, 0, 3000, C), pen(3, 0, 0, 0, H|protocol.PenCanceled)})
	e.Sync()
	expect(t, sim, "lápiz entra 0,0", "lápiz hover 0,0", "lápiz baja 0,0 p=0.05", "lápiz sube 0,0 cancelado")
}

func TestMonitorSelectionAndSubarea(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Configure(1, protocol.Config{Monitor: 1, X0: 0, Y0: 0, X1: 65535, Y1: 65535})
	e.Pen(1, []protocol.PenSample{pen(1, 65535, 65535, 0, H)})
	e.Configure(1, protocol.Config{Monitor: protocol.AllMonitors, X0: 0, Y0: 0, X1: 65535, Y1: 65535})
	e.Pen(1, []protocol.PenSample{pen(2, 0, 0, 0, H)})
	e.Configure(1, protocol.Config{Monitor: 0, X0: 32768, Y0: 0, X1: 65535, Y1: 32768})
	e.Pen(1, []protocol.PenSample{pen(3, 0, 65535, 0, H)})
	e.Sync()
	expect(t, sim, "lápiz entra 2921,500", "lápiz hover 2921,500", "lápiz hover 0,0", "lápiz hover 960,540")
}

func TestMapPointCorners(t *testing.T) {
	r := Monitor{X: -2560, Y: -200, W: 2560, H: 1440}
	cfg := protocol.DefaultConfig()
	if x, y := MapPoint(r, cfg, 0, 0); x != -2560 || y != -200 {
		t.Fatalf("esquina sup-izq: %v,%v", x, y)
	}
	if x, y := MapPoint(r, cfg, 65535, 65535); x != -1 || y != 1239 {
		t.Fatalf("esquina inf-der: %v,%v", x, y)
	}
}

func TestTouchFrames(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Touch(1, protocol.TouchFrame{Index: 1, Contacts: []protocol.TouchContact{{ID: 0, X: 0, Y: 0}}})
	e.Touch(1, protocol.TouchFrame{Index: 2, Contacts: []protocol.TouchContact{{ID: 0, X: 65535, Y: 0}, {ID: 1, X: 0, Y: 65535}}})
	e.Touch(1, protocol.TouchFrame{Index: 2, Contacts: nil}) // repetido: se ignora
	e.Touch(1, protocol.TouchFrame{Index: 3, Contacts: []protocol.TouchContact{{ID: 1, X: 0, Y: 65535}}})
	e.Touch(1, protocol.TouchFrame{Index: 4, Contacts: []protocol.TouchContact{{ID: 1, Flags: protocol.TouchCanceled}}})
	e.Sync()
	expect(t, sim,
		"táctil 0:baja@0,0",
		"táctil 0:mueve@1920,0 1:baja@0,1080",
		"táctil 1:mueve@0,1080 0:sube@1920,0",
		"táctil 1:cancela@0,1080",
	)
}

func TestTouchKeepaliveAndTimeout(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Touch(1, protocol.TouchFrame{Index: 1, Contacts: []protocol.TouchContact{{ID: 2, X: 0, Y: 0}}})
	e.Sync()
	sim.Take()
	time.Sleep(TouchKeepalive + 3*watchdogTick)
	e.Sync()
	got := sim.Take()
	if len(got) == 0 || got[0] != "táctil 2:mueve@0,0" {
		t.Fatalf("sin reinyección de contacto quieto: %v", got)
	}
	time.Sleep(TouchTimeout + 3*watchdogTick)
	e.Sync()
	got = sim.Take()
	if len(got) == 0 || got[len(got)-1] != "táctil 2:cancela@0,0" {
		t.Fatalf("el contacto no se canceló: %v", got)
	}
}

func TestKeysTapHoldAndRelease(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Keys(1, protocol.Keys{Action: protocol.KeysTap, Chord: "ctrl+shift+z"})
	e.Keys(1, protocol.Keys{Action: protocol.KeysDown, Chord: "alt"})
	e.Keys(1, protocol.Keys{Action: protocol.KeysDown, Chord: "alt"}) // se cuenta dos veces
	e.Keys(1, protocol.Keys{Action: protocol.KeysUp, Chord: "alt"})   // aún mantenida
	e.Keys(1, protocol.Keys{Action: protocol.KeysDown, Chord: "space"})
	e.Keys(1, protocol.Keys{Action: protocol.KeysTap, Chord: "tecla-inventada"})
	e.Sync()
	alt := keys.Format([]keys.Key{keys.Alt}, KeyTarget()) // «Option» en Mac
	expect(t, sim, "teclas ↓Ctrl ↓Shift ↓Z ↑Z ↑Shift ↑Ctrl", "teclas ↓"+alt, "teclas ↓Espacio")
	// Al terminar la sesión se suelta todo: primero las normales, luego modificadores.
	e.End(1)
	expect(t, sim, "teclas ↑Espacio ↑"+alt)
	if e.Stats.Errors.Load() != 1 {
		t.Fatalf("errores = %d", e.Stats.Errors.Load())
	}
}

func TestSessionTakeoverReleasesEverything(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Pen(1, []protocol.PenSample{pen(1, 0, 0, 0, H), pen(2, 0, 0, 1000, C)})
	e.Touch(1, protocol.TouchFrame{Index: 1, Contacts: []protocol.TouchContact{{ID: 0}}})
	e.Keys(1, protocol.Keys{Action: protocol.KeysDown, Chord: "shift"})
	e.Mouse(1, protocol.Mouse{Kind: protocol.MouseButton, Button: protocol.ButtonLeft, State: 1})
	e.Sync()
	sim.Take()
	e.Begin(2) // otra tableta toma el control
	expect(t, sim,
		"lápiz sube 0,0 cancelado",
		"lápiz sale 0,0",
		"táctil 0:cancela@0,0",
		"teclas ↑Shift",
		"mouse botón 1 false",
	)
	// Lo que siga llegando de la sesión vieja se ignora.
	e.Pen(1, []protocol.PenSample{pen(3, 0, 0, 0, H)})
	e.Keys(1, protocol.Keys{Action: protocol.KeysTap, Chord: "a"})
	e.Sync()
	expect(t, sim)
	// La nueva sesión empieza con índices desde cero sin problema.
	e.Pen(2, []protocol.PenSample{pen(0, 0, 0, 0, H)})
	e.Sync()
	expect(t, sim, "lápiz entra 0,0", "lápiz hover 0,0")
}

func TestMouse(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Mouse(1, protocol.Mouse{Kind: protocol.MouseMove, A: 3.5, B: -2})
	e.Mouse(1, protocol.Mouse{Kind: protocol.MouseButton, Button: protocol.ButtonRight, State: 1})
	e.Mouse(1, protocol.Mouse{Kind: protocol.MouseButton, Button: protocol.ButtonRight, State: 1}) // repetido
	e.Mouse(1, protocol.Mouse{Kind: protocol.MouseButton, Button: protocol.ButtonRight, State: 0})
	e.Mouse(1, protocol.Mouse{Kind: protocol.MouseScroll, A: -1, B: 0.5})
	e.Mouse(1, protocol.Mouse{Kind: protocol.MouseButton, Button: 9, State: 1}) // inválido
	e.Sync()
	expect(t, sim, "mouse mueve +3.5,-2.0", "mouse botón 2 true", "mouse botón 2 false", "mouse rueda v=-1.00 h=+0.50")
}

func TestEraserLeavesAsEraser(t *testing.T) {
	e, sim := newTestEngine(t)
	e.Pen(1, []protocol.PenSample{
		pen(1, 0, 0, 0, H|protocol.PenEraser),
		pen(2, 0, 0, 0, 0), // la muestra fuera de rango no trae la bandera
	})
	e.Sync()
	expect(t, sim, "lápiz entra 0,0 borrador", "lápiz hover 0,0 borrador", "lápiz sale 0,0 borrador")
}
