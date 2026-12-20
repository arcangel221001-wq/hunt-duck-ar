//go:build windows

package firewall

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"time"
	"unsafe"
)

var (
	shell32              = syscall.NewLazyDLL("shell32.dll")
	kernel32             = syscall.NewLazyDLL("kernel32.dll")
	procShellExecuteExW  = shell32.NewProc("ShellExecuteExW")
	procGetConsoleWindow = kernel32.NewProc("GetConsoleWindow")
)

func powershellPath() string {
	root := os.Getenv("SystemRoot")
	if root == "" {
		root = `C:\Windows`
	}
	return filepath.Join(root, `System32\WindowsPowerShell\v1.0\powershell.exe`)
}

// psArgs no lleva «-WindowStyle Hidden» (la ventana ya se oculta al crear el
// proceso): esa opción junto a -EncodedCommand es típica de programas
// maliciosos y algunos antivirus bloquean por eso.
func psArgs(script string) []string {
	return []string{"-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encodeCommand(script)}
}

// longPath da la ruta completa y larga del programa: Windows rechaza («The
// parameter is incorrect») reglas con nombres cortos como C:\Users\JOSPE~1\…,
// que aparecen cuando el usuario tiene espacios o acentos en su nombre.
func longPath(exe string) string {
	if p, err := filepath.EvalSymlinks(exe); err == nil {
		return p
	}
	return exe
}

// psError es un script de PowerShell que terminó con un código distinto de 0.
type psError struct {
	Code int
	Text string // el mensaje de Windows, si se pudo leer
}

func (e *psError) Error() string {
	if e.Text == "" {
		return fmt.Sprintf("PowerShell terminó con el código %d", e.Code)
	}
	return fmt.Sprintf("Windows respondió: «%s» (código %d)", e.Text, e.Code)
}

// runPS ejecuta un script sin abrir ventanas y devuelve su salida y su código;
// si el código no es 0, el error lleva lo que el script escribió como error.
func runPS(script string, timeout time.Duration) (string, int, error) {
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	cmd := exec.CommandContext(ctx, powershellPath(), psArgs(script)...)
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000} // CREATE_NO_WINDOW
	var stdout, stderr bytes.Buffer
	cmd.Stdout, cmd.Stderr = &stdout, &stderr
	err := cmd.Run()
	var ee *exec.ExitError
	switch {
	case err == nil:
		return stdout.String(), 0, nil
	case errors.As(err, &ee):
		text := readableErrors(stderr.String())
		if text == "" {
			text = oneLine(stdout.String())
		}
		return stdout.String(), ee.ExitCode(), &psError{Code: ee.ExitCode(), Text: text}
	default:
		return stdout.String(), -1, err
	}
}

// Check revisa el firewall para el programa exe (ruta completa).
func Check(exe string) (Result, error) {
	out, _, err := runPS(checkScript(longPath(exe)), time.Minute)
	if err != nil {
		return Result{}, err
	}
	return Parse(out)
}

// shellExecuteInfo es SHELLEXECUTEINFOW.
type shellExecuteInfo struct {
	cbSize       uint32
	fMask        uint32
	hwnd         uintptr
	lpVerb       *uint16
	lpFile       *uint16
	lpParameters *uint16
	lpDirectory  *uint16
	nShow        int32
	hInstApp     uintptr
	lpIDList     uintptr
	lpClass      *uint16
	hkeyClass    uintptr
	dwHotKey     uint32
	hIcon        uintptr
	hProcess     syscall.Handle
}

const (
	seeMaskNoCloseProcess = 0x00000040
	seeMaskNoAsync        = 0x00000100
	swHide                = 0
	errorCancelled        = 1223
)

// Allow agrega la regla de Dopler. Windows muestra el aviso de «Control de
// cuentas de usuario»; si se toca «No», devuelve ErrCanceled. El aviso se pide
// desde la ventana de la consola para que aparezca al frente y no escondido en
// la barra de tareas. Si Windows rechaza la regla, el error trae su mensaje.
func Allow(exe string) error {
	errFile := filepath.Join(os.TempDir(), fmt.Sprintf("dopler-firewall-%d-%d.txt", os.Getpid(), time.Now().UnixNano()))
	defer os.Remove(errFile)
	err := runElevated(allowScript(longPath(exe), errFile), 5*time.Minute)
	var pe *psError
	if errors.As(err, &pe) {
		if b, rerr := os.ReadFile(errFile); rerr == nil {
			pe.Text = oneLine(string(b))
		}
	}
	return err
}

func runElevated(script string, timeout time.Duration) error {
	params := ""
	for i, a := range psArgs(script) {
		if i > 0 {
			params += " "
		}
		params += a // ningún argumento lleva espacios ni comillas (el script va en base64)
	}
	verb, _ := syscall.UTF16PtrFromString("runas")
	file, _ := syscall.UTF16PtrFromString(powershellPath())
	args, _ := syscall.UTF16PtrFromString(params)
	hwnd, _, _ := procGetConsoleWindow.Call()
	info := shellExecuteInfo{
		fMask:        seeMaskNoCloseProcess | seeMaskNoAsync,
		hwnd:         hwnd,
		lpVerb:       verb,
		lpFile:       file,
		lpParameters: args,
		nShow:        swHide,
	}
	info.cbSize = uint32(unsafe.Sizeof(info))
	ok, _, callErr := procShellExecuteExW.Call(uintptr(unsafe.Pointer(&info)))
	if ok == 0 {
		if errno, isErrno := callErr.(syscall.Errno); isErrno && errno == errorCancelled {
			return ErrCanceled
		}
		return fmt.Errorf("no se pudo pedir permiso de administrador: %v", callErr)
	}
	if info.hProcess == 0 {
		return errors.New("Windows no devolvió el proceso de PowerShell")
	}
	defer syscall.CloseHandle(info.hProcess)
	ev, err := syscall.WaitForSingleObject(info.hProcess, uint32(timeout/time.Millisecond))
	if err != nil {
		return err
	}
	if ev != syscall.WAIT_OBJECT_0 {
		return errors.New("PowerShell no terminó a tiempo")
	}
	var code uint32
	if err := syscall.GetExitCodeProcess(info.hProcess, &code); err != nil {
		return err
	}
	if code != 0 {
		return &psError{Code: int(code)}
	}
	return nil
}
