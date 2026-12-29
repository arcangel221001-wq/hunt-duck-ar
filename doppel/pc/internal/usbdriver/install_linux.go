//go:build linux

package usbdriver

import (
	"errors"
	"fmt"
	"os"
	"os/exec"
	"strings"
)

// UdevPath es la regla de udev de Doppel. El número 51 la pone después de la
// regla que lee las interfaces USB (50) y antes de la que da los permisos a
// quien usa la PC (73, «uaccess»).
const UdevPath = "/etc/udev/rules.d/51-doppel-android.rules"

const udevMarker = "DOPPEL-UDEV-1"

// oldUdevPath y oldUdevMarker son los de la regla de «Dopler», el nombre
// anterior de Doppel: es la misma regla, así que cuenta como instalada; al
// instalar la de Doppel se cambia por esa, y se quita con ella.
const (
	oldUdevPath   = "/etc/udev/rules.d/51-dopler-android.rules"
	oldUdevMarker = "DOPLER-UDEV-1"
)

// UdevRule deja usar la interfaz de depuración USB (ff/42/01) de cualquier
// Android a la persona que tiene la sesión abierta, sin abrirla a todos.
func UdevRule() string {
	return strings.Join([]string{
		"# " + udevMarker,
		"# Doppel: deja usar la depuración USB (adb) de tabletas y teléfonos Android",
		"# a quien tiene la sesión abierta, sin ser root, para dibujar por cable.",
		`SUBSYSTEM=="usb", ENV{DEVTYPE}=="usb_device", ENV{ID_USB_INTERFACES}=="*:ff4201:*", MODE="0660", TAG+="uaccess"`,
		"",
	}, "\n")
}

// Check dice si la regla ya está (la de Doppel o la de Dopler).
func Check() State { return check(UdevPath, oldUdevPath) }

func check(path, oldPath string) State {
	if b, err := os.ReadFile(path); err == nil && strings.Contains(string(b), udevMarker) {
		return State{Supported: true, Installed: true, Where: path}
	}
	if b, err := os.ReadFile(oldPath); err == nil && strings.Contains(string(b), oldUdevMarker) {
		return State{Supported: true, Installed: true, Old: true, Where: oldPath}
	}
	return State{Supported: true, Where: path}
}

func shQuote(s string) string { return "'" + strings.ReplaceAll(s, "'", `'\''`) + "'" }

// reloadUdev aplica las reglas también a la tableta que ya está conectada.
const reloadUdev = "{ udevadm control --reload-rules && udevadm trigger --subsystem-match=usb --action=change; } 2>/dev/null || true"

// installScript escribe la regla en path y quita la de Dopler (oldPath).
func installScript(path, oldPath string) string {
	lines := strings.Split(strings.TrimSuffix(UdevRule(), "\n"), "\n")
	q := make([]string, len(lines))
	for i, l := range lines {
		q[i] = shQuote(l)
	}
	return "printf '%s\\n' " + strings.Join(q, " ") + " > " + shQuote(path) + " && chmod 644 " + shQuote(path) +
		" && rm -f " + shQuote(oldPath) + " && " + reloadUdev
}

// uninstallScript quita la regla de Doppel y la de Dopler.
func uninstallScript(path, oldPath string) string {
	return "rm -f " + shQuote(path) + " " + shQuote(oldPath) + " && " + reloadUdev
}

// Install escribe la regla como root (pide la contraseña con sudo en la
// terminal, o con una ventana de pkexec si no hay terminal).
func Install(o Options) error { return asRoot(o, installScript(UdevPath, oldUdevPath)) }

// Uninstall quita la regla.
func Uninstall(o Options) error { return asRoot(o, uninstallScript(UdevPath, oldUdevPath)) }

// AdminMain solo existe en Windows.
func AdminMain([]string) int { return 2 }

func have(name string) bool {
	_, err := exec.LookPath(name)
	return err == nil
}

func graphical() bool { return os.Getenv("DISPLAY") != "" || os.Getenv("WAYLAND_DISPLAY") != "" }

// ErrNeedsRoot: no hay forma de pedir la contraseña desde aquí.
var ErrNeedsRoot = errors.New("hace falta permiso de root: ejecuta «sudo doppel --instalar-controlador» en una terminal")

func asRoot(o Options, script string) error {
	var cmd *exec.Cmd
	switch {
	case os.Geteuid() == 0:
		cmd = exec.Command("sh", "-c", script)
	case o.Terminal && have("sudo"):
		// sudo pide la contraseña en la terminal.
		cmd = exec.Command("sudo", "-p", "Contraseña de %u para instalar la regla USB de Doppel: ", "sh", "-c", script)
		cmd.Stdin, cmd.Stdout, cmd.Stderr = os.Stdin, os.Stdout, os.Stderr
		return cmd.Run()
	case graphical() && have("pkexec"):
		cmd = exec.Command("pkexec", "sh", "-c", script)
	default:
		return ErrNeedsRoot
	}
	out, err := cmd.CombinedOutput()
	if err != nil {
		if msg := strings.TrimSpace(string(out)); msg != "" {
			return fmt.Errorf("%v: %s", err, msg)
		}
		return err
	}
	return nil
}
