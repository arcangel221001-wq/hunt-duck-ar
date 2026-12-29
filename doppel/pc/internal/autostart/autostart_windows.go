//go:build windows

package autostart

import (
	"syscall"
	"unsafe"
)

const (
	runKey    = `Software\Microsoft\Windows\CurrentVersion\Run`
	valueName = "Doppel"
	// oldValueName es el del nombre anterior de Doppel.
	oldValueName = "Dopler"
	where        = `HKEY_CURRENT_USER\` + runKey
)

var (
	advapi32            = syscall.NewLazyDLL("advapi32.dll")
	procRegSetValueExW  = advapi32.NewProc("RegSetValueExW")
	procRegDeleteValueW = advapi32.NewProc("RegDeleteValueW")
	procRegCreateKeyExW = advapi32.NewProc("RegCreateKeyExW")
)

func openRun(write bool) (syscall.Handle, error) {
	k, _ := syscall.UTF16PtrFromString(runKey)
	var h syscall.Handle
	if !write {
		return h, syscall.RegOpenKeyEx(syscall.HKEY_CURRENT_USER, k, 0, syscall.KEY_QUERY_VALUE, &h)
	}
	r, _, _ := procRegCreateKeyExW.Call(uintptr(syscall.HKEY_CURRENT_USER), uintptr(unsafe.Pointer(k)), 0, 0, 0,
		uintptr(syscall.KEY_SET_VALUE|syscall.KEY_QUERY_VALUE), 0, uintptr(unsafe.Pointer(&h)), 0)
	if r != 0 {
		return 0, syscall.Errno(r)
	}
	return h, nil
}

func readValue(valueName string) (string, bool) {
	h, err := openRun(false)
	if err != nil {
		return "", false
	}
	defer syscall.RegCloseKey(h)
	name, _ := syscall.UTF16PtrFromString(valueName)
	buf := make([]uint16, 2048)
	n := uint32(len(buf) * 2)
	var typ uint32
	if syscall.RegQueryValueEx(h, name, nil, &typ, (*byte)(unsafe.Pointer(&buf[0])), &n) != nil {
		return "", false
	}
	if typ != syscall.REG_SZ && typ != syscall.REG_EXPAND_SZ {
		return "", true
	}
	return syscall.UTF16ToString(buf[:n/2]), true
}

// Get dice si Doppel se abre al iniciar sesión en Windows.
func Get() Status { return get(valueName) }

// GetOld dice si sigue el inicio automático de «Dopler», el nombre anterior.
func GetOld() Status { return get(oldValueName) }

func get(valueName string) Status {
	v, ok := readValue(valueName)
	return Status{Supported: true, Enabled: ok, Exe: runValueExe(v), Where: where}
}

// Enable hace que exe se abra en segundo plano al iniciar sesión.
func Enable(exe string) error { return setValue(valueName, runValue(exe)) }

func setValue(valueName, value string) error {
	h, err := openRun(true)
	if err != nil {
		return err
	}
	defer syscall.RegCloseKey(h)
	name, _ := syscall.UTF16PtrFromString(valueName)
	data, _ := syscall.UTF16FromString(value)
	r, _, _ := procRegSetValueExW.Call(uintptr(h), uintptr(unsafe.Pointer(name)), 0, syscall.REG_SZ,
		uintptr(unsafe.Pointer(&data[0])), uintptr(len(data)*2))
	if r != 0 {
		return syscall.Errno(r)
	}
	return nil
}

// Disable quita el inicio automático.
func Disable() error { return deleteValue(valueName) }

// DisableOld quita el inicio automático de «Dopler», el nombre anterior.
func DisableOld() error { return deleteValue(oldValueName) }

func deleteValue(valueName string) error {
	h, err := openRun(true)
	if err != nil {
		return err
	}
	defer syscall.RegCloseKey(h)
	name, _ := syscall.UTF16PtrFromString(valueName)
	r, _, _ := procRegDeleteValueW.Call(uintptr(h), uintptr(unsafe.Pointer(name)))
	if r != 0 && syscall.Errno(r) != syscall.ERROR_FILE_NOT_FOUND {
		return syscall.Errno(r)
	}
	return nil
}
