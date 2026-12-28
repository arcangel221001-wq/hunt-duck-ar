package usbdriver

import "errors"

// State dice si el sistema ya tiene lo de Dopler para el cable.
type State struct {
	Supported bool   // este sistema necesita (y puede usar) el controlador o la regla
	Installed bool   // ya está instalado
	Where     string // por ejemplo «oem12.inf» o la ruta de la regla de udev
}

// Options ajusta cómo se pide permiso.
type Options struct {
	// Terminal: se puede pedir la contraseña en la terminal (sudo). Sin
	// terminal, Linux la pide en una ventana (pkexec).
	Terminal bool
}

// ErrNotNeeded: este sistema no necesita controlador para el cable.
var ErrNotNeeded = errors.New("este sistema no necesita controlador USB para la tableta")

// AdminFlag es la orden interna con la que Dopler se ejecuta a sí mismo como
// administrador para instalar o quitar el controlador (no es para usarla a mano).
const AdminFlag = "--controlador-usb-admin"
