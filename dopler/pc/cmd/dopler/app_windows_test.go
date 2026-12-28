//go:build windows

package main

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"testing"
	"time"
	"unsafe"
)

var (
	procFindWindowW              = user32.NewProc("FindWindowW")
	procEnumWindows              = user32.NewProc("EnumWindows")
	procGetClassNameW            = user32.NewProc("GetClassNameW")
	procGetWindowTextW           = user32.NewProc("GetWindowTextW")
	procGetWindowThreadProcessId = user32.NewProc("GetWindowThreadProcessId")
	procPostMessageW             = user32.NewProc("PostMessageW")
)

// buildApp compila Dopler como la versión publicada (programa «de ventanas»).
func buildApp(t *testing.T, dir string) string {
	t.Helper()
	exe := filepath.Join(dir, "dopler.exe")
	cmd := exec.Command("go", "build", "-trimpath", "-ldflags", "-s -w -H windowsgui", "-o", exe, ".")
	if out, err := cmd.CombinedOutput(); err != nil {
		t.Fatalf("compilar: %v\n%s", err, out)
	}
	return exe
}

func readInstance(dir string) (pid int, mode string) {
	b, _ := os.ReadFile(filepath.Join(dir, "instancia.txt"))
	f := strings.Fields(string(b))
	if len(f) != 2 {
		return 0, ""
	}
	pid, _ = strconv.Atoi(f[0])
	return pid, f[1]
}

func waitInstance(t *testing.T, dir, mode string, notPID int, within time.Duration) int {
	t.Helper()
	deadline := time.Now().Add(within)
	for time.Now().Before(deadline) {
		if pid, m := readInstance(dir); m == mode && pid != 0 && pid != notPID {
			return pid
		}
		time.Sleep(200 * time.Millisecond)
	}
	pid, m := readInstance(dir)
	b, _ := os.ReadFile(filepath.Join(dir, "dopler.log"))
	t.Fatalf("no apareció Dopler en modo %s (está: %d %s)\nregistro:\n%s", mode, pid, m, b)
	return 0
}

func trayWindow() uintptr {
	cls, _ := syscall.UTF16PtrFromString("DoplerBandeja")
	h, _, _ := procFindWindowW.Call(uintptr(unsafe.Pointer(cls)), 0)
	return h
}

func processAlive(pid int) bool {
	h, err := syscall.OpenProcess(0x1000|syscall.SYNCHRONIZE, false, uint32(pid))
	if err != nil {
		return false
	}
	defer syscall.CloseHandle(h)
	r, _ := syscall.WaitForSingleObject(h, 0)
	return r == syscall.WAIT_TIMEOUT
}

func waitExit(t *testing.T, pid int, within time.Duration) {
	t.Helper()
	deadline := time.Now().Add(within)
	for time.Now().Before(deadline) {
		if !processAlive(pid) {
			return
		}
		time.Sleep(100 * time.Millisecond)
	}
	t.Fatalf("el proceso %d no se cerró", pid)
}

func kill(pid int) {
	if p, err := os.FindProcess(pid); err == nil {
		_ = p.Kill()
	}
}

// consoleOf busca la ventana de texto de Dopler (la crea el propio Dopler).
func consoleOf(t *testing.T) uintptr {
	t.Helper()
	var found uintptr
	cb := syscall.NewCallback(func(h, _ uintptr) uintptr {
		cls := make([]uint16, 64)
		procGetClassNameW.Call(h, uintptr(unsafe.Pointer(&cls[0])), 64)
		title := make([]uint16, 128)
		procGetWindowTextW.Call(h, uintptr(unsafe.Pointer(&title[0])), 128)
		if syscall.UTF16ToString(cls) == "ConsoleWindowClass" && strings.Contains(syscall.UTF16ToString(title), "Dopler") {
			found = h
			return 0
		}
		return 1
	})
	for i := 0; i < 50 && found == 0; i++ {
		procEnumWindows.Call(cb, 0)
		if found == 0 {
			time.Sleep(200 * time.Millisecond)
		}
	}
	return found
}

type runningApp struct {
	cmd  *exec.Cmd
	done chan struct{}
}

func startApp(t *testing.T, exe string, args ...string) *runningApp {
	t.Helper()
	cmd := exec.Command(exe, args...)
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	a := &runningApp{cmd: cmd, done: make(chan struct{})}
	go func() { _ = cmd.Wait(); close(a.done) }()
	return a
}

// exitCode es el código con el que terminó (0xC000013A: Windows lo cerró de
// golpe al cerrar la consola).
func exitCode(a *runningApp) string {
	select {
	case <-a.done:
		return fmt.Sprintf("0x%X", uint32(a.cmd.ProcessState.ExitCode()))
	case <-time.After(5 * time.Second):
		return "sigue abierto"
	}
}

