//go:build windows

package instance

import (
	"errors"
	"os/exec"
	"runtime"
	"syscall"
	"time"
	"unsafe"
)

var (
	kernel32                     = syscall.NewLazyDLL("kernel32.dll")
	user32                       = syscall.NewLazyDLL("user32.dll")
	procCreateMutexW             = kernel32.NewProc("CreateMutexW")
	procOpenMutexW               = kernel32.NewProc("OpenMutexW")
	procReleaseMutex             = kernel32.NewProc("ReleaseMutex")
	procCreateEventW             = kernel32.NewProc("CreateEventW")
	procOpenEventW               = kernel32.NewProc("OpenEventW")
	procSetEvent                 = kernel32.NewProc("SetEvent")
	procResetEvent               = kernel32.NewProc("ResetEvent")
	procWaitForMultipleObjects   = kernel32.NewProc("WaitForMultipleObjects")
	procAllowSetForegroundWindow = user32.NewProc("AllowSetForegroundWindow")
)

// Nombres de los objetos de Windows (uno por sesión de la cuenta). Variables
// para las pruebas.
var (
	mutexName = `Local\Doppel-PC`
	quitName  = `Local\Doppel-PC-cerrar`
	showName  = `Local\Doppel-PC-mostrar`

	// Los de «Dopler», el nombre anterior de Doppel.
	oldMutexName = `Local\Dopler-PC`
	oldQuitName  = `Local\Dopler-PC-cerrar`
	oldShowName  = `Local\Dopler-PC-mostrar`
)

const (
	waitObject0   = 0
	waitAbandoned = 0x80
	waitTimeout   = 0x102
	eventModify   = 0x0002
	synchronize   = 0x00100000
	mutexModify   = 0x0001
)

// lockImpl guarda el mutex de Windows. Un mutex es de un hilo: el que lo
// toma debe soltarlo, así que todo se hace en una gorrutina fija a su hilo.
type lockImpl struct {
	try     chan time.Duration
	result  chan bool
	done    chan struct{} // se cierra para soltar el mutex
	exited  chan struct{} // se cierra cuando ya se soltó
	events  [2]syscall.Handle
	stopped chan struct{}
}

func utf16(s string) *uint16 {
	p, _ := syscall.UTF16PtrFromString(s)
	return p
}

func newLock() (*lockImpl, error) {
	l := &lockImpl{try: make(chan time.Duration), result: make(chan bool), done: make(chan struct{}), exited: make(chan struct{})}
	errc := make(chan error, 1)
	go func() {
		defer close(l.exited)
		runtime.LockOSThread() // el hilo muere con la gorrutina: Windows suelta el mutex
		h, _, e := procCreateMutexW.Call(0, 0, uintptr(unsafe.Pointer(utf16(mutexName))))
		if h == 0 {
			errc <- e
			return
		}
		errc <- nil
		defer syscall.CloseHandle(syscall.Handle(h))
		owned := false
		for !owned {
			select {
			case d, ok := <-l.try:
				if !ok {
					return
				}
				ms := uint32(d / time.Millisecond)
				r, _ := syscall.WaitForSingleObject(syscall.Handle(h), ms)
				owned = r == waitObject0 || r == waitAbandoned
				l.result <- owned
			case <-l.done:
				return
			}
		}
		<-l.done
		procReleaseMutex.Call(h)
	}()
	if err := <-errc; err != nil {
		return nil, err
	}
	return l, nil
}

func (l *lockImpl) attempt(d time.Duration) bool {
	l.try <- d
	return <-l.result
}

func tryLock(dir string) (*lockImpl, bool, error) {
	l, err := newLock()
	if err != nil {
		return nil, false, err
	}
	if l.attempt(0) {
		return l, true, nil
	}
	close(l.done)
	return nil, false, nil
}

func waitLock(dir string, timeout time.Duration) (*lockImpl, bool, error) {
	l, err := newLock()
	if err != nil {
		return nil, false, err
	}
	if l.attempt(timeout) {
		return l, true, nil
	}
	close(l.done)
	return nil, false, nil
}

func (l *lockImpl) listen(dir string, reqs chan<- Request) error {
	for i, name := range []string{quitName, showName} {
		h, _, e := procCreateEventW.Call(0, 0, 0, uintptr(unsafe.Pointer(utf16(name))))
		if h == 0 {
			l.closeEvents()
			return e
		}
		// Un pedido viejo (de un Doppel que se cerró mal) no cuenta.
		procResetEvent.Call(h)
		l.events[i] = syscall.Handle(h)
	}
	l.stopped = make(chan struct{})
	go func() {
		defer close(l.stopped)
		for {
			r, _, _ := procWaitForMultipleObjects.Call(2, uintptr(unsafe.Pointer(&l.events[0])), 0, syscall.INFINITE)
			select {
			case <-l.done:
				return
			default:
			}
			var req Request
			switch r {
			case waitObject0:
				req = Quit
			case waitObject0 + 1:
				req = Show
			default:
				return
			}
			select {
			case reqs <- req:
			default:
			}
		}
	}()
	return nil
}

