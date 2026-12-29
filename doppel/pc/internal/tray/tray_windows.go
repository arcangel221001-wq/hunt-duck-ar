//go:build windows

package tray

import (
	"bytes"
	"errors"
	"image/png"
	"runtime"
	"sync"
	"syscall"
	"time"
	"unsafe"
)

var (
	user32                       = syscall.NewLazyDLL("user32.dll")
	shell32                      = syscall.NewLazyDLL("shell32.dll")
	kernel32                     = syscall.NewLazyDLL("kernel32.dll")
	procShellNotifyIconW         = shell32.NewProc("Shell_NotifyIconW")
	procRegisterClassExW         = user32.NewProc("RegisterClassExW")
	procCreateWindowExW          = user32.NewProc("CreateWindowExW")
	procDestroyWindow            = user32.NewProc("DestroyWindow")
	procDefWindowProcW           = user32.NewProc("DefWindowProcW")
	procGetMessageW              = user32.NewProc("GetMessageW")
	procTranslateMessage         = user32.NewProc("TranslateMessage")
	procDispatchMessageW         = user32.NewProc("DispatchMessageW")
	procPostMessageW             = user32.NewProc("PostMessageW")
	procPostQuitMessage          = user32.NewProc("PostQuitMessage")
	procRegisterWindowMessageW   = user32.NewProc("RegisterWindowMessageW")
	procCreatePopupMenu          = user32.NewProc("CreatePopupMenu")
	procAppendMenuW              = user32.NewProc("AppendMenuW")
	procSetMenuDefaultItem       = user32.NewProc("SetMenuDefaultItem")
	procTrackPopupMenu           = user32.NewProc("TrackPopupMenu")
	procDestroyMenu              = user32.NewProc("DestroyMenu")
	procSetForegroundWindow      = user32.NewProc("SetForegroundWindow")
	procGetCursorPos             = user32.NewProc("GetCursorPos")
	procGetSystemMetrics         = user32.NewProc("GetSystemMetrics")
	procCreateIconFromResourceEx = user32.NewProc("CreateIconFromResourceEx")
	procDestroyIcon              = user32.NewProc("DestroyIcon")
	procMessageBoxW              = user32.NewProc("MessageBoxW")
	procFindWindowW              = user32.NewProc("FindWindowW")
	procGetModuleHandleW         = kernel32.NewProc("GetModuleHandleW")
)

const (
	wmNull            = 0x0000
	wmDestroy         = 0x0002
	wmClose           = 0x0010
	wmQueryEndSession = 0x0011
	wmEndSession      = 0x0016
	wmContextMenu     = 0x007B
	wmLButtonDblClk   = 0x0203
	wmUser            = 0x0400
	wmApp             = 0x8000

	wmTray    = wmApp + 1 // mensajes del icono
	wmUpdate  = wmApp + 2 // cambió el texto del icono
	wmBalloon = wmApp + 3 // aviso nuevo
	wmQuit    = wmApp + 4 // quitar el icono

	ninSelect           = wmUser + 0
	ninKeySelect        = wmUser + 1
	ninBalloonUserClick = wmUser + 5

	nimAdd        = 0
	nimModify     = 1
	nimDelete     = 2
	nimSetVersion = 4

	nifMessage  = 0x01
	nifIcon     = 0x02
	nifTip      = 0x04
	nifInfo     = 0x10
	nifShowTip  = 0x80
	niifUser    = 0x04
	niifLarge   = 0x20
	niifNoSound = 0x10

	notifyIconVersion4 = 4

	mfString    = 0x0000
	mfGrayed    = 0x0001
	mfChecked   = 0x0008
	mfSeparator = 0x0800

	tpmRightButton = 0x0002
	tpmNoNotify    = 0x0080
	tpmReturnCmd   = 0x0100

	smCxIcon   = 11
	smCxSmIcon = 49
)

// notifyIconData es NOTIFYICONDATAW (976 bytes en 64 bits, 956 en 32).
type notifyIconData struct {
	cbSize           uint32
	hWnd             uintptr
	uID              uint32
	uFlags           uint32
	uCallbackMessage uint32
	hIcon            uintptr
	szTip            [128]uint16
	dwState          uint32
	dwStateMask      uint32
	szInfo           [256]uint16
	uVersion         uint32 // también uTimeout
	szInfoTitle      [64]uint16
	dwInfoFlags      uint32
	guidItem         syscall.GUID
	hBalloonIcon     uintptr
}

