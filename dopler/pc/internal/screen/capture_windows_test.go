//go:build windows

package screen

import (
	"fmt"
	"runtime"
	"syscall"
	"testing"
	"time"
	"unsafe"
)

var (
	modKernel32          = syscall.NewLazyDLL("kernel32.dll")
	procGetModuleHandleW = modKernel32.NewProc("GetModuleHandleW")
	procRegisterClassExW = modUser32.NewProc("RegisterClassExW")
	procCreateWindowExW  = modUser32.NewProc("CreateWindowExW")
	procDestroyWindow    = modUser32.NewProc("DestroyWindow")
	procDefWindowProcW   = modUser32.NewProc("DefWindowProcW")
	procPeekMessageW     = modUser32.NewProc("PeekMessageW")
	procTranslateMessage = modUser32.NewProc("TranslateMessage")
	procDispatchMessageW = modUser32.NewProc("DispatchMessageW")
	procSetWindowPos     = modUser32.NewProc("SetWindowPos")
	procGetSystemMetrics = modUser32.NewProc("GetSystemMetrics")
	procCreateSolidBrush = modGdi32.NewProc("CreateSolidBrush")
)

type wndClassEx struct {
	Size       uint32
	Style      uint32
	WndProc    uintptr
	ClsExtra   int32
	WndExtra   int32
	Instance   uintptr
	Icon       uintptr
	Cursor     uintptr
	Background uintptr
	MenuName   *uint16
	ClassName  *uint16
	IconSm     uintptr
}

type winMsg struct {
	Hwnd    uintptr
	Message uint32
	WParam  uintptr
	LParam  uintptr
	Time    uint32
	X, Y    int32
	Private uint32
}

// colorWindow es una ventana de un solo color, siempre encima, con su propio
// hilo que atiende los mensajes de Windows.
type colorWindow struct {
	hwnd uintptr
	cmds chan func()
	quit chan struct{}
	done chan struct{}
}

func newColorWindow(t *testing.T, rgb uint32, x, y, w, h int) *colorWindow {
	t.Helper()
	cw := &colorWindow{cmds: make(chan func()), quit: make(chan struct{}), done: make(chan struct{})}
	ready := make(chan error, 1)
	go func() {
		runtime.LockOSThread()
		defer close(cw.done)
		inst, _, _ := procGetModuleHandleW.Call(0)
		// una clase por color: el color de fondo es de la clase
		name, _ := syscall.UTF16PtrFromString(fmt.Sprintf("DoplerPruebaCaptura%06X", rgb))
		// COLORREF es 0x00BBGGRR
		brush, _, _ := procCreateSolidBrush.Call(uintptr(rgb>>16&0xFF | rgb&0xFF00 | (rgb&0xFF)<<16))
		wc := wndClassEx{Size: uint32(unsafe.Sizeof(wndClassEx{})), WndProc: procDefWindowProcW.Addr(),
			Instance: inst, Background: brush, ClassName: name}
		procRegisterClassExW.Call(uintptr(unsafe.Pointer(&wc)))
		const wsExTopmost, wsExToolWindow, wsPopup, wsVisible = 0x8, 0x80, 0x80000000, 0x10000000
		hwnd, _, err := procCreateWindowExW.Call(wsExTopmost|wsExToolWindow, uintptr(unsafe.Pointer(name)), uintptr(unsafe.Pointer(name)),
			wsPopup|wsVisible, uintptr(x), uintptr(y), uintptr(w), uintptr(h), 0, 0, inst, 0)
		if hwnd == 0 {
			ready <- err
			return
		}
		cw.hwnd = hwnd
		ready <- nil
		var m winMsg
		for {
			for {
				if r, _, _ := procPeekMessageW.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0, 1); r == 0 {
					break
				}
				procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
				procDispatchMessageW.Call(uintptr(unsafe.Pointer(&m)))
			}
			select {
			case f := <-cw.cmds:
				f()
			case <-cw.quit:
				procDestroyWindow.Call(hwnd)
				return
			case <-time.After(5 * time.Millisecond):
			}
		}
	}()
	if err := <-ready; err != nil {
		t.Skipf("no se pudo crear una ventana en esta sesión: %v", err)
	}
	time.Sleep(400 * time.Millisecond) // que Windows la pinte (y termine la animación)
	return cw
}

func (cw *colorWindow) move(x, y int) {
	done := make(chan struct{})
	cw.cmds <- func() {
		const swpNoSize, swpNoZOrder, swpNoActivate = 0x1, 0x4, 0x10
		procSetWindowPos.Call(cw.hwnd, 0, uintptr(x), uintptr(y), 0, 0, swpNoSize|swpNoZOrder|swpNoActivate)
		close(done)
	}
	<-done
}

func (cw *colorWindow) close() {
	close(cw.quit)
	<-cw.done
}

func primaryRect() Rect {
	w, _, _ := procGetSystemMetrics.Call(0) // SM_CXSCREEN
	h, _, _ := procGetSystemMetrics.Call(1) // SM_CYSCREEN
	return Rect{W: int(w), H: int(h)}
}

