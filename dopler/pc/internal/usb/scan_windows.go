//go:build windows

package usb

import (
	"context"
	"errors"
	"strings"
	"sync"
	"syscall"
	"time"
	"unicode/utf16"
	"unsafe"
)

var (
	setupapi = syscall.NewLazyDLL("setupapi.dll")
	cfgmgr32 = syscall.NewLazyDLL("cfgmgr32.dll")

	procSetupDiGetClassDevsW              = setupapi.NewProc("SetupDiGetClassDevsW")
	procSetupDiEnumDeviceInfo             = setupapi.NewProc("SetupDiEnumDeviceInfo")
	procSetupDiDestroyDeviceInfoList      = setupapi.NewProc("SetupDiDestroyDeviceInfoList")
	procSetupDiGetDeviceRegistryPropertyW = setupapi.NewProc("SetupDiGetDeviceRegistryPropertyW")
	procSetupDiGetDevicePropertyW         = setupapi.NewProc("SetupDiGetDevicePropertyW")
	procCMGetDeviceIDW                    = cfgmgr32.NewProc("CM_Get_Device_IDW")
	procCMGetParent                       = cfgmgr32.NewProc("CM_Get_Parent")
	procCMGetDevNodeStatus                = cfgmgr32.NewProc("CM_Get_DevNode_Status")
	procCMGetDeviceInterfaceListSizeW     = cfgmgr32.NewProc("CM_Get_Device_Interface_List_SizeW")
	procCMRegisterNotification            = cfgmgr32.NewProc("CM_Register_Notification")
	procCMUnregisterNotification          = cfgmgr32.NewProc("CM_Unregister_Notification")
)

const (
	digcfPresent        = 0x2
	digcfAllClasses     = 0x4
	spdrpHardwareID     = 0x1
	spdrpService        = 0x4
	spdrpCompatibleIDs  = 0x2
	dnHasProblem        = 0x00000400
	dnStarted           = 0x00000008
	cmProbNotConfigured = 1
	cmProbFailedInstall = 28
	cmProbReinstall     = 18
)

type spDevinfoData struct {
	cbSize    uint32
	classGUID syscall.GUID
	devInst   uint32
	reserved  uintptr
}

type devPropKey struct {
	fmtid syscall.GUID
	pid   uint32
}

// DEVPKEY_Device_BusReportedDeviceDesc: el nombre que da el propio dispositivo.
var keyBusReportedDesc = devPropKey{
	fmtid: syscall.GUID{Data1: 0x540b947e, Data2: 0x8b40, Data3: 0x45bc, Data4: [8]byte{0xa8, 0xa2, 0x6a, 0x0b, 0x89, 0x4c, 0xbd, 0xa2}},
	pid:   4,
}

// DEVPKEY_Device_DriverInfPath: el archivo INF del controlador instalado.
var keyDriverInfPath = devPropKey{
	fmtid: syscall.GUID{Data1: 0xa8b865dd, Data2: 0x2e3d, Data3: 0x4094, Data4: [8]byte{0xad, 0x97, 0xe5, 0x93, 0xa7, 0x0c, 0x75, 0xd6}},
	pid:   5,
}

// adbInterface es la clase de interfaz con la que adb busca las tabletas en
// Windows (ANDROID_USB_CLASS_ID): la registran los controladores de
// depuración USB (el de Dopler, el de Google y los de cada marca).
var adbInterface = syscall.GUID{Data1: 0xF72FE0D4, Data2: 0xCBCB, Data3: 0x407D, Data4: [8]byte{0x88, 0x14, 0x9E, 0xD6, 0x73, 0xD0, 0xDD, 0x6B}}

// enumerator es el bus que se revisa: USB (las pruebas usan dispositivos de
// software, «SWD»).
var enumerator = "USB"

// Identificadores compatibles de las interfaces que interesan.
const (
	idADB      = `usb\class_ff&subclass_42&prot_01`
	idStillImg = `usb\class_06&subclass_01&prot_01`
	idMTP      = `usb\ms_comp_mtp`
)

func deviceID(inst uint32) string {
	buf := make([]uint16, 400)
	if r, _, _ := procCMGetDeviceIDW.Call(uintptr(inst), uintptr(unsafe.Pointer(&buf[0])), uintptr(len(buf)), 0); r != 0 {
		return ""
	}
	return syscall.UTF16ToString(buf)
}

func parentID(inst uint32) string {
	var parent uint32
	if r, _, _ := procCMGetParent.Call(uintptr(unsafe.Pointer(&parent)), uintptr(inst), 0); r != 0 {
		return ""
	}
	return deviceID(parent)
}