func (l *lockImpl) closeEvents() {
	for _, h := range l.events {
		if h != 0 {
			syscall.CloseHandle(h)
		}
	}
}

func (l *lockImpl) release() {
	select {
	case <-l.done:
		return
	default:
	}
	close(l.done)
	if l.stopped != nil {
		// Despierta la espera para que termine.
		procSetEvent.Call(uintptr(l.events[1]))
		<-l.stopped
	}
	l.closeEvents()
	<-l.exited
}

func request(dir string, other Other, req Request) error {
	name := quitName
	if req == Show {
		name = showName
		// El que pide acaba de abrirlo la persona: le cede el permiso de
		// ponerse al frente.
		if other.PID != 0 {
			procAllowSetForegroundWindow.Call(uintptr(other.PID))
		}
	}
	h, _, e := procOpenEventW.Call(eventModify, 0, uintptr(unsafe.Pointer(utf16(name))))
	if h == 0 {
		return e
	}
	defer syscall.CloseHandle(syscall.Handle(h))
	if r, _, e := procSetEvent.Call(h); r == 0 {
		return e
	}
	return nil
}

func alive(pid int) bool {
	const queryLimited, stillActive = 0x1000, 259
	h, err := syscall.OpenProcess(queryLimited, false, uint32(pid))
	if err != nil {
		// Sin permiso para mirarlo: existe.
		return errors.Is(err, syscall.ERROR_ACCESS_DENIED)
	}
	defer syscall.CloseHandle(h)
	var code uint32
	if syscall.GetExitCodeProcess(h, &code) != nil {
		return true
	}
	return code == stillActive
}

const (
	detachedProcess        = 0x00000008
	createNewProcessGroup  = 0x00000200
	createBreakawayFromJob = 0x01000000
)

func detach(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{CreationFlags: detachedProcess | createNewProcessGroup | createBreakawayFromJob}
}

// Si el programa que abrió Doppel no deja salir de su grupo de procesos, se
// abre sin salir de él.
func detachFallback(_ *exec.Cmd, exe string, args []string) *exec.Cmd {
	cmd := exec.Command(exe, args...)
	cmd.SysProcAttr = &syscall.SysProcAttr{CreationFlags: detachedProcess | createNewProcessGroup}
	return cmd
}

// closeOld: mientras Dopler está abierto tiene su mutex; se le pide cerrarse
// con su evento de cerrar y se espera a que suelte el mutex y termine.
func closeOld(dir string, timeout time.Duration) (bool, error) {
	h, _, _ := procOpenMutexW.Call(synchronize|mutexModify, 0, uintptr(unsafe.Pointer(utf16(oldMutexName))))
	if h == 0 {
		return false, nil // no hay ninguno abierto
	}
	defer syscall.CloseHandle(syscall.Handle(h))
	// El mutex es del hilo que lo toma, y lo debe soltar ese mismo hilo.
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	if r, _ := syscall.WaitForSingleObject(syscall.Handle(h), 0); r == waitObject0 || r == waitAbandoned {
		procReleaseMutex.Call(h)
		return false, nil
	}
	other := readOther(dir)
	deadline := time.Now().Add(timeout)
	for {
		// Uno que se acaba de abrir todavía no escucha: se espera un poco.
		ev, _, _ := procOpenEventW.Call(eventModify, 0, uintptr(unsafe.Pointer(utf16(oldQuitName))))
		if ev != 0 {
			procSetEvent.Call(ev)
			syscall.CloseHandle(syscall.Handle(ev))
			break
		}
		if time.Now().After(deadline) {
			return true, errors.New("no responde")
		}
		time.Sleep(100 * time.Millisecond)
	}
	ms := uint32(time.Until(deadline) / time.Millisecond)
	if r, _ := syscall.WaitForSingleObject(syscall.Handle(h), ms); r != waitObject0 && r != waitAbandoned {
		return true, ErrOldStillOpen
	}
	procReleaseMutex.Call(h)
	// Suelta el mutex al final, ya sin la red: se espera a que termine.
	if other.PID != 0 {
		if p, err := syscall.OpenProcess(synchronize, false, uint32(other.PID)); err == nil {
			syscall.WaitForSingleObject(p, 5000)
			syscall.CloseHandle(p)
		}
	}
	return true, nil
}
