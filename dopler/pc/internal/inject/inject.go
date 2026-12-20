// Package inject convierte la entrada recibida de la tableta en eventos del
// sistema operativo (lápiz con presión, táctil multipunto, teclado y mouse).
package inject

import (
	"fmt"
	"runtime"

	"dopler/internal/keys"
)

// Monitor en píxeles físicos del escritorio virtual.
type Monitor struct {
	X, Y, W, H int
	Primary    bool
	Name       string
}

// PenKind es la transición que representa un evento de lápiz.
type PenKind int

const (
	PenEnter PenKind = iota // entra en rango de detección (hover)
	PenHover                // se mueve sin tocar
	PenDown                 // toca la superficie
	PenMove                 // se mueve tocando
	PenUp                   // deja de tocar pero sigue en rango
	PenLeave                // sale de rango (siempre después de PenUp si tocaba)
)

func (k PenKind) String() string {
	return [...]string{"entra", "hover", "baja", "mueve", "sube", "sale"}[k]
}

// PenEvent es un evento de lápiz ya convertido a coordenadas del escritorio.
type PenEvent struct {
	Kind     PenKind
	X, Y     float64 // píxeles del escritorio virtual (con decimales)
	Pressure float64 // 0..1
	TiltX    int     // grados, −90..90
	TiltY    int
	Barrel   bool // botón lateral
	Barrel2  bool
	Eraser   bool // punta de borrador (o botón configurado como borrador)
	Canceled bool // el trazo se canceló (solo en PenUp)
}

// TouchState es el estado de un contacto dentro de un cuadro táctil.
type TouchState int

const (
	TouchDown TouchState = iota
	TouchMove
	TouchUp
	TouchCancel
)

func (s TouchState) String() string {
	return [...]string{"baja", "mueve", "sube", "cancela"}[s]
}

// TouchPoint es un contacto. Cada cuadro incluye TODOS los contactos activos.
type TouchPoint struct {
	Slot  int // 0..9
	State TouchState
	X, Y  float64
}

// KeyEvent presiona o suelta una tecla.
type KeyEvent struct {
	Key  keys.Key
	Down bool
}

// MouseKind es el tipo de evento de mouse (modo touchpad).
type MouseKind int

const (
	MouseMove MouseKind = iota
	MouseButton
	MouseScroll
)

// MouseEvent: movimiento relativo, botón o rueda.
type MouseEvent struct {
	Kind   MouseKind
	DX, DY float64 // MouseMove: píxeles; MouseScroll: muescas (positivo = arriba / derecha)
	Button int     // 1 izquierdo, 2 derecho, 3 central
	Down   bool
}

// Caps describe lo que la plataforma sabe hacer.
type Caps struct {
	NativePen bool // lápiz con presión e inclinación
	Touch     bool // táctil multipunto
}

// Platform es la parte específica de cada sistema operativo. Todos sus
// métodos se llaman desde un único hilo del sistema (el del motor).
type Platform interface {
	Name() string
	Caps() Caps
	Monitors() ([]Monitor, error)
	Pen(ev PenEvent) error
	Touch(points []TouchPoint) error
	Keys(evs []KeyEvent) error
	Mouse(ev MouseEvent) error
	Close() error
}

// Ajustes que se fijan antes de crear la plataforma nativa.
var (
	// PenFeedback elige cómo dibuja Windows el cursor del lápiz inyectado
	// ("normal", "indirecto" o "ninguno").
	PenFeedback = "normal"
	// LinuxScreenOverride fija el tamaño del escritorio en Linux (--pantalla AxB)
	// cuando xrandr no está disponible.
	LinuxScreenOverride *Monitor
)

// Factory crea la plataforma. Se llama dentro del hilo del motor.
type Factory func() (Platform, error)

// KeyTarget es el sistema para el que se interpretan las combinaciones ("mod").
func KeyTarget() keys.Target {
	switch runtime.GOOS {
	case "darwin":
		return keys.TargetMac
	case "windows":
		return keys.TargetWindows
	default:
		return keys.TargetLinux
	}
}

// Union devuelve el rectángulo que contiene a todos los monitores.
func Union(ms []Monitor) Monitor {
	if len(ms) == 0 {
		return Monitor{W: 1920, H: 1080, Name: "escritorio"}
	}
	x0, y0 := ms[0].X, ms[0].Y
	x1, y1 := ms[0].X+ms[0].W, ms[0].Y+ms[0].H
	for _, m := range ms[1:] {
		x0 = min(x0, m.X)
		y0 = min(y0, m.Y)
		x1 = max(x1, m.X+m.W)
		y1 = max(y1, m.Y+m.H)
	}
	return Monitor{X: x0, Y: y0, W: x1 - x0, H: y1 - y0, Name: "todos"}
}

func (m Monitor) String() string {
	p := ""
	if m.Primary {
		p = " (principal)"
	}
	return fmt.Sprintf("%s %d×%d en (%d,%d)%s", m.Name, m.W, m.H, m.X, m.Y, p)
}
