package usb

import (
	"context"
	"sync"
	"testing"
	"time"
)

func TestName(t *testing.T) {
	for _, c := range []struct {
		d    Device
		want string
	}{
		{Device{VID: 0x18D1, Product: "Pixel Tablet"}, "Pixel Tablet"},
		{Device{VID: 0x04E8, Product: "SAMSUNG_Android"}, "tableta Samsung"},
		{Device{VID: 0x04E8, Product: ""}, "tableta Samsung"},
		{Device{VID: 0x17EF, Product: "Lenovo"}, "tableta Lenovo"},
		{Device{VID: 0x2717, Product: "Redmi_Pad_SE"}, "Redmi Pad SE"},
		{Device{VID: 0x1234, Product: "MTP device"}, "tableta Android"},
		{Device{VID: 0x1234, Product: "Mi tableta"}, "Mi tableta"},
	} {
		if got := c.d.Name(); got != c.want {
			t.Errorf("%+v: %q, se esperaba %q", c.d, got, c.want)
		}
	}
}

func TestNoticeFor(t *testing.T) {
	for _, c := range []struct {
		d    Device
		want Notice
	}{
		{Device{VID: 0x04E8, ADB: true, State: StateReady}, NoticeNone},
		{Device{VID: 0x04E8, ADB: true, State: StateInstalling}, NoticeNone},
		{Device{VID: 0x04E8, ADB: true, State: StateNoDriver}, NeedsDriver},
		{Device{VID: 0x1234, ADB: true, State: StateNoDriver}, NeedsDriver},
		{Device{VID: 0x04E8, ADB: true, State: StateGenericDriver}, NeedsDriver},
		{Device{VID: 0x04E8, ADB: true, State: StateNoAccess}, NeedsAccess},
		{Device{VID: 0x04E8, ADB: true, State: StateProblem, Problem: 10}, HasProblem},
		{Device{VID: 0x04E8, MTP: true}, NeedsDebugging},
		// Una cámara (PTP) de una marca que no es de Android: nada.
		{Device{VID: 0x04A9, MTP: true}, NoticeNone},
	} {
		if got := NoticeFor(c.d); got != c.want {
			t.Errorf("%+v: %d, se esperaba %d", c.d, got, c.want)
		}
	}
	if (Device{VID: 0x04A9, MTP: true}).Android() || !(Device{VID: 0x1234, ADB: true}).Android() {
		t.Fatal("Android() no distingue")
	}
}

func TestGenericState(t *testing.T) {
	for _, c := range []struct {
		st     State
		driver string
		iface  bool
		want   State
	}{
		// El WinUSB genérico de Windows, sin la interfaz de adb.
		{StateReady, "winusb.inf", false, StateGenericDriver},
		{StateReady, "WinUSB.INF", false, StateGenericDriver},
		{StateProblem, "winusb.inf", false, StateGenericDriver},
		// Con la interfaz de adb (Windows la registró), funciona.
		{StateReady, "winusb.inf", true, StateReady},
		// El de Dopler, el de Google o el de la marca.
		{StateReady, "oem12.inf", false, StateReady},
		{StateProblem, "oem3.inf", false, StateProblem},
		// Sin controlador o todavía instalándose: se queda igual.
		{StateNoDriver, "", false, StateNoDriver},
		{StateInstalling, "winusb.inf", false, StateInstalling},
	} {
		if got := genericState(c.st, c.driver, c.iface); got != c.want {
			t.Errorf("genericState(%d, %q, %v) = %d, se esperaba %d", c.st, c.driver, c.iface, got, c.want)
		}
	}
}

func TestParseInstanceID(t *testing.T) {
	for _, c := range []struct {
		id        string
		vid, pid  uint16
		iface, ok bool
	}{
		{`USB\VID_04E8&PID_6860\R52T80ABCDE`, 0x04E8, 0x6860, false, true},
		{`USB\VID_04E8&PID_6860&MI_01\6&2A3B4C5D&0&0001`, 0x04E8, 0x6860, true, true},
		{`usb\vid_18d1&pid_4ee7&mi_00\7&1&0&0000`, 0x18D1, 0x4EE7, true, true},
		{`USB\ROOT_HUB30\4&1234`, 0, 0, false, false},
		{`HID\VID_046D&PID_C52B\1`, 0, 0, false, false},
		{`USB\VID_ZZZZ&PID_6860\1`, 0, 0, false, false},
	} {
		vid, pid, iface, ok := parseInstanceID(c.id)
		if vid != c.vid || pid != c.pid || iface != c.iface || ok != c.ok {
			t.Errorf("%s: %04X %04X %v %v", c.id, vid, pid, iface, ok)
		}
	}
}

