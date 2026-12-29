//go:build windows

// Package swdevice crea dispositivos de software de Windows (SwDeviceCreate)
// para las pruebas: así se prueba lo que hace Windows al conectar una tableta
// sin tener una conectada de verdad. Solo lo usan las pruebas.
package swdevice

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"time"
	"unicode/utf16"
	"unsafe"
)

var (
	cfgmgr32                  = syscall.NewLazyDLL("cfgmgr32.dll")
	procSwDeviceCreate        = cfgmgr32.NewProc("SwDeviceCreate")
	procSwDeviceClose         = cfgmgr32.NewProc("SwDeviceClose")
	procCMLocateDevNodeW      = cfgmgr32.NewProc("CM_Locate_DevNodeW")
	procCMGetDevNodeStatus    = cfgmgr32.NewProc("CM_Get_DevNode_Status")
	procCMGetDevNodePropertyW = cfgmgr32.NewProc("CM_Get_DevNode_PropertyW")
)

type createInfo struct {
	cbSize            uint32
	instanceID        *uint16
	hardwareIDs       *uint16
	compatibleIDs     *uint16
	containerID       uintptr
	capabilityFlags   uint32
	deviceDescription *uint16
	deviceLocation    *uint16
	securityDesc      uintptr
}

type devPropKey struct {
	fmtid syscall.GUID
	pid   uint32
}

// Device es un dispositivo de software: existe hasta que se cierra.
type Device struct {
	InstanceID string
	h          uintptr
}

var (
	cbOnce  sync.Once
	cb      uintptr
	mu      sync.Mutex
	waiting = map[uintptr]chan string{}
	next    uintptr
)

func callback(h, hr, ctx uintptr, id *uint16) uintptr {
	mu.Lock()
	ch := waiting[ctx]
	mu.Unlock()
	if ch == nil {
		return 0
	}
	if int32(hr) < 0 || id == nil {
		ch <- ""
		return 0
	}
	var u []uint16
	for p := unsafe.Pointer(id); len(u) < 400; p = unsafe.Add(p, 2) {
		c := *(*uint16)(p)
		if c == 0 {
			break
		}
		u = append(u, c)
	}
	ch <- syscall.UTF16ToString(u)
	return 0
}

func multiSZ(items ...string) *uint16 {
	var u []uint16
	for _, it := range items {
		s, _ := syscall.UTF16FromString(it)
		u = append(u, s...)
	}
	u = append(u, 0)
	return &u[0]
}

// Supported dice si esta versión de Windows puede crear dispositivos de software.
func Supported() bool { return procSwDeviceCreate.Find() == nil }

// Create crea un dispositivo de software bajo la raíz. Con needsDriver, si no
// hay controlador para él, Windows lo marca con un problema (como una
// tableta sin controlador).
func Create(enumerator, instance, description string, hardwareIDs, compatibleIDs []string, needsDriver bool) (*Device, error) {
	if !Supported() {
		return nil, errors.New("esta versión de Windows no tiene SwDeviceCreate")
	}
	cbOnce.Do(func() { cb = syscall.NewCallback(callback) })
	info := createInfo{
		instanceID:        multiSZ(instance),
		hardwareIDs:       multiSZ(hardwareIDs...),
		compatibleIDs:     multiSZ(compatibleIDs...),
		capabilityFlags:   1 | 2, // removible, instalación silenciosa
		deviceDescription: multiSZ(description),
	}
	if needsDriver {
		info.capabilityFlags |= 8
	}
	info.cbSize = uint32(unsafe.Sizeof(info))
	enum, _ := syscall.UTF16PtrFromString(enumerator)
	parent, _ := syscall.UTF16PtrFromString(`HTREE\ROOT\0`)

	ch := make(chan string, 1)
	mu.Lock()
	next++
	key := next
	waiting[key] = ch
	mu.Unlock()
	defer func() {
		mu.Lock()
		delete(waiting, key)
		mu.Unlock()
	}()
	var h uintptr
	hr, _, _ := procSwDeviceCreate.Call(uintptr(unsafe.Pointer(enum)), uintptr(unsafe.Pointer(parent)), uintptr(unsafe.Pointer(&info)),
		0, 0, cb, key, uintptr(unsafe.Pointer(&h)))
	if int32(hr) < 0 {
		return nil, fmt.Errorf("SwDeviceCreate: 0x%08X", uint32(hr))
	}
	select {
	case id := <-ch:
		if id == "" {
			procSwDeviceClose.Call(h)
			return nil, errors.New("Windows no pudo crear el dispositivo")
		}
		return &Device{InstanceID: id, h: h}, nil
	case <-time.After(60 * time.Second):
		procSwDeviceClose.Call(h)
		return nil, errors.New("Windows no creó el dispositivo en 60 s")
	}
}

