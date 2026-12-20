//go:build windows

package inject

import (
	"errors"
	"fmt"
	"math"
	"strings"
	"sync"
	"syscall"
	"unsafe"

	"dopler/internal/keys"
)

var (
	user32   = syscall.NewLazyDLL("user32.dll")
	kernel32 = syscall.NewLazyDLL("kernel32.dll")

	procCreateSyntheticPointerDevice  = user32.NewProc("CreateSyntheticPointerDevice")
	procInjectSyntheticPointerInput   = user32.NewProc("InjectSyntheticPointerInput")
	procDestroySyntheticPointerDevice = user32.NewProc("DestroySyntheticPointerDevice")
	procSendInput                     = user32.NewProc("SendInput")
	procMapVirtualKeyW                = user32.NewProc("MapVirtualKeyW")
	procEnumDisplayMonitors           = user32.NewProc("EnumDisplayMonitors")
	procGetMonitorInfoW               = user32.NewProc("GetMonitorInfoW")
	procSetProcessDpiAwarenessContext = user32.NewProc("SetProcessDpiAwarenessContext")
	procSetProcessDPIAware            = user32.NewProc("SetProcessDPIAware")
	procGetCursorPos                  = user32.NewProc("GetCursorPos")
	procGetSystemMetrics              = user32.NewProc("GetSystemMetrics")
	procSetThreadPriority             = kernel32.NewProc("SetThreadPriority")
	procGetCurrentThread              = kernel32.NewProc("GetCurrentThread")
	procSetPriorityClass              = kernel32.NewProc("SetPriorityClass")
	procGetCurrentProcess             = kernel32.NewProc("GetCurrentProcess")
)

// Constantes de winuser.h (verificadas contra los encabezados de mingw-w64).
const (
	ptTouch = 2
	ptPen   = 3

	pointerFeedbackDefault  = 1
	pointerFeedbackIndirect = 2
	pointerFeedbackNone     = 3

	pointerFlagInRange      = 0x00000002
	pointerFlagInContact    = 0x00000004
	pointerFlagFirstButton  = 0x00000010
	pointerFlagSecondButton = 0x00000020
	pointerFlagPrimary      = 0x00002000
	pointerFlagCanceled     = 0x00008000
	pointerFlagDown         = 0x00010000
	pointerFlagUpdate       = 0x00020000
	pointerFlagUp           = 0x00040000

	penFlagBarrel   = 0x1
	penFlagInverted = 0x2
	penFlagEraser   = 0x4

	penMaskPressure = 0x1
	penMaskTiltX    = 0x4
	penMaskTiltY    = 0x8

	touchMaskContactArea = 0x1
	touchMaskOrientation = 0x2
	touchMaskPressure    = 0x4

	changeFirstDown  = 1
	changeFirstUp    = 2
	changeSecondDown = 3
	changeSecondUp   = 4

	inputMouse    = 0
	inputKeyboard = 1

	keyeventfExtended = 0x1
	keyeventfKeyUp    = 0x2

	mouseeventfMove        = 0x0001
	mouseeventfLeftDown    = 0x0002
	mouseeventfLeftUp      = 0x0004
	mouseeventfRightDown   = 0x0008
	mouseeventfRightUp     = 0x0010
	mouseeventfMiddleDown  = 0x0020
	mouseeventfMiddleUp    = 0x0040
	mouseeventfWheel       = 0x0800
	mouseeventfHWheel      = 0x1000
	mouseeventfVirtualDesk = 0x4000
	mouseeventfAbsolute    = 0x8000

	smXVirtualScreen  = 76
	smYVirtualScreen  = 77
	smCXVirtualScreen = 78
	smCYVirtualScreen = 79

	monitorInfoFPrimary = 1

	errorInvalidParameter = 87

	vkMask = 0xE8 // tecla sin asignar: evita que soltar Alt/Win abra menús
)

type point struct{ X, Y int32 }
type rect struct{ Left, Top, Right, Bottom int32 }