// waitColor captura hasta ver rgb en (x, y).
func waitColor(t *testing.T, src Source, img *Image, x, y int, rgb uint32, within time.Duration) {
	t.Helper()
	deadline := time.Now().Add(within)
	var last uint32
	frames := 0
	for time.Now().Before(deadline) {
		ok, err := src.Next(img, 100*time.Millisecond)
		if err != nil {
			t.Fatalf("Next: %v", err)
		}
		if !ok {
			continue
		}
		frames++
		last = img.At(x, y) & 0xFFFFFF
		if colorDist(last, rgb) <= 4 {
			return
		}
	}
	if frames > 0 && blank(img) {
		t.Skipf("la captura llega vacía (%d imágenes): esta sesión no tiene un escritorio visible", frames)
	}
	t.Fatalf("en %d,%d se ve %06X y la ventana es %06X (%d imágenes)", x, y, last, rgb, frames)
}

func blank(img *Image) bool {
	first := img.At(0, 0)
	for y := 0; y < img.H; y += 7 {
		for x := 0; x < img.W; x += 7 {
			if img.At(x, y) != first {
				return false
			}
		}
	}
	return true
}

const testColor = 0x2E7D32

func TestCaptureGDI(t *testing.T) {
	r := primaryRect()
	t.Logf("monitor principal: %dx%d", r.W, r.H)
	cw := newColorWindow(t, testColor, 100, 120, 200, 150)
	defer cw.close()
	g, err := openGDI(r)
	if err != nil {
		t.Fatalf("GDI: %v", err)
	}
	defer g.Close()
	img := NewImage(r.W, r.H)
	waitColor(t, g, img, 200, 195, testColor, 2*time.Second)
	cw.move(400, 300)
	waitColor(t, g, img, 500, 375, testColor, 2*time.Second)
	if x, y, vis := g.Cursor(); x < -100000 || y < -100000 {
		t.Fatalf("cursor imposible: %d,%d %v", x, y, vis)
	}
}

func TestCaptureDesktopDuplication(t *testing.T) {
	r := primaryRect()
	cw := newColorWindow(t, testColor, 100, 120, 200, 150)
	defer cw.close()
	d, err := openDXGI(r)
	if err != nil {
		t.Skipf("Desktop Duplication no está disponible en esta sesión (se usará GDI): %v", err)
	}
	defer d.Close()
	img := NewImage(r.W, r.H)
	waitColor(t, d, img, 200, 195, testColor, 3*time.Second)
	// Windows solo avisa cuando algo cambia: mover la ventana debe llegar.
	cw.move(400, 300)
	waitColor(t, d, img, 500, 375, testColor, 3*time.Second)
	if c := img.At(150, 140) & 0xFFFFFF; colorDist(c, testColor) <= 4 {
		t.Logf("aviso: la zona vieja de la ventana sigue del mismo color (%06X)", c)
	}
}

func TestCaptureOpenPicksAMethod(t *testing.T) {
	r := primaryRect()
	cw := newColorWindow(t, 0x6A1B9A, 50, 60, 120, 100)
	defer cw.close()
	src, err := Open(r)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	defer src.Close()
	t.Logf("método de captura: %d (1 = Desktop Duplication, 2 = GDI)", src.Method())
	img := NewImage(r.W, r.H)
	waitColor(t, src, img, 110, 110, 0x6A1B9A, 3*time.Second)

	// También con todos los monitores juntos (GDI) y con una zona que no es
	// un monitor entero.
	sub := Rect{X: 40, Y: 50, W: 300, H: 200}
	s2, err := Open(sub)
	if err != nil {
		t.Fatalf("Open(%+v): %v", sub, err)
	}
	defer s2.Close()
	if s2.Method() != 2 {
		t.Fatalf("una zona parcial debe usar GDI, usó %d", s2.Method())
	}
	img2 := NewImage(sub.W, sub.H)
	waitColor(t, s2, img2, 110-sub.X, 110-sub.Y, 0x6A1B9A, 2*time.Second)
}

// Transmisión completa con la captura real: el primer cuadro trae la ventana.
func TestStreamerRealScreen(t *testing.T) {
	r := primaryRect()
	cw := newColorWindow(t, testColor, 100, 120, 200, 150)
	defer cw.close()
	w := newWire()
	st := NewStreamer(Open, func() Rect { return r }, w.write, t.Logf)
	st.Start(Params{MaxW: r.W, MaxH: r.H, FPS: 60, Quality: 85})
	defer st.Stop()
	rc := &receiver{t: t, w: w}
	f, _ := rc.frame(5 * time.Second)
	t.Logf("formato: %+v", rc.format)
	st.Ack(f.Frame)
	k := int(rc.format.Scale)
	got := rc.tb.img.At(200/k, 195/k) & 0xFFFFFF
	if colorDist(got, testColor) > 12 {
		if blank(rc.tb.img) {
			t.Skip("la captura llega vacía: esta sesión no tiene un escritorio visible")
		}
		t.Fatalf("la tableta ve %06X donde está la ventana (%06X)", got, testColor)
	}
}
