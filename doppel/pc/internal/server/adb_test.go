package server

import (
	"bufio"
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

// fakeADB imita el servidor de adb: lista de tabletas (con aviso al
// instante a quien la sigue), transport, reverse y shell.
type fakeADB struct {
	t        *testing.T
	mu       sync.Mutex
	ln       net.Listener
	addr     string
	devices  string
	trackers map[net.Conn]bool
	conns    map[net.Conn]bool
	calls    []string // "serie|servicio"
	shellOut string
	shellBy  map[string]string // salida según el comienzo de la orden (si no, shellOut)
	noLong   bool              // adb viejo: no conoce track-devices-l
	revFail  string            // la tableta no deja poner el reverse
}

const (
	tabletLine = "R52T30ABCDE    device usb:1-1 product:gts9wifi model:SM_X710 device:gts9wifi transport_id:1\n"
	openCmd    = "R52T30ABCDE|shell:am start -n com.doppel.tableta/.ui.MainActivity -f 0x34000000 --ez com.doppel.tableta.USB true"
	reverseCmd = "R52T30ABCDE|reverse:forward:tcp:47800;tcp:47800"
)

func newFakeADB(t *testing.T) *fakeADB {
	f := &fakeADB{t: t, trackers: map[net.Conn]bool{}, conns: map[net.Conn]bool{},
		shellOut: "Starting: Intent { flg=0x34000000 cmp=com.doppel.tableta/.ui.MainActivity (has extras) }\n"}
	if err := f.listen("127.0.0.1:0"); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(f.stop)
	return f
}

// listen abre el servidor; si se reabre en el mismo puerto (como un adb que
// se reinicia), reintenta un momento por si el sistema todavía lo retiene.
func (f *fakeADB) listen(addr string) error {
	var ln net.Listener
	var err error
	for end := time.Now().Add(3 * time.Second); ; {
		if ln, err = net.Listen("tcp", addr); err == nil || time.Now().After(end) {
			break
		}
		time.Sleep(50 * time.Millisecond)
	}
	if err != nil {
		return err
	}
	f.mu.Lock()
	f.ln, f.addr = ln, ln.Addr().String()
	f.mu.Unlock()
	go func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				return
			}
			f.mu.Lock()
			f.conns[c] = true
			f.mu.Unlock()
			go f.handle(c)
		}
	}()
	return nil
}

func (f *fakeADB) handle(c net.Conn) {
	defer func() {
		f.mu.Lock()
		delete(f.conns, c)
		delete(f.trackers, c)
		f.mu.Unlock()
		c.Close()
	}()
	r := bufio.NewReader(c)
	req, err := adbString(r)
	if err != nil {
		return
	}
	switch {
	case req == "host:track-devices-l" || req == "host:track-devices":
		f.mu.Lock()
		if f.noLong && req == "host:track-devices-l" {
			f.mu.Unlock()
			adbFailTo(c, "unknown host service")
			return
		}
		io.WriteString(c, "OKAY")
		adbStringTo(c, f.devices)
		f.trackers[c] = true
		f.mu.Unlock()
		_, _ = io.Copy(io.Discard, r) // hasta que se cierre
	case strings.HasPrefix(req, "host:transport:"):
		serial := strings.TrimPrefix(req, "host:transport:")
		f.mu.Lock()
		ok := false
		for _, d := range ParseDevices(f.devices) {
			ok = ok || d.Serial == serial && d.State == "device"
		}
		f.mu.Unlock()
		if !ok {
			adbFailTo(c, fmt.Sprintf("device '%s' not found", serial))
			return
		}
		io.WriteString(c, "OKAY")
		svc, err := adbString(r)
		if err != nil {
			return
		}
		f.mu.Lock()
		f.calls = append(f.calls, serial+"|"+svc)
		out, revFail := f.shellOut, f.revFail
		for prefix, o := range f.shellBy {
			if strings.HasPrefix(strings.TrimPrefix(svc, "shell:"), prefix) {
				out = o
			}
		}
		f.mu.Unlock()
		io.WriteString(c, "OKAY") // la tableta aceptó el servicio
		switch {
		case strings.HasPrefix(svc, "reverse:") && revFail != "":
			adbFailTo(c, revFail)
		case strings.HasPrefix(svc, "reverse:"):
			io.WriteString(c, "OKAY")
		case strings.HasPrefix(svc, "shell:"):
			io.WriteString(c, out)
		}
	default:
		adbFailTo(c, "unknown host service")
	}
}

