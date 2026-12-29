//go:build unix

package instance

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"time"
)

type lockImpl struct {
	f *os.File
}

// Archivo de bloqueo de Doppel y el de «Dopler», su nombre anterior.
var (
	lockName    = "doppel.lock"
	oldLockName = "dopler.lock"
)

func lockPath(dir string) string { return filepath.Join(dir, lockName) }

func tryLock(dir string) (*lockImpl, bool, error) {
	f, err := os.OpenFile(lockPath(dir), os.O_RDWR|os.O_CREATE, 0o600)
	if err != nil {
		return nil, false, err
	}
	if err := syscall.Flock(int(f.Fd()), syscall.LOCK_EX|syscall.LOCK_NB); err != nil {
		f.Close()
		if errors.Is(err, syscall.EWOULDBLOCK) {
			return nil, false, nil
		}
		return nil, false, err
	}
	return &lockImpl{f: f}, true, nil
}

func waitLock(dir string, timeout time.Duration) (*lockImpl, bool, error) {
	deadline := time.Now().Add(timeout)
	for {
		l, ok, err := tryLock(dir)
		if err != nil || ok {
			return l, ok, err
		}
		if time.Now().After(deadline) {
			return nil, false, nil
		}
		time.Sleep(100 * time.Millisecond)
	}
}

// En Linux y macOS el pedido de cerrarse llega como SIGTERM (y no hay
// ventana propia que mostrar).
func (l *lockImpl) listen(dir string, reqs chan<- Request) error { return nil }

func (l *lockImpl) release() {
	_ = syscall.Flock(int(l.f.Fd()), syscall.LOCK_UN)
	l.f.Close()
}

// ErrCannotShow: en Linux y macOS no se puede traer al frente otra terminal.
var ErrCannotShow = errors.New("no se puede mostrar la otra ventana")

func request(dir string, other Other, req Request) error {
	if other.PID == 0 {
		return errors.New("no se sabe qué Doppel está abierto")
	}
	if req == Show {
		return ErrCannotShow
	}
	return syscall.Kill(other.PID, syscall.SIGTERM)
}

func alive(pid int) bool {
	err := syscall.Kill(pid, 0)
	return err == nil || errors.Is(err, syscall.EPERM)
}

func detach(cmd *exec.Cmd) {
	// Sesión propia: no se cierra al cerrar la terminal.
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
}

func detachFallback(*exec.Cmd, string, []string) *exec.Cmd { return nil }

// closeOld: Dopler tiene bloqueado dopler.lock mientras está abierto, y se
// cierra con SIGTERM.
func closeOld(dir string, timeout time.Duration) (bool, error) {
	f, err := os.OpenFile(filepath.Join(dir, oldLockName), os.O_RDWR, 0)
	if err != nil {
		return false, nil // nunca se abrió
	}
	defer f.Close()
	if free(f) {
		return false, nil
	}
	other := readOther(dir)
	if other.PID == 0 {
		return true, errors.New("no se sabe qué proceso es")
	}
	if err := syscall.Kill(other.PID, syscall.SIGTERM); err != nil {
		return true, err
	}
	deadline := time.Now().Add(timeout)
	for !free(f) {
		if time.Now().After(deadline) {
			return true, ErrOldStillOpen
		}
		time.Sleep(100 * time.Millisecond)
	}
	return true, nil
}

// free dice si nadie tiene bloqueado el archivo (lo bloquea y lo suelta).
func free(f *os.File) bool {
	if syscall.Flock(int(f.Fd()), syscall.LOCK_EX|syscall.LOCK_NB) != nil {
		return false
	}
	_ = syscall.Flock(int(f.Fd()), syscall.LOCK_UN)
	return true
}