// Close quita el dispositivo.
func (d *Device) Close() {
	if d != nil && d.h != 0 {
		procSwDeviceClose.Call(d.h)
		d.h = 0
	}
}

// DriverOf devuelve el INF que Windows le puso a un dispositivo y su estado
// en el Administrador de dispositivos.
// MatchingID es el identificador del dispositivo con el que Windows eligió su
// controlador (DEVPKEY_Device_MatchingDeviceId).
func MatchingID(instanceID string) string {
	id, _ := syscall.UTF16PtrFromString(instanceID)
	var inst uint32
	if r, _, _ := procCMLocateDevNodeW.Call(uintptr(unsafe.Pointer(&inst)), uintptr(unsafe.Pointer(id)), 0); r != 0 {
		return ""
	}
	key := devPropKey{fmtid: syscall.GUID{Data1: 0xa8b865dd, Data2: 0x2e3d, Data3: 0x4094, Data4: [8]byte{0xad, 0x97, 0xe5, 0x93, 0xa7, 0x0c, 0x75, 0xd6}}, pid: 8}
	buf := make([]uint16, 400)
	size := uint32(len(buf) * 2)
	var typ uint32
	if r, _, _ := procCMGetDevNodePropertyW.Call(uintptr(inst), uintptr(unsafe.Pointer(&key)), uintptr(unsafe.Pointer(&typ)),
		uintptr(unsafe.Pointer(&buf[0])), uintptr(unsafe.Pointer(&size)), 0); r != 0 {
		return ""
	}
	return syscall.UTF16ToString(buf)
}

// INFLines devuelve las líneas de un INF de Windows (%SystemRoot%\INF) que
// contienen alguno de los textos (sin distinguir mayúsculas).
func INFLines(name string, contains ...string) []string {
	b, err := os.ReadFile(filepath.Join(os.Getenv("SystemRoot"), "INF", name))
	if err != nil {
		return []string{err.Error()}
	}
	text := string(b)
	if len(b) >= 2 && b[0] == 0xFF && b[1] == 0xFE {
		u := make([]uint16, (len(b)-2)/2)
		for i := range u {
			u[i] = uint16(b[2+2*i]) | uint16(b[3+2*i])<<8
		}
		text = string(utf16.Decode(u))
	}
	var out []string
	for _, line := range strings.Split(text, "\n") {
		low := strings.ToLower(line)
		for _, c := range contains {
			if strings.Contains(low, strings.ToLower(c)) {
				out = append(out, strings.TrimSpace(line))
				break
			}
		}
	}
	return out
}

func DriverOf(instanceID string) (inf string, status, problem uint32) {
	id, _ := syscall.UTF16PtrFromString(instanceID)
	var inst uint32
	if r, _, _ := procCMLocateDevNodeW.Call(uintptr(unsafe.Pointer(&inst)), uintptr(unsafe.Pointer(id)), 0); r != 0 {
		return "", 0, 0
	}
	procCMGetDevNodeStatus.Call(uintptr(unsafe.Pointer(&status)), uintptr(unsafe.Pointer(&problem)), uintptr(inst), 0)
	return driverProperty(inst, 5), status, problem // DEVPKEY_Device_DriverInfPath
}

// DriverProviderOf dice quién hizo el controlador que Windows le puso al
// dispositivo (el «Provider» de su INF), o "" si no tiene.
func DriverProviderOf(instanceID string) string {
	id, _ := syscall.UTF16PtrFromString(instanceID)
	var inst uint32
	if r, _, _ := procCMLocateDevNodeW.Call(uintptr(unsafe.Pointer(&inst)), uintptr(unsafe.Pointer(id)), 0); r != 0 {
		return ""
	}
	return driverProperty(inst, 9) // DEVPKEY_Device_DriverProvider
}

// driverProperty lee un texto del grupo de propiedades del controlador
// ({a8b865dd-2e3d-4094-ad97-e593a70c75d6}).
func driverProperty(inst uint32, pid uint32) string {
	key := devPropKey{fmtid: syscall.GUID{Data1: 0xa8b865dd, Data2: 0x2e3d, Data3: 0x4094, Data4: [8]byte{0xad, 0x97, 0xe5, 0x93, 0xa7, 0x0c, 0x75, 0xd6}}, pid: pid}
	buf := make([]uint16, 260)
	size := uint32(len(buf) * 2)
	var typ uint32
	if r, _, _ := procCMGetDevNodePropertyW.Call(uintptr(inst), uintptr(unsafe.Pointer(&key)), uintptr(unsafe.Pointer(&typ)),
		uintptr(unsafe.Pointer(&buf[0])), uintptr(unsafe.Pointer(&size)), 0); r != 0 {
		return ""
	}
	return syscall.UTF16ToString(buf)
}