// POINTER_INFO (96 bytes en 64 bits).
type pointerInfo struct {
	pointerType           uint32
	pointerID             uint32
	frameID               uint32
	pointerFlags          uint32
	sourceDevice          uintptr
	hwndTarget            uintptr
	ptPixelLocation       point
	ptHimetricLocation    point
	ptPixelLocationRaw    point
	ptHimetricLocationRaw point
	dwTime                uint32
	historyCount          uint32
	inputData             int32
	dwKeyStates           uint32
	performanceCount      uint64
	buttonChangeType      uint32
	_                     uint32
}

// POINTER_PEN_INFO (120 bytes).
type pointerPenInfo struct {
	pointerInfo pointerInfo
	penFlags    uint32
	penMask     uint32
	pressure    uint32
	rotation    uint32
	tiltX       int32
	tiltY       int32
}

// POINTER_TOUCH_INFO (144 bytes).
type pointerTouchInfo struct {
	pointerInfo  pointerInfo
	touchFlags   uint32
	touchMask    uint32
	rcContact    rect
	rcContactRaw rect
	orientation  uint32
	pressure     uint32
}

// POINTER_TYPE_INFO (152 bytes): tipo + unión alineada a 8.
type pointerTypeInfo struct {
	typ   uint32
	_     uint32
	union [18]uint64
}

func (p *pointerTypeInfo) pen() *pointerPenInfo {
	return (*pointerPenInfo)(unsafe.Pointer(&p.union[0]))
}
func (p *pointerTypeInfo) touch() *pointerTouchInfo {
	return (*pointerTouchInfo)(unsafe.Pointer(&p.union[0]))
}

type keybdInput struct {
	wVk         uint16
	wScan       uint16
	dwFlags     uint32
	time        uint32
	dwExtraInfo uintptr
}

type mouseInput struct {
	dx, dy      int32
	mouseData   uint32
	dwFlags     uint32
	time        uint32
	dwExtraInfo uintptr
}

// INPUT (40 bytes).
type input struct {
	typ   uint32
	_     uint32
	union [4]uint64
}

func keyboardInput(k keybdInput) input {
	in := input{typ: inputKeyboard}
	*(*keybdInput)(unsafe.Pointer(&in.union[0])) = k
	return in
}

func mouseInputOf(m mouseInput) input {
	in := input{typ: inputMouse}
	*(*mouseInput)(unsafe.Pointer(&in.union[0])) = m
	return in
}

type monitorInfoEx struct {
	cbSize    uint32
	rcMonitor rect
	rcWork    rect
	dwFlags   uint32
	szDevice  [32]uint16
}

// Si algún tamaño no coincide con el de Windows, esto no compila.
var (
	_ [96]byte  = [unsafe.Sizeof(pointerInfo{})]byte{}
	_ [120]byte = [unsafe.Sizeof(pointerPenInfo{})]byte{}
	_ [144]byte = [unsafe.Sizeof(pointerTouchInfo{})]byte{}
	_ [152]byte = [unsafe.Sizeof(pointerTypeInfo{})]byte{}
	_ [24]byte  = [unsafe.Sizeof(keybdInput{})]byte{}
	_ [32]byte  = [unsafe.Sizeof(mouseInput{})]byte{}
	_ [40]byte  = [unsafe.Sizeof(input{})]byte{}
	_ [104]byte = [unsafe.Sizeof(monitorInfoEx{})]byte{}
	_ [88]byte  = [unsafe.Offsetof(pointerInfo{}.buttonChangeType)]byte{}
	_ [104]byte = [unsafe.Offsetof(pointerTouchInfo{}.rcContact)]byte{}
)

func init() {
	// Coordenadas en píxeles físicos aunque Windows tenga escala (125 %, 150 %...).
	if procSetProcessDpiAwarenessContext.Find() == nil {
		const perMonitorAwareV2 = ^uintptr(3) // DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 (-4)
		if r, _, _ := procSetProcessDpiAwarenessContext.Call(perMonitorAwareV2); r == 0 {
			procSetProcessDPIAware.Call()
		}
	} else if procSetProcessDPIAware.Find() == nil {
		procSetProcessDPIAware.Call()
	}
	// Un poco más de prioridad para el proceso (no "tiempo real").
	const aboveNormal = 0x00008000
	if h, _, _ := procGetCurrentProcess.Call(); h != 0 {
		procSetPriorityClass.Call(h, aboveNormal)
	}
}

