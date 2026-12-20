//go:build darwin && cgo

package inject

/*
#cgo LDFLAGS: -framework ApplicationServices -framework CoreFoundation
#include <ApplicationServices/ApplicationServices.h>

static const int64_t doplerDevice = 0x7A72;

static void doplerMouse(CGEventType type, double x, double y, CGMouseButton button,
                       int tablet, double pressure, double tiltX, double tiltY) {
	CGEventRef e = CGEventCreateMouseEvent(NULL, type, CGPointMake(x, y), button);
	if (!e) return;
	if (tablet) {
		CGEventSetIntegerValueField(e, kCGMouseEventSubtype, kCGEventMouseSubtypeTabletPoint);
		CGEventSetDoubleValueField(e, kCGMouseEventPressure, pressure);
		CGEventSetDoubleValueField(e, kCGTabletEventPointPressure, pressure);
		CGEventSetDoubleValueField(e, kCGTabletEventTiltX, tiltX);
		CGEventSetDoubleValueField(e, kCGTabletEventTiltY, tiltY);
		CGEventSetIntegerValueField(e, kCGTabletEventDeviceID, doplerDevice);
	}
	CGEventPost(kCGHIDEventTap, e);
	CFRelease(e);
}

static void doplerProximity(int enter, int eraser) {
	CGEventRef e = CGEventCreate(NULL);
	if (!e) return;
	CGEventSetType(e, kCGEventTabletProximity);
	CGEventSetIntegerValueField(e, kCGTabletProximityEventEnterProximity, enter);
	CGEventSetIntegerValueField(e, kCGTabletProximityEventPointerType, eraser ? 3 : 1);
	CGEventSetIntegerValueField(e, kCGTabletProximityEventDeviceID, doplerDevice);
	CGEventSetIntegerValueField(e, kCGTabletProximityEventSystemTabletID, 1);
	CGEventSetIntegerValueField(e, kCGTabletProximityEventCapabilityMask, 0x0547);
	CGEventPost(kCGHIDEventTap, e);
	CFRelease(e);
}

static void doplerKey(CGKeyCode code, int down, CGEventFlags flags) {
	CGEventRef e = CGEventCreateKeyboardEvent(NULL, code, down ? true : false);
	if (!e) return;
	CGEventSetFlags(e, flags);
	CGEventPost(kCGHIDEventTap, e);
	CFRelease(e);
}

static void doplerScroll(int32_t dy, int32_t dx) {
	CGEventRef e = CGEventCreateScrollWheelEvent(NULL, kCGScrollEventUnitPixel, 2, dy, dx);
	if (!e) return;
	CGEventPost(kCGHIDEventTap, e);
	CFRelease(e);
}

static void doplerCursor(double *x, double *y) {
	CGEventRef e = CGEventCreate(NULL);
	CGPoint p = CGEventGetLocation(e);
	CFRelease(e);
	*x = p.x; *y = p.y;
}

static int doplerDisplays(double *rects, int *primary, int max) {
	CGDirectDisplayID ids[16];
	uint32_t n = 0;
	if (CGGetActiveDisplayList(16, ids, &n) != kCGErrorSuccess) return 0;
	if ((int)n > max) n = max;
	CGDirectDisplayID main = CGMainDisplayID();
	for (uint32_t i = 0; i < n; i++) {
		CGRect r = CGDisplayBounds(ids[i]);
		rects[i*4+0] = r.origin.x; rects[i*4+1] = r.origin.y;
		rects[i*4+2] = r.size.width; rects[i*4+3] = r.size.height;
		primary[i] = ids[i] == main;
	}
	return (int)n;
}

static int doplerTrusted(void) { return AXIsProcessTrusted(); }
*/
import "C"

import (
	"fmt"
	"math"

	"dopler/internal/keys"
)

// macPlatform es EXPERIMENTAL: usa eventos de mouse con datos de tableta, que
// la mayoría de las apps de dibujo de macOS leen como presión.
type macPlatform struct {
	button     C.CGMouseButton
	flags      C.CGEventFlags
	remX, remY float64
	scrollV    float64
	scrollH    float64
}

// NewNative crea la plataforma de macOS.
func NewNative() (Platform, error) {
	if C.doplerTrusted() == 0 {
		return nil, fmt.Errorf("macOS no permite controlar el equipo: abre Configuración del Sistema → " +
			"Privacidad y seguridad → Accesibilidad, activa la Terminal (o dopler) y vuelve a abrir Dopler")
	}
	return &macPlatform{}, nil
}

func (m *macPlatform) Name() string { return "macOS (experimental: lápiz con presión, sin táctil)" }
func (m *macPlatform) Caps() Caps   { return Caps{NativePen: true, Touch: false} }

func (m *macPlatform) Monitors() ([]Monitor, error) {
	var rects [64]C.double
	var prim [16]C.int
	n := int(C.doplerDisplays(&rects[0], &prim[0], 16))
	out := make([]Monitor, 0, n)
	for i := 0; i < n; i++ {
		out = append(out, Monitor{
			X: int(rects[i*4]), Y: int(rects[i*4+1]), W: int(rects[i*4+2]), H: int(rects[i*4+3]),
			Primary: prim[i] != 0, Name: fmt.Sprintf("Pantalla %d", i+1),
		})
	}
	return out, nil
}

