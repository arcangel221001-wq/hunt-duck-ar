//go:build windows

package screen

import (
	"errors"
	"fmt"
	"syscall"
	"time"
	"unsafe"

	"dopler/internal/protocol"
)

var (
	modUser32 = syscall.NewLazyDLL("user32.dll")
	modGdi32  = syscall.NewLazyDLL("gdi32.dll")
	modDXGI   = syscall.NewLazyDLL("dxgi.dll")
	modD3D11  = syscall.NewLazyDLL("d3d11.dll")

	procGetDC              = modUser32.NewProc("GetDC")
	procReleaseDC          = modUser32.NewProc("ReleaseDC")
	procGetCursorInfo      = modUser32.NewProc("GetCursorInfo")
	procCreateCompatibleDC = modGdi32.NewProc("CreateCompatibleDC")
	procCreateDIBSection   = modGdi32.NewProc("CreateDIBSection")
	procSelectObject       = modGdi32.NewProc("SelectObject")
	procBitBlt             = modGdi32.NewProc("BitBlt")
	procDeleteObject       = modGdi32.NewProc("DeleteObject")
	procDeleteDC           = modGdi32.NewProc("DeleteDC")
	procGdiFlush           = modGdi32.NewProc("GdiFlush")
	procCreateDXGIFactory1 = modDXGI.NewProc("CreateDXGIFactory1")
	procD3D11CreateDevice  = modD3D11.NewProc("D3D11CreateDevice")

	procSetProcessDpiAwarenessContext = modUser32.NewProc("SetProcessDpiAwarenessContext")
)

func init() {
	// Píxeles físicos, igual que el lápiz (si ya se configuró, Windows ignora
	// la segunda llamada).
	if procSetProcessDpiAwarenessContext.Find() == nil {
		procSetProcessDpiAwarenessContext.Call(^uintptr(3)) // PER_MONITOR_AWARE_V2 (-4)
	}
}

// Supported dice si esta PC puede enviar su pantalla.
func Supported() bool { return true }

// Open abre la mejor captura para r: Desktop Duplication si r es exactamente
// un monitor (avisa cuando cambia algo y copia en la tarjeta de video), o GDI
// si no se puede (todos los monitores juntos, monitor girado, escritorio
// remoto...).
func Open(r Rect) (Source, error) {
	d, err := openDXGI(r)
	if err == nil {
		return d, nil
	}
	if errors.Is(err, ErrPaused) {
		return nil, err
	}
	return openGDI(r)
}

// ---------------------------------------------------------------------------
// Cursor

type cursorInfo struct {
	Size   uint32
	Flags  uint32
	Cursor uintptr
	X, Y   int32
}

func cursorPos() (int, int, bool) {
	ci := cursorInfo{Size: uint32(unsafe.Sizeof(cursorInfo{}))}
	if r, _, _ := procGetCursorInfo.Call(uintptr(unsafe.Pointer(&ci))); r == 0 {
		return 0, 0, false
	}
	return int(ci.X), int(ci.Y), ci.Flags&1 != 0 // CURSOR_SHOWING
}

// ---------------------------------------------------------------------------
// GDI

type bitmapInfoHeader struct {
	Size          uint32
	Width         int32
	Height        int32
	Planes        uint16
	BitCount      uint16
	Compression   uint32
	SizeImage     uint32
	XPelsPerMeter int32
	YPelsPerMeter int32
	ClrUsed       uint32
	ClrImportant  uint32
}

const (
	srcCopy     = 0x00CC0020
	gdiInterval = 16 * time.Millisecond
)

type gdiSource struct {
	r      Rect
	screen uintptr
	mem    uintptr
	bmp    uintptr
	old    uintptr
	bits   unsafe.Pointer
	last   time.Time
}

func openGDI(r Rect) (*gdiSource, error) {
	g := &gdiSource{r: r}
	g.screen, _, _ = procGetDC.Call(0)
	if g.screen == 0 {
		return nil, errors.New("Windows no dio acceso a la pantalla")
	}
	g.mem, _, _ = procCreateCompatibleDC.Call(g.screen)
	bi := bitmapInfoHeader{Size: uint32(unsafe.Sizeof(bitmapInfoHeader{})), Width: int32(r.W), Height: -int32(r.H), Planes: 1, BitCount: 32}
	g.bmp, _, _ = procCreateDIBSection.Call(g.screen, uintptr(unsafe.Pointer(&bi)), 0, uintptr(unsafe.Pointer(&g.bits)), 0, 0)
	if g.mem == 0 || g.bmp == 0 || g.bits == nil {
		g.Close()
		return nil, errors.New("no se pudo preparar la captura GDI")
	}
	g.old, _, _ = procSelectObject.Call(g.mem, g.bmp)
	return g, nil
}

