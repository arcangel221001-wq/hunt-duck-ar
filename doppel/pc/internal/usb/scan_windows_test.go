//go:build windows

package usb

import (
	"context"
	"os"
	"strings"
	"testing"
	"time"
	"unicode/utf16"
	"unsafe"

	"doppel/internal/swdevice"
)

func TestStructSizes(t *testing.T) {
	want := uintptr(32) // SP_DEVINFO_DATA en 64 bits
	if unsafe.Sizeof(uintptr(0)) == 4 {
		want = 28
	}
	if got := unsafe.Sizeof(spDevinfoData{}); got != want {
		t.Errorf("SP_DEVINFO_DATA mide %d, debía medir %d", got, want)
	}
	if got := unsafe.Sizeof(cmNotifyFilter{}); got != 416 {
		t.Errorf("CM_NOTIFY_FILTER mide %d, debía medir 416", got)
	}
}

func TestOnBus(t *testing.T) {
	ev := func(id string) (*cmNotifyEventData, uintptr) {
		d := &cmNotifyEventData{filterType: 2}
		u := utf16.Encode([]rune(id))
		copy(d.id[:], u)
		return d, uintptr(8 + 2*(len(u)+1))
	}
	if d, n := ev(`USB\VID_04E8&PID_6860\R52T`); !onBus(d, n) {
		t.Error("no reconoció un dispositivo USB")
	}
	if d, n := ev(`usb\vid_04e8&pid_6860\r52t`); !onBus(d, n) {
		t.Error("las mayúsculas no deben importar")
	}
	if d, n := ev(`HID\VID_046D&PID_C52B\1`); onBus(d, n) {
		t.Error("confundió un dispositivo HID")
	}
	if d, n := ev(`USBSTOR\DISK&VEN_X\1`); onBus(d, n) {
		t.Error("confundió USBSTOR con USB")
	}
	if d, _ := ev(`USB\VID_04E8`); onBus(d, 10) {
		t.Error("aviso demasiado corto")
	}
}

// Scan en el bus USB de verdad no debe fallar (en el runner no hay tabletas).
func TestScanRealBus(t *testing.T) {
	devs, err := Scan()
	if err != nil {
		t.Fatal(err)
	}
	for _, d := range devs {
		t.Logf("dispositivo: %v", d)
	}
}

// scanFor busca un dispositivo hasta que Windows termine de prepararlo.
func scanFor(t *testing.T, vid, pid uint16) Device {
	t.Helper()
	var tab Device
	found := false
	deadline := time.Now().Add(60 * time.Second)
	for time.Now().Before(deadline) {
		devs, err := Scan()
		if err != nil {
			t.Fatal(err)
		}
		for _, d := range devs {
			if d.VID == vid && d.PID == pid {
				tab, found = d, true
			}
		}
		if found && tab.State != StateInstalling {
			break
		}
		time.Sleep(500 * time.Millisecond)
	}
	if !found {
		t.Fatalf("Scan no encontró la tableta de prueba %04X:%04X", vid, pid)
	}
	return tab
}

