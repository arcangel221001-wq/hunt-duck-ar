//go:build windows

package main

import (
	"os"
	"syscall"
)

var procSetConsoleMode = syscall.NewLazyDLL("kernel32.dll").NewProc("SetConsoleMode")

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
