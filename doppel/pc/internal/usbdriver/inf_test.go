package usbdriver

import (
	"strings"
	"testing"
)

func TestINFIsUTF16WithAccents(t *testing.T) {
	b := INF()
	if len(b) < 4 || b[0] != 0xFF || b[1] != 0xFE {
		t.Fatal("el INF debe ser UTF-16 con BOM")
	}
	s := DecodeINF(b)
	if s != infText() {
		t.Fatal("UTF-16 de ida y vuelta no coincide")
	}
	if !strings.Contains(s, `"Depuración USB de Android (Doppel)"`) {
		t.Fatal("falta el nombre con acento")
	}
	if strings.Contains(strings.ReplaceAll(s, "\r\n", ""), "\n") {
		t.Fatal("todas las líneas deben terminar en CRLF")
	}
}

func TestINFContents(t *testing.T) {
	s := infText()
	for _, want := range []string{
		`Signature   = "$Windows NT$"`,
		"Class       = USBDevice",
		"ClassGuid   = {88BAE032-5A81-49F0-BC3D-A4FF138216D6}",
		"CatalogFile = doppel_usb.cat",
		"[Doppel.NTamd64]",
		"[Doppel.NTarm64]",
		"%Dispositivo% = Doppel_Install, USB\\Class_FF&SubClass_42&Prot_01",
		"Include = winusb.inf",
		"Needs   = WINUSB.NT",
		"Needs   = WINUSB.NT.Services",
		`HKR,,DeviceInterfaceGUIDs,0x10000,"{F72FE0D4-CBCB-407D-8814-9ED673D0DD6B}"`,
		Marker,
	} {
		if !strings.Contains(s, want) {
			t.Errorf("falta %q", want)
		}
	}
	// Solo la interfaz de depuración (subclase 42, protocolo 1): ni el
	// fastboot (protocolo 3) ni otras clases.
	if n := strings.Count(s, "USB\\Class_"); n != 3 {
		t.Errorf("%d identificadores de dispositivo, deben ser 3 (uno por arquitectura)", n)
	}
	// Un controlador que no copia archivos ni crea servicios propios.
	for _, bad := range []string{"CopyFiles", "AddService", "[DestinationDirs]", "[SourceDisksFiles]", "CoInstallers"} {
		if strings.Contains(s, bad) {
			t.Errorf("no debe llevar %s", bad)
		}
	}
	for i, line := range strings.Split(s, "\r\n") {
		if strings.ContainsRune(line, '\t') || strings.HasSuffix(line, " ") {
			t.Errorf("línea %d con tabulador o espacio al final: %q", i+1, line)
		}
	}
}

func TestIsDoppelINF(t *testing.T) {
	if !IsDoppelINF(INF()) {
		t.Fatal("el INF de Doppel no se reconoce")
	}
	if !IsDoppelINF([]byte(infText())) {
		t.Fatal("tampoco en 8 bits")
	}
	if !IsDoppelINF(append([]byte{0xEF, 0xBB, 0xBF}, infText()...)) {
		t.Fatal("ni en UTF-8 con BOM")
	}
	other := "[Version]\r\nSignature=\"$Windows NT$\"\r\nProvider=Samsung\r\n"
	if IsDoppelINF([]byte(other)) || IsDoppelINF(utf16LE(other)) {
		t.Fatal("se confundió otro INF con el de Doppel")
	}
}

// El INF de Dopler (el nombre anterior de Doppel) se reconoce como propio.
func TestOldINF(t *testing.T) {
	oldText := strings.NewReplacer(Marker, OldMarker, "Doppel", "Dopler", "doppel", "dopler").Replace(infText())
	if strings.Contains(oldText, Marker) || !strings.Contains(oldText, OldMarker) {
		t.Fatal("el INF de prueba no es como el de Dopler")
	}
	for _, b := range [][]byte{[]byte(oldText), utf16LE(oldText)} {
		if !IsDoppelINF(b) || !IsOldINF(b) {
			t.Fatal("el INF de Dopler no se reconoce")
		}
	}
	if IsOldINF(INF()) {
		t.Fatal("el INF de Doppel no es el de Dopler")
	}
}

func TestCDF(t *testing.T) {
	s := CDF(`C:\Windows\Temp\doppel-usb-1\doppel_usb.cat`, `C:\Windows\Temp\doppel-usb-1\doppel_usb.inf`)
	for _, want := range []string{
		"[CatalogHeader]\r\n",
		"Name=C:\\Windows\\Temp\\doppel-usb-1\\doppel_usb.cat\r\n",
		"CatalogVersion=2\r\n",
		"HashAlgorithms=SHA256\r\n",
		"[CatalogFiles]\r\n",
		"<HASH>doppel_usb.inf=C:\\Windows\\Temp\\doppel-usb-1\\doppel_usb.inf\r\n",
		"<HASH>doppel_usb.infATTR1=0x10010001:File:doppel_usb.inf\r\n",
		"<HASH>doppel_usb.infATTR2=0x10010001:OSAttr:2:6.1,2:6.2,2:6.3,2:10.0\r\n",
	} {
		if !strings.Contains(s, want) {
			t.Errorf("falta %q", want)
		}
	}
}