func adbFailTo(c net.Conn, msg string) { fmt.Fprintf(c, "FAIL%04x%s", len(msg), msg) }
func adbStringTo(c net.Conn, s string) { fmt.Fprintf(c, "%04x%s", len(s), s) }

// setDevices cambia la lista y avisa a quien la sigue (como al conectar o
// desconectar el cable).
func (f *fakeADB) setDevices(list string) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.devices = list
	for c := range f.trackers {
		adbStringTo(c, list)
	}
}

// restart imita a otro programa que reinicia adb: se cortan las conexiones,
// y el adb nuevo al principio no ve ninguna tableta.
func (f *fakeADB) restart() {
	f.mu.Lock()
	f.ln.Close()
	for c := range f.conns {
		c.Close()
	}
	list, addr := f.devices, f.addr
	f.devices = ""
	f.mu.Unlock()
	time.Sleep(50 * time.Millisecond)
	if err := f.listen(addr); err != nil {
		f.t.Fatal(err)
	}
	time.Sleep(300 * time.Millisecond)
	f.setDevices(list)
}

func (f *fakeADB) stop() {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.ln != nil {
		f.ln.Close()
	}
	for c := range f.conns {
		c.Close()
	}
}

func (f *fakeADB) count(call string) int {
	f.mu.Lock()
	defer f.mu.Unlock()
	n := 0
	for _, c := range f.calls {
		if c == call {
			n++
		}
	}
	return n
}

func (f *fakeADB) waitCount(t *testing.T, call string, n int, within time.Duration) {
	t.Helper()
	end := time.Now().Add(within)
	for f.count(call) < n {
		if time.Now().After(end) {
			f.mu.Lock()
			defer f.mu.Unlock()
			t.Fatalf("no llegó %q (×%d) en %v; llegó: %q", call, n, within, f.calls)
		}
		time.Sleep(5 * time.Millisecond)
	}
}

type logRec struct {
	mu    sync.Mutex
	lines []string
}

func (l *logRec) logf(format string, args ...any) {
	l.mu.Lock()
	l.lines = append(l.lines, fmt.Sprintf(format, args...))
	l.mu.Unlock()
}

func (l *logRec) count(sub string) int {
	l.mu.Lock()
	defer l.mu.Unlock()
	n := 0
	for _, s := range l.lines {
		if strings.Contains(s, sub) {
			n++
		}
	}
	return n
}

func (l *logRec) dump() string {
	l.mu.Lock()
	defer l.mu.Unlock()
	return strings.Join(l.lines, "\n")
}

func (l *logRec) wait(t *testing.T, sub string, within time.Duration) {
	t.Helper()
	end := time.Now().Add(within)
	for l.count(sub) == 0 {
		if time.Now().After(end) {
			t.Fatalf("no apareció %q en el registro:\n%s", sub, l.dump())
		}
		time.Sleep(5 * time.Millisecond)
	}
}

func fastOpen(t *testing.T) {
	old := openDelay
	openDelay = 20 * time.Millisecond
	t.Cleanup(func() { openDelay = old })
}

// runADB arranca la vigilancia del cable; la función devuelta la detiene y
// espera a que termine.
func runADB(t *testing.T, a *ADB) func() {
	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan struct{})
	go func() {
		a.Run(ctx)
		close(done)
	}()
	stop := func() {
		cancel()
		select {
		case <-done:
		case <-time.After(5 * time.Second):
			t.Fatal("Run no terminó")
		}
	}
	t.Cleanup(func() {
		cancel()
		<-done
	})
	return stop
}