func raiseThreadPriority() {
	const threadPriorityHighest = 2
	if h, _, _ := procGetCurrentThread.Call(); h != 0 {
		procSetThreadPriority.Call(h, threadPriorityHighest)
	}
}

type winPlatform struct {
	penDev, touchDev uintptr
	penButton        uint32 // FIRSTBUTTON o SECONDBUTTON mientras toca
	compat           int    // 0 completo; 1 sin banderas de botón; 2 además sin PRIMARY
	primarySlot      int
	activeTouch      [10]bool
	soloMod          map[keys.Key]bool
	scrollV, scrollH float64
	remX, remY       float64
	mouseFallbackBtn int
}

// NewNative crea la plataforma nativa de Windows.
func NewNative() (Platform, error) {
	w := &winPlatform{primarySlot: -1, soloMod: map[keys.Key]bool{}}
	if procCreateSyntheticPointerDevice.Find() != nil || procInjectSyntheticPointerInput.Find() != nil {
		// Windows anterior a 10 (1809): el lápiz se emula como mouse sin presión.
		return w, nil
	}
	feedback := uintptr(pointerFeedbackDefault)
	switch strings.ToLower(PenFeedback) {
	case "indirecto", "indirect":
		feedback = pointerFeedbackIndirect
	case "ninguno", "none":
		feedback = pointerFeedbackNone
	}
	pen, _, err := procCreateSyntheticPointerDevice.Call(ptPen, 1, feedback)
	if pen == 0 {
		return nil, fmt.Errorf("no se pudo crear el lápiz virtual de Windows: %v", err)
	}
	w.penDev = pen
	touch, _, err := procCreateSyntheticPointerDevice.Call(ptTouch, 10, pointerFeedbackDefault)
	if touch == 0 {
		// Sin táctil se puede seguir usando el lápiz.
		w.touchDev = 0
		_ = err
	} else {
		w.touchDev = touch
	}
	return w, nil
}

func (w *winPlatform) Name() string {
	if w.penDev == 0 {
		return "Windows (modo compatible: lápiz como mouse, sin presión; actualiza a Windows 10 1809 o posterior)"
	}
	return "Windows Ink (lápiz con presión e inclinación, táctil de 10 puntos)"
}

func (w *winPlatform) Caps() Caps { return Caps{NativePen: w.penDev != 0, Touch: w.touchDev != 0} }

// --- Monitores -------------------------------------------------------------

var (
	monMu       sync.Mutex
	monList     []Monitor
	monCallback = syscall.NewCallback(enumMonitorProc) // se crea una sola vez
)

func enumMonitorProc(hmon, hdc, lprect, lparam uintptr) uintptr {
	var mi monitorInfoEx
	mi.cbSize = uint32(unsafe.Sizeof(mi))
	if r, _, _ := procGetMonitorInfoW.Call(hmon, uintptr(unsafe.Pointer(&mi))); r == 0 {
		return 1
	}
	name := syscall.UTF16ToString(mi.szDevice[:])
	if i := strings.LastIndex(strings.ToUpper(name), "DISPLAY"); i >= 0 {
		name = "Pantalla " + name[i+len("DISPLAY"):]
	}
	monList = append(monList, Monitor{
		X: int(mi.rcMonitor.Left), Y: int(mi.rcMonitor.Top),
		W: int(mi.rcMonitor.Right - mi.rcMonitor.Left), H: int(mi.rcMonitor.Bottom - mi.rcMonitor.Top),
		Primary: mi.dwFlags&monitorInfoFPrimary != 0, Name: name,
	})
	return 1
}

