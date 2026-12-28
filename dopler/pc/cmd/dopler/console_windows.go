//go:build windows

package main

import (
	"os"
	"syscall"
	"time"
	"unsafe"
)

var (
	kernel32                  = syscall.NewLazyDLL("kernel32.dll")
	user32                    = syscall.NewLazyDLL("user32.dll")
	procSetConsoleMode        = kernel32.NewProc("SetConsoleMode")
	procGetConsoleWindow      = kernel32.NewProc("GetConsoleWindow")
	procAllocConsole          = kernel32.NewProc("AllocConsole")
	procAttachConsole         = kernel32.NewProc("AttachConsole")
	procSetStdHandle          = kernel32.NewProc("SetStdHandle")
	procSetConsoleTitleW      = kernel32.NewProc("SetConsoleTitleW")
	procSetConsoleCtrlHandler = kernel32.NewProc("SetConsoleCtrlHandler")
	procIsIconic              = user32.NewProc("IsIconic")
	procShowWindow            = user32.NewProc("ShowWindow")
	procSetForegroundWindow   = user32.NewProc("SetForegroundWindow")
	procFlashWindowEx         = user32.NewProc("FlashWindowEx")
)

const attachParentProcess = ^uintptr(0) // (DWORD)-1

// stdHandleValid dice si la salida estándar ya va a algún lado útil: una
// consola, un archivo o una tubería (no NUL, que es lo que reciben los
// programas abiertos por otro sin salida, como desde el icono del reloj).
func stdHandleValid(which int) bool {
	h, err := syscall.GetStdHandle(which)
	if err != nil || h == 0 || h == syscall.InvalidHandle {
		return false
	}
	t, err := syscall.GetFileType(h)
	if err != nil {
		return false
	}
	switch t {
	case syscall.FILE_TYPE_DISK, syscall.FILE_TYPE_PIPE:
		return true
	case syscall.FILE_TYPE_CHAR:
		var mode uint32
		return syscall.GetConsoleMode(h, &mode) == nil
	}
	return false
}

func openConsoleFile(name string) *os.File {
	p, _ := syscall.UTF16PtrFromString(name)
	h, err := syscall.CreateFile(p, syscall.GENERIC_READ|syscall.GENERIC_WRITE, syscall.FILE_SHARE_READ|syscall.FILE_SHARE_WRITE,
		nil, syscall.OPEN_EXISTING, 0, 0)
	if err != nil {
		return nil
	}
	return os.NewFile(uintptr(h), name)
}

// setStdHandle cambia una de las salidas o la entrada estándar del proceso
// (STD_INPUT_HANDLE = -10, STD_OUTPUT_HANDLE = -11, STD_ERROR_HANDLE = -12).
func setStdHandle(which int, f *os.File) {
	procSetStdHandle.Call(uintptr(uint32(int32(which))), f.Fd())
}

// bindConsole conecta la entrada y la salida del programa a la consola.
func bindConsole() {
	if f := openConsoleFile("CONOUT$"); f != nil {
		os.Stdout, os.Stderr = f, f
		setStdHandle(syscall.STD_OUTPUT_HANDLE, f)
		setStdHandle(syscall.STD_ERROR_HANDLE, f)
	}
	if f := openConsoleFile("CONIN$"); f != nil {
		os.Stdin = f
		setStdHandle(syscall.STD_INPUT_HANDLE, f)
	}
}

// setupConsole prepara la ventana de texto. Dopler para Windows es un
// programa «de ventanas» para no abrir una consola al iniciar sesión: la
// ventana de texto se crea aquí cuando hace falta. Dice si la ventana es
// propia (se cierra al salir, así que hay que pausar antes de un error).
func setupConsole(kind consoleKind) (own bool) {
	if stdHandleValid(syscall.STD_OUTPUT_HANDLE) {
		return false // salida redirigida, o ejecutable de consola
	}
	switch kind {
	case consoleNone:
		return false
	case consoleParent:
		if r, _, _ := procAttachConsole.Call(attachParentProcess); r != 0 {
			bindConsole()
			os.Stdout.WriteString("\n")
			return false
		}
	}
	if r, _, _ := procAllocConsole.Call(); r == 0 {
		return false
	}
	bindConsole()
	title, _ := syscall.UTF16PtrFromString("Dopler")
	procSetConsoleTitleW.Call(uintptr(unsafe.Pointer(title)))
	return true
}

// redirectCrashes manda al registro lo que Windows escribiría si Dopler se
// cerrara por un error interno (sin consola se perdería).
func redirectCrashes(f *os.File, kind consoleKind) {
	if f != nil {
		setStdHandle(syscall.STD_ERROR_HANDLE, f)
	}
}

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

// callAttention muestra la ventana de Dopler: la restaura si está
// minimizada, intenta ponerla al frente y la hace parpadear en la barra de
// tareas hasta que se mire (Windows no siempre deja ponerla al frente).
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

// exitSignals: Ctrl+C y cerrar la ventana.
func exitSignals() []os.Signal { return []os.Signal{os.Interrupt, syscall.SIGTERM} }

// Avisos de la consola (CTRL_…_EVENT).
const (
	ctrlCloseEvent    = 2
	ctrlLogoffEvent   = 5
	ctrlShutdownEvent = 6
)

var (
	// consoleClosing recibe el aviso de Windows de que la ventana se cierra
	// (o se cierra la sesión, o se apaga).
	consoleClosing = make(chan uint32, 1)
	ctrlCB         uintptr
)

// watchConsoleEvents atiende los avisos de cierre de la consola. Windows
// cierra el programa en cuanto el aviso se da por atendido (Go no espera lo
// suficiente): Dopler lo retiene unos segundos, mientras se deja en segundo
// plano y suelta el lápiz; al terminar, sale solo antes de ese plazo.
func watchConsoleEvents() {
	if ctrlCB != 0 {
		return
	}
	ctrlCB = syscall.NewCallback(func(event uintptr) uintptr {
		switch event {
		case ctrlCloseEvent, ctrlLogoffEvent, ctrlShutdownEvent:
		default:
			return 0 // Ctrl+C: lo atiende Go (os.Interrupt)
		}
		select {
		case consoleClosing <- uint32(event):
		default:
		}
		time.Sleep(4500 * time.Millisecond) // Windows da unos 5 s
		return 1
	})
	procSetConsoleCtrlHandler.Call(ctrlCB, 1)
}

// closingWindow dice si el aviso de cierre es de la ventana (y no de cerrar
// sesión o apagar): con el inicio automático, Dopler sigue en segundo plano.
func closingWindow(event uint32) bool { return event == ctrlCloseEvent }

// closedWindow: Ctrl+C. Con el inicio automático, Dopler sigue en segundo
// plano.
func closedWindow(os.Signal) bool { return true }

// consoleGone dice si la señal es porque la ventana se está cerrando: ya no
// se puede escribir en ella (se trabaría).
func consoleGone(s os.Signal) bool { return s == syscall.SIGTERM }

// ignoreHangup no hace falta en Windows.
func ignoreHangup() {}
