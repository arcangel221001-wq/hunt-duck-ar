//go:build !windows

package tray

import (
	"errors"
	"os"
	"os/exec"
	"runtime"
	"strings"
)

// Tray: en Linux y macOS Dopler no pone icono (haría falta una biblioteca
// del escritorio); los avisos van por las notificaciones del sistema.
type Tray struct{}

// ErrUnsupported: no hay icono en este sistema.
var ErrUnsupported = errors.New("sin icono en este sistema")

// New no pone icono en este sistema.
func New(Options) (*Tray, error) { return nil, ErrUnsupported }

// Supported: no hay icono.
func Supported() bool { return false }

func (*Tray) SetTip(string) {}
func (*Tray) Close()        {}

// Notify muestra una notificación del escritorio (onClick no se usa).
func (*Tray) Notify(title, text string, onClick func()) { Desktop(title, text, false) }

// appleQuote cita un texto para AppleScript.
func appleQuote(s string) string {
	return `"` + strings.NewReplacer(`\`, `\\`, `"`, `\"`).Replace(s) + `"`
}

// Desktop muestra una notificación del escritorio, si se puede.
func Desktop(title, text string, urgent bool) {
	switch runtime.GOOS {
	case "darwin":
		_ = exec.Command("osascript", "-e", "display notification "+appleQuote(text)+" with title "+appleQuote(title)).Start()
	default:
		if os.Getenv("DISPLAY") == "" && os.Getenv("WAYLAND_DISPLAY") == "" {
			return
		}
		p, err := exec.LookPath("notify-send")
		if err != nil {
			return
		}
		args := []string{"-a", "Dopler", "-i", "input-tablet"}
		if urgent {
			args = append(args, "-u", "critical")
		}
		cmd := exec.Command(p, append(args, "--", title, text)...)
		if cmd.Start() == nil {
			go func() { _ = cmd.Wait() }()
		}
	}
}

// Alert muestra un aviso importante (el PIN). En macOS es una ventanita; en
// Linux, una notificación que no se va sola.
func Alert(title, text string) (dismiss func()) {
	if runtime.GOOS == "darwin" {
		cmd := exec.Command("osascript", "-e", "display dialog "+appleQuote(text)+" with title "+appleQuote(title)+
			` buttons {"OK"} default button 1 giving up after 300`)
		if cmd.Start() != nil {
			return func() {}
		}
		go func() { _ = cmd.Wait() }()
		return func() { _ = cmd.Process.Kill() }
	}
	Desktop(title, text, true)
	return func() {}
}
