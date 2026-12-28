package main

import (
	"bufio"
	"errors"
	"os"
	"runtime"
	"strings"
	"sync"

	"dopler/internal/autostart"
	"dopler/internal/elevate"
	"dopler/internal/usbdriver"
)

// helper reúne lo que se puede hacer desde la ventana, desde el icono o con
// las opciones: controlador USB e inicio automático.
type helper struct {
	con      *console
	exe      string
	realCopy bool // es la copia instalada de Dopler (no una prueba ni una carpeta temporal)

	mu         sync.Mutex
	driverBusy bool
}

// installDriver instala el controlador USB (Windows) o la regla USB (Linux).
// terminal: se puede pedir la contraseña en la terminal.
func (h *helper) installDriver(terminal bool) bool {
	h.mu.Lock()
	if h.driverBusy {
		h.mu.Unlock()
		return false
	}
	h.driverBusy = true
	h.mu.Unlock()
	defer func() {
		h.mu.Lock()
		h.driverBusy = false
		h.mu.Unlock()
	}()

	switch runtime.GOOS {
	case "windows":
		h.con.Logf("Controlador USB: Windows va a pedir permiso de administrador; toca «Sí» (si no ves el aviso, búscalo en la barra de tareas).")
	case "linux":
		if terminal {
			h.con.Logf("Regla USB: hace falta la contraseña de administrador (sudo) para dejar usar el cable a tu cuenta.")
		}
	}
	err := usbdriver.Install(usbdriver.Options{Terminal: terminal})
	switch {
	case err == nil && runtime.GOOS == "windows":
		h.con.Logf("Controlador USB de Dopler instalado. Si la tableta ya estaba conectada y no aparece «USB: … listo», desconecta y vuelve a conectar el cable.")
	case err == nil:
		h.con.Logf("Regla USB instalada. Desconecta y vuelve a conectar el cable de la tableta.")
	case errors.Is(err, usbdriver.ErrNotNeeded):
		h.con.Logf("En este sistema no hace falta controlador: la tableta se usa por cable tal cual.")
		return true
	case errors.Is(err, elevate.ErrCanceled):
		h.con.Logf("Controlador USB: no se instaló porque no se dio permiso.")
	default:
		h.con.Logf("Controlador USB: no se pudo instalar: %v", err)
	}
	return err == nil
}

// uninstallDriver quita el controlador o la regla USB.
func (h *helper) uninstallDriver(terminal bool) bool {
	err := usbdriver.Uninstall(usbdriver.Options{Terminal: terminal})
	switch {
	case err == nil:
		h.con.Logf("Controlador USB de Dopler quitado.")
	case errors.Is(err, usbdriver.ErrNotNeeded):
		h.con.Logf("En este sistema Dopler no instala controlador.")
		return true
	case errors.Is(err, elevate.ErrCanceled):
		h.con.Logf("Controlador USB: no se quitó porque no se dio permiso.")
	default:
		h.con.Logf("Controlador USB: no se pudo quitar: %v", err)
	}
	return err == nil
}

// startsWithSession dice cómo se llama el inicio automático en este sistema.
func startsWithSession() string {
	switch runtime.GOOS {
	case "windows":
		return "con Windows"
	case "darwin":
		return "al iniciar sesión en el Mac"
	}
	return "al iniciar sesión"
}

// whereItWaits dice dónde queda Dopler cuando no hay ventana.
func whereItWaits() string {
	if runtime.GOOS == "windows" {
		return "junto al reloj"
	}
	return "en segundo plano"
}

// setAutoStart activa o quita el inicio automático.
func (h *helper) setAutoStart(on bool) bool {
	if on && !h.realCopy {
		h.con.Logf("Inicio automático: esta copia de Dopler está en una carpeta temporal (¿la abriste dentro de un ZIP?). Cópiala a otra carpeta, ábrela desde ahí y vuelve a intentarlo.")
		return false
	}
	var err error
	if on {
		err = autostart.Enable(h.exe)
	} else {
		err = autostart.Disable()
	}
	switch {
	case errors.Is(err, autostart.ErrUnsupported):
		h.con.Logf("Inicio automático: este sistema no lo permite.")
		return false
	case err != nil:
		h.con.Logf("Inicio automático: no se pudo cambiar: %v", err)
		return false
	case on:
		h.con.Logf("Inicio automático activado: Dopler se abrirá solo %s y esperará %s a que conectes la tableta.", startsWithSession(), whereItWaits())
	default:
		h.con.Logf("Inicio automático quitado: Dopler ya no se abrirá solo.")
	}
	return true
}

func (h *helper) toggleAutoStart() {
	h.setAutoStart(!autostart.Get().Enabled)
}

// readCommands atiende lo que se escribe en la ventana.
func readCommands(con *console, h *helper, fw *firewallFix, quit func()) {
	keys := "U = controlador USB · A = inicio automático"
	if fw != nil {
		keys += " · F = firewall"
	}
	keys += " · S = cerrar Dopler del todo"
	sc := bufio.NewScanner(os.Stdin)
	for sc.Scan() {
		switch strings.ToLower(strings.TrimSpace(sc.Text())) {
		case "":
		case "u":
			// En Linux, sudo pide la contraseña en esta misma terminal: se
			// espera aquí para no mezclar lo que se escribe.
			if runtime.GOOS == "windows" {
				go h.installDriver(true)
			} else {
				h.installDriver(true)
			}
		case "a":
			h.toggleAutoStart()
		case "f":
			if fw != nil {
				go fw.fix()
				continue
			}
			con.Logf("El firewall solo hay que ajustarlo en Windows.")
		case "s":
			quit()
			return
		default:
			con.Logf("Escribe una letra y pulsa Enter: %s. Para cerrar la ventana: Ctrl+C.", keys)
		}
	}
}