func (w *winPlatform) Monitors() ([]Monitor, error) {
	monMu.Lock()
	defer monMu.Unlock()
	monList = monList[:0]
	r, _, err := procEnumDisplayMonitors.Call(0, 0, monCallback, 0)
	if r == 0 {
		return nil, err
	}
	return append([]Monitor(nil), monList...), nil
}

// --- Lápiz -----------------------------------------------------------------

func toPoint(x, y float64) point {
	return point{X: int32(math.Round(x)), Y: int32(math.Round(y))}
}

func (w *winPlatform) Pen(ev PenEvent) error {
	if w.penDev == 0 {
		return w.penAsMouse(ev)
	}
	var flags, change uint32
	switch ev.Kind {
	case PenEnter, PenHover:
		flags = pointerFlagInRange | pointerFlagUpdate
	case PenDown:
		w.penButton, change = pointerFlagFirstButton, changeFirstDown
		if ev.Barrel {
			w.penButton, change = pointerFlagSecondButton, changeSecondDown
		}
		flags = pointerFlagInRange | pointerFlagInContact | pointerFlagDown | w.penButton
	case PenMove:
		flags = pointerFlagInRange | pointerFlagInContact | pointerFlagUpdate | w.penButton
	case PenUp:
		change = changeFirstUp
		if w.penButton == pointerFlagSecondButton {
			change = changeSecondUp
		}
		flags = pointerFlagInRange | pointerFlagUp
		if ev.Canceled {
			flags |= pointerFlagCanceled
		}
		w.penButton = 0
	case PenLeave:
		flags = pointerFlagUpdate // sin INRANGE: el lápiz salió del alcance
	}
	var penFlags uint32
	if ev.Barrel {
		penFlags |= penFlagBarrel
	}
	if ev.Eraser {
		penFlags |= penFlagInverted
		if ev.Kind == PenDown || ev.Kind == PenMove {
			penFlags |= penFlagEraser
		}
	}
	pressure := uint32(0)
	if ev.Kind == PenDown || ev.Kind == PenMove {
		pressure = uint32(math.Round(math.Max(0, math.Min(1, ev.Pressure)) * 1024))
	}
	for {
		var info pointerTypeInfo
		info.typ = ptPen
		pi := info.pen()
		f := flags
		ch := change
		if w.compat >= 1 {
			f &^= pointerFlagFirstButton | pointerFlagSecondButton
			ch = 0
		}
		if w.compat < 2 {
			f |= pointerFlagPrimary
		}
		pi.pointerInfo.pointerType = ptPen
		pi.pointerInfo.pointerID = 0
		pi.pointerInfo.pointerFlags = f
		pi.pointerInfo.ptPixelLocation = toPoint(ev.X, ev.Y)
		pi.pointerInfo.ptPixelLocationRaw = pi.pointerInfo.ptPixelLocation
		pi.pointerInfo.buttonChangeType = ch
		pi.penFlags = penFlags
		pi.penMask = penMaskPressure | penMaskTiltX | penMaskTiltY
		pi.pressure = pressure
		pi.tiltX = int32(ev.TiltX)
		pi.tiltY = int32(ev.TiltY)
		r, _, err := procInjectSyntheticPointerInput.Call(w.penDev, uintptr(unsafe.Pointer(&info)), 1)
		if r != 0 {
			return nil
		}
		// Algunas versiones de Windows rechazan ciertas banderas en entrada
		// sintética: se reintenta con un conjunto más simple.
		var errno syscall.Errno
		if errors.As(err, &errno) && errno == errorInvalidParameter && w.compat < 2 {
			w.compat++
			continue
		}
		return err
	}
}

// penAsMouse emula el lápiz con el mouse (Windows sin entrada sintética).
func (w *winPlatform) penAsMouse(ev PenEvent) error {
	if err := w.moveAbsolute(ev.X, ev.Y); err != nil {
		return err
	}
	switch ev.Kind {
	case PenDown:
		flag := uint32(mouseeventfLeftDown)
		w.mouseFallbackBtn = mouseeventfLeftUp
		if ev.Barrel {
			flag, w.mouseFallbackBtn = mouseeventfRightDown, mouseeventfRightUp
		}
		return sendInputs(mouseInputOf(mouseInput{dwFlags: flag}))
	case PenUp:
		if w.mouseFallbackBtn != 0 {
			flag := uint32(w.mouseFallbackBtn)
			w.mouseFallbackBtn = 0
			return sendInputs(mouseInputOf(mouseInput{dwFlags: flag}))
		}
	}
	return nil
}