func (m *macPlatform) Pen(ev PenEvent) error {
	tiltX := C.double(float64(ev.TiltX) / 90)
	tiltY := C.double(float64(ev.TiltY) / 90)
	x, y := C.double(ev.X), C.double(ev.Y)
	p := C.double(math.Max(0, math.Min(1, ev.Pressure)))
	eraser := C.int(0)
	if ev.Eraser {
		eraser = 1
	}
	switch ev.Kind {
	case PenEnter:
		C.doplerProximity(1, eraser)
		C.doplerMouse(C.kCGEventMouseMoved, x, y, C.kCGMouseButtonLeft, 1, 0, tiltX, tiltY)
	case PenHover:
		C.doplerMouse(C.kCGEventMouseMoved, x, y, C.kCGMouseButtonLeft, 1, 0, tiltX, tiltY)
	case PenDown:
		m.button = C.kCGMouseButtonLeft
		typ := C.CGEventType(C.kCGEventLeftMouseDown)
		if ev.Barrel {
			m.button, typ = C.kCGMouseButtonRight, C.kCGEventRightMouseDown
		}
		C.doplerMouse(typ, x, y, m.button, 1, p, tiltX, tiltY)
	case PenMove:
		typ := C.CGEventType(C.kCGEventLeftMouseDragged)
		if m.button == C.kCGMouseButtonRight {
			typ = C.kCGEventRightMouseDragged
		}
		C.doplerMouse(typ, x, y, m.button, 1, p, tiltX, tiltY)
	case PenUp:
		typ := C.CGEventType(C.kCGEventLeftMouseUp)
		if m.button == C.kCGMouseButtonRight {
			typ = C.kCGEventRightMouseUp
		}
		C.doplerMouse(typ, x, y, m.button, 1, 0, tiltX, tiltY)
	case PenLeave:
		C.doplerProximity(0, eraser)
	}
	return nil
}

func (m *macPlatform) Touch(points []TouchPoint) error { return ErrUnsupported }

func modMask(k keys.Key) C.CGEventFlags {
	switch k {
	case keys.Shift:
		return C.kCGEventFlagMaskShift
	case keys.Ctrl:
		return C.kCGEventFlagMaskControl
	case keys.Alt:
		return C.kCGEventFlagMaskAlternate
	case keys.Meta:
		return C.kCGEventFlagMaskCommand
	}
	return 0
}

func (m *macPlatform) Keys(evs []KeyEvent) error {
	for _, e := range evs {
		code, ok := keys.Mac(e.Key)
		if !ok {
			continue
		}
		if mask := modMask(e.Key); mask != 0 {
			if e.Down {
				m.flags |= mask
			} else {
				m.flags &^= mask
			}
		}
		down := C.int(0)
		if e.Down {
			down = 1
		}
		C.doplerKey(C.CGKeyCode(code), down, m.flags)
	}
	return nil
}

func (m *macPlatform) Mouse(ev MouseEvent) error {
	switch ev.Kind {
	case MouseMove:
		var cx, cy C.double
		C.doplerCursor(&cx, &cy)
		m.remX += ev.DX
		m.remY += ev.DY
		dx, dy := math.Trunc(m.remX), math.Trunc(m.remY)
		m.remX -= dx
		m.remY -= dy
		C.doplerMouse(C.kCGEventMouseMoved, cx+C.double(dx), cy+C.double(dy), C.kCGMouseButtonLeft, 0, 0, 0, 0)
	case MouseButton:
		var cx, cy C.double
		C.doplerCursor(&cx, &cy)
		type pair struct{ down, up C.CGEventType }
		btn := map[int]C.CGMouseButton{1: C.kCGMouseButtonLeft, 2: C.kCGMouseButtonRight, 3: C.kCGMouseButtonCenter}[ev.Button]
		types := map[int]pair{
			1: {C.kCGEventLeftMouseDown, C.kCGEventLeftMouseUp},
			2: {C.kCGEventRightMouseDown, C.kCGEventRightMouseUp},
			3: {C.kCGEventOtherMouseDown, C.kCGEventOtherMouseUp},
		}[ev.Button]
		typ := types.up
		if ev.Down {
			typ = types.down
		}
		C.doplerMouse(typ, cx, cy, btn, 0, 0, 0, 0)
	case MouseScroll:
		m.scrollV += ev.DY * 40 // píxeles por muesca
		m.scrollH += ev.DX * 40
		v, h := math.Trunc(m.scrollV), math.Trunc(m.scrollH)
		m.scrollV -= v
		m.scrollH -= h
		if v != 0 || h != 0 {
			C.doplerScroll(C.int32_t(v), C.int32_t(h))
		}
	}
	return nil
}

func (m *macPlatform) Close() error { return nil }
