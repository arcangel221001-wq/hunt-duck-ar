//go:build linux

package usbdriver

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
)

func TestUdevRule(t *testing.T) {
	r := UdevRule()
	for _, want := range []string{
		`SUBSYSTEM=="usb"`,
		`ENV{DEVTYPE}=="usb_device"`,
		`ENV{ID_USB_INTERFACES}=="*:ff4201:*"`,
		`MODE="0660"`,
		`TAG+="uaccess"`,
		udevMarker,
	} {
		if !strings.Contains(r, want) {
			t.Errorf("falta %q", want)
		}
	}
	// Nada de abrir el dispositivo a todos ni de ejecutar programas.
	for _, bad := range []string{"0666", "RUN", "PROGRAM", "GROUP"} {
		if strings.Contains(r, bad) {
			t.Errorf("no debe llevar %s", bad)
		}
	}
	if !strings.HasPrefix(filepath.Base(UdevPath), "51-") {
		t.Error("la regla debe ir entre la 50 (interfaces USB) y la 73 (uaccess)")
	}
}

// Los guiones que se ejecutan como root escriben exactamente la regla y la
// borran, también con rutas raras.
func TestUdevScripts(t *testing.T) {
	sh, err := exec.LookPath("sh")
	if err != nil {
		t.Skip("sin sh")
	}
	dir := t.TempDir()
	path := filepath.Join(dir, "it's a rule.rules")
	if out, err := exec.Command(sh, "-c", installScript(path)).CombinedOutput(); err != nil {
		t.Fatalf("instalar: %v\n%s", err, out)
	}
	b, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	if string(b) != UdevRule() {
		t.Fatalf("regla escrita:\n%s\nesperada:\n%s", b, UdevRule())
	}
	if st, _ := os.Stat(path); st.Mode().Perm() != 0o644 {
		t.Errorf("permisos %v", st.Mode().Perm())
	}
	if out, err := exec.Command(sh, "-c", uninstallScript(path)).CombinedOutput(); err != nil {
		t.Fatalf("quitar: %v\n%s", err, out)
	}
	if _, err := os.Stat(path); !os.IsNotExist(err) {
		t.Fatal("la regla sigue ahí")
	}
}

func TestShQuote(t *testing.T) {
	out, err := exec.Command("sh", "-c", "printf %s "+shQuote(`a'b "c" $d \e`)).Output()
	if err != nil || string(out) != `a'b "c" $d \e` {
		t.Fatalf("%q %v", out, err)
	}
}