func TestMultiSZ(t *testing.T) {
	u := []uint16{'a', 'b', 0, 'c', 0, 0}
	got := multiSZ(u)
	if len(got) != 2 || got[0] != "ab" || got[1] != "c" {
		t.Fatalf("%q", got)
	}
	if len(multiSZ(nil)) != 0 {
		t.Fatal("vacío")
	}
}

// fakeUSB es un sistema USB de mentira para el vigilante.
type fakeUSB struct {
	mu      sync.Mutex
	devs    []Device
	changed func()
}

func (f *fakeUSB) set(d ...Device) {
	f.mu.Lock()
	f.devs = d
	c := f.changed
	f.mu.Unlock()
	if c != nil {
		c()
	}
}

func (f *fakeUSB) scan() ([]Device, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]Device(nil), f.devs...), nil
}

func (f *fakeUSB) watch(ctx context.Context, changed func()) error {
	f.mu.Lock()
	f.changed = changed
	f.mu.Unlock()
	<-ctx.Done()
	return nil
}

type got struct {
	name string
	n    Notice
}

func runWatcher(t *testing.T, f *fakeUSB, settle time.Duration) (chan got, context.CancelFunc) {
	t.Helper()
	ch := make(chan got, 10)
	w := &Watcher{Settle: settle, Scan: f.scan, Watch: f.watch, Notice: func(d Device, n Notice) { ch <- got{d.Name(), n} }}
	ctx, cancel := context.WithCancel(context.Background())
	go w.Run(ctx)
	return ch, cancel
}

func expect(t *testing.T, ch chan got, want got, within time.Duration) {
	t.Helper()
	select {
	case g := <-ch:
		if g != want {
			t.Fatalf("aviso %+v, se esperaba %+v", g, want)
		}
	case <-time.After(within):
		t.Fatalf("no llegó el aviso %+v", want)
	}
}

func expectNone(t *testing.T, ch chan got, d time.Duration) {
	t.Helper()
	select {
	case g := <-ch:
		t.Fatalf("aviso de más: %+v", g)
	case <-time.After(d):
	}
}

// Sin controlador: se avisa una vez, después de que el problema dura un poco.
func TestWatcherWaitsAndWarnsOnce(t *testing.T) {
	f := &fakeUSB{}
	ch, cancel := runWatcher(t, f, 300*time.Millisecond)
	defer cancel()
	time.Sleep(50 * time.Millisecond)
	tab := Device{ID: "a", VID: 0x04E8, ADB: true, State: StateNoDriver}
	start := time.Now()
	f.set(tab)
	expect(t, ch, got{"tableta Samsung", NeedsDriver}, 3*time.Second)
	if d := time.Since(start); d < 250*time.Millisecond {
		t.Fatalf("avisó a los %v: debía esperar a que el problema durara", d)
	}
	expectNone(t, ch, 700*time.Millisecond)
}

// Si Windows pone el controlador solo en esos segundos, no se avisa nada.
func TestWatcherIgnoresShortProblems(t *testing.T) {
	f := &fakeUSB{}
	ch, cancel := runWatcher(t, f, 500*time.Millisecond)
	defer cancel()
	time.Sleep(50 * time.Millisecond)
	f.set(Device{ID: "a", VID: 0x04E8, ADB: true, State: StateNoDriver})
	time.Sleep(150 * time.Millisecond)
	f.set(Device{ID: "a", VID: 0x04E8, ADB: true, State: StateReady})
	expectNone(t, ch, time.Second)
}

// Al desconectar y volver a conectar, se avisa otra vez; un problema nuevo
// del mismo dispositivo también se avisa.
func TestWatcherReconnect(t *testing.T) {
	f := &fakeUSB{}
	ch, cancel := runWatcher(t, f, 100*time.Millisecond)
	defer cancel()
	time.Sleep(50 * time.Millisecond)
	f.set(Device{ID: "a", VID: 0x04E8, MTP: true})
	expect(t, ch, got{"tableta Samsung", NeedsDebugging}, 3*time.Second)
	f.set()
	time.Sleep(200 * time.Millisecond)
	f.set(Device{ID: "b", VID: 0x04E8, MTP: true})
	expect(t, ch, got{"tableta Samsung", NeedsDebugging}, 3*time.Second)
	// Activó la depuración, pero falta el controlador.
	f.set(Device{ID: "b", VID: 0x04E8, MTP: true, ADB: true, State: StateNoDriver})
	expect(t, ch, got{"tableta Samsung", NeedsDriver}, 3*time.Second)
}

// Lo que no es Android no se avisa.
func TestWatcherSkipsOtherDevices(t *testing.T) {
	f := &fakeUSB{}
	ch, cancel := runWatcher(t, f, 50*time.Millisecond)
	defer cancel()
	time.Sleep(50 * time.Millisecond)
	f.set(Device{ID: "cam", VID: 0x04A9, MTP: true})
	expectNone(t, ch, 500*time.Millisecond)
}