// --- Táctil ----------------------------------------------------------------

func (w *winPlatform) Touch(points []TouchPoint) error {
	if w.touchDev == 0 {
		return ErrUnsupported
	}
	infos := make([]pointerTypeInfo, len(points))
	anyActive := false
	for _, a := range w.activeTouch {
		anyActive = anyActive || a
	}
	for i, p := range points {
		if p.Slot < 0 || p.Slot >= len(w.activeTouch) {
			return fmt.Errorf("contacto %d fuera de rango", p.Slot)
		}
		var flags uint32
		switch p.State {
		case TouchDown:
			flags = pointerFlagDown | pointerFlagInRange | pointerFlagInContact
			if !anyActive && w.primarySlot < 0 {
				w.primarySlot = p.Slot
			}
			w.activeTouch[p.Slot] = true
		case TouchMove:
			flags = pointerFlagUpdate | pointerFlagInRange | pointerFlagInContact
		case TouchUp:
			flags = pointerFlagUp
		case TouchCancel:
			flags = pointerFlagUp | pointerFlagCanceled
		}
		if p.Slot == w.primarySlot {
			flags |= pointerFlagPrimary
		}
		info := &infos[i]
		info.typ = ptTouch
		ti := info.touch()
		ti.pointerInfo.pointerType = ptTouch
		ti.pointerInfo.pointerID = uint32(p.Slot)
		ti.pointerInfo.pointerFlags = flags
		pt := toPoint(p.X, p.Y)
		ti.pointerInfo.ptPixelLocation = pt
		ti.pointerInfo.ptPixelLocationRaw = pt
		ti.touchMask = touchMaskContactArea | touchMaskOrientation | touchMaskPressure
		ti.rcContact = rect{pt.X - 2, pt.Y - 2, pt.X + 2, pt.Y + 2}
		ti.rcContactRaw = ti.rcContact
		ti.orientation = 90
		ti.pressure = 32000
	}
	r, _, err := procInjectSyntheticPointerInput.Call(w.touchDev, uintptr(unsafe.Pointer(&infos[0])), uintptr(len(infos)))
	// Actualizar el estado aunque falle, para no quedar desincronizados.
	for _, p := range points {
		if p.State == TouchUp || p.State == TouchCancel {
			w.activeTouch[p.Slot] = false
			if p.Slot == w.primarySlot {
				w.primarySlot = -1
			}
		}
	}
	if r == 0 {
		return err
	}
	return nil
}

// --- Teclado ---------------------------------------------------------------

func sendInputs(ins ...input) error {
	if len(ins) == 0 {
		return nil
	}
	n, _, err := procSendInput.Call(uintptr(len(ins)), uintptr(unsafe.Pointer(&ins[0])), unsafe.Sizeof(ins[0]))
	if int(n) != len(ins) {
		return fmt.Errorf("SendInput insertó %d de %d eventos: %v", n, len(ins), err)
	}
	return nil
}

func (w *winPlatform) Keys(evs []KeyEvent) error {
	ins := make([]input, 0, len(evs)+2)
	for _, e := range evs {
		wk, ok := keys.Windows(e.Key)
		if !ok {
			continue
		}
		if e.Down {
			if e.Key == keys.Alt || e.Key == keys.Meta {
				w.soloMod[e.Key] = true
			} else if !e.Key.IsModifier() {
				clear(w.soloMod)
			}
		} else if w.soloMod[e.Key] {
			// Alt o Win se soltaron sin otra tecla en medio: una tecla neutra
			// evita que se abra el menú de la ventana o el menú Inicio.
			delete(w.soloMod, e.Key)
			ins = append(ins,
				keyboardInput(keybdInput{wVk: vkMask}),
				keyboardInput(keybdInput{wVk: vkMask, dwFlags: keyeventfKeyUp}))
		}
		scan, _, _ := procMapVirtualKeyW.Call(uintptr(wk.VK), 0) // MAPVK_VK_TO_VSC
		var flags uint32
		if wk.Extended {
			flags |= keyeventfExtended
		}
		if !e.Down {
			flags |= keyeventfKeyUp
		}
		ins = append(ins, keyboardInput(keybdInput{wVk: wk.VK, wScan: uint16(scan), dwFlags: flags}))
	}
	return sendInputs(ins...)
}