type wndClassEx struct {
	cbSize        uint32
	style         uint32
	lpfnWndProc   uintptr
	cbClsExtra    int32
	cbWndExtra    int32
	hInstance     uintptr
	hIcon         uintptr
	hCursor       uintptr
	hbrBackground uintptr
	lpszMenuName  *uint16
	lpszClassName *uint16
	hIconSm       uintptr
}

type msg struct {
	hwnd    uintptr
	message uint32
	wParam  uintptr
	lParam  uintptr
	time    uint32
	pt      struct{ x, y int32 }
	private uint32
}

// Tray es el icono de Doppel junto al reloj.
type Tray struct {
	opts Options

	mu       sync.Mutex
	hwnd     uintptr
	tip      string
	balloon  struct{ title, text string }
	onBubble func()
	lastTap  time.Time

	icon, bigIcon  uintptr
	taskbarCreated uint32
	done           chan struct{}
}

var (
	classOnce sync.Once
	classErr  error
	wndProcCB uintptr
	current   *Tray // un solo icono por programa
	currentMu sync.Mutex
)

func utf16(s string) *uint16 {
	p, _ := syscall.UTF16PtrFromString(s)
	return p
}

func copyUTF16(dst []uint16, s string) {
	u, _ := syscall.UTF16FromString(s)
	if len(u) > len(dst) {
		u = u[:len(dst)]
		u[len(u)-1] = 0
	}
	for i := range dst {
		dst[i] = 0
	}
	copy(dst, u)
}

// makeIcon crea un icono de Windows a partir del dibujo (como PNG, el formato
// de los iconos desde Windows Vista).
func makeIcon(size int) uintptr {
	var buf bytes.Buffer
	if err := png.Encode(&buf, Icon(size)); err != nil {
		return 0
	}
	b := buf.Bytes()
	h, _, _ := procCreateIconFromResourceEx.Call(uintptr(unsafe.Pointer(&b[0])), uintptr(len(b)), 1, 0x00030000, uintptr(size), uintptr(size), 0)
	return h
}

func metric(i int) int {
	r, _, _ := procGetSystemMetrics.Call(uintptr(i))
	if r == 0 {
		return 16
	}
	return int(r)
}

// New pone el icono junto al reloj. Todo lo de Windows ocurre en un hilo
// propio; los métodos se pueden llamar desde cualquier gorrutina.
func New(o Options) (*Tray, error) {
	currentMu.Lock()
	if current != nil {
		currentMu.Unlock()
		return nil, errors.New("ya hay un icono")
	}
	t := &Tray{opts: o, tip: o.Tip, done: make(chan struct{})}
	current = t
	currentMu.Unlock()

	errc := make(chan error, 1)
	go t.loop(errc)
	if err := <-errc; err != nil {
		currentMu.Lock()
		current = nil
		currentMu.Unlock()
		return nil, err
	}
	return t, nil
}

func (t *Tray) loop(errc chan<- error) {
	runtime.LockOSThread()
	defer close(t.done)
	classOnce.Do(func() {
		wndProcCB = syscall.NewCallback(wndProc)
		hinst, _, _ := procGetModuleHandleW.Call(0)
		wc := wndClassEx{lpfnWndProc: wndProcCB, hInstance: hinst, lpszClassName: utf16("DoppelBandeja")}
		wc.cbSize = uint32(unsafe.Sizeof(wc))
		if r, _, e := procRegisterClassExW.Call(uintptr(unsafe.Pointer(&wc))); r == 0 {
			classErr = e
		}
	})
	if classErr != nil {
		errc <- classErr
		return
	}
	t.taskbarCreated = registerMessage("TaskbarCreated")
	hinst, _, _ := procGetModuleHandleW.Call(0)
	// Ventana de nivel superior invisible (no «solo mensajes»: esas no
	// reciben el aviso de que el Explorador se reinició).
	hwnd, _, e := procCreateWindowExW.Call(0, uintptr(unsafe.Pointer(utf16("DoppelBandeja"))), uintptr(unsafe.Pointer(utf16("Doppel"))),
		0, 0, 0, 0, 0, 0, 0, hinst, 0)
	if hwnd == 0 {
		errc <- e
		return
	}
	t.mu.Lock()
	t.hwnd = hwnd
	t.mu.Unlock()
	t.icon = makeIcon(metric(smCxSmIcon))
	t.bigIcon = makeIcon(metric(smCxIcon))
	if !t.add() {
		// El Explorador puede no estar listo todavía (al iniciar sesión):
		// se pondrá cuando avise con TaskbarCreated.
		_ = e
	}
	errc <- nil

	var m msg
	for {
		r, _, _ := procGetMessageW.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0)
		if int32(r) <= 0 {
			break
		}
		procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
		procDispatchMessageW.Call(uintptr(unsafe.Pointer(&m)))
	}
	for _, h := range []uintptr{t.icon, t.bigIcon} {
		if h != 0 {
			procDestroyIcon.Call(h)
		}
	}
	currentMu.Lock()
	if current == t {
		current = nil
	}
	currentMu.Unlock()
}

