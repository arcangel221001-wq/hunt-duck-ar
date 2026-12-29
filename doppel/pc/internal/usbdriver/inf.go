// Package usbdriver instala lo que el sistema necesita para reconocer la
// depuración USB (adb) de la tableta en cuanto se conecta el cable:
//
//   - Windows: el «controlador USB de Doppel», un paquete INF que asigna WinUSB
//     (el controlador de Microsoft que ya trae Windows) a la interfaz de
//     depuración de cualquier tableta o teléfono Android. El paquete se firma
//     en la propia PC con un certificado creado para eso; su clave privada se
//     borra en cuanto se firma, así que nadie puede firmar nada más con él.
//   - Linux: una regla de udev que deja usar esa interfaz sin ser root.
//   - macOS no necesita nada.
package usbdriver

import (
	"strings"
	"unicode/utf16"
)

const (
	// ADBCompatibleID es el identificador compatible que Windows da a la
	// interfaz de depuración USB de cualquier Android (clase ff, subclase 42,
	// protocolo 1).
	ADBCompatibleID = `USB\Class_FF&SubClass_42&Prot_01`
	// ADBInterfaceGUID es la clase de interfaz que busca adb en Windows.
	ADBInterfaceGUID = "{F72FE0D4-CBCB-407D-8814-9ED673D0DD6B}"

	// InfName y CatName son los archivos del paquete.
	InfName = "doppel_usb.inf"
	CatName = "doppel_usb.cat"

	// Marker está en un comentario del INF: así se reconoce la copia que
	// Windows guarda como %SystemRoot%\INF\oemNN.inf.
	Marker = "DOPPEL-USB-ADB-1"

	// CertName es el nombre del certificado con el que se firma el paquete.
	CertName = "Doppel: controlador USB (creado en esta PC)"

	// DeviceName es como aparece la interfaz en el Administrador de dispositivos.
	DeviceName = "Depuración USB de Android (Doppel)"

	// OldMarker y OldCertName son los del controlador de «Dopler», el nombre
	// anterior de Doppel (versión 1.3.0). Es el mismo controlador: se cuenta
	// como instalado, se reemplaza al instalar el de Doppel y se quita con él.
	OldMarker   = "DOPLER-USB-ADB-1"
	OldCertName = "Dopler: controlador USB (creado en esta PC)"
)

// osAttr son las versiones de Windows para las que vale la firma (7, 8, 8.1,
// 10 y 11), como las pone Inf2Cat.
const osAttr = "2:6.1,2:6.2,2:6.3,2:10.0"

// infText es el INF del controlador. Solo usa secciones de winusb.inf: no
// copia archivos ni agrega servicios propios.
func infText() string {
	lines := []string{
		"; " + InfName + ": controlador USB de Doppel",
		"; " + Marker,
		";",
		"; Hace que Windows reconozca la depuración USB (adb) de cualquier tableta o",
		"; teléfono Android, para usarla con Doppel por cable. No instala programas:",
		"; usa WinUSB, el controlador de Microsoft que ya viene con Windows. Si el",
		"; fabricante (por ejemplo, Samsung) tiene su propio controlador instalado,",
		"; Windows sigue usando el del fabricante.",
		"",
		"[Version]",
		`Signature   = "$Windows NT$"`,
		"Class       = USBDevice",
		"ClassGuid   = {88BAE032-5A81-49F0-BC3D-A4FF138216D6}",
		"Provider    = %Proveedor%",
		"DriverVer   = 12/28/2026,1.0.0.0",
		"CatalogFile = " + CatName,
		"PnpLockdown = 1",
		"",
		"[Manufacturer]",
		"%Proveedor% = Doppel, NTamd64, NTarm64, NTx86",
		"",
	}
	for _, arch := range []string{"NTamd64", "NTarm64", "NTx86"} {
		lines = append(lines,
			"[Doppel."+arch+"]",
			"%Dispositivo% = Doppel_Install, "+ADBCompatibleID,
			"")
	}
	lines = append(lines,
		"[Doppel_Install]",
		"Include = winusb.inf",
		"Needs   = WINUSB.NT",
		"",
		"[Doppel_Install.Services]",
		"Include = winusb.inf",
		"Needs   = WINUSB.NT.Services",
		"",
		"[Doppel_Install.HW]",
		"AddReg = Doppel_AddReg",
		"",
		"[Doppel_AddReg]",
		`HKR,,DeviceInterfaceGUIDs,0x10000,"`+ADBInterfaceGUID+`"`,
		"",
		"[Strings]",
		`Proveedor   = "Doppel"`,
		`Dispositivo = "`+DeviceName+`"`,
	)
	return strings.Join(lines, "\r\n") + "\r\n"
}

// INF devuelve el INF en UTF-16 con BOM: Windows lee así los acentos (un INF
// de 8 bits se leería con la página de códigos del sistema).
func INF() []byte {
	return utf16LE(infText())
}

func utf16LE(s string) []byte {
	u := utf16.Encode([]rune(s))
	out := make([]byte, 2, 2+2*len(u))
	out[0], out[1] = 0xFF, 0xFE
	for _, c := range u {
		out = append(out, byte(c), byte(c>>8))
	}
	return out
}

// DecodeINF lee un INF en UTF-16 (con BOM) o de 8 bits.
func DecodeINF(b []byte) string {
	if len(b) >= 2 && b[0] == 0xFF && b[1] == 0xFE {
		u := make([]uint16, 0, (len(b)-2)/2)
		for i := 2; i+1 < len(b); i += 2 {
			u = append(u, uint16(b[i])|uint16(b[i+1])<<8)
		}
		return string(utf16.Decode(u))
	}
	if len(b) >= 3 && b[0] == 0xEF && b[1] == 0xBB && b[2] == 0xBF {
		return string(b[3:])
	}
	return string(b)
}

// IsDoppelINF dice si un INF (por ejemplo, un oemNN.inf) es el de Doppel o
// el de Dopler, su nombre anterior.
func IsDoppelINF(b []byte) bool {
	s := DecodeINF(b)
	return strings.Contains(s, Marker) || strings.Contains(s, OldMarker)
}

// IsOldINF dice si un INF es el de Dopler, el nombre anterior de Doppel.
func IsOldINF(b []byte) bool {
	s := DecodeINF(b)
	return strings.Contains(s, OldMarker) && !strings.Contains(s, Marker)
}

// CDF es la definición del catálogo para la API de Windows (como la de
// MakeCat): un catálogo SHA-256 con el INF y sus atributos de sistema.
func CDF(catPath, infPath string) string {
	return strings.Join([]string{
		"[CatalogHeader]",
		"Name=" + catPath,
		"CatalogVersion=2",
		"HashAlgorithms=SHA256",
		"",
		"[CatalogFiles]",
		"<HASH>" + InfName + "=" + infPath,
		"<HASH>" + InfName + "ATTR1=0x10010001:File:" + InfName,
		"<HASH>" + InfName + "ATTR2=0x10010001:OSAttr:" + osAttr,
		"",
	}, "\r\n")
}
