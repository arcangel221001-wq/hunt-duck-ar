package inject

import (
	"fmt"
	"io"
	"strings"
	"sync"

	"dopler/internal/keys"
)

// Sim es una plataforma simulada: no toca el sistema, solo registra los
// eventos. Se usa en las pruebas y con la opción --simular.
type Sim struct {
	mu      sync.Mutex
	Events  []string
	Log     io.Writer // si no es nil, escribe cada evento
	Mons    []Monitor
	NoTouch bool
	target  keys.Target
	// OnPen, si no es nil, recibe cada evento del lápiz (el modo --simular lo
	// usa para pintar en la pantalla simulada que ve la tableta).
	OnPen func(PenEvent)
}

// NewSim crea una plataforma simulada con un monitor de 1920×1080.
func NewSim(log io.Writer) *Sim {
	return &Sim{Log: log, Mons: []Monitor{{X: 0, Y: 0, W: 1920, H: 1080, Primary: true, Name: "Simulado"}}, target: KeyTarget()}
}

func (s *Sim) record(line string) {
	s.mu.Lock()
	s.Events = append(s.Events, line)
	w := s.Log
	s.mu.Unlock()
	if w != nil {
		fmt.Fprintln(w, "  [sim] "+line)
	}
}

// Snapshot devuelve una copia de los eventos registrados.
func (s *Sim) Snapshot() []string {
	s.mu.Lock()
	defer s.mu.Unlock()
	return append([]string(nil), s.Events...)
}

// Take devuelve y borra los eventos registrados.
func (s *Sim) Take() []string {
	s.mu.Lock()
	defer s.mu.Unlock()
	ev := s.Events
	s.Events = nil
	return ev
}

func (s *Sim) Name() string { return "simulado (no mueve nada en la PC)" }
func (s *Sim) Caps() Caps   { return Caps{NativePen: true, Touch: !s.NoTouch} }
func (s *Sim) Monitors() ([]Monitor, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return append([]Monitor(nil), s.Mons...), nil
}

func (s *Sim) Pen(ev PenEvent) error {
	var b strings.Builder
	fmt.Fprintf(&b, "lápiz %s %.0f,%.0f", ev.Kind, ev.X, ev.Y)
	if ev.Kind == PenDown || ev.Kind == PenMove {
		fmt.Fprintf(&b, " p=%.2f", ev.Pressure)
	}
	if ev.TiltX != 0 || ev.TiltY != 0 {
		fmt.Fprintf(&b, " incl=%d,%d", ev.TiltX, ev.TiltY)
	}
	if ev.Barrel {
		b.WriteString(" botón")
	}
	if ev.Eraser {
		b.WriteString(" borrador")
	}
	if ev.Canceled {
		b.WriteString(" cancelado")
	}
	s.record(b.String())
	if s.OnPen != nil {
		s.OnPen(ev)
	}
	return nil
}

func (s *Sim) Touch(points []TouchPoint) error {
	parts := make([]string, 0, len(points))
	for _, p := range points {
		parts = append(parts, fmt.Sprintf("%d:%s@%.0f,%.0f", p.Slot, p.State, p.X, p.Y))
	}
	s.record("táctil " + strings.Join(parts, " "))
	return nil
}

func (s *Sim) Keys(evs []KeyEvent) error {
	parts := make([]string, 0, len(evs))
	for _, e := range evs {
		dir := "↓"
		if !e.Down {
			dir = "↑"
		}
		parts = append(parts, dir+keys.Format([]keys.Key{e.Key}, s.target))
	}
	s.record("teclas " + strings.Join(parts, " "))
	return nil
}

func (s *Sim) Mouse(ev MouseEvent) error {
	switch ev.Kind {
	case MouseMove:
		s.record(fmt.Sprintf("mouse mueve %+.1f,%+.1f", ev.DX, ev.DY))
	case MouseButton:
		s.record(fmt.Sprintf("mouse botón %d %v", ev.Button, ev.Down))
	case MouseScroll:
		s.record(fmt.Sprintf("mouse rueda v=%+.2f h=%+.2f", ev.DY, ev.DX))
	}
	return nil
}

func (s *Sim) Close() error { return nil }