func registerMessage(name string) uint32 {
	r, _, _ := procRegisterWindowMessageW.Call(uintptr(unsafe.Pointer(utf16(name))))
	return uint32(r)
}

func (t *Tray) data(flags uint32) notifyIconData {
	d := notifyIconData{hWnd: t.hwnd, uID: 1, uFlags: flags, uCallbackMessage: wmTray, hIcon: t.icon}
	d.cbSize = uint32(unsafe.Sizeof(d))
	t.mu.Lock()
	copyUTF16(d.szTip[:], t.tip)
	t.mu.Unlock()
	return d
}

func shellNotify(action uintptr, d *notifyIconData) bool {
	r, _, _ := procShellNotifyIconW.Call(action, uintptr(unsafe.Pointer(d)))
	return r != 0
}

func (t *Tray) add() bool {
	d := t.data(nifMessage | nifIcon | nifTip | nifShowTip)
	if !shellNotify(nimAdd, &d) {
		return false
	}
	d.uVersion = notifyIconVersion4
	shellNotify(nimSetVersion, &d)
	return true
}

func wndProc(hwnd, message, wParam, lParam uintptr) uintptr {
	currentMu.Lock()
	t := current
	currentMu.Unlock()
	if t == nil || t.hwnd != hwnd {
		r, _, _ := procDefWindowProcW.Call(hwnd, message, wParam, lParam)
		return r
	}
	switch uint32(message) {
	case wmTray:
		switch uint32(lParam & 0xFFFF) {
		case ninSelect, ninKeySelect, wmLButtonDblClk:
			t.tap()
		case wmContextMenu:
			x, y := int32(int16(wParam&0xFFFF)), int32(int16((wParam>>16)&0xFFFF))
			t.showMenu(x, y)
		case ninBalloonUserClick:
			t.mu.Lock()
			f := t.onBubble
			t.onBubble = nil
			t.mu.Unlock()
			if f != nil {
				go f()
			}
		}
		return 0
	case wmUpdate:
		d := t.data(nifTip | nifShowTip)
		shellNotify(nimModify, &d)
		return 0
	case wmBalloon:
		d := t.data(nifInfo)
		t.mu.Lock()
		copyUTF16(d.szInfoTitle[:], t.balloon.title)
		copyUTF16(d.szInfo[:], t.balloon.text)
		t.mu.Unlock()
		d.dwInfoFlags = niifUser | niifLarge
		d.hBalloonIcon = t.bigIcon
		shellNotify(nimModify, &d)
		return 0
	case wmQuit:
		d := t.data(0)
		shellNotify(nimDelete, &d)
		procDestroyWindow.Call(hwnd)
		return 0
	case wmDestroy:
		procPostQuitMessage.Call(0)
		return 0
	case wmQueryEndSession:
		return 1
	case wmEndSession:
		if wParam != 0 && t.opts.OnEndSession != nil {
			t.opts.OnEndSession()
		}
		return 0
	}
	if t.taskbarCreated != 0 && uint32(message) == t.taskbarCreated {
		t.add() // el Explorador se reinició: hay que volver a poner el icono
		return 0
	}
	r, _, _ := procDefWindowProcW.Call(hwnd, message, wParam, lParam)
	return r
}

