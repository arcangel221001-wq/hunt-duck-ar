//go:build linux || darwin

package autostart

import (
	"os"
	"path/filepath"
	"runtime"
)

// file es dónde se guarda el inicio automático, y oldFile, el de «Dopler»,
// el nombre anterior de Doppel (variables para las pruebas).
var (
	file    = func() (string, error) { return filePath("com.doppel.pc.plist", "doppel.desktop") }
	oldFile = func() (string, error) { return filePath("com.dopler.pc.plist", "dopler.desktop") }
)

// filePath: ~/Library/LaunchAgents/<agent> en macOS, o
// ~/.config/autostart/<desktop> en Linux.
func filePath(agent, desktop string) (string, error) {
	if runtime.GOOS == "darwin" {
		home, err := os.UserHomeDir()
		if err != nil {
			return "", err
		}
		return filepath.Join(home, "Library", "LaunchAgents", agent), nil
	}
	dir := os.Getenv("XDG_CONFIG_HOME")
	if dir == "" || !filepath.IsAbs(dir) {
		home, err := os.UserHomeDir()
		if err != nil {
			return "", err
		}
		dir = filepath.Join(home, ".config")
	}
	return filepath.Join(dir, "autostart", desktop), nil
}

func content(exe string) string {
	if runtime.GOOS == "darwin" {
		return launchAgent(exe)
	}
	return desktopEntry(exe)
}

func parse(data string) string {
	if runtime.GOOS == "darwin" {
		return launchAgentExe(data)
	}
	return desktopExec(data)
}

// Get dice si Doppel se abre al iniciar sesión.
func Get() Status { return get(file) }

// GetOld dice si sigue el inicio automático de «Dopler», el nombre anterior.
// (En macOS, launchd no vuelve a abrirlo al cerrarse: no tiene KeepAlive.)
func GetOld() Status { return get(oldFile) }

func get(file func() (string, error)) Status {
	p, err := file()
	if err != nil {
		return Status{}
	}
	st := Status{Supported: true, Where: p}
	if b, err := os.ReadFile(p); err == nil {
		st.Enabled = true
		st.Exe = parse(string(b))
	}
	return st
}

// Enable hace que exe se abra en segundo plano al iniciar sesión.
func Enable(exe string) error {
	p, err := file()
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
		return err
	}
	tmp := p + ".tmp"
	if err := os.WriteFile(tmp, []byte(content(exe)), 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, p)
}

// Disable quita el inicio automático.
func Disable() error { return remove(file) }

// DisableOld quita el inicio automático de «Dopler», el nombre anterior.
func DisableOld() error { return remove(oldFile) }

func remove(file func() (string, error)) error {
	p, err := file()
	if err != nil {
		return err
	}
	if err := os.Remove(p); err != nil && !os.IsNotExist(err) {
		return err
	}
	return nil
}
