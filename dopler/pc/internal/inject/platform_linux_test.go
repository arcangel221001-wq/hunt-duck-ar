//go:build linux

package inject

import (
	"bytes"
	"encoding/binary"
	"fmt"
	"reflect"
	"strings"
	"testing"

	"dopler/internal/keys"
)

type rawEv struct {
	typ, code uint16
	value     int32
}

func decodeEvents(t *testing.T, b []byte) []rawEv {
	t.Helper()
	if len(b)%eventSize != 0 {
		t.Fatalf("flujo de %d bytes no es múltiplo de %d", len(b), eventSize)
	}
	var out []rawEv
	for off := 0; off < len(b); off += eventSize {
		e := b[off+eventSize-8:]
		out = append(out, rawEv{
			typ:   binary.NativeEndian.Uint16(e[0:]),
			code:  binary.NativeEndian.Uint16(e[2:]),
			value: int32(binary.NativeEndian.Uint32(e[4:])),
		})
	}
	return out
}

func fakeLinux() (*linuxPlatform, map[string]*bytes.Buffer) {
	bufs := map[string]*bytes.Buffer{"pen": {}, "touch": {}, "kbd": {}, "mouse": {}}
	dev := func(name string) *uinputDev { return &uinputDev{evWriter: evWriter{w: bufs[name]}} }
	p := &linuxPlatform{pen: dev("pen"), touch: dev("touch"), kbd: dev("kbd"), mouse: dev("mouse")}
	p.mons = []Monitor{{W: 1001, H: 1001, Primary: true}}
	p.desk = Union(p.mons)
	return p, bufs
}

func fmtEvents(evs []rawEv) string {
	var parts []string
	for _, e := range evs {
		parts = append(parts, fmt.Sprintf("%d/%#x=%d", e.typ, e.code, e.value))
	}
	return strings.Join(parts, " ")
}

func TestLinuxPenStream(t *testing.T) {
	p, bufs := fakeLinux()
	steps := []PenEvent{
		{Kind: PenEnter, X: 0, Y: 0},
		{Kind: PenDown, X: 500, Y: 1000, Pressure: 0.5, TiltX: -20, TiltY: 10, Barrel: true},
		{Kind: PenUp, X: 500, Y: 1000},
		{Kind: PenLeave, X: 500, Y: 1000},
	}
	for _, s := range steps {
		if err := p.Pen(s); err != nil {
			t.Fatal(err)
		}
	}
	got := decodeEvents(t, bufs["pen"].Bytes())
	want := []rawEv{
		{evKey, btnToolPen, 1}, {evAbs, absX, 0}, {evAbs, absY, 0}, {evAbs, absPressure, 0},
		{evAbs, absTiltX, 0}, {evAbs, absTiltY, 0}, {evKey, btnStylus, 0}, {evKey, btnStylus2, 0}, {evSyn, synReport, 0},
		{evAbs, absX, 32768}, {evAbs, absY, 65535}, {evAbs, absPressure, 32768}, {evAbs, absTiltX, -20},
		{evAbs, absTiltY, 10}, {evKey, btnStylus, 1}, {evKey, btnStylus2, 0}, {evKey, btnTouch, 1}, {evSyn, synReport, 0},
		{evAbs, absX, 32768}, {evAbs, absY, 65535}, {evAbs, absPressure, 0}, {evAbs, absTiltX, 0},
		{evAbs, absTiltY, 0}, {evKey, btnStylus, 0}, {evKey, btnStylus2, 0}, {evKey, btnTouch, 0}, {evSyn, synReport, 0},
		{evAbs, absPressure, 0}, {evKey, btnStylus, 0}, {evKey, btnStylus2, 0}, {evKey, btnToolPen, 0}, {evSyn, synReport, 0},
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("eventos:\n%s\nquería:\n%s", fmtEvents(got), fmtEvents(want))
	}
}

func TestLinuxMinimumContactPressure(t *testing.T) {
	p, bufs := fakeLinux()
	_ = p.Pen(PenEvent{Kind: PenDown, Pressure: 0.001})
	for _, e := range decodeEvents(t, bufs["pen"].Bytes()) {
		if e.typ == evAbs && e.code == absPressure && float64(e.value) < minContactPressure*pressureRange-1 {
			t.Fatalf("presión de contacto %d por debajo del umbral de libinput", e.value)
		}
	}
}