// tap atiende el clic en el icono (un doble clic cuenta como uno).
func (t *Tray) tap() {
	t.mu.Lock()
	if time.Since(t.lastTap) < 1500*time.Millisecond {
		t.mu.Unlock()
		return
	}
	t.lastTap = time.Now()
	t.mu.Unlock()
	if t.opts.OnClick != nil {
		go t.opts.OnClick()
	}
}

func (t *Tray) showMenu(x, y int32) {
	if t.opts.Menu == nil {
		return
	}
	items := t.opts.Menu()
	h, _, _ := procCreatePopupMenu.Call()
	if h == 0 {
		return
	}
	defer procDestroyMenu.Call(h)
	for i, it := range items {
		switch {
		case it.Separator:
			procAppendMenuW.Call(h, mfSeparator, 0, 0)
			continue
		}
		flags := uintptr(mfString)
		if it.Checked {
			flags |= mfChecked
		}
		if it.Disabled {
			flags |= mfGrayed
		}
		procAppendMenuW.Call(h, flags, uintptr(i+1), uintptr(unsafe.Pointer(utf16(it.Label))))
		if it.Default {
			procSetMenuDefaultItem.Call(h, uintptr(i+1), 0)
		}
	}
	if x == 0 && y == 0 {
		var pt struct{ x, y int32 }
		procGetCursorPos.Call(uintptr(unsafe.Pointer(&pt)))
		x, y = pt.x, pt.y
	}
	// Sin esto el menú no se cierra al hacer clic fuera.
	procSetForegroundWindow.Call(t.hwnd)
	cmd, _, _ := procTrackPopupMenu.Call(h, tpmReturnCmd|tpmNoNotify|tpmRightButton, uintptr(x), uintptr(y), 0, t.hwnd, 0)
	procPostMessageW.Call(t.hwnd, wmNull, 0, 0)
	if i := int(cmd) - 1; i >= 0 && i < len(items) && items[i].Action != nil {
		go items[i].Action()
	}
}

func (t *Tray) post(m uint32) {
	t.mu.Lock()
	h := t.hwnd
	t.mu.Unlock()
	if h != 0 {
		procPostMessageW.Call(h, uintptr(m), 0, 0)
	}
}

// SetTip cambia el texto que se ve al pasar el ratón por el icono.
func (t *Tray) SetTip(s string) {
	t.mu.Lock()
	t.tip = s
	t.mu.Unlock()
	t.post(wmUpdate)
}

// Notify muestra un aviso junto al reloj; onClick (puede ser nil) se llama
// si se hace clic en él.
func (t *Tray) Notify(title, text string, onClick func()) {
	t.mu.Lock()
	t.balloon.title, t.balloon.text = title, text
	t.onBubble = onClick
	t.mu.Unlock()
	t.post(wmBalloon)
}

// Close quita el icono.
func (t *Tray) Close() {
	t.post(wmQuit)
	select {
	case <-t.done:
	case <-time.After(3 * time.Second):
	}
}

// Alert muestra una ventanita encima de todo (para el PIN) y devuelve cómo
// cerrarla.
func Alert(title, text string) (dismiss func()) {
	const mbIconInformation, mbSetForeground, mbTopmost = 0x40, 0x10000, 0x40000
	done := make(chan struct{})
	go func() {
		defer close(done)
		procMessageBoxW.Call(0, uintptr(unsafe.Pointer(utf16(text))), uintptr(unsafe.Pointer(utf16(title))), mbIconInformation|mbSetForeground|mbTopmost)
	}()
	return func() {
		for i := 0; i < 20; i++ {
			select {
			case <-done:
				return
			default:
			}
			h, _, _ := procFindWindowW.Call(uintptr(unsafe.Pointer(utf16("#32770"))), uintptr(unsafe.Pointer(utf16(title))))
			if h != 0 {
				procPostMessageW.Call(h, wmClose, 0, 0)
				return
			}
			time.Sleep(100 * time.Millisecond)
		}
	}
}

// Supported: hay icono junto al reloj.
func Supported() bool { return true }

// Desktop: en Windows los avisos van por el icono; sin icono quedan solo en
// el registro.
func Desktop(title, text string, urgent bool) {}
