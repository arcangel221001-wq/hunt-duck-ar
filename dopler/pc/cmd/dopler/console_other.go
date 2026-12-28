//go:build !windows

package main

import (
	"os"
	"os/signal"
	"syscall"
)

// setupConsole: en Linux y macOS se usa la terminal tal cual.
func setupConsole(consoleKind) bool { return false }

// redirectCrashes manda al registro lo que el programa escribiría si se
// cerrara por un error interno, cuando no hay terminal (segundo plano).
func redirectCrashes(f *os.File, kind consoleKind) {
	if f != nil && kind == consoleNone {
		_ = dupStderr(int(f.Fd()))
	}
}

// prepareConsole solo hace falta en Windows.
func prepareConsole() {}

// callAttention solo hace algo en Windows (el aviso sonoro va en el texto).
func callAttention() {}

// exitSignals: Ctrl+C, cerrar la terminal y pedido de cerrarse (SIGTERM).
func exitSignals() []os.Signal { return []os.Signal{os.Interrupt, syscall.SIGTERM, syscall.SIGHUP} }

// closedWindow: Ctrl+C o se cerró la terminal (SIGTERM es el sistema, otro
// Dopler o alguien que pidió cerrarlo del todo).
func closedWindow(s os.Signal) bool { return s == os.Interrupt || s == syscall.SIGHUP }

// consoleGone: se cerró la terminal.
func consoleGone(s os.Signal) bool { return s == syscall.SIGHUP }

// watchConsoleEvents no hace falta fuera de Windows (allí la terminal manda
// señales).
func watchConsoleEvents() {}

// consoleClosing no recibe nada fuera de Windows.
var consoleClosing chan uint32

func closingWindow(uint32) bool { return false }

// ignoreHangup deja seguir a Dopler en segundo plano aunque se cierre la
// terminal desde la que se abrió.
func ignoreHangup() { signal.Ignore(syscall.SIGHUP) }