// Al conectar el cable, en el momento: reverse y se abre la app.
func TestADBPreparesTheCableAtOnce(t *testing.T) {
	fastOpen(t)
	f := newFakeADB(t)
	logs := &logRec{}
	stop := runADB(t, &ADB{Port: 47800, Logf: logs.logf, OpenApp: true, Busy: func() bool { return false }, ServerAddr: f.addr})
	time.Sleep(50 * time.Millisecond) // ya sigue la lista

	plugged := time.Now()
	f.setDevices(tabletLine)
	f.waitCount(t, reverseCmd, 1, time.Second)
	if d := time.Since(plugged); d > 300*time.Millisecond {
		t.Fatalf("el cable tardó %v en quedar listo", d)
	}
	f.waitCount(t, openCmd, 1, time.Second)
	logs.wait(t, "SM X710 listo por cable", time.Second)
	logs.wait(t, "se abrió Doppel en SM X710", time.Second)

	// Desconectar y volver a conectar: se prepara y se abre otra vez.
	f.setDevices("")
	logs.wait(t, "se desconectó el cable de SM X710", time.Second)
	f.setDevices(tabletLine)
	f.waitCount(t, reverseCmd, 2, time.Second)
	f.waitCount(t, openCmd, 2, time.Second)

	// Al cerrar Doppel se quita la redirección.
	stop()
	if n := f.count("R52T30ABCDE|reverse:killforward:tcp:47800"); n != 1 {
		t.Fatalf("el reverse se quitó %d veces al salir", n)
	}
}

func TestADBExplainsPermissionAndDoesNotOpenOverASession(t *testing.T) {
	fastOpen(t)
	f := newFakeADB(t)
	logs := &logRec{}
	runADB(t, &ADB{Port: 47800, Logf: logs.logf, OpenApp: true, Busy: func() bool { return true }, ServerAddr: f.addr})
	f.setDevices("R52T30ABCDE    unauthorized usb:1-1 transport_id:3\n")
	logs.wait(t, "R52T30ABCDE pide permiso", time.Second)
	if f.count(reverseCmd) != 0 {
		t.Fatal("no se debe preparar una tableta sin permiso")
	}
	f.setDevices(tabletLine)
	f.waitCount(t, reverseCmd, 1, time.Second)
	time.Sleep(openDelay + 150*time.Millisecond)
	if f.count(openCmd) != 0 {
		t.Fatal("ya había una tableta conectada: no se debe abrir la app")
	}
	if logs.count("pide permiso") != 1 {
		t.Fatalf("el aviso de permiso se repitió: %d", logs.count("pide permiso"))
	}
}

// Otro programa reinicia adb (Android Studio, scrcpy...): las redirecciones
// se pierden y se vuelven a poner solas, sin avisos falsos ni abrir otra vez.
func TestADBRecoversWhenAdbRestarts(t *testing.T) {
	fastOpen(t)
	f := newFakeADB(t)
	logs := &logRec{}
	runADB(t, &ADB{Port: 47800, Logf: logs.logf, OpenApp: true, Busy: func() bool { return false }, ServerAddr: f.addr,
		StartServer: func(context.Context) error { return nil }})
	time.Sleep(50 * time.Millisecond)
	f.setDevices(tabletLine)
	f.waitCount(t, openCmd, 1, time.Second)
	f.restart()
	f.waitCount(t, reverseCmd, 2, 3*time.Second)
	time.Sleep(openDelay + 150*time.Millisecond)
	if n := f.count(openCmd); n != 1 {
		t.Fatalf("la app se abrió %d veces", n)
	}
	if logs.count("se desconectó") != 0 {
		t.Fatalf("aviso falso de cable desconectado:\n%s", logs.dump())
	}
}

