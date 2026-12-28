package main

import (
	"bufio"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

// consoleKind dice qué ventana de texto usa Dopler.
type consoleKind int

const (
	consoleWindow consoleKind = iota // la ventana de Dopler
	consoleParent                    // la de quien lo abrió (opciones que solo hacen algo y terminan)
	consoleNone                      // ninguna: segundo plano
)

// console escribe mensajes sin romper la línea de estado y los guarda en el
// registro.
type console struct {
	mu     sync.Mutex
	status string
	tty    bool
	out    io.Writer // nil: sin ventana (segundo plano)
	log    io.Writer // registro (puede ser nil)
}

func (c *console) clearStatus() {
	if c.tty && c.status != "" && c.out != nil {
		fmt.Fprint(c.out, "\r"+strings.Repeat(" ", len([]rune(c.status)))+"\r")
	}
}

func (c *console) Printf(format string, args ...any) {
	c.mu.Lock()
	defer c.mu.Unlock()
	text := fmt.Sprintf(format, args...)
	if c.log != nil {
		fmt.Fprint(c.log, strings.TrimPrefix(text, "\a"))
	}
	if c.out == nil {
		return
	}
	c.clearStatus()
	fmt.Fprint(c.out, text)
	if c.tty && c.status != "" {
		fmt.Fprint(c.out, c.status)
	}
}

func (c *console) Logf(format string, args ...any) {
	now := time.Now()
	msg := fmt.Sprintf(format, args...)
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.log != nil {
		fmt.Fprintf(c.log, "[%s] %s\n", now.Format("2006-01-02 15:04:05"), msg)
	}
	if c.out == nil {
		return
	}
	c.clearStatus()
	fmt.Fprintf(c.out, "[%s] %s\n", now.Format("15:04:05"), msg)
	if c.tty && c.status != "" {
		fmt.Fprint(c.out, c.status)
	}
}

func (c *console) SetStatus(s string) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if !c.tty || c.out == nil {
		return
	}
	c.clearStatus()
	c.status = s
	fmt.Fprint(c.out, s)
}

func isTerminal(f *os.File) bool {
	if f == nil {
		return false
	}
	st, err := f.Stat()
	return err == nil && st.Mode()&os.ModeCharDevice != 0
}

// logMax: al pasar de este tamaño, el registro empieza de nuevo (el anterior
// queda como dopler.log.1).
const logMax = 1 << 20

// openLog abre el registro de Dopler (dopler.log, junto a la configuración).
func openLog(dir string) (*os.File, string) {
	path := filepath.Join(dir, "dopler.log")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil, path
	}
	if st, err := os.Stat(path); err == nil && st.Size() > logMax {
		_ = os.Rename(path, path+".1")
	}
	f, err := os.OpenFile(path, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o600)
	if err != nil {
		return nil, path
	}
	return f, path
}

// pauseConsole mantiene abierta la ventana propia hasta que se lea el mensaje.
func pauseConsole() {
	fmt.Print("\nPresiona Enter para cerrar...")
	_, _ = bufio.NewReader(os.Stdin).ReadString('\n')
}
