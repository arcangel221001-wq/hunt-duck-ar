//go:build linux

package inject

import (
	"bufio"
	"bytes"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"math"
	"os"
	"os/exec"
	"regexp"
	"strconv"
	"syscall"
	"time"
	"unsafe"

	"dopler/internal/keys"
)

// Constantes de linux/input-event-codes.h y linux/uinput.h.
const (
	evSyn = 0x00
	evKey = 0x01
	evRel = 0x02
	evAbs = 0x03

	synReport = 0

	absX            = 0x00
	absY            = 0x01
	absPressure     = 0x18
	absTiltX        = 0x1a
	absTiltY        = 0x1b
	absMtSlot       = 0x2f
	absMtPositionX  = 0x35
	absMtPositionY  = 0x36
	absMtTrackingID = 0x39

	btnLeft          = 0x110
	btnRight         = 0x111
	btnMiddle        = 0x112
	btnToolPen       = 0x140
	btnToolRubber    = 0x141
	btnToolFinger    = 0x145
	btnToolQuinttap  = 0x148
	btnTouch         = 0x14a
	btnStylus        = 0x14b
	btnStylus2       = 0x14c
	btnToolDoubletap = 0x14d
	btnToolTripletap = 0x14e
	btnToolQuadtap   = 0x14f

	relX           = 0x00
	relY           = 0x01
	relHWheel      = 0x06
	relWheel       = 0x08
	relWheelHiRes  = 0x0b
	relHWheelHiRes = 0x0c

	inputPropPointer = 0x00
	inputPropDirect  = 0x01

	busVirtual = 0x06

	uiDevCreate  = 0x5501
	uiDevDestroy = 0x5502
	uiDevSetup   = 0x405c5503 // _IOW('U', 3, struct uinput_setup) — 92 bytes
	uiAbsSetup   = 0x401c5504 // _IOW('U', 4, struct uinput_abs_setup) — 28 bytes
	uiSetEvBit   = 0x40045564
	uiSetKeyBit  = 0x40045565
	uiSetRelBit  = 0x40045566
	uiSetAbsBit  = 0x40045567
	uiSetPropBit = 0x4004556e

	absRange       = 65535
	pressureRange  = 65535
	tabletWidthMM  = 250 // tamaño supuesto: solo afecta la "resolución" que ve libinput
	tabletHeightMM = 160
	// libinput decide si la punta toca usando un umbral de presión (~5 %), no
	// BTN_TOUCH: mientras hay contacto nunca bajamos de este mínimo.
	minContactPressure = 0.08
)

// eventSize es sizeof(struct input_event): timeval (2 longs) + 8 bytes.
var eventSize = int(2*unsafe.Sizeof(uintptr(0))) + 8

// evWriter acumula eventos y los escribe de una vez (un solo write por cuadro).
type evWriter struct {
	w   io.Writer
	buf []byte
}

func (d *evWriter) emit(typ, code uint16, value int32) {
	off := len(d.buf)
	d.buf = append(d.buf, make([]byte, eventSize)...)
	b := d.buf[off+eventSize-8:]
	binary.NativeEndian.PutUint16(b[0:], typ)
	binary.NativeEndian.PutUint16(b[2:], code)
	binary.NativeEndian.PutUint32(b[4:], uint32(value))
}

func (d *evWriter) syn() error {
	d.emit(evSyn, synReport, 0)
	_, err := d.w.Write(d.buf)
	d.buf = d.buf[:0]
	return err
}

func ioctl(fd uintptr, req uintptr, arg uintptr) error {
	if _, _, e := syscall.Syscall(syscall.SYS_IOCTL, fd, req, arg); e != 0 {
		return e
	}
	return nil
}

type absAxis struct {
	code     uint16
	min, max int32
	res      int32
}

type devSpec struct {
	name    string
	product uint16
	props   []uintptr
	keys    []uint16
	rels    []uint16
	abs     []absAxis
}

type uinputDev struct {
	f *os.File
	evWriter
}

func openUinput() (*os.File, error) {
	var firstErr error
	for _, p := range []string{"/dev/uinput", "/dev/input/uinput"} {
		f, err := os.OpenFile(p, os.O_WRONLY|syscall.O_NONBLOCK, 0)
		if err == nil {
			return f, nil
		}
		if firstErr == nil {
			firstErr = err
		}
	}
	return nil, firstErr
}