// --- Mouse (modo touchpad) -------------------------------------------------

func virtualDesk() (x, y, w, h float64) {
	gx, _, _ := procGetSystemMetrics.Call(smXVirtualScreen)
	gy, _, _ := procGetSystemMetrics.Call(smYVirtualScreen)
	gw, _, _ := procGetSystemMetrics.Call(smCXVirtualScreen)
	gh, _, _ := procGetSystemMetrics.Call(smCYVirtualScreen)
	return float64(int32(gx)), float64(int32(gy)), float64(int32(gw)), float64(int32(gh))
}

func (w *winPlatform) moveAbsolute(x, y float64) error {
	vx, vy, vw, vh := virtualDesk()
	if vw < 2 || vh < 2 {
		return errors.New("escritorio virtual inválido")
	}
	nx := int32(math.Round((x - vx) * 65535 / (vw - 1)))
	ny := int32(math.Round((y - vy) * 65535 / (vh - 1)))
	return sendInputs(mouseInputOf(mouseInput{dx: nx, dy: ny, dwFlags: mouseeventfMove | mouseeventfAbsolute | mouseeventfVirtualDesk}))
}

func (w *winPlatform) Mouse(ev MouseEvent) error {
	switch ev.Kind {
	case MouseMove:
		var p point
		if r, _, err := procGetCursorPos.Call(uintptr(unsafe.Pointer(&p))); r == 0 {
			return err
		}
		w.remX += ev.DX
		w.remY += ev.DY
		dx, dy := math.Trunc(w.remX), math.Trunc(w.remY)
		w.remX -= dx
		w.remY -= dy
		if dx == 0 && dy == 0 {
			return nil
		}
		vx, vy, vw, vh := virtualDesk()
		x := math.Max(vx, math.Min(vx+vw-1, float64(p.X)+dx))
		y := math.Max(vy, math.Min(vy+vh-1, float64(p.Y)+dy))
		return w.moveAbsolute(x, y)
	case MouseButton:
		down := map[int]uint32{1: mouseeventfLeftDown, 2: mouseeventfRightDown, 3: mouseeventfMiddleDown}
		up := map[int]uint32{1: mouseeventfLeftUp, 2: mouseeventfRightUp, 3: mouseeventfMiddleUp}
		flag := up[ev.Button]
		if ev.Down {
			flag = down[ev.Button]
		}
		if flag == 0 {
			return nil
		}
		return sendInputs(mouseInputOf(mouseInput{dwFlags: flag}))
	case MouseScroll:
		w.scrollV += ev.DY * 120
		w.scrollH += ev.DX * 120
		var ins []input
		if v := math.Trunc(w.scrollV); v != 0 {
			w.scrollV -= v
			ins = append(ins, mouseInputOf(mouseInput{mouseData: uint32(int32(v)), dwFlags: mouseeventfWheel}))
		}
		if h := math.Trunc(w.scrollH); h != 0 {
			w.scrollH -= h
			ins = append(ins, mouseInputOf(mouseInput{mouseData: uint32(int32(h)), dwFlags: mouseeventfHWheel}))
		}
		return sendInputs(ins...)
	}
	return nil
}

func (w *winPlatform) Close() error {
	if w.penDev != 0 {
		procDestroySyntheticPointerDevice.Call(w.penDev)
		w.penDev = 0
	}
	if w.touchDev != 0 {
		procDestroySyntheticPointerDevice.Call(w.touchDev)
		w.touchDev = 0
	}
	return nil
}