// Prueba real (runner de GitHub, con permiso de administrador): «tabletas
// Samsung» de software con la depuración USB. Windows avisa al conectarlas y
// al quitarlas, y Scan las ve con el estado que les dio Windows.
func TestRealNoDriverTablet(t *testing.T) {
	if os.Getenv("DOPPEL_REAL_USB") == "" {
		t.Skip("prueba real: DOPPEL_REAL_USB=1 (crea un dispositivo en esta PC)")
	}
	if !swdevice.Supported() {
		t.Skip("sin SwDeviceCreate")
	}
	oldEnum, oldTest := enumerator, testADB
	enumerator, testADB = "SWD", `DOPPEL\ADB_PRUEBA`
	defer func() { enumerator, testADB = oldEnum, oldTest }()

	changed := make(chan struct{}, 64)
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	done := make(chan error, 1)
	go func() { done <- Watch(ctx, func() { changed <- struct{}{} }) }()
	time.Sleep(500 * time.Millisecond)
	drain := func() {
		for {
			select {
			case <-changed:
			default:
				return
			}
		}
	}
	drain()

	// 1) Con los identificadores de una tableta Samsung de verdad. Windows 11
	// 24H2 (o más nuevo) ya trae controlador para la depuración USB
	// (winusb.inf, «ADB Device»); los anteriores, no.
	dev, err := swdevice.Create("DoppelUSB", "0002", "Tableta Samsung de prueba",
		[]string{`USB\VID_04E8&PID_6860&REV_0400&MI_01`, `USB\VID_04E8&PID_6860&MI_01`},
		[]string{`USB\Class_ff&SubClass_42&Prot_01`, `USB\Class_ff&SubClass_42`, `USB\Class_ff`}, true)
	if err != nil {
		t.Fatal(err)
	}
	defer dev.Close()
	t.Logf("dispositivo de prueba: %s", dev.InstanceID)
	select {
	case <-changed:
	case <-time.After(10 * time.Second):
		t.Error("Windows no avisó de la conexión")
	}
	tab := scanFor(t, 0x04E8, 0x6860)
	inf, status, problem := swdevice.DriverOf(dev.InstanceID)
	t.Logf("tableta: %v · aviso %d · Windows le puso %q (elegido por %q) · estado 0x%X · problema %d",
		tab, NoticeFor(tab), inf, swdevice.MatchingID(dev.InstanceID), status, problem)
	if !tab.ADB || tab.Name() != "tableta Samsung" {
		t.Errorf("tableta mal leída: %+v", tab)
	}
	if !strings.EqualFold(tab.Driver, inf) {
		t.Errorf("controlador mal leído: %q (Windows: %q)", tab.Driver, inf)
	}
	switch {
	case inf == "" && (tab.State != StateNoDriver || NoticeFor(tab) != NeedsDriver):
		t.Errorf("sin controlador debía avisar que falta: estado %d, problema %d", tab.State, tab.Problem)
	case inf != "" && tab.State == StateNoDriver:
		t.Errorf("tiene controlador (%s) y se ve sin controlador", inf)
	}

	// 2) Una tableta para la que Windows no tiene controlador (en cualquier
	// versión): Doppel avisa que falta. Va sin «&MI_» (un dispositivo simple,
	// no una interfaz): los dispositivos de software comparten el mismo
	// «padre», y las interfaces de un mismo padre se juntan como una tableta.
	drain()
	dev2, err := swdevice.Create("DoppelUSB", "0003", "Tableta sin controlador",
		[]string{`USB\VID_04E8&PID_6861&REV_0400`, `USB\VID_04E8&PID_6861`}, []string{`DOPPEL\ADB_PRUEBA`}, true)
	if err != nil {
		t.Fatal(err)
	}
	defer dev2.Close()
	tab2 := scanFor(t, 0x04E8, 0x6861)
	inf2, status2, problem2 := swdevice.DriverOf(dev2.InstanceID)
	t.Logf("sin controlador: %v · aviso %d · Windows: %q · estado 0x%X · problema %d", tab2, NoticeFor(tab2), inf2, status2, problem2)
	if tab2.State != StateNoDriver || NoticeFor(tab2) != NeedsDriver {
		t.Errorf("debía verse sin controlador: estado %d, problema %d", tab2.State, tab2.Problem)
	}

	drain()
	dev.Close()
	dev2.Close()
	select {
	case <-changed:
	case <-time.After(10 * time.Second):
		t.Error("Windows no avisó de la desconexión")
	}
	time.Sleep(time.Second)
	devs, _ := Scan()
	for _, d := range devs {
		if d.VID == 0x04E8 && (d.PID == 0x6860 || d.PID == 0x6861) {
			t.Errorf("la tableta sigue ahí: %v", d)
		}
	}
	cancel()
	if err := <-done; err != nil {
		t.Errorf("Watch: %v", err)
	}
}