func createDevice(spec devSpec) (*uinputDev, error) {
	f, err := openUinput()
	if err != nil {
		return nil, err
	}
	fd := f.Fd()
	fail := func(what string, err error) (*uinputDev, error) {
		f.Close()
		return nil, fmt.Errorf("%s (%s): %w", what, spec.name, err)
	}
	for _, p := range spec.props {
		if err := ioctl(fd, uiSetPropBit, p); err != nil {
			return fail("UI_SET_PROPBIT", err)
		}
	}
	if len(spec.keys) > 0 {
		if err := ioctl(fd, uiSetEvBit, evKey); err != nil {
			return fail("UI_SET_EVBIT", err)
		}
		for _, k := range spec.keys {
			if err := ioctl(fd, uiSetKeyBit, uintptr(k)); err != nil {
				return fail("UI_SET_KEYBIT", err)
			}
		}
	}
	if len(spec.rels) > 0 {
		if err := ioctl(fd, uiSetEvBit, evRel); err != nil {
			return fail("UI_SET_EVBIT", err)
		}
		for _, r := range spec.rels {
			if err := ioctl(fd, uiSetRelBit, uintptr(r)); err != nil {
				return fail("UI_SET_RELBIT", err)
			}
		}
	}
	if len(spec.abs) > 0 {
		if err := ioctl(fd, uiSetEvBit, evAbs); err != nil {
			return fail("UI_SET_EVBIT", err)
		}
		for _, a := range spec.abs {
			if err := ioctl(fd, uiSetAbsBit, uintptr(a.code)); err != nil {
				return fail("UI_SET_ABSBIT", err)
			}
			var s [28]byte // struct uinput_abs_setup
			binary.NativeEndian.PutUint16(s[0:], a.code)
			binary.NativeEndian.PutUint32(s[8:], uint32(a.min))
			binary.NativeEndian.PutUint32(s[12:], uint32(a.max))
			binary.NativeEndian.PutUint32(s[24:], uint32(a.res))
			if err := ioctl(fd, uiAbsSetup, uintptr(unsafe.Pointer(&s[0]))); err != nil {
				return fail("UI_ABS_SETUP", err)
			}
		}
	}
	var setup [92]byte // struct uinput_setup
	binary.NativeEndian.PutUint16(setup[0:], busVirtual)
	binary.NativeEndian.PutUint16(setup[2:], 0x7A72) // "zr"
	binary.NativeEndian.PutUint16(setup[4:], spec.product)
	binary.NativeEndian.PutUint16(setup[6:], 1)
	copy(setup[8:87], spec.name)
	if err := ioctl(fd, uiDevSetup, uintptr(unsafe.Pointer(&setup[0]))); err != nil {
		return fail("UI_DEV_SETUP", err)
	}
	if err := ioctl(fd, uiDevCreate, 0); err != nil {
		return fail("UI_DEV_CREATE", err)
	}
	return &uinputDev{f: f, evWriter: evWriter{w: f}}, nil
}

func (d *uinputDev) close() {
	if d == nil || d.f == nil {
		return
	}
	_ = ioctl(d.f.Fd(), uiDevDestroy, 0)
	d.f.Close()
}

func penSpec() devSpec {
	return devSpec{
		name: "Dopler Pen", product: 1,
		keys: []uint16{btnToolPen, btnToolRubber, btnTouch, btnStylus, btnStylus2},
		abs: []absAxis{
			{code: absX, max: absRange, res: absRange / tabletWidthMM},
			{code: absY, max: absRange, res: absRange / tabletHeightMM},
			{code: absPressure, max: pressureRange},
			{code: absTiltX, min: -90, max: 90, res: 57},
			{code: absTiltY, min: -90, max: 90, res: 57},
		},
	}
}

func touchSpec() devSpec {
	return devSpec{
		name: "Dopler Touch", product: 2,
		props: []uintptr{inputPropDirect},
		keys:  []uint16{btnTouch, btnToolFinger, btnToolDoubletap, btnToolTripletap, btnToolQuadtap, btnToolQuinttap},
		abs: []absAxis{
			{code: absX, max: absRange, res: absRange / tabletWidthMM},
			{code: absY, max: absRange, res: absRange / tabletHeightMM},
			{code: absMtSlot, max: 9},
			{code: absMtTrackingID, max: 65535},
			{code: absMtPositionX, max: absRange, res: absRange / tabletWidthMM},
			{code: absMtPositionY, max: absRange, res: absRange / tabletHeightMM},
		},
	}
}

func keyboardSpec() devSpec {
	return devSpec{name: "Dopler Keyboard", product: 3, keys: keys.LinuxAll()}
}

func mouseSpec() devSpec {
	return devSpec{
		name: "Dopler Mouse", product: 4,
		props: []uintptr{inputPropPointer},
		keys:  []uint16{btnLeft, btnRight, btnMiddle},
		rels:  []uint16{relX, relY, relWheel, relHWheel, relWheelHiRes, relHWheelHiRes},
	}
}

// linuxPlatform usa cuatro dispositivos virtuales de uinput.
type linuxPlatform struct {
	pen, touch, kbd, mouse *uinputDev
	desk                   Monitor
	mons                   []Monitor
	monsAt                 time.Time
	override               *Monitor
	trackingID             int32
	remX, remY             float64
	remWheel, remHWheel    float64
	hiWheel, hiHWheel      float64
}