// grab copia la pantalla a img.
func (g *gdiSource) grab(img *Image) error {
	ok, _, _ := procBitBlt.Call(g.mem, 0, 0, uintptr(g.r.W), uintptr(g.r.H), g.screen, uintptr(int32(g.r.X)), uintptr(int32(g.r.Y)), srcCopy)
	if ok == 0 {
		return ErrPaused
	}
	procGdiFlush.Call()
	src := unsafe.Slice((*byte)(g.bits), g.r.W*g.r.H*4)
	row := g.r.W * 4
	for y := 0; y < g.r.H; y++ {
		copy(img.Pix[y*img.Stride:y*img.Stride+row], src[y*row:])
	}
	return nil
}

func (g *gdiSource) Next(img *Image, timeout time.Duration) (bool, error) {
	// GDI no avisa cuándo cambia algo: se copia cada ~16 ms y el codificador
	// compara.
	if wait := gdiInterval - time.Since(g.last); wait > 0 {
		if wait > timeout {
			time.Sleep(timeout)
			return false, nil
		}
		time.Sleep(wait)
	}
	g.last = time.Now()
	if err := g.grab(img); err != nil {
		return false, err
	}
	return true, nil
}

func (g *gdiSource) Cursor() (int, int, bool) { return cursorPos() }
func (g *gdiSource) Method() uint8            { return protocol.MethodGDI }

func (g *gdiSource) Close() {
	if g.old != 0 {
		procSelectObject.Call(g.mem, g.old)
		g.old = 0
	}
	if g.bmp != 0 {
		procDeleteObject.Call(g.bmp)
		g.bmp = 0
	}
	if g.mem != 0 {
		procDeleteDC.Call(g.mem)
		g.mem = 0
	}
	if g.screen != 0 {
		procReleaseDC.Call(0, g.screen)
		g.screen = 0
	}
}

// ---------------------------------------------------------------------------
// DXGI Desktop Duplication (llamadas COM a mano: sin cgo)

type guid struct {
	Data1        uint32
	Data2, Data3 uint16
	Data4        [8]byte
}

var (
	iidDXGIFactory1   = guid{0x770aae78, 0xf26f, 0x4dba, [8]byte{0xa8, 0x29, 0x25, 0x3c, 0x83, 0xd1, 0xb3, 0x87}}
	iidDXGIOutput1    = guid{0x00cddea8, 0x939b, 0x4b83, [8]byte{0xa3, 0x40, 0xa6, 0x85, 0x22, 0x66, 0x66, 0xcc}}
	iidD3D11Texture2D = guid{0x6f15aaf2, 0xd208, 0x4e89, [8]byte{0x9a, 0xb4, 0x48, 0x95, 0x35, 0xd3, 0x4f, 0x9c}}
)

// Índices en las tablas de métodos (vtables).
const (
	vQueryInterface        = 0
	vRelease               = 2
	vFactory1EnumAdapters1 = 12
	vAdapterEnumOutputs    = 7
	vOutputGetDesc         = 7
	vOutput1DuplicateOut   = 22
	vDupAcquireNextFrame   = 8
	vDupReleaseFrame       = 14
	vDeviceCreateTexture2D = 5
	vContextMap            = 14
	vContextUnmap          = 15
	vContextCopyResource   = 47
)

const (
	hrWaitTimeout       = 0x887A0027
	hrAccessLost        = 0x887A0026
	hrAccessDenied      = 0x80070005
	hrNotFound          = 0x887A0002
	hrInvalidCall       = 0x887A0001
	hrSessionDisconnect = 0x887A0028
	hrDeviceRemoved     = 0x887A0005
	hrDeviceReset       = 0x887A0007
	formatBGRA          = 87      // DXGI_FORMAT_B8G8R8A8_UNORM
	usageStaging        = 3       // D3D11_USAGE_STAGING
	cpuAccessRead       = 0x20000 // D3D11_CPU_ACCESS_READ
	mapRead             = 1       // D3D11_MAP_READ
	sdkVersion          = 7
)

type comObj struct{ vtbl *[64]uintptr }

