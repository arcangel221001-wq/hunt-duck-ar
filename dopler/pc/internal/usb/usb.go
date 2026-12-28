// Package usb ve las tabletas Android conectadas por cable directamente en el
// sistema, antes que adb: así Dopler puede avisar en cuanto se conecta una
// tableta que adb todavía no puede usar (falta el controlador en Windows,
// falta permiso en Linux o la depuración USB está apagada).
package usb

import (
	"fmt"
	"strings"
)

// State es el estado de la interfaz de depuración USB (adb) de un dispositivo.
type State int

const (
	StateNone       State = iota // no tiene interfaz de depuración
	StateReady                   // el sistema la puede usar
	StateInstalling              // el sistema todavía la está preparando
	StateNoDriver                // Windows no tiene controlador para ella
	StateNoAccess                // Linux: no hay permiso para usarla
	StateProblem                 // otro problema (ver Problem)
	// StateGenericDriver: Windows le puso su controlador WinUSB genérico,
	// sin la interfaz con la que adb busca las tabletas: el cable no
	// funciona hasta instalar un controlador de depuración USB.
	StateGenericDriver
)

// Device es un dispositivo USB que parece una tableta o un teléfono Android.
type Device struct {
	ID      string // estable mientras siga conectado
	VID     uint16
	PID     uint16
	Product string // nombre que da el dispositivo (puede no decir nada útil)
	ADB     bool   // tiene la interfaz de depuración USB
	MTP     bool   // tiene transferencia de archivos (MTP o PTP)
	State   State  // de la interfaz de depuración
	Problem uint32 // Windows: código del Administrador de dispositivos
	Service string // Windows: controlador que usa la interfaz de depuración
	Driver  string // Windows: archivo INF de ese controlador
}

// genericWinUSB es el INF de Windows con el WinUSB genérico.
const genericWinUSB = "winusb.inf"

// genericState corrige el estado de una interfaz de depuración que tiene el
// WinUSB genérico de Windows: sin la interfaz de adb, el cable no funciona
// (los controladores de depuración USB sí la registran).
func genericState(st State, driver string, hasInterface bool) State {
	if st == StateNoDriver || st == StateInstalling || !strings.EqualFold(driver, genericWinUSB) || hasInterface {
		return st
	}
	return StateGenericDriver
}

// vendors son marcas de tabletas y teléfonos Android, por su número USB.
var vendors = map[uint16]string{
	0x04E8: "Samsung",
	0x18D1: "Google",
	0x17EF: "Lenovo",
	0x2717: "Xiaomi",
	0x12D1: "Huawei",
	0x339B: "Honor",
	0x2A70: "OnePlus",
	0x22B8: "Motorola",
	0x0BB4: "HTC",
	0x1004: "LG",
	0x0FCE: "Sony",
	0x22D9: "OPPO",
	0x2D95: "vivo",
	0x19D2: "ZTE",
	0x0B05: "ASUS",
	0x1949: "Amazon",
	0x0502: "Acer",
	0x2A45: "Meizu",
	0x109B: "Hisense",
	0x2AE5: "Fairphone",
	0x0E79: "Archos",
	0x0E8D: "MediaTek",
	0x2207: "Rockchip",
	0x1F3A: "Allwinner",
	0x1782: "Unisoc",
	0x05C6: "Qualcomm",
}

// Vendor es la marca del dispositivo ("" si no se conoce).
func (d Device) Vendor() string { return vendors[d.VID] }

// Android dice si conviene avisar de este dispositivo: tiene depuración USB,
// o es de una marca de Android y comparte archivos (está conectado pero con la
// depuración apagada).
func (d Device) Android() bool { return d.ADB || (d.MTP && d.Vendor() != "") }

// Name es un nombre para los avisos: el que da el dispositivo si dice algo
// («Pixel Tablet»), si no la marca («tableta Samsung»).
func (d Device) Name() string {
	p := strings.TrimSpace(strings.ReplaceAll(d.Product, "_", " "))
	low := strings.ToLower(p)
	generic := p == "" || strings.EqualFold(p, d.Vendor())
	for _, w := range []string{"android", "composite", "mtp", "adb", "usb", "gadget", "device"} {
		if strings.Contains(low, w) {
			generic = true
		}
	}
	if !generic {
		return p
	}
	if v := d.Vendor(); v != "" {
		return "tableta " + v
	}
	return "tableta Android"
}

func (d Device) String() string {
	s := fmt.Sprintf("%s (%04X:%04X, adb=%v, mtp=%v, estado=%d, problema=%d", d.Name(), d.VID, d.PID, d.ADB, d.MTP, d.State, d.Problem)
	if d.Driver != "" {
		s += ", controlador=" + d.Driver
	}
	return s + ")"
}

// Notice es lo que hay que decirle a la persona sobre un dispositivo.
type Notice int

const (
	NoticeNone     Notice = iota
	NeedsDriver           // Windows no tiene el controlador de la depuración USB
	NeedsAccess           // Linux no deja usarla sin permiso
	NeedsDebugging        // está conectada, pero con la depuración USB apagada
	HasProblem            // la depuración USB tiene otro problema
)

// NoticeFor dice qué avisar de un dispositivo.
func NoticeFor(d Device) Notice {
	switch {
	case d.ADB && (d.State == StateNoDriver || d.State == StateGenericDriver):
		return NeedsDriver
	case d.ADB && d.State == StateNoAccess:
		return NeedsAccess
	case d.ADB && d.State == StateProblem:
		return HasProblem
	case !d.ADB && d.MTP && d.Vendor() != "":
		return NeedsDebugging
	}
	return NoticeNone
}