func TestADBStartsTheServerWhenMissing(t *testing.T) {
	fastOpen(t)
	// Una dirección libre: todavía no hay servidor de adb.
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	addr := ln.Addr().String()
	ln.Close()
	f := &fakeADB{t: t, trackers: map[net.Conn]bool{}, conns: map[net.Conn]bool{}, devices: tabletLine, shellOut: "Starting: Intent\n"}
	var starts atomic.Int32
	logs := &logRec{}
	t.Cleanup(f.stop)
	runADB(t, &ADB{Port: 47800, Logf: logs.logf, ServerAddr: addr, StartServer: func(context.Context) error {
		if starts.Add(1) == 1 {
			return f.listen(addr)
		}
		return nil
	}})
	f.waitCount(t, reverseCmd, 1, 3*time.Second)
	if starts.Load() != 1 {
		t.Fatalf("adb se arrancó %d veces", starts.Load())
	}
	logs.wait(t, "En la app toca la PC marcada «USB»", time.Second) // sin abrir la app
}

func TestADBWorksWithAnOldAdb(t *testing.T) {
	f := newFakeADB(t)
	f.noLong = true
	f.devices = "R52T30ABCDE\tdevice\n"
	logs := &logRec{}
	runADB(t, &ADB{Port: 47800, Logf: logs.logf, ServerAddr: f.addr})
	f.waitCount(t, reverseCmd, 1, 2*time.Second)
	logs.wait(t, "R52T30ABCDE listo por cable", time.Second)
}

func TestADBReportsMissingAppAndReverseErrors(t *testing.T) {
	fastOpen(t)
	f := newFakeADB(t)
	f.shellOut = "Starting: Intent { cmp=com.doppel.tableta/.ui.MainActivity }\nError type 3\n" +
		"Error: Activity class {com.doppel.tableta/com.doppel.tableta.ui.MainActivity} does not exist.\n"
	// Abrir Google Play en la tableta funciona (como en una tableta con Play Store).
	playOpened := "Starting: Intent { act=android.intent.action.VIEW dat=market://details/... flg=0x10000000 }\n"
	f.shellBy = map[string]string{"am start -a android.intent.action.VIEW": playOpened}
	logs := &logRec{}
	runADB(t, &ADB{Port: 47800, Logf: logs.logf, OpenApp: true, ServerAddr: f.addr})
	time.Sleep(50 * time.Millisecond)
	f.setDevices(tabletLine)
	logs.wait(t, "SM X710 no tiene la app Doppel. Se abrió Google Play en la tableta", time.Second)
	if n := f.count("R52T30ABCDE|shell:am start -a android.intent.action.VIEW -f 0x10000000 -d 'market://details?id=com.doppel.tableta'"); n != 1 {
		t.Errorf("la página de Doppel en Google Play se abrió %d veces", n)
	}

	// Sin Play Store: se da la dirección de la página.
	n := newFakeADB(t)
	n.shellOut = f.shellOut
	n.shellBy = map[string]string{"am start -a android.intent.action.VIEW": "Error: Activity not started, unable to resolve Intent\n"}
	logs4 := &logRec{}
	runADB(t, &ADB{Port: 47800, Logf: logs4.logf, OpenApp: true, ServerAddr: n.addr})
	time.Sleep(50 * time.Millisecond)
	n.setDevices(tabletLine)
	logs4.wait(t, "SM X710 no tiene la app Doppel. Instálala desde Google Play: "+PlayURL, time.Second)

	// Con la app vieja («Dopler»), se dice cuál instalar.
	o := newFakeADB(t)
	o.shellOut = f.shellOut
	o.shellBy = map[string]string{
		"pm path com.dopler.tableta":             "package:/data/app/~~x1/com.dopler.tableta-2/base.apk\n",
		"am start -a android.intent.action.VIEW": playOpened,
	}
	logs3 := &logRec{}
	runADB(t, &ADB{Port: 47800, Logf: logs3.logf, OpenApp: true, ServerAddr: o.addr})
	time.Sleep(50 * time.Millisecond)
	o.setDevices(tabletLine)
	logs3.wait(t, "SM X710 tiene la app vieja «Dopler». Se abrió Google Play en la tableta para instalar Doppel", time.Second)

	g := newFakeADB(t)
	g.revFail = "cannot bind listener: Address already in use"
	g.devices = tabletLine
	logs2 := &logRec{}
	runADB(t, &ADB{Port: 47800, Logf: logs2.logf, ServerAddr: g.addr})
	logs2.wait(t, "no se pudo preparar SM X710: cannot bind listener", time.Second)
}