// call llama al método i del objeto COM. uintptrescapes mantiene vivos los
// punteros pasados como uintptr mientras dura la llamada.
//
//go:uintptrescapes
func (o *comObj) call(i int, args ...uintptr) uint32 {
	a := make([]uintptr, 0, len(args)+1)
	a = append(a, uintptr(unsafe.Pointer(o)))
	a = append(a, args...)
	r, _, _ := syscall.SyscallN(o.vtbl[i], a...)
	return uint32(r)
}

func (o *comObj) release() {
	if o != nil {
		o.call(vRelease)
	}
}

func failed(hr uint32) bool { return int32(hr) < 0 }

type outputDesc struct {
	DeviceName               [32]uint16
	Left, Top, Right, Bottom int32
	AttachedToDesktop        int32
	Rotation                 uint32
	Monitor                  uintptr
}

type frameInfo struct {
	LastPresentTime           int64
	LastMouseUpdateTime       int64
	AccumulatedFrames         uint32
	RectsCoalesced            int32
	ProtectedContentMaskedOut int32
	PointerX, PointerY        int32
	PointerVisible            int32
	TotalMetadataBufferSize   uint32
	PointerShapeBufferSize    uint32
}

type texture2DDesc struct {
	Width, Height, MipLevels, ArraySize uint32
	Format                              uint32
	SampleCount, SampleQuality          uint32
	Usage, BindFlags, CPUAccessFlags    uint32
	MiscFlags                           uint32
}

type mappedSubresource struct {
	Data       unsafe.Pointer
	RowPitch   uint32
	DepthPitch uint32
}

type dxgiSource struct {
	r       Rect
	device  *comObj
	context *comObj
	dup     *comObj
	staging *comObj
	opened  time.Time
	first   bool // ya hay una imagen
}

// outputFor busca el adaptador y la salida de video que muestran r.
func outputFor(r Rect) (adapter, output *comObj, desc outputDesc, err error) {
	if procCreateDXGIFactory1.Find() != nil {
		return nil, nil, desc, errors.New("DXGI 1.1 no disponible")
	}
	var factory *comObj
	if hr, _, _ := procCreateDXGIFactory1.Call(uintptr(unsafe.Pointer(&iidDXGIFactory1)), uintptr(unsafe.Pointer(&factory))); failed(uint32(hr)) || factory == nil {
		return nil, nil, desc, fmt.Errorf("CreateDXGIFactory1: 0x%08X", uint32(hr))
	}
	defer factory.release()
	for i := 0; ; i++ {
		var a *comObj
		if failed(factory.call(vFactory1EnumAdapters1, uintptr(i), uintptr(unsafe.Pointer(&a)))) || a == nil {
			break
		}
		for j := 0; ; j++ {
			var o *comObj
			if failed(a.call(vAdapterEnumOutputs, uintptr(j), uintptr(unsafe.Pointer(&o)))) || o == nil {
				break
			}
			var d outputDesc
			if !failed(o.call(vOutputGetDesc, uintptr(unsafe.Pointer(&d)))) && d.AttachedToDesktop != 0 &&
				int(d.Left) == r.X && int(d.Top) == r.Y && int(d.Right-d.Left) == r.W && int(d.Bottom-d.Top) == r.H {
				return a, o, d, nil
			}
			o.release()
		}
		a.release()
	}
	return nil, nil, desc, errors.New("la zona no es un solo monitor")
}

