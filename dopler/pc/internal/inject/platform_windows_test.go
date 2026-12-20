//go:build windows

package inject

import (
	"errors"
	"syscall"
	"testing"
	"unsafe"

	"dopler/internal/keys"
)

func cursorPos(t *testing.T) (int32, int32) {
	t.Helper()
	var p point
	if r, _, err := procGetCursorPos.Call(uintptr(unsafe.Pointer(&p))); r == 0 {
		t.Fatalf("GetCursorPos: %v", err)
	}
	return p.X, p.Y
}

// Prueba real en Windows (por ejemplo, en el runner de GitHub Actions): crea
// el lápiz y el táctil virtuales e inyecta un trazo con presión, dos dedos,
// una tecla y un movimiento del mouse. Si la sesión no tiene un escritorio
// interactivo, Windows rechaza la entrada sintética y la prueba se omite.
func TestWindowsNativeInjection(t *testing.T) {
	p, err := NewNative()
	if err != nil {
		t.Skipf("Windows no permite crear el lápiz virtual en esta sesión: %v", err)
	}
	defer p.Close()
	t.Logf("plataforma: %s (lápiz nativo: %v, táctil: %v)", p.Name(), p.Caps().NativePen, p.Caps().Touch)

	mons, err := p.Monitors()
	if err != nil || len(mons) == 0 {
		t.Fatalf("monitores: %v (%v)", mons, err)
	}
	m := mons[0]
	for _, mm := range mons {
		if mm.Primary {
			m = mm
		}
	}
	t.Logf("monitor principal: %+v", m)
	cx := float64(m.X) + float64(m.W)/2
	cy := float64(m.Y) + float64(m.H)/2

	stroke := []PenEvent{
		{Kind: PenEnter, X: cx, Y: cy},
		{Kind: PenHover, X: cx + 5, Y: cy},
		{Kind: PenDown, X: cx + 5, Y: cy, Pressure: 0.4, TiltX: 10, TiltY: -5},
		{Kind: PenMove, X: cx + 15, Y: cy + 5, Pressure: 0.7, TiltX: 12, TiltY: -4},
		{Kind: PenMove, X: cx + 25, Y: cy + 10, Pressure: 0.9},
		{Kind: PenUp, X: cx + 25, Y: cy + 10},
		{Kind: PenHover, X: cx + 30, Y: cy + 10},
	}
	for i, ev := range stroke {
		if err := p.Pen(ev); err != nil {
			var errno syscall.Errno
			if i == 0 && errors.As(err, &errno) && errno == 5 { // ERROR_ACCESS_DENIED
				t.Skipf("la sesión no acepta entrada sintética: %v", err)
			}
			t.Fatalf("lápiz %s: %v", ev.Kind, err)
		}
	}
	x, y := cursorPos(t)
	t.Logf("cursor después del trazo: %d,%d (lápiz en %.0f,%.0f)", x, y, cx+30, cy+10)
	if err := p.Pen(PenEvent{Kind: PenLeave, X: cx + 30, Y: cy + 10}); err != nil {
		t.Fatalf("lápiz sale: %v", err)
	}

	if p.Caps().Touch {
		frames := [][]TouchPoint{
			{{Slot: 0, State: TouchDown, X: cx - 100, Y: cy}, {Slot: 1, State: TouchDown, X: cx + 100, Y: cy}},
			{{Slot: 0, State: TouchMove, X: cx - 110, Y: cy}, {Slot: 1, State: TouchMove, X: cx + 110, Y: cy}},
			{{Slot: 0, State: TouchUp, X: cx - 110, Y: cy}, {Slot: 1, State: TouchUp, X: cx + 110, Y: cy}},
		}
		for i, f := range frames {
			if err := p.Touch(f); err != nil {
				t.Fatalf("táctil, cuadro %d: %v", i, err)
			}
		}
	}

	// Mayúsculas sola no escribe nada en ninguna ventana.
	if err := p.Keys([]KeyEvent{{Key: keys.Shift, Down: true}, {Key: keys.Shift, Down: false}}); err != nil {
		t.Fatalf("teclas: %v", err)
	}
	x0, y0 := cursorPos(t)
	if err := p.Mouse(MouseEvent{Kind: MouseMove, DX: 7, DY: 3}); err != nil {
		t.Fatalf("mouse: %v", err)
	}
	x1, y1 := cursorPos(t)
	t.Logf("mouse: cursor %d,%d → %d,%d", x0, y0, x1, y1)
}
