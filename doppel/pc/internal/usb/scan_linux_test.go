//go:build linux

package usb

import (
	"os"
	"path/filepath"
	"testing"
)

// fakeSysfs arma un /sys/bus/usb/devices con una tableta Samsung con
// depuración USB (1-2), un teléfono sin depuración (1-3), un ratón (1-4) y
// un concentrador raíz.
func fakeSysfs(t *testing.T) (sys, dev string) {
	t.Helper()
	root := t.TempDir()
	sys = filepath.Join(root, "sys")
	dev = filepath.Join(root, "dev")
	write := func(dir string, kv map[string]string) {
		if err := os.MkdirAll(dir, 0o755); err != nil {
			t.Fatal(err)
		}
		for k, v := range kv {
			if err := os.WriteFile(filepath.Join(dir, k), []byte(v+"\n"), 0o644); err != nil {
				t.Fatal(err)
			}
		}
	}
	iface := func(name, class, sub, proto string) {
		write(filepath.Join(sys, name), map[string]string{"bInterfaceClass": class, "bInterfaceSubClass": sub, "bInterfaceProtocol": proto})
	}
	write(filepath.Join(sys, "usb1"), map[string]string{"idVendor": "1d6b", "idProduct": "0002"})
	write(filepath.Join(sys, "1-2"), map[string]string{"idVendor": "04e8", "idProduct": "6860", "product": "SAMSUNG_Android", "busnum": "1", "devnum": "7"})
	iface("1-2:1.0", "06", "01", "01")
	iface("1-2:1.1", "ff", "42", "01")
	write(filepath.Join(sys, "1-3"), map[string]string{"idVendor": "18d1", "idProduct": "4ee1", "product": "Pixel Tablet", "busnum": "1", "devnum": "9"})
	iface("1-3:1.0", "06", "01", "01")
	write(filepath.Join(sys, "1-4"), map[string]string{"idVendor": "046d", "idProduct": "c52b", "busnum": "1", "devnum": "3"})
	iface("1-4:1.0", "03", "01", "02")
	return sys, dev
}

func withSysfs(t *testing.T, sys, dev string) {
	t.Helper()
	oldSys, oldDev := sysRoot, devRoot
	sysRoot, devRoot = sys, dev
	t.Cleanup(func() { sysRoot, devRoot = oldSys, oldDev })
}

func TestScanSysfs(t *testing.T) {
	sys, dev := fakeSysfs(t)
	withSysfs(t, sys, dev)

	devs, err := Scan()
	if err != nil {
		t.Fatal(err)
	}
	if len(devs) != 2 {
		t.Fatalf("dispositivos: %v", devs)
	}
	byName := map[string]Device{}
	for _, d := range devs {
		byName[d.Name()] = d
	}
	tab := byName["tableta Samsung"]
	if !tab.ADB || !tab.MTP || tab.ID != "1-2#7" {
		t.Fatalf("tableta: %+v", tab)
	}
	// Todavía no existe /dev/bus/usb/001/007: udev no terminó.
	if tab.State != StateInstalling {
		t.Fatalf("estado sin nodo: %d", tab.State)
	}
	phone := byName["Pixel Tablet"]
	if phone.ADB || !phone.MTP || NoticeFor(phone) != NeedsDebugging {
		t.Fatalf("sin depuración: %+v", phone)
	}

	// Con el nodo y permiso: lista.
	node := filepath.Join(dev, "001", "007")
	if err := os.MkdirAll(filepath.Dir(node), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(node, nil, 0o600); err != nil {
		t.Fatal(err)
	}
	devs, _ = Scan()
	for _, d := range devs {
		if d.ADB && d.State != StateReady {
			t.Fatalf("con permiso: %+v", d)
		}
	}
	// Sin permiso (como root se tiene igual, así que solo se prueba sin serlo).
	if os.Geteuid() != 0 {
		if err := os.Chmod(node, 0o000); err != nil {
			t.Fatal(err)
		}
		devs, _ = Scan()
		for _, d := range devs {
			if d.ADB && (d.State != StateNoAccess || NoticeFor(d) != NeedsAccess) {
				t.Fatalf("sin permiso: %+v", d)
			}
		}
	}
}

func TestIsUSBEvent(t *testing.T) {
	usb := []byte("add@/devices/pci0000:00/0000:00:14.0/usb1/1-2\x00ACTION=add\x00DEVPATH=/devices/pci0000:00/0000:00:14.0/usb1/1-2\x00SUBSYSTEM=usb\x00DEVTYPE=usb_device\x00")
	other := []byte("change@/devices/virtual/net/eth0\x00ACTION=change\x00SUBSYSTEM=net\x00")
	if !isUSBEvent(usb) || isUSBEvent(other) {
		t.Fatal("no distingue los avisos USB")
	}
	// «usb-serial» no es «usb».
	if isUSBEvent([]byte("add@/x\x00SUBSYSTEM=usb-serial\x00")) {
		t.Fatal("confundió usb-serial")
	}
}