// NewNative crea la plataforma nativa de Linux.
func NewNative() (Platform, error) {
	p := &linuxPlatform{override: LinuxScreenOverride}
	var err error
	if p.pen, err = createDevice(penSpec()); err != nil {
		return nil, explainUinput(err)
	}
	if p.touch, err = createDevice(touchSpec()); err != nil {
		p.Close()
		return nil, explainUinput(err)
	}
	if p.kbd, err = createDevice(keyboardSpec()); err != nil {
		p.Close()
		return nil, explainUinput(err)
	}
	if p.mouse, err = createDevice(mouseSpec()); err != nil {
		p.Close()
		return nil, explainUinput(err)
	}
	p.refresh()
	return p, nil
}

func explainUinput(err error) error {
	if errors.Is(err, os.ErrPermission) || errors.Is(err, os.ErrNotExist) {
		return fmt.Errorf("%w\n  Dopler necesita /dev/uinput. Ejecuta una vez:\n"+
			"    sudo modprobe uinput\n"+
			"    echo 'KERNEL==\"uinput\", MODE=\"0660\", GROUP=\"input\", OPTIONS+=\"static_node=uinput\", TAG+=\"uaccess\"' | sudo tee /etc/udev/rules.d/99-dopler.rules\n"+
			"    sudo udevadm control --reload && sudo udevadm trigger\n"+
			"  y vuelve a abrir sesión (o ejecuta Dopler con sudo)", err)
	}
	return err
}

func (p *linuxPlatform) Name() string { return "Linux uinput (lápiz con presión, táctil, teclado)" }
func (p *linuxPlatform) Caps() Caps   { return Caps{NativePen: true, Touch: true} }

func (p *linuxPlatform) refresh() {
	if p.override != nil {
		p.mons = []Monitor{*p.override}
	} else if ms, err := xrandrMonitors(); err == nil && len(ms) > 0 {
		p.mons = ms
	} else if len(p.mons) == 0 {
		p.mons = []Monitor{{W: 1920, H: 1080, Primary: true, Name: "Escritorio (tamaño supuesto)"}}
	}
	p.desk = Union(p.mons)
	p.monsAt = time.Now()
}

func (p *linuxPlatform) Monitors() ([]Monitor, error) {
	if time.Since(p.monsAt) > 2*time.Second {
		p.refresh()
	}
	return append([]Monitor(nil), p.mons...), nil
}

var xrandrLine = regexp.MustCompile(`^\s*\d+:\s+\+?(\*?)(\S+)\s+(\d+)/\d+x(\d+)/\d+\+(-?\d+)\+(-?\d+)`)

func xrandrMonitors() ([]Monitor, error) {
	if os.Getenv("DISPLAY") == "" {
		return nil, errors.New("sin DISPLAY")
	}
	out, err := exec.Command("xrandr", "--listmonitors").Output()
	if err != nil {
		return nil, err
	}
	return parseXrandr(out), nil
}

func parseXrandr(out []byte) []Monitor {
	var ms []Monitor
	sc := bufio.NewScanner(bytes.NewReader(out))
	for sc.Scan() {
		m := xrandrLine.FindStringSubmatch(sc.Text())
		if m == nil {
			continue
		}
		w, _ := strconv.Atoi(m[3])
		h, _ := strconv.Atoi(m[4])
		x, _ := strconv.Atoi(m[5])
		y, _ := strconv.Atoi(m[6])
		ms = append(ms, Monitor{X: x, Y: y, W: w, H: h, Primary: m[1] == "*", Name: m[2]})
	}
	return ms
}

// toAbs convierte píxeles del escritorio al rango absoluto del dispositivo
// (que el compositor estira sobre todo el escritorio).
func (p *linuxPlatform) toAbs(x, y float64) (int32, int32) {
	d := p.desk
	ax := (x - float64(d.X)) / float64(max(d.W-1, 1)) * absRange
	ay := (y - float64(d.Y)) / float64(max(d.H-1, 1)) * absRange
	return int32(math.Round(clampF(ax, 0, absRange))), int32(math.Round(clampF(ay, 0, absRange)))
}

func clampF(v, lo, hi float64) float64 { return math.Max(lo, math.Min(hi, v)) }

func b2i(b bool) int32 {
	if b {
		return 1
	}
	return 0
}