// Prueba real del programa publicado: segundo plano con icono, la ventana
// que toma su lugar y una segunda ventana que solo muestra la primera.
func TestRealAppOnWindows(t *testing.T) {
	if os.Getenv("DOPLER_REAL_APP") == "" {
		t.Skip("prueba real: DOPLER_REAL_APP=1 (abre Dopler en esta PC)")
	}
	dir := t.TempDir()
	exe := buildApp(t, dir)
	cfgDir := filepath.Join(dir, "cfg")
	cfg := filepath.Join(cfgDir, "config.json")
	common := []string{"--simular", "--sin-adb", "--puerto", "47931", "--config", cfg}

	// La versión se puede leer aunque sea un programa «de ventanas».
	out, err := exec.Command(exe, "--version").Output()
	if err != nil || !strings.HasPrefix(string(out), "Dopler "+appVersion+" windows/") {
		t.Fatalf("--version: %q %v", out, err)
	}

	// 1) Segundo plano: sin ventana, con icono junto al reloj.
	startApp(t, exe, append([]string{"--segundo-plano"}, common...)...)
	bgPID := waitInstance(t, cfgDir, "segundo-plano", 0, 20*time.Second)
	t.Cleanup(func() { kill(bgPID) })
	var icon uintptr
	for i := 0; i < 50 && icon == 0; i++ {
		icon = trayWindow()
		time.Sleep(100 * time.Millisecond)
	}
	if icon == 0 {
		t.Fatal("no apareció el icono junto al reloj")
	}
	var iconPID uint32
	procGetWindowThreadProcessId.Call(icon, uintptr(unsafe.Pointer(&iconPID)))
	if int(iconPID) != bgPID {
		t.Fatalf("el icono es del proceso %d, no del de segundo plano (%d)", iconPID, bgPID)
	}

	// 2) Abrir la ventana: toma el lugar del de segundo plano.
	startApp(t, exe, common...)
	winPID := waitInstance(t, cfgDir, "ventana", bgPID, 30*time.Second)
	t.Cleanup(func() { kill(winPID) })
	waitExit(t, bgPID, 15*time.Second)
	if trayWindow() != 0 {
		time.Sleep(time.Second)
		if trayWindow() != 0 {
			t.Error("el icono quedó después de cerrarse el de segundo plano")
		}
	}
	if consoleOf(t) == 0 {
		t.Error("no se encontró la ventana de Dopler")
	}

	// 3) Abrir otra ventana: termina enseguida y la primera sigue.
	start := time.Now()
	second := exec.Command(exe, common...)
	if err := second.Run(); err != nil {
		t.Fatalf("segunda ventana: %v", err)
	}
	if d := time.Since(start); d > 10*time.Second {
		t.Errorf("la segunda ventana tardó %v en cerrarse", d)
	}
	if !processAlive(winPID) {
		t.Fatal("se cerró la primera ventana")
	}
	b, _ := os.ReadFile(filepath.Join(cfgDir, "dopler.log"))
	t.Logf("registro:\n%s", b)
}

// Prueba real del inicio automático: al cerrar la ventana, Dopler vuelve
// solo a segundo plano (con su icono). Usa la configuración de la cuenta
// (por eso solo corre en el runner de GitHub).
func TestRealCloseGoesToBackground(t *testing.T) {
	if os.Getenv("DOPLER_REAL_APP") == "" || os.Getenv("RUNNER_TEMP") == "" {
		t.Skip("prueba real del runner de GitHub: DOPLER_REAL_APP=1 (cambia el inicio automático de esta cuenta)")
	}
	dir, err := os.MkdirTemp(os.Getenv("RUNNER_TEMP"), "dopler-app-")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { os.RemoveAll(dir) })
	exe := buildApp(t, dir)
	appData, _ := os.UserConfigDir()
	cfgDir := filepath.Join(appData, "Dopler")
	t.Cleanup(func() {
		_ = exec.Command(exe, "--sin-inicio-automatico").Run()
		if pid, _ := readInstance(cfgDir); pid != 0 {
			kill(pid)
		}
	})
	if out, err := exec.Command(exe, "--inicio-automatico").CombinedOutput(); err != nil {
		t.Fatalf("--inicio-automatico: %v\n%s", err, out)
	}

	logPath := filepath.Join(cfgDir, "dopler.log")
	logStart := int64(0)
	if st, err := os.Stat(logPath); err == nil {
		logStart = st.Size()
	}
	app := startApp(t, exe, "--simular", "--sin-adb", "--puerto", "47932")
	winPID := waitInstance(t, cfgDir, "ventana", 0, 30*time.Second)
	console := consoleOf(t)
	if console == 0 {
		kill(winPID)
		t.Fatal("no se encontró la ventana de Dopler")
	}
	// Como una persona: cuando la ventana ya está lista.
	deadline := time.Now().Add(30 * time.Second)
	for {
		b, _ := os.ReadFile(logPath)
		if int64(len(b)) > logStart && strings.Contains(string(b[logStart:]), "Esperando a la tableta") {
			break
		}
		if time.Now().After(deadline) {
			kill(winPID)
			t.Fatalf("la ventana no quedó lista:\n%s", b)
		}
		time.Sleep(200 * time.Millisecond)
	}
	time.Sleep(time.Second)
	// Cerrar la ventana con la X.
	const wmClose = 0x0010
	closed := time.Now()
	procPostMessageW.Call(console, wmClose, 0, 0)
	waitExit(t, winPID, 15*time.Second)
	t.Logf("la ventana se cerró en %v (código %v)", time.Since(closed).Round(10*time.Millisecond), exitCode(app))
	bgPID := waitInstance(t, cfgDir, "segundo-plano", winPID, 30*time.Second)
	t.Logf("tras cerrar la ventana quedó en segundo plano el proceso %d", bgPID)
	var icon uintptr
	for i := 0; i < 50 && icon == 0; i++ {
		icon = trayWindow()
		time.Sleep(100 * time.Millisecond)
	}
	if icon == 0 {
		t.Error("no apareció el icono junto al reloj")
	}
	b, _ := os.ReadFile(filepath.Join(cfgDir, "dopler.log"))
	t.Logf("registro:\n%s", b)
	kill(bgPID)
}