func regProperty(h uintptr, data *spDevinfoData, prop uint32) []uint16 {
	buf := make([]uint16, 1024)
	var typ, need uint32
	r, _, _ := procSetupDiGetDeviceRegistryPropertyW.Call(h, uintptr(unsafe.Pointer(data)), uintptr(prop),
		uintptr(unsafe.Pointer(&typ)), uintptr(unsafe.Pointer(&buf[0])), uintptr(len(buf)*2), uintptr(unsafe.Pointer(&need)))
	if r == 0 {
		return nil
	}
	n := int(need / 2)
	if n > len(buf) {
		n = len(buf)
	}
	return buf[:n]
}

// stringProperty lee una propiedad de texto del dispositivo.
func stringProperty(h uintptr, data *spDevinfoData, key *devPropKey) string {
	if procSetupDiGetDevicePropertyW.Find() != nil {
		return ""
	}
	buf := make([]uint16, 260)
	var typ, need uint32
	r, _, _ := procSetupDiGetDevicePropertyW.Call(h, uintptr(unsafe.Pointer(data)), uintptr(unsafe.Pointer(key)),
		uintptr(unsafe.Pointer(&typ)), uintptr(unsafe.Pointer(&buf[0])), uintptr(len(buf)*2), uintptr(unsafe.Pointer(&need)), 0)
	if r == 0 {
		return ""
	}
	return syscall.UTF16ToString(buf)
}

func busReportedName(h uintptr, data *spDevinfoData) string {
	return stringProperty(h, data, &keyBusReportedDesc)
}

// hasADBInterface dice si el dispositivo tiene activa la interfaz con la que
// adb lo encuentra.
func hasADBInterface(id string) bool {
	p, err := syscall.UTF16PtrFromString(id)
	if err != nil || procCMGetDeviceInterfaceListSizeW.Find() != nil {
		return false
	}
	var n uint32 // en caracteres; una lista vacía mide 1
	r, _, _ := procCMGetDeviceInterfaceListSizeW.Call(uintptr(unsafe.Pointer(&n)), uintptr(unsafe.Pointer(&adbInterface)), uintptr(unsafe.Pointer(p)), 0)
	return r == 0 && n > 1
}

// stateOf dice cómo está una interfaz según el Administrador de dispositivos.
func stateOf(inst uint32) (State, uint32) {
	var status, problem uint32
	if r, _, _ := procCMGetDevNodeStatus.Call(uintptr(unsafe.Pointer(&status)), uintptr(unsafe.Pointer(&problem)), uintptr(inst), 0); r != 0 {
		return StateInstalling, 0
	}
	switch {
	case status&dnHasProblem != 0 && (problem == cmProbNotConfigured || problem == cmProbFailedInstall):
		return StateNoDriver, problem
	case status&dnHasProblem != 0 && problem == cmProbReinstall:
		return StateInstalling, problem
	case status&dnHasProblem != 0:
		return StateProblem, problem
	case status&dnStarted != 0:
		return StateReady, 0
	}
	return StateInstalling, 0
}

// Scan devuelve los dispositivos USB conectados que tienen depuración USB o
// transferencia de archivos (las interfaces de un mismo dispositivo se juntan).
func Scan() ([]Device, error) {
	enum, _ := syscall.UTF16PtrFromString(enumerator)
	h, _, e := procSetupDiGetClassDevsW.Call(0, uintptr(unsafe.Pointer(enum)), 0, digcfPresent|digcfAllClasses)
	if h == 0 || h == ^uintptr(0) {
		if e == syscall.Errno(13) { // ERROR_INVALID_DATA: no hay ese bus (PC sin USB)
			return nil, nil
		}
		return nil, e
	}
	defer procSetupDiDestroyDeviceInfoList.Call(h)
	byID := map[string]*Device{}
	var order []string
	get := func(id string, vid, pid uint16) *Device {
		d := byID[id]
		if d == nil {
			d = &Device{ID: id, VID: vid, PID: pid}
			byID[id] = d
			order = append(order, id)
		}
		return d
	}
	for i := 0; i < 4096; i++ {
		data := spDevinfoData{}
		data.cbSize = uint32(unsafe.Sizeof(data))
		if r, _, _ := procSetupDiEnumDeviceInfo.Call(h, uintptr(i), uintptr(unsafe.Pointer(&data))); r == 0 {
			break
		}
		id := deviceID(data.devInst)
		vid, pid, iface, ok := parseInstanceID(id)
		if !ok {
			// El número de la marca y del producto también vienen en los
			// identificadores de hardware (USB\VID_04E8&PID_6860&MI_01).
			for _, hw := range multiSZ(regProperty(h, &data, spdrpHardwareID)) {
				if vid, pid, iface, ok = parseInstanceID(hw); ok {
					break
				}
			}
		}
		if !ok {
			continue
		}
		owner := id
		if iface {
			if p := parentID(data.devInst); p != "" {
				owner = p
			}
		}
		d := get(owner, vid, pid)
		if !iface && d.Product == "" {
			d.Product = busReportedName(h, &data)
		}
		compat := multiSZ(regProperty(h, &data, spdrpCompatibleIDs))
		switch {
		case hasID(compat, idADB):
			d.ADB = true
			d.State, d.Problem = stateOf(data.devInst)
			d.Service = strings.Join(multiSZ(regProperty(h, &data, spdrpService)), "")
			d.Driver = stringProperty(h, &data, &keyDriverInfPath)
			d.State = genericState(d.State, d.Driver, hasADBInterface(id))
		case hasID(compat, idMTP) || hasID(compat, idStillImg):
			d.MTP = true
		}
	}
	out := make([]Device, 0, len(order))
	for _, id := range order {
		if d := byID[id]; d.ADB || d.MTP {
			out = append(out, *d)
		}
	}
	return out, nil
}

