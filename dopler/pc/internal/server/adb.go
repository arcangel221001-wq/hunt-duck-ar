package server

import (
	"archive/zip"
	"bufio"
	"bytes"
	"context"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"time"
)

// ADB mantiene "adb reverse" activo para cada tableta conectada por USB, de
// modo que la app de la tableta pueda conectarse a 127.0.0.1 por el cable.
type ADB struct {
	Path string
	Port int
	Logf func(format string, args ...any)

	state map[string]string    // serie → estado reportado por adb
	done  map[string]time.Time // serie → último reverse correcto
}

// adbExe es el nombre del ejecutable en este sistema.
func adbExe() string {
	if runtime.GOOS == "windows" {
		return "adb.exe"
	}
	return "adb"
}

// LocalADBDir es donde --instalar-adb deja las herramientas.
func LocalADBDir(configPath string) string {
	return filepath.Join(filepath.Dir(configPath), "platform-tools")
}

// FindADB busca adb en el PATH, junto a dopler y en las rutas típicas del SDK.
func FindADB(extraDirs ...string) string {
	if p, err := exec.LookPath(adbExe()); err == nil {
		return p
	}
	var dirs []string
	dirs = append(dirs, extraDirs...)
	if exe, err := os.Executable(); err == nil {
		d := filepath.Dir(exe)
		dirs = append(dirs, d, filepath.Join(d, "platform-tools"))
	}
	home, _ := os.UserHomeDir()
	switch runtime.GOOS {
	case "windows":
		if la := os.Getenv("LOCALAPPDATA"); la != "" {
			dirs = append(dirs, filepath.Join(la, "Android", "Sdk", "platform-tools"))
		}
		dirs = append(dirs, `C:\platform-tools`, filepath.Join(home, "platform-tools"),
			filepath.Join(home, "Downloads", "platform-tools"), filepath.Join(home, "Descargas", "platform-tools"))
	case "darwin":
		dirs = append(dirs, filepath.Join(home, "Library", "Android", "sdk", "platform-tools"), "/opt/homebrew/bin", "/usr/local/bin")
	default:
		dirs = append(dirs, filepath.Join(home, "Android", "Sdk", "platform-tools"), filepath.Join(home, "platform-tools"))
	}
	for _, d := range dirs {
		p := filepath.Join(d, adbExe())
		if st, err := os.Stat(p); err == nil && !st.IsDir() {
			return p
		}
	}
	return ""
}

func (a *ADB) run(ctx context.Context, args ...string) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, a.Path, args...)
	hideWindow(cmd)
	out, err := cmd.CombinedOutput()
	return string(out), err
}

// AdbDevice es una línea de "adb devices -l".
type AdbDevice struct {
	Serial, State, Model string
}

// ParseDevices interpreta la salida de "adb devices -l".
func ParseDevices(out string) []AdbDevice {
	var ds []AdbDevice
	sc := bufio.NewScanner(strings.NewReader(out))
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" || strings.HasPrefix(line, "List of devices") || strings.HasPrefix(line, "*") {
			continue
		}
		f := strings.Fields(line)
		if len(f) < 2 {
			continue
		}
		d := AdbDevice{Serial: f[0], State: f[1]}
		for _, kv := range f[2:] {
			if strings.HasPrefix(kv, "model:") {
				d.Model = strings.ReplaceAll(strings.TrimPrefix(kv, "model:"), "_", " ")
			}
		}
		ds = append(ds, d)
	}
	return ds
}

// Run revisa cada 2 s las tabletas conectadas por cable.
func (a *ADB) Run(ctx context.Context) {
	a.state = map[string]string{}
	a.done = map[string]time.Time{}
	if _, err := a.run(ctx, "start-server"); err != nil {
		a.Logf("USB: no se pudo iniciar adb (%v)", err)
	}
	t := time.NewTicker(2 * time.Second)
	defer t.Stop()
	for {
		a.poll(ctx)
		select {
		case <-ctx.Done():
			// Se quitan las redirecciones para no dejar nada configurado.
			for serial := range a.done {
				_, _ = a.run(context.Background(), "-s", serial, "reverse", "--remove", fmt.Sprintf("tcp:%d", a.Port))
			}
			return
		case <-t.C:
		}
	}
}