// Contra el adb de verdad (si DOPPEL_REAL_ADB apunta a uno): el saludo, la
// lista que avisa y el error de una tableta que no existe.
// TestRealADBProtocol usa el adb de verdad (DOPPEL_REAL_ADB = ruta de adb, o
// «descargar» para bajarlo como la primera vez). Inicia su servidor en un
// puerto aparte, como Doppel cuando adb no está corriendo, y habla con él.
func TestRealADBProtocol(t *testing.T) {
	path := os.Getenv("DOPPEL_REAL_ADB")
	if path == "" {
		t.Skip("DOPPEL_REAL_ADB no está definido")
	}
	ctx := context.Background()
	if path == "descargar" {
		var err error
		if path, err = InstallADB(ctx, filepath.Join(t.TempDir(), "platform-tools"), t.Logf); err != nil {
			t.Fatal(err)
		}
	}
	if os.Getenv("ANDROID_ADB_SERVER_PORT") == "" {
		t.Setenv("ANDROID_ADB_SERVER_PORT", "5199")
	}
	a := &ADB{Path: path, Port: 47800, Logf: t.Logf}
	t.Cleanup(func() {
		out, err := a.run(context.Background(), "kill-server")
		t.Logf("adb kill-server: %v %s", err, strings.TrimSpace(out))
		time.Sleep(500 * time.Millisecond) // que suelte sus archivos antes de borrarlos
	})
	start := time.Now()
	if err := a.startServer(ctx); err != nil {
		t.Fatal(err)
	}
	t.Logf("adb start-server tardó %v", time.Since(start).Round(time.Millisecond))
	c, r, err := a.openTrack(ctx)
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	_ = c.SetDeadline(time.Now().Add(5 * time.Second))
	list, err := adbString(r)
	if err != nil {
		t.Fatal(err)
	}
	t.Logf("tabletas: %q", list)
	err = a.reverse(ctx, "no-existe-123")
	var f *adbFail
	if !errors.As(err, &f) || !strings.Contains(f.msg, "no-existe-123") {
		t.Fatalf("esperaba FAIL de adb, llegó %v", err)
	}
}

// En segundo plano: la tableta que ya estaba conectada al empezar no abre la
// app (por ejemplo, al cerrar la ventana de Doppel); una que se conecta
// después, sí. Los avisos de permiso también llegan a OnAttention.
func TestADBOpenOnlyNew(t *testing.T) {
	fastOpen(t)
	old := startedWindow
	startedWindow = 300 * time.Millisecond
	t.Cleanup(func() { startedWindow = old })

	f := newFakeADB(t)
	f.setDevices(tabletLine)
	logs := &logRec{}
	var mu sync.Mutex
	var attention []string
	runADB(t, &ADB{Port: 47800, Logf: logs.logf, OpenApp: true, OpenOnlyNew: true, Busy: func() bool { return false }, ServerAddr: f.addr,
		OnAttention: func(s string) { mu.Lock(); attention = append(attention, s); mu.Unlock() }})
	f.waitCount(t, reverseCmd, 1, time.Second)
	logs.wait(t, "SM X710 listo por cable", time.Second)
	time.Sleep(openDelay + 150*time.Millisecond)
	if f.count(openCmd) != 0 {
		t.Fatal("se abrió la app en la tableta que ya estaba conectada")
	}

	time.Sleep(startedWindow)
	f.setDevices("")
	logs.wait(t, "se desconectó el cable de SM X710", time.Second)
	f.setDevices("R52T30ABCDE    unauthorized usb:1-1 transport_id:3\n")
	logs.wait(t, "pide permiso", time.Second)
	f.setDevices(tabletLine)
	f.waitCount(t, openCmd, 1, time.Second)

	mu.Lock()
	defer mu.Unlock()
	if len(attention) != 1 || !strings.HasPrefix(attention[0], "R52T30ABCDE pide permiso") {
		t.Fatalf("avisos: %q", attention)
	}
}