// cmNotifyFilter es CM_NOTIFY_FILTER (416 bytes en 64 bits).
type cmNotifyFilter struct {
	cbSize     uint32
	flags      uint32
	filterType uint32
	reserved   uint32
	u          [400]byte
}

var (
	watchOnce sync.Once
	watchCB   uintptr
	watchMu   sync.Mutex
	watchers  = map[uintptr]func(){}
	watchNext uintptr
)

// cmNotifyEventData es el principio de CM_NOTIFY_EVENT_DATA para un aviso de
// dispositivo: después del tipo viene su identificador («USB\VID_…»).
type cmNotifyEventData struct {
	filterType uint32
	reserved   uint32
	id         [8]uint16
}

// onBus dice si el identificador de un aviso es del bus que se vigila.
func onBus(data *cmNotifyEventData, size uintptr) bool {
	if data == nil {
		return true
	}
	prefix := utf16.Encode([]rune(enumerator + `\`))
	n := int(size-8) / 2
	if n > len(data.id) {
		n = len(data.id)
	}
	if n < len(prefix) {
		return false
	}
	return strings.EqualFold(string(utf16.Decode(data.id[:len(prefix)])), string(utf16.Decode(prefix)))
}

// notifyCallback recibe los avisos de Windows (en un hilo de Windows): solo
// avisa a quien vigila si el dispositivo es del bus USB.
func notifyCallback(hNotify, context, action uintptr, data *cmNotifyEventData, size uintptr) uintptr {
	if size < 8 || !onBus(data, size) {
		return 0
	}
	watchMu.Lock()
	f := watchers[context]
	watchMu.Unlock()
	if f != nil {
		f()
	}
	return 0
}

// Watch llama a changed cada vez que se conecta o se desconecta algo por USB
// (o cambia su controlador), hasta que se cancele ctx.
func Watch(ctx context.Context, changed func()) error {
	if procCMRegisterNotification.Find() != nil {
		<-ctx.Done()
		return errors.New("esta versión de Windows no avisa de los dispositivos")
	}
	watchOnce.Do(func() { watchCB = syscall.NewCallback(notifyCallback) })
	watchMu.Lock()
	watchNext++
	key := watchNext
	watchers[key] = changed
	watchMu.Unlock()
	defer func() {
		watchMu.Lock()
		delete(watchers, key)
		watchMu.Unlock()
	}()

	const filterTypeDeviceInstance, flagAllDeviceInstances = 2, 2
	f := cmNotifyFilter{flags: flagAllDeviceInstances, filterType: filterTypeDeviceInstance}
	f.cbSize = uint32(unsafe.Sizeof(f))
	var handle uintptr
	if r, _, _ := procCMRegisterNotification.Call(uintptr(unsafe.Pointer(&f)), key, watchCB, uintptr(unsafe.Pointer(&handle))); r != 0 {
		// Sin avisos de Windows, se revisa cada pocos segundos.
		t := time.NewTicker(3 * time.Second)
		defer t.Stop()
		for {
			select {
			case <-ctx.Done():
				return nil
			case <-t.C:
				changed()
			}
		}
	}
	<-ctx.Done()
	procCMUnregisterNotification.Call(handle)
	return nil
}