func (a *ADB) poll(ctx context.Context) {
	out, err := a.run(ctx, "devices", "-l")
	if err != nil {
		return
	}
	seen := map[string]bool{}
	for _, d := range ParseDevices(out) {
		seen[d.Serial] = true
		name := d.Model
		if name == "" {
			name = d.Serial
		}
		prev := a.state[d.Serial]
		a.state[d.Serial] = d.State
		switch d.State {
		case "unauthorized":
			if prev != "unauthorized" {
				a.Logf("USB: %s pide permiso. En la tableta toca «Permitir» en «¿Permitir depuración USB?»", name)
			}
			continue
		case "offline":
			if prev != "offline" {
				a.Logf("USB: %s no responde. Desconecta y vuelve a conectar el cable (si sigue igual, apaga y prende la depuración USB).", name)
			}
			continue
		case "no": // «no permissions»
			if prev != "no" {
				a.Logf("USB: no hay permiso para usar %s (en Linux falta la regla udev de Android; ver README).", name)
			}
			continue
		case "device":
		default:
			continue
		}
		// Se repite cada 10 s por si adb se reinició y perdió la regla.
		if time.Since(a.done[d.Serial]) < 10*time.Second {
			continue
		}
		port := fmt.Sprintf("tcp:%d", a.Port)
		if out, err := a.run(ctx, "-s", d.Serial, "reverse", port, port); err != nil {
			if prev != "device-error" {
				a.Logf("USB: no se pudo preparar %s: %s", name, strings.TrimSpace(out))
			}
			a.state[d.Serial] = "device-error"
			continue
		}
		if _, ok := a.done[d.Serial]; !ok {
			a.Logf("USB: %s listo. En la app toca la PC marcada «USB» (o «Conectar por USB»).", name)
		}
		a.done[d.Serial] = time.Now()
	}
	for serial := range a.state {
		if !seen[serial] {
			if _, ok := a.done[serial]; ok {
				a.Logf("USB: se desconectó el cable de %s", serial)
			}
			delete(a.state, serial)
			delete(a.done, serial)
		}
	}
}

// InstallADB descarga las Platform Tools oficiales de Google y extrae adb.
func InstallADB(ctx context.Context, dest string, logf func(string, ...any)) (string, error) {
	var url string
	switch runtime.GOOS {
	case "windows":
		url = "https://dl.google.com/android/repository/platform-tools-latest-windows.zip"
	case "darwin":
		url = "https://dl.google.com/android/repository/platform-tools-latest-darwin.zip"
	default:
		url = "https://dl.google.com/android/repository/platform-tools-latest-linux.zip"
	}
	logf("Descargando %s ...", url)
	ctx, cancel := context.WithTimeout(ctx, 5*time.Minute)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return "", err
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("descarga fallida: %s", resp.Status)
	}
	data, err := io.ReadAll(io.LimitReader(resp.Body, 200<<20))
	if err != nil {
		return "", err
	}
	zr, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		return "", err
	}
	if err := os.MkdirAll(dest, 0o755); err != nil {
		return "", err
	}
	wanted := map[string]bool{adbExe(): true, "AdbWinApi.dll": true, "AdbWinUsbApi.dll": true, "libwinpthread-1.dll": true}
	for _, f := range zr.File {
		base := filepath.Base(f.Name)
		if !wanted[base] || f.FileInfo().IsDir() {
			continue
		}
		rc, err := f.Open()
		if err != nil {
			return "", err
		}
		target := filepath.Join(dest, base)
		out, err := os.OpenFile(target, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o755)
		if err != nil {
			rc.Close()
			return "", err
		}
		_, err = io.Copy(out, io.LimitReader(rc, 100<<20))
		rc.Close()
		out.Close()
		if err != nil {
			return "", err
		}
	}
	p := filepath.Join(dest, adbExe())
	if _, err := os.Stat(p); err != nil {
		return "", fmt.Errorf("el paquete no traía %s", adbExe())
	}
	return p, nil
}