func TestLinuxTouchStream(t *testing.T) {
	p, bufs := fakeLinux()
	_ = p.Touch([]TouchPoint{{Slot: 0, State: TouchDown, X: 0, Y: 0}, {Slot: 3, State: TouchDown, X: 1000, Y: 1000}})
	_ = p.Touch([]TouchPoint{{Slot: 0, State: TouchUp}, {Slot: 3, State: TouchMove, X: 1000, Y: 0}})
	got := decodeEvents(t, bufs["touch"].Bytes())
	want := []rawEv{
		{evAbs, absMtSlot, 0}, {evAbs, absMtTrackingID, 1}, {evAbs, absMtPositionX, 0}, {evAbs, absMtPositionY, 0},
		{evAbs, absMtSlot, 3}, {evAbs, absMtTrackingID, 2}, {evAbs, absMtPositionX, 65535}, {evAbs, absMtPositionY, 65535},
		{evKey, btnTouch, 1}, {evKey, btnToolFinger, 0}, {evKey, btnToolDoubletap, 1}, {evKey, btnToolTripletap, 0},
		{evKey, btnToolQuadtap, 0}, {evKey, btnToolQuinttap, 0}, {evAbs, absX, 0}, {evAbs, absY, 0}, {evSyn, synReport, 0},
		{evAbs, absMtSlot, 0}, {evAbs, absMtTrackingID, -1},
		{evAbs, absMtSlot, 3}, {evAbs, absMtPositionX, 65535}, {evAbs, absMtPositionY, 0},
		{evKey, btnTouch, 1}, {evKey, btnToolFinger, 1}, {evKey, btnToolDoubletap, 0}, {evKey, btnToolTripletap, 0},
		{evKey, btnToolQuadtap, 0}, {evKey, btnToolQuinttap, 0}, {evAbs, absX, 65535}, {evAbs, absY, 0}, {evSyn, synReport, 0},
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("eventos:\n%s\nquería:\n%s", fmtEvents(got), fmtEvents(want))
	}
}

func TestLinuxKeysAndMouse(t *testing.T) {
	p, bufs := fakeLinux()
	_ = p.Keys([]KeyEvent{{Key: keys.Ctrl, Down: true}, {Key: keys.Z, Down: true}, {Key: keys.Z}, {Key: keys.Ctrl}})
	got := decodeEvents(t, bufs["kbd"].Bytes())
	want := []rawEv{{evKey, 29, 1}, {evSyn, 0, 0}, {evKey, 44, 1}, {evSyn, 0, 0}, {evKey, 44, 0}, {evSyn, 0, 0}, {evKey, 29, 0}, {evSyn, 0, 0}}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("teclado: %s", fmtEvents(got))
	}
	_ = p.Mouse(MouseEvent{Kind: MouseMove, DX: 0.6, DY: -0.4})
	_ = p.Mouse(MouseEvent{Kind: MouseMove, DX: 0.6, DY: -0.7})
	_ = p.Mouse(MouseEvent{Kind: MouseScroll, DY: 0.5})
	_ = p.Mouse(MouseEvent{Kind: MouseScroll, DY: 0.5})
	got = decodeEvents(t, bufs["mouse"].Bytes())
	want = []rawEv{
		{evRel, relX, 1}, {evRel, relY, -1}, {evSyn, 0, 0},
		{evRel, relWheelHiRes, 60}, {evSyn, 0, 0},
		{evRel, relWheelHiRes, 60}, {evRel, relWheel, 1}, {evSyn, 0, 0},
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("mouse: %s", fmtEvents(got))
	}
}

func TestParseXrandr(t *testing.T) {
	out := []byte("Monitors: 2\n 0: +*eDP-1 1920/344x1080/194+0+0  eDP-1\n 1: +HDMI-1 2560/597x1440/336+1920+-200  HDMI-1\n")
	got := parseXrandr(out)
	want := []Monitor{
		{X: 0, Y: 0, W: 1920, H: 1080, Primary: true, Name: "eDP-1"},
		{X: 1920, Y: -200, W: 2560, H: 1440, Name: "HDMI-1"},
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("xrandr: %+v", got)
	}
}
