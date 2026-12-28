// Package instance hace que haya un solo Dopler abierto en la cuenta: si se
// abre la ventana mientras Dopler está en segundo plano, la ventana toma su
// lugar; si ya hay una ventana, se muestra esa en vez de abrir otra.
package instance

import (
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"time"
)

// Mode es cómo está abierto Dopler.
type Mode string

const (
	Window     Mode = "ventana"
	Background Mode = "segundo-plano"
)

// Other es el Dopler que ya estaba abierto.
type Other struct {
	PID  int
	Mode Mode
}

// RunningError: ya hay otro Dopler abierto.
type RunningError struct {
	Other Other
	Shown bool // se le pidió mostrar su ventana
}

func (e *RunningError) Error() string {
	if e.Other.PID == 0 {
		return "Dopler ya está abierto"
	}
	return fmt.Sprintf("Dopler ya está abierto (%s, proceso %d)", e.Other.Mode, e.Other.PID)
}

// Request es un pedido de otro Dopler.
type Request int

const (
	Quit Request = iota + 1 // otro Dopler va a tomar su lugar: cerrarse
	Show                    // mostrar la ventana
)

// Options dice cómo tomar el lugar.
type Options struct {
	Dir  string // carpeta de la configuración
	Mode Mode
	// TakeOver: si el otro está en segundo plano, se le pide cerrarse y se
	// espera (la ventana toma su lugar).
	TakeOver bool
	// Wait: si el otro no se va a cerrar por pedido, cuánto esperar a que se
	// cierre solo (al volver al segundo plano tras cerrar la ventana).
	Wait time.Duration
}

// takeOverTimeout: cuánto se espera a que el otro se cierre.
var takeOverTimeout = 15 * time.Second

// Lock es el lugar del único Dopler abierto.
type Lock struct {
	// Requests trae los pedidos de otros Dopler (en Linux y macOS, el pedido
	// de cerrarse llega como SIGTERM).
	Requests <-chan Request
	impl     *lockImpl
	info     string
}

// Acquire toma el lugar del único Dopler abierto.
func Acquire(o Options) (*Lock, error) {
	if err := os.MkdirAll(o.Dir, 0o700); err != nil {
		return nil, err
	}
	l, ok, err := tryLock(o.Dir)
	if err != nil {
		return nil, err
	}
	if !ok {
		other := readOther(o.Dir)
		switch {
		case o.TakeOver && other.Mode == Background:
			if err := request(o.Dir, other, Quit); err != nil {
				return nil, fmt.Errorf("no se pudo cerrar el Dopler en segundo plano: %w", err)
			}
			l, ok, err = waitLock(o.Dir, takeOverTimeout)
		case o.Mode == Window && other.Mode == Window:
			shown := request(o.Dir, other, Show) == nil
			return nil, &RunningError{Other: other, Shown: shown}
		case o.Wait > 0:
			l, ok, err = waitLock(o.Dir, o.Wait)
		}
		if err != nil {
			return nil, err
		}
		if !ok {
			return nil, &RunningError{Other: readOther(o.Dir)}
		}
	}
	reqs := make(chan Request, 4)
	if err := l.listen(o.Dir, reqs); err != nil {
		l.release()
		return nil, err
	}
	lock := &Lock{Requests: reqs, impl: l}
	lock.info = infoPath(o.Dir)
	if err := writeInfo(lock.info, Other{PID: os.Getpid(), Mode: o.Mode}); err != nil {
		l.release()
		return nil, err
	}
	return lock, nil
}

// ShowExisting: si ya hay una ventana de Dopler abierta, le pide que se
// muestre y dice true (así no se abre otra ventana, ni siquiera un momento).
func ShowExisting(dir string) bool {
	if _, err := os.Stat(dir); err != nil {
		return false
	}
	l, ok, err := tryLock(dir)
	if err != nil {
		return false
	}
	if ok {
		l.release()
		return false
	}
	other := readOther(dir)
	return other.Mode == Window && request(dir, other, Show) == nil
}

// Release deja el lugar (también se deja solo al cerrarse el programa).
func (l *Lock) Release() {
	if l == nil || l.impl == nil {
		return
	}
	_ = os.Remove(l.info)
	l.impl.release()
	l.impl = nil
}

func infoPath(dir string) string { return filepath.Join(dir, "instancia.txt") }

func writeInfo(path string, o Other) error {
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, []byte(fmt.Sprintf("%d %s\n", o.PID, o.Mode)), 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

func parseInfo(s string) Other {
	f := strings.Fields(s)
	if len(f) != 2 {
		return Other{}
	}
	pid, err := strconv.Atoi(f[0])
	if err != nil || pid <= 0 {
		return Other{}
	}
	return Other{PID: pid, Mode: Mode(f[1])}
}

// readOther lee quién tiene el lugar. Si el que lo tiene acaba de abrirse,
// todavía puede no haberlo escrito (o quedar el de un Dopler que se cerró
// mal): se espera un poco a que aparezca uno vivo.
func readOther(dir string) Other {
	deadline := time.Now().Add(2 * time.Second)
	for {
		b, _ := os.ReadFile(infoPath(dir))
		o := parseInfo(string(b))
		if o.PID != 0 && o.PID != os.Getpid() && alive(o.PID) {
			return o
		}
		if time.Now().After(deadline) {
			return Other{}
		}
		time.Sleep(100 * time.Millisecond)
	}
}

// ErrSpawn: no se pudo abrir el otro Dopler.
var ErrSpawn = errors.New("no se pudo abrir Dopler")

// Spawn abre otro Dopler aparte, que sigue abierto aunque este se cierre
// (por ejemplo, el de segundo plano al cerrar la ventana).
func Spawn(exe string, args ...string) error {
	cmd := exec.Command(exe, args...)
	detach(cmd)
	if err := cmd.Start(); err != nil {
		if retry := detachFallback(cmd, exe, args); retry != nil {
			if err2 := retry.Start(); err2 == nil {
				return retry.Process.Release()
			}
		}
		return fmt.Errorf("%w: %v", ErrSpawn, err)
	}
	return cmd.Process.Release()
}
