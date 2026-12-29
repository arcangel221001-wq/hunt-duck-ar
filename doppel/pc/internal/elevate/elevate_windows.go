//go:build windows

package elevate

import (
	"errors"
	"fmt"
	"strings"
	"syscall"
	"time"
	"unsafe"
)

var (
	shell32              = syscall.NewLazyDLL("shell32.dll")
	kernel32             = syscall.NewLazyDLL("kernel32.dll")
	procShellExecuteExW  = shell32.NewProc("ShellExecuteExW")
	procGetConsoleWindow = kernel32.NewProc("GetConsoleWindow")
)

// shellExecuteInfo es SHELLEXECUTEINFOW.
type shellExecuteInfo struct {
	cbSize       uint32
	fMask        uint32
	hwnd         uintptr
	lpVerb       *uint16
	lpFile       *uint16
	lpParameters *uint16
	lpDirectory  *uint16
	nShow        int32
	hInstApp     uintptr
	lpIDList     uintptr
	lpClass      *uint16
	hkeyClass    uintptr
	dwHotKey     uint32
	hIcon        uintptr
	hProcess     syscall.Handle
}

const (
	seeMaskNoCloseProcess = 0x00000040
	seeMaskNoAsync        = 0x00000100
	swHide                = 0
	errorCancelled        = 1223
)

// Window es la ventana sobre la que se muestra el aviso (0 = la consola).
var Window uintptr

// Run ejecuta file con params como administrador, espera a que termine y
// devuelve su código de salida. Si no se da permiso devuelve ErrCanceled.
func Run(file, params string, timeout time.Duration) (uint32, error) {
	verb, _ := syscall.UTF16PtrFromString("runas")
	f, err := syscall.UTF16PtrFromString(file)
	if err != nil {
		return 0, err
	}
	p, err := syscall.UTF16PtrFromString(params)
	if err != nil {
		return 0, err
	}
	hwnd := Window
	if hwnd == 0 {
		hwnd, _, _ = procGetConsoleWindow.Call()
	}
	info := shellExecuteInfo{
		fMask:        seeMaskNoCloseProcess | seeMaskNoAsync,
		hwnd:         hwnd,
		lpVerb:       verb,
		lpFile:       f,
		lpParameters: p,
		nShow:        swHide,
	}
	info.cbSize = uint32(unsafe.Sizeof(info))
	ok, _, callErr := procShellExecuteExW.Call(uintptr(unsafe.Pointer(&info)))
	if ok == 0 {
		var errno syscall.Errno
		if errors.As(callErr, &errno) && errno == errorCancelled {
			return 0, ErrCanceled
		}
		return 0, fmt.Errorf("no se pudo pedir permiso de administrador: %v", callErr)
	}
	if info.hProcess == 0 {
		return 0, errors.New("Windows no devolvió el proceso con permiso de administrador")
	}
	defer syscall.CloseHandle(info.hProcess)
	ev, err := syscall.WaitForSingleObject(info.hProcess, uint32(timeout/time.Millisecond))
	if err != nil {
		return 0, err
	}
	if ev != syscall.WAIT_OBJECT_0 {
		return 0, ErrTimeout
	}
	var code uint32
	if err := syscall.GetExitCodeProcess(info.hProcess, &code); err != nil {
		return 0, err
	}
	return code, nil
}

// IsElevated dice si este proceso ya tiene permiso de administrador.
func IsElevated() bool {
	proc, err := syscall.GetCurrentProcess()
	if err != nil {
		return false
	}
	var t syscall.Token
	if err := syscall.OpenProcessToken(proc, syscall.TOKEN_QUERY, &t); err != nil {
		return false
	}
	defer t.Close()
	const tokenElevation = 20
	var elevated, n uint32
	err = syscall.GetTokenInformation(t, tokenElevation, (*byte)(unsafe.Pointer(&elevated)), 4, &n)
	return err == nil && elevated != 0
}

// Quote arma un argumento para la línea de órdenes de Windows.
func Quote(s string) string {
	if s != "" && !strings.ContainsAny(s, " \t\"") {
		return s
	}
	return syscall.EscapeArg(s)
}
