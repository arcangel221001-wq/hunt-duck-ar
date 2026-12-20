//go:build windows

package main

import (
	"os"
	"syscall"
	"unsafe"
)

var (
	kernel32                = syscall.NewLazyDLL("kernel32.dll")
	user32                  = syscall.NewLazyDLL("user32.dll")
	procSetConsoleMode      = kernel32.NewProc("SetConsoleMode")
	procGetConsoleWindow    = kernel32.NewProc("GetConsoleWindow")
	procIsIconic            = user32.NewProc("IsIconic")
	procShowWindow          = user32.NewProc("ShowWindow")
	procSetForegroundWindow = user32.NewProc("SetForegroundWindow")
	procFlashWindowEx       = user32.NewProc("FlashWindowEx")
)

// prepareConsole quita la «edición rápida» de la consola de Windows. Con ella
// activa, un clic dentro de la ventana empieza a seleccionar texto y Windows
// detiene el programa hasta que se pulsa una tecla: la tableta se queda sin
// respuesta (o sin PIN) y parece que «no conecta».
func prepareConsole() {
	h := syscall.Handle(os.Stdin.Fd())
	var mode uint32
	if syscall.GetConsoleMode(h, &mode) != nil {
		return
	}
	const quickEdit, extendedFlags = 0x0040, 0x0080
	_, _, _ = procSetConsoleMode.Call(uintptr(h), uintptr(mode&^quickEdit|extendedFlags))
}

// flashInfo es FLASHWINFO.
type flashInfo struct {
	cbSize    uint32
	hwnd      uintptr
	dwFlags   uint32
	uCount    uint32
	dwTimeout uint32
}

// callAttention muestra la ventana de Dopler cuando la tableta pide el PIN: la
// restaura si está minimizada, intenta ponerla al frente y la hace parpadear
// en la barra de tareas hasta que se mire (Windows no siempre deja ponerla al
// frente).
func callAttention() {
	hwnd, _, _ := procGetConsoleWindow.Call()
	if hwnd == 0 {
		return
	}
	if iconic, _, _ := procIsIconic.Call(hwnd); iconic != 0 {
		_, _, _ = procShowWindow.Call(hwnd, 9) // SW_RESTORE
	}
	_, _, _ = procSetForegroundWindow.Call(hwnd)
	const flashAll, flashUntilForeground = 0x3, 0xC
	fi := flashInfo{hwnd: hwnd, dwFlags: flashAll | flashUntilForeground}
	fi.cbSize = uint32(unsafe.Sizeof(fi))
	_, _, _ = procFlashWindowEx.Call(uintptr(unsafe.Pointer(&fi)))
}