func openDXGI(r Rect) (*dxgiSource, error) {
	if procD3D11CreateDevice.Find() != nil {
		return nil, errors.New("Direct3D 11 no disponible")
	}
	adapter, output, desc, err := outputFor(r)
	if err != nil {
		return nil, err
	}
	defer adapter.release()
	defer output.release()
	if desc.Rotation > 1 { // girado: GDI ya entrega la imagen derecha
		return nil, errors.New("monitor girado")
	}
	s := &dxgiSource{r: r, opened: time.Now()}
	var level uint32
	hr, _, _ := procD3D11CreateDevice.Call(uintptr(unsafe.Pointer(adapter)), 0 /* D3D_DRIVER_TYPE_UNKNOWN */, 0, 0, 0, 0, sdkVersion,
		uintptr(unsafe.Pointer(&s.device)), uintptr(unsafe.Pointer(&level)), uintptr(unsafe.Pointer(&s.context)))
	if failed(uint32(hr)) || s.device == nil || s.context == nil {
		s.Close()
		return nil, fmt.Errorf("D3D11CreateDevice: 0x%08X", uint32(hr))
	}
	var out1 *comObj
	if hr := output.call(vQueryInterface, uintptr(unsafe.Pointer(&iidDXGIOutput1)), uintptr(unsafe.Pointer(&out1))); failed(hr) || out1 == nil {
		s.Close()
		return nil, fmt.Errorf("IDXGIOutput1: 0x%08X", hr)
	}
	hr2 := out1.call(vOutput1DuplicateOut, uintptr(unsafe.Pointer(s.device)), uintptr(unsafe.Pointer(&s.dup)))
	out1.release()
	if failed(hr2) || s.dup == nil {
		s.Close()
		if hr2 == hrAccessDenied {
			return nil, ErrPaused
		}
		return nil, fmt.Errorf("DuplicateOutput: 0x%08X", hr2)
	}
	td := texture2DDesc{Width: uint32(r.W), Height: uint32(r.H), MipLevels: 1, ArraySize: 1, Format: formatBGRA,
		SampleCount: 1, Usage: usageStaging, CPUAccessFlags: cpuAccessRead}
	if hr := s.device.call(vDeviceCreateTexture2D, uintptr(unsafe.Pointer(&td)), 0, uintptr(unsafe.Pointer(&s.staging))); failed(hr) || s.staging == nil {
		s.Close()
		return nil, fmt.Errorf("CreateTexture2D: 0x%08X", hr)
	}
	return s, nil
}

func (s *dxgiSource) Next(img *Image, timeout time.Duration) (bool, error) {
	var info frameInfo
	var res *comObj
	hr := s.dup.call(vDupAcquireNextFrame, uintptr(timeout/time.Millisecond), uintptr(unsafe.Pointer(&info)), uintptr(unsafe.Pointer(&res)))
	switch {
	case hr == hrWaitTimeout:
		// Windows avisa solo cuando algo cambia: si al abrir no llega la
		// primera imagen, se toma una con GDI para no dejar la tableta vacía.
		if !s.first && time.Since(s.opened) > 250*time.Millisecond {
			g, err := openGDI(s.r)
			if err != nil {
				return false, nil
			}
			defer g.Close()
			if g.grab(img) == nil {
				s.first = true
				return true, nil
			}
		}
		return false, nil
	case hr == hrAccessLost || hr == hrInvalidCall || hr == hrDeviceRemoved || hr == hrDeviceReset:
		return false, errLost // cambió la resolución, el monitor o el controlador: reabrir
	case hr == hrAccessDenied || hr == hrSessionDisconnect:
		return false, ErrPaused
	case failed(hr):
		return false, fmt.Errorf("AcquireNextFrame: 0x%08X", hr)
	}
	defer s.dup.call(vDupReleaseFrame)
	defer res.release()
	if info.LastPresentTime == 0 {
		return false, nil // solo se movió el puntero
	}
	var tex *comObj
	if hr := res.call(vQueryInterface, uintptr(unsafe.Pointer(&iidD3D11Texture2D)), uintptr(unsafe.Pointer(&tex))); failed(hr) || tex == nil {
		return false, fmt.Errorf("textura del escritorio: 0x%08X", hr)
	}
	defer tex.release()
	s.context.call(vContextCopyResource, uintptr(unsafe.Pointer(s.staging)), uintptr(unsafe.Pointer(tex)))
	var m mappedSubresource
	if hr := s.context.call(vContextMap, uintptr(unsafe.Pointer(s.staging)), 0, mapRead, 0, uintptr(unsafe.Pointer(&m))); failed(hr) || m.Data == nil {
		return false, fmt.Errorf("Map: 0x%08X", hr)
	}
	pitch := int(m.RowPitch)
	src := unsafe.Slice((*byte)(m.Data), pitch*(s.r.H-1)+s.r.W*4)
	row := s.r.W * 4
	for y := 0; y < s.r.H; y++ {
		copy(img.Pix[y*img.Stride:y*img.Stride+row], src[y*pitch:y*pitch+row])
	}
	s.context.call(vContextUnmap, uintptr(unsafe.Pointer(s.staging)), 0)
	s.first = true
	return true, nil
}

func (s *dxgiSource) Cursor() (int, int, bool) { return cursorPos() }
func (s *dxgiSource) Method() uint8            { return protocol.MethodDXGI }

func (s *dxgiSource) Close() {
	s.staging.release()
	s.dup.release()
	s.context.release()
	s.device.release()
	s.staging, s.dup, s.context, s.device = nil, nil, nil, nil
}
