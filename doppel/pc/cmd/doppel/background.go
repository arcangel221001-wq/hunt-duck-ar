package main

import (
	"fmt"
	"os/exec"
	"runtime"
	"sync"
	"time"

	"doppel/internal/autostart"
	"doppel/internal/instance"
	"doppel/internal/server"
	"doppel/internal/tray"
	"doppel/internal/usb"
	"doppel/internal/usbdriver"
)

// bg es Doppel en segundo plano: sin ventana, con el icono junto al reloj en
// Windows y con avisos del sistema.
type bg struct {
	con     *console
	help    *helper
	logPath string
	quit    func()

	tray *tray.Tray // nil fuera de Windows

	mu        sync.Mutex
	status    string
	pin       string
	dismissed func()
}

func newBackground(con *console, h *helper, logPath string, quit func()) *bg {
	b := &bg{con: con, help: h, logPath: logPath, quit: quit, status: "Esperando a la tableta"}
	if tray.Supported() {
		t, err := tray.New(tray.Options{
			Tip:          b.tip(),
			Menu:         b.menu,
			OnClick:      b.openWindow,
			OnEndSession: quit,
		})
		if err != nil {
			con.Logf("No se pudo poner el icono junto al reloj: %v", err)
		} else {
			b.tray = t
		}
	}
	return b
}

func (b *bg) tip() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	return "Doppel: " + b.status
}

func (b *bg) setStatus(s string) {
	b.mu.Lock()
	b.status = s
	b.mu.Unlock()
	if b.tray != nil {
		b.tray.SetTip(b.tip())
	}
}

// notify muestra un aviso junto al reloj (o del escritorio).
func (b *bg) notify(title, text string, onClick func()) {
	if b.tray != nil {
		b.tray.Notify(title, text, onClick)
		return
	}
	tray.Desktop(title, text, false)
}

// showPIN muestra el PIN encima de todo hasta que la tableta se conecte (o
// pase su tiempo).
func (b *bg) showPIN(device, pin string) {
	b.mu.Lock()
	if b.pin == pin {
		b.mu.Unlock()
		return
	}
	old := b.dismissed
	b.pin = pin
	b.mu.Unlock()
	if old != nil {
		old()
	}
	dismiss := tray.Alert("Doppel: PIN para «"+device+"»",
		fmt.Sprintf("«%s» quiere conectarse a esta PC por Wi-Fi.\n\nEscribe este PIN en la tableta:\n\n            %s %s\n\nEsta ventana se cierra sola al conectarse.", device, pin[:3], pin[3:]))
	b.mu.Lock()
	b.dismissed = dismiss
	b.mu.Unlock()
	time.AfterFunc(server.PINLifetime, func() { b.clearPIN(pin) })
}

// clearPIN cierra la ventanita del PIN (si sigue siendo ese PIN; "" = cualquiera).
func (b *bg) clearPIN(pin string) {
	b.mu.Lock()
	if pin != "" && b.pin != pin {
		b.mu.Unlock()
		return
	}
	d := b.dismissed
	b.pin, b.dismissed = "", nil
	b.mu.Unlock()
	if d != nil {
		d()
	}
}

// openWindow abre la ventana de Doppel: la nueva toma el lugar de esta.
func (b *bg) openWindow() {
	if err := instance.Spawn(b.help.exe); err != nil {
		b.con.Logf("No se pudo abrir la ventana de Doppel: %v", err)
	}
}

func (b *bg) openLog() {
	var cmd *exec.Cmd
	switch runtime.GOOS {
	case "windows":
		cmd = exec.Command("notepad.exe", b.logPath)
	case "darwin":
		cmd = exec.Command("open", "-t", b.logPath)
	default:
		cmd = exec.Command("xdg-open", b.logPath)
	}
	if err := cmd.Start(); err == nil {
		go func() { _ = cmd.Wait() }()
	}
}

// menu arma el menú del icono.
func (b *bg) menu() []tray.Item {
	b.mu.Lock()
	status := b.status
	b.mu.Unlock()
	items := []tray.Item{
		{Label: "Doppel " + appVersion + " · " + status, Disabled: true},
		{Separator: true},
		{Label: "Abrir la ventana de Doppel", Default: true, Action: b.openWindow},
		{Label: "Ver el registro", Action: b.openLog},
	}
	if st := usbdriver.Check(); st.Supported {
		if st.Old {
			items = append(items, tray.Item{Label: "Cambiar el controlador USB de Dopler por el de Doppel…", Action: b.installDriver})
		}
		if st.Installed {
			items = append(items, tray.Item{Label: "Quitar el controlador USB de Doppel…", Action: func() {
				if b.help.uninstallDriver(false) {
					b.notify("Doppel", "Se quitó el controlador USB de Doppel.", nil)
				}
			}})
		} else {
			items = append(items, tray.Item{Label: "Instalar el controlador USB de Doppel…", Action: b.installDriver})
		}
	}
	if st := autostart.Get(); st.Supported {
		items = append(items, tray.Item{Label: "Iniciar " + startsWithSession(), Checked: st.Enabled, Action: b.help.toggleAutoStart})
	}
	return append(items,
		tray.Item{Separator: true},
		tray.Item{Label: "Salir", Action: b.quit},
	)
}

func (b *bg) installDriver() {
	if b.help.installDriver(false) {
		b.notify("Controlador USB instalado", "Si la tableta ya estaba conectada y no se conecta sola, desconecta y vuelve a conectar el cable.", nil)
	}
}

// usbNotice avisa de una tableta que adb no puede usar.
func (b *bg) usbNotice(d usb.Device, n usb.Notice) {
	switch n {
	case usb.NeedsDriver:
		b.notify("Falta el controlador USB", fmt.Sprintf("Windows no reconoce la depuración USB de «%s». Haz clic aquí para instalar el controlador de Doppel.", d.Name()), b.installDriver)
	case usb.NeedsDebugging:
		b.notify("Activa la depuración USB", fmt.Sprintf("«%s» está conectada, pero con la «Depuración USB» apagada: actívala en Ajustes → Opciones de desarrollador.", d.Name()), b.openWindow)
	case usb.HasProblem:
		b.notify("Problema con el cable", fmt.Sprintf("Windows marca un problema con «%s». Desconecta y vuelve a conectar el cable.", d.Name()), b.openWindow)
	}
}

func (b *bg) close() {
	b.clearPIN("")
	if b.tray != nil {
		b.tray.Close()
	}
}
