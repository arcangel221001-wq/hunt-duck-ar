//go:build linux || darwin

package autostart

import (
	"os"
	"path/filepath"
	"runtime"
)

// file es dónde se guarda el inicio automático (variable para las pruebas).
var file = func() (string, error) {
	if runtime.GOOS == "darwin" {
		home, err := os.UserHomeDir()
		if err != nil {
			return "", err
		}
		return filepath.Join(home, "Library", "LaunchAgents", "com.dopler.pc.plist"), nil
	}
	dir := os.Getenv("XDG_CONFIG_HOME")
	if dir == "" || !filepath.IsAbs(dir) {
		home, err := os.UserHomeDir()
		if err != nil {
			return "", err
		}
		dir = filepath.Join(home, ".config")
	}
	return filepath.Join(dir, "autostart", "dopler.desktop"), nil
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

// Get dice si Dopler se abre al iniciar sesión.
func Get() Status {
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
func Disable() error {
	p, err := file()
	if err != nil {
		return err
	}
	if err := os.Remove(p); err != nil && !os.IsNotExist(err) {
		return err
	}
	return nil
}