func (p *linuxPlatform) Pen(ev PenEvent) error {
	d := p.pen
	x, y := p.toAbs(ev.X, ev.Y)
	tool := uint16(btnToolPen)
	if ev.Eraser {
		tool = btnToolRubber
	}
	pressure := int32(0)
	if ev.Kind == PenDown || ev.Kind == PenMove {
		pressure = int32(math.Round(clampF(math.Max(ev.Pressure, minContactPressure), 0, 1) * pressureRange))
	}
	switch ev.Kind {
	case PenLeave:
		d.emit(evAbs, absPressure, 0)
		d.emit(evKey, btnStylus, 0)
		d.emit(evKey, btnStylus2, 0)
		d.emit(evKey, tool, 0)
		return d.syn()
	case PenEnter:
		d.emit(evKey, tool, 1)
	}
	d.emit(evAbs, absX, x)
	d.emit(evAbs, absY, y)
	d.emit(evAbs, absPressure, pressure)
	d.emit(evAbs, absTiltX, int32(ev.TiltX))
	d.emit(evAbs, absTiltY, int32(ev.TiltY))
	d.emit(evKey, btnStylus, b2i(ev.Barrel))
	d.emit(evKey, btnStylus2, b2i(ev.Barrel2))
	switch ev.Kind {
	case PenDown:
		d.emit(evKey, btnTouch, 1)
	case PenUp:
		d.emit(evKey, btnTouch, 0)
	}
	return d.syn()
}

func (p *linuxPlatform) Touch(points []TouchPoint) error {
	d := p.touch
	active := 0
	firstX, firstY := int32(-1), int32(-1)
	for _, pt := range points {
		x, y := p.toAbs(pt.X, pt.Y)
		d.emit(evAbs, absMtSlot, int32(pt.Slot))
		switch pt.State {
		case TouchDown:
			p.trackingID = (p.trackingID + 1) & 0xFFFF
			d.emit(evAbs, absMtTrackingID, p.trackingID)
			fallthrough
		case TouchMove:
			d.emit(evAbs, absMtPositionX, x)
			d.emit(evAbs, absMtPositionY, y)
			active++
			if firstX < 0 {
				firstX, firstY = x, y
			}
		case TouchUp, TouchCancel:
			d.emit(evAbs, absMtTrackingID, -1)
		}
	}
	d.emit(evKey, btnTouch, b2i(active > 0))
	tools := []uint16{btnToolFinger, btnToolDoubletap, btnToolTripletap, btnToolQuadtap, btnToolQuinttap}
	for i, t := range tools {
		on := active == i+1 || (i == len(tools)-1 && active > len(tools))
		d.emit(evKey, t, b2i(on))
	}
	if firstX >= 0 {
		d.emit(evAbs, absX, firstX)
		d.emit(evAbs, absY, firstY)
	}
	return d.syn()
}

func (p *linuxPlatform) Keys(evs []KeyEvent) error {
	d := p.kbd
	for _, e := range evs {
		code, ok := keys.Linux(e.Key)
		if !ok {
			continue
		}
		d.emit(evKey, code, b2i(e.Down))
		// Un SYN por tecla: algunas aplicaciones ignoran combinaciones que
		// llegan en un mismo cuadro.
		if err := d.syn(); err != nil {
			return err
		}
	}
	return nil
}

func (p *linuxPlatform) Mouse(ev MouseEvent) error {
	d := p.mouse
	switch ev.Kind {
	case MouseMove:
		p.remX += ev.DX
		p.remY += ev.DY
		dx, dy := math.Trunc(p.remX), math.Trunc(p.remY)
		p.remX -= dx
		p.remY -= dy
		if dx == 0 && dy == 0 {
			return nil
		}
		d.emit(evRel, relX, int32(dx))
		d.emit(evRel, relY, int32(dy))
	case MouseButton:
		code := map[int]uint16{1: btnLeft, 2: btnRight, 3: btnMiddle}[ev.Button]
		if code == 0 {
			return nil
		}
		d.emit(evKey, code, b2i(ev.Down))
	case MouseScroll:
		// Alta resolución (120 por muesca) y la rueda clásica cuando se completa una muesca.
		p.hiWheel += ev.DY * 120
		p.hiHWheel += ev.DX * 120
		hv, hh := math.Trunc(p.hiWheel), math.Trunc(p.hiHWheel)
		p.hiWheel -= hv
		p.hiHWheel -= hh
		if hv != 0 {
			d.emit(evRel, relWheelHiRes, int32(hv))
		}
		if hh != 0 {
			d.emit(evRel, relHWheelHiRes, int32(hh))
		}
		p.remWheel += hv
		p.remHWheel += hh
		if n := math.Trunc(p.remWheel / 120); n != 0 {
			d.emit(evRel, relWheel, int32(n))
			p.remWheel -= n * 120
		}
		if n := math.Trunc(p.remHWheel / 120); n != 0 {
			d.emit(evRel, relHWheel, int32(n))
			p.remHWheel -= n * 120
		}
		if hv == 0 && hh == 0 {
			return nil
		}
	}
	return d.syn()
}

func (p *linuxPlatform) Close() error {
	p.pen.close()
	p.touch.close()
	p.kbd.close()
	p.mouse.close()
	return nil
}
