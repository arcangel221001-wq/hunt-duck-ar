package server

import (
	"archive/zip"
	"bufio"
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"
)

// AppComponent es la pantalla de inicio de la app de la tableta; con el extra
// AppUSBExtra se conecta sola por el cable.
const (
	AppPackage   = "com.doppel.tableta"
	AppComponent = AppPackage + "/.ui.MainActivity"
	AppUSBExtra  = AppPackage + ".USB"
	// PlayURL es la página de la app en Google Play.
	PlayURL = "https://play.google.com/store/apps/details?id=" + AppPackage
	// OldAppPackage es la app con el nombre anterior de Doppel («Dopler»).
	OldAppPackage = "com.dopler.tableta"
)

// adbRefresh: cada cuánto se repite el reverse por si alguien lo quitó.
const adbRefresh = 10 * time.Second

// openDelay: espera antes de abrir la app, por si ya estaba abierta y se
// conectó sola (variable para las pruebas).
var openDelay = 1500 * time.Millisecond

// ADB mantiene "adb reverse" activo para cada tableta conectada por USB, de
// modo que la app de la tableta pueda conectarse a 127.0.0.1 por el cable.
//
// Habla directamente con el servidor de adb (127.0.0.1:5037): se entera en el
// momento en que se conecta una tableta (host:track-devices) y prepara el
// cable sin ejecutar adb cada vez, así que tampoco choca con otro programa que
// use otra versión de adb (Android Studio, scrcpy...).
type ADB struct {
	Path string // ejecutable de adb: solo para arrancar su servidor si no corre
	Port int
	Logf func(format string, args ...any)
	// OpenApp abre la app en la tableta en cuanto se conecta el cable.
	OpenApp bool
	// OpenOnlyNew: la app solo se abre en las tabletas que se conecten
	// después de empezar (en segundo plano, al iniciar sesión o al cerrar la
	// ventana, no se abre sola en la que ya estaba conectada).
	OpenOnlyNew bool
	// OnAttention recibe los avisos que necesitan que alguien haga algo en
	// la tableta (además de ir a Logf).
	OnAttention func(text string)
	// Busy dice si ya hay una tableta conectada (entonces no se abre la app).
	Busy func() bool

	// ServerAddr es el servidor de adb ("" = 127.0.0.1:5037, o el puerto de
	// ANDROID_ADB_SERVER_PORT).
	ServerAddr string
	// StartServer arranca el servidor de adb (nil = "adb start-server").
	StartServer func(ctx context.Context) error

	devs      map[string]*adbDev // por número de serie
	grace     time.Time          // hasta cuándo no se dan por desconectadas las que falten
	openAfter time.Time          // con OpenOnlyNew: las que aparecen antes ya estaban
	wg        sync.WaitGroup
}

// startedWindow: con OpenOnlyNew, las tabletas que adb ve en este tiempo
// desde que empieza Doppel cuentan como «ya conectadas».
var startedWindow = 6 * time.Second

// attention avisa de algo que hay que hacer en la tableta.
func (a *ADB) attention(format string, args ...any) {
	msg := fmt.Sprintf(format, args...)
	a.Logf("%s", msg)
	if a.OnAttention != nil {
		a.OnAttention(strings.TrimPrefix(msg, "USB: "))
	}
}

type adbDev struct {
	name      string
	state     string    // como lo reporta adb: device, unauthorized, offline...
	reversed  time.Time // último reverse correcto (cero: falta hacerlo)
	announced bool      // ya se avisó que está listo
	failed    bool      // ya se avisó que no se pudo preparar
}

// adbExe es el nombre del ejecutable en este sistema.
func adbExe() string {
	if runtime.GOOS == "windows" {
		return "adb.exe"
	}
	return "adb"
}

// LocalADBDir es donde --instalar-adb deja las herramientas.
func LocalADBDir(configPath string) string {
	return filepath.Join(filepath.Dir(configPath), "platform-tools")
}

// FindADB busca adb en el PATH, junto a doppel y en las rutas típicas del SDK.
func FindADB(extraDirs ...string) string {
	if p, err := exec.LookPath(adbExe()); err == nil {
		return p
	}
	var dirs []string
	dirs = append(dirs, extraDirs...)
	if exe, err := os.Executable(); err == nil {
		d := filepath.Dir(exe)
		dirs = append(dirs, d, filepath.Join(d, "platform-tools"))
	}
	home, _ := os.UserHomeDir()
	switch runtime.GOOS {
	case "windows":
		if la := os.Getenv("LOCALAPPDATA"); la != "" {
			dirs = append(dirs, filepath.Join(la, "Android", "Sdk", "platform-tools"))
		}
		dirs = append(dirs, `C:\platform-tools`, filepath.Join(home, "platform-tools"),
			filepath.Join(home, "Downloads", "platform-tools"), filepath.Join(home, "Descargas", "platform-tools"))
	case "darwin":
		dirs = append(dirs, filepath.Join(home, "Library", "Android", "sdk", "platform-tools"), "/opt/homebrew/bin", "/usr/local/bin")
	default:
		dirs = append(dirs, filepath.Join(home, "Android", "Sdk", "platform-tools"), filepath.Join(home, "platform-tools"))
	}
	for _, d := range dirs {
		p := filepath.Join(d, adbExe())
		if st, err := os.Stat(p); err == nil && !st.IsDir() {
			return p
		}
	}
	return ""
}

func (a *ADB) run(ctx context.Context, args ...string) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 15*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, a.Path, args...)
	hideWindow(cmd)
	// Si algún proceso que adb deja corriendo se queda con la salida, no
	// esperar por ella más de un momento tras el límite.
	cmd.WaitDelay = 2 * time.Second
	out, err := cmd.CombinedOutput()
	return string(out), err
}

// AdbDevice es una línea de "adb devices -l".
type AdbDevice struct {
	Serial, State, Model string
}

// ParseDevices interpreta la salida de "adb devices -l".
func ParseDevices(out string) []AdbDevice {
	var ds []AdbDevice
	sc := bufio.NewScanner(strings.NewReader(out))
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" || strings.HasPrefix(line, "List of devices") || strings.HasPrefix(line, "*") {
			continue
		}
		f := strings.Fields(line)
		if len(f) < 2 {
			continue
		}
		d := AdbDevice{Serial: f[0], State: f[1]}
		for _, kv := range f[2:] {
			if strings.HasPrefix(kv, "model:") {
				d.Model = strings.ReplaceAll(strings.TrimPrefix(kv, "model:"), "_", " ")
			}
		}
		ds = append(ds, d)
	}
	return ds
}

// Run vigila las tabletas conectadas por cable hasta que se cancele ctx; al
// terminar quita las redirecciones que puso.
func (a *ADB) Run(ctx context.Context) {
	a.devs = map[string]*adbDev{}
	a.openAfter = time.Now().Add(startedWindow)
	defer a.cleanup()
	fails := 0
	for ctx.Err() == nil {
		worked, err := a.track(ctx)
		if ctx.Err() != nil {
			return
		}
		if worked {
			fails = 0
		}
		switch {
		case errors.Is(err, errNoServer):
			// No está corriendo (la primera vez, o si otro programa lo cerró).
			if err := a.startServer(ctx); err != nil && fails == 0 && ctx.Err() == nil {
				a.Logf("USB: no se pudo iniciar adb (%v)", err)
			}
		case errors.Is(err, errNoTrack):
			if fails == 0 {
				a.Logf("USB: este adb es muy viejo y no avisa cuando se conecta una tableta; borra el adb viejo y vuelve a abrir Doppel (descarga uno nuevo).")
			}
		}
		// Si se cayó el servidor de adb, sus redirecciones se perdieron.
		a.lost()
		fails++
		wait := time.Duration(min(fails, 10)) * 300 * time.Millisecond
		if errors.Is(err, errNoTrack) {
			wait = 30 * time.Second
		}
		select {
		case <-ctx.Done():
			return
		case <-time.After(wait):
		}
	}
}

var (
	errNoServer = errors.New("el servidor de adb no está corriendo")
	errNoTrack  = errors.New("adb no avisa de las conexiones")
)

func (a *ADB) startServer(ctx context.Context) error {
	if a.StartServer != nil {
		return a.StartServer(ctx)
	}
	if a.Path == "" {
		return errors.New("no se encontró adb")
	}
	// La salida va a un archivo y no a una tubería: en Windows, el servidor
	// de adb que queda corriendo hereda lo que tenía abierto la orden, y si
	// fuera una tubería, «adb start-server» no terminaría nunca para Doppel.
	f, err := os.CreateTemp("", "doppel-adb-*.txt")
	if err != nil {
		return err
	}
	defer os.Remove(f.Name())
	defer f.Close()
	ctx, cancel := context.WithTimeout(ctx, 20*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, a.Path, "start-server")
	hideWindow(cmd)
	cmd.Stdout, cmd.Stderr = f, f
	if err := cmd.Run(); err != nil {
		var out []byte
		if _, serr := f.Seek(0, io.SeekStart); serr == nil {
			out, _ = io.ReadAll(io.LimitReader(f, 4096))
		}
		if msg := strings.TrimSpace(string(out)); msg != "" {
			return fmt.Errorf("%v: %s", err, msg)
		}
		return err
	}
	return nil
}

// track sigue la lista de tabletas hasta que se corte la conexión con adb.
// worked dice si llegó a recibir alguna lista.
func (a *ADB) track(ctx context.Context) (worked bool, err error) {
	c, r, err := a.openTrack(ctx)
	if err != nil {
		return false, err
	}
	defer c.Close()
	lists := make(chan string)
	errc := make(chan error, 1)
	go func() {
		for {
			s, err := adbString(r)
			if err != nil {
				errc <- err
				return
			}
			select {
			case lists <- s:
			case <-ctx.Done():
				return
			}
		}
	}()
	tick := time.NewTicker(adbRefresh / 2)
	defer tick.Stop()
	var cur []AdbDevice
	for {
		select {
		case <-ctx.Done():
			return worked, ctx.Err()
		case err := <-errc:
			return worked, err
		case s := <-lists:
			worked = true
			cur = ParseDevices(s)
			a.update(ctx, cur)
		case <-tick.C:
			if worked {
				a.update(ctx, cur)
			}
		}
	}
}

func (a *ADB) openTrack(ctx context.Context) (net.Conn, *bufio.Reader, error) {
	for _, req := range []string{"host:track-devices-l", "host:track-devices"} {
		c, err := a.dial(ctx)
		if err != nil {
			return nil, nil, err
		}
		_ = c.SetDeadline(time.Now().Add(5 * time.Second))
		r := bufio.NewReader(c)
		err = adbRequest(c, req)
		if err == nil {
			err = adbStatus(r)
		}
		if err == nil {
			_ = c.SetDeadline(time.Time{})
			return c, r, nil
		}
		c.Close()
		var f *adbFail
		if !errors.As(err, &f) {
			return nil, nil, err
		}
	}
	return nil, nil, errNoTrack
}

// update aplica una lista de adb: prepara las tabletas nuevas, repite el
// reverse de vez en cuando y explica las que no se pueden usar.
func (a *ADB) update(ctx context.Context, ds []AdbDevice) {
	now := time.Now()
	seen := map[string]bool{}
	for _, d := range ds {
		seen[d.Serial] = true
		dev := a.devs[d.Serial]
		if dev == nil {
			dev = &adbDev{name: d.Serial}
			a.devs[d.Serial] = dev
		}
		if d.Model != "" {
			dev.name = d.Model
		}
		prev := dev.state
		dev.state = d.State
		if d.State != "device" {
			dev.reversed = time.Time{}
			if d.State != prev {
				a.explain(dev)
			}
			continue
		}
		if !dev.reversed.IsZero() && now.Sub(dev.reversed) < adbRefresh {
			continue
		}
		if err := a.reverse(ctx, d.Serial); err != nil {
			if !dev.failed && ctx.Err() == nil {
				a.Logf("USB: no se pudo preparar %s: %v", dev.name, err)
			}
			dev.failed = true
			continue
		}
		dev.failed = false
		dev.reversed = now
		if dev.announced {
			continue
		}
		dev.announced = true
		if !a.OpenApp || (a.OpenOnlyNew && now.Before(a.openAfter)) {
			a.Logf("USB: %s listo por cable. En la app toca la PC marcada «USB».", dev.name)
			continue
		}
		a.Logf("USB: %s listo por cable.", dev.name)
		a.wg.Add(1)
		go func(serial, name string) {
			defer a.wg.Done()
			a.openApp(ctx, serial, name)
		}(d.Serial, dev.name)
	}
	if now.Before(a.grace) {
		return // adb acaba de volver y todavía no ve todas las tabletas
	}
	for serial, dev := range a.devs {
		if !seen[serial] {
			if dev.announced {
				a.Logf("USB: se desconectó el cable de %s", dev.name)
			}
			delete(a.devs, serial)
		}
	}
}

func (a *ADB) explain(dev *adbDev) {
	switch dev.state {
	case "unauthorized":
		a.attention("USB: %s pide permiso. En la tableta toca «Permitir» en «¿Permitir depuración USB?» (marca «Permitir siempre desde esta computadora»).", dev.name)
	case "offline":
		a.attention("USB: %s no responde. Desconecta y vuelve a conectar el cable (si sigue igual, apaga y prende la depuración USB).", dev.name)
	case "no": // «no permissions»
		a.attention("USB: no hay permiso para usar %s. Escribe U y pulsa Enter en la ventana de Doppel para instalar la regla USB (pide tu contraseña).", dev.name)
	}
}

// lost olvida las redirecciones (el servidor de adb se cerró y las perdió):
// se vuelven a poner en cuanto adb vuelva a ver cada tableta.
func (a *ADB) lost() {
	for _, dev := range a.devs {
		dev.reversed = time.Time{}
	}
	a.grace = time.Now().Add(3 * time.Second)
}

// openApp abre Doppel en la tableta para que se conecte sola por el cable,
// salvo que ya haya una tableta conectada (por ejemplo, la app ya estaba
// abierta y encontró la PC por su cuenta).
func (a *ADB) openApp(ctx context.Context, serial, name string) {
	select {
	case <-ctx.Done():
		return
	case <-time.After(openDelay):
	}
	if a.Busy != nil && a.Busy() {
		return
	}
	// NEW_TASK | CLEAR_TOP | SINGLE_TOP: si la app ya está abierta, vuelve a su
	// pantalla de inicio (que recibe el aviso) en vez de abrir otra encima.
	out, err := a.shell(ctx, serial, "am start -n "+AppComponent+" -f 0x34000000 --ez "+AppUSBExtra+" true")
	switch {
	case ctx.Err() != nil:
	case err != nil:
		a.Logf("USB: no se pudo abrir Doppel en %s (%v). Ábrela a mano.", name, err)
	case (strings.Contains(out, "does not exist") || strings.Contains(out, "Error type 3")) && a.hasOldApp(ctx, serial):
		if a.openPlay(ctx, serial) {
			a.attention("USB: %s tiene la app vieja «Dopler». Se abrió Google Play en la tableta para instalar Doppel (la app ahora se llama Doppel); después desinstala Dopler.", name)
		} else {
			a.attention("USB: %s tiene la app vieja «Dopler». Instala Doppel desde Google Play (%s) y después desinstala Dopler.", name, PlayURL)
		}
	case strings.Contains(out, "does not exist") || strings.Contains(out, "Error type 3"):
		if a.openPlay(ctx, serial) {
			a.attention("USB: %s no tiene la app Doppel. Se abrió Google Play en la tableta: instálala y se conecta sola por el cable.", name)
		} else {
			a.attention("USB: %s no tiene la app Doppel. Instálala desde Google Play: %s", name, PlayURL)
		}
	case strings.Contains(out, "Error"):
		a.Logf("USB: no se pudo abrir Doppel en %s: %s", name, firstLine(out))
	default:
		a.Logf("USB: se abrió Doppel en %s; se conecta sola por el cable.", name)
	}
}

// openPlay abre en la tableta la página de Doppel en Google Play; false si no
// se pudo (por ejemplo, una tableta sin Play Store).
func (a *ADB) openPlay(ctx context.Context, serial string) bool {
	out, err := a.shell(ctx, serial, "am start -a android.intent.action.VIEW -f 0x10000000 -d 'market://details?id="+AppPackage+"'")
	return err == nil && !strings.Contains(out, "Error")
}

// hasOldApp dice si la tableta tiene la app con el nombre anterior («Dopler»).
func (a *ADB) hasOldApp(ctx context.Context, serial string) bool {
	out, err := a.shell(ctx, serial, "pm path "+OldAppPackage)
	return err == nil && strings.HasPrefix(strings.TrimSpace(out), "package:")
}

func firstLine(s string) string {
	for _, l := range strings.Split(s, "\n") {
		if l = strings.TrimSpace(l); l != "" {
			return l
		}
	}
	return ""
}

func (a *ADB) cleanup() {
	a.wg.Wait()
	for serial, dev := range a.devs {
		if !dev.reversed.IsZero() {
			_ = a.unreverse(serial)
		}
	}
}

// --- Protocolo del servidor de adb -------------------------------------------
//
// Cada pedido es su largo en 4 cifras hexadecimales y el texto; adb responde
// OKAY, o FAIL con un texto del mismo formato.

func (a *ADB) addr() string {
	if a.ServerAddr != "" {
		return a.ServerAddr
	}
	port := 5037
	if p, err := strconv.Atoi(os.Getenv("ANDROID_ADB_SERVER_PORT")); err == nil && p > 0 && p < 65536 {
		port = p
	}
	return net.JoinHostPort("127.0.0.1", strconv.Itoa(port))
}

func (a *ADB) dial(ctx context.Context) (net.Conn, error) {
	d := net.Dialer{Timeout: 2 * time.Second}
	c, err := d.DialContext(ctx, "tcp", a.addr())
	if err != nil {
		return nil, fmt.Errorf("%w: %v", errNoServer, err)
	}
	return c, nil
}

type adbFail struct{ msg string }

func (e *adbFail) Error() string { return e.msg }

func adbRequest(w io.Writer, req string) error {
	_, err := fmt.Fprintf(w, "%04x%s", len(req), req)
	return err
}

func adbStatus(r *bufio.Reader) error {
	var st [4]byte
	if _, err := io.ReadFull(r, st[:]); err != nil {
		return err
	}
	switch string(st[:]) {
	case "OKAY":
		return nil
	case "FAIL":
		msg, err := adbString(r)
		if err != nil {
			msg = "adb respondió FAIL"
		}
		return &adbFail{msg}
	}
	return fmt.Errorf("respuesta inesperada de adb: %q", st[:])
}

func adbString(r *bufio.Reader) (string, error) {
	var hx [4]byte
	if _, err := io.ReadFull(r, hx[:]); err != nil {
		return "", err
	}
	n, err := strconv.ParseUint(string(hx[:]), 16, 16)
	if err != nil {
		return "", fmt.Errorf("largo inválido de adb: %q", hx[:])
	}
	b := make([]byte, n)
	if _, err := io.ReadFull(r, b); err != nil {
		return "", err
	}
	return string(b), nil
}

// deviceService abre un servicio de la tableta (como "shell:..." o
// "reverse:...") y devuelve la conexión justo después de que la tableta lo
// aceptó. done la cierra.
func (a *ADB) deviceService(ctx context.Context, serial, service string, timeout time.Duration) (r *bufio.Reader, done func(), err error) {
	c, err := a.dial(ctx)
	if err != nil {
		return nil, nil, err
	}
	stop := context.AfterFunc(ctx, func() { c.Close() })
	done = func() {
		stop()
		c.Close()
	}
	_ = c.SetDeadline(time.Now().Add(timeout))
	r = bufio.NewReader(c)
	err = adbRequest(c, "host:transport:"+serial)
	if err == nil {
		err = adbStatus(r)
	}
	if err == nil {
		err = adbRequest(c, service)
	}
	if err == nil {
		err = adbStatus(r)
	}
	if err != nil {
		done()
		return nil, nil, err
	}
	return r, done, nil
}

// reverse hace que 127.0.0.1:Port en la tableta llegue a este programa
// (lo mismo que "adb reverse tcp:Port tcp:Port").
func (a *ADB) reverse(ctx context.Context, serial string) error {
	spec := fmt.Sprintf("tcp:%d", a.Port)
	r, done, err := a.deviceService(ctx, serial, "reverse:forward:"+spec+";"+spec, 5*time.Second)
	if err != nil {
		return err
	}
	defer done()
	return adbStatus(r) // el resultado, de la tableta
}

func (a *ADB) unreverse(serial string) error {
	r, done, err := a.deviceService(context.Background(), serial, fmt.Sprintf("reverse:killforward:tcp:%d", a.Port), 2*time.Second)
	if err != nil {
		return err
	}
	defer done()
	return adbStatus(r)
}

// shell ejecuta un comando en la tableta y devuelve lo que escribió.
func (a *ADB) shell(ctx context.Context, serial, cmd string) (string, error) {
	r, done, err := a.deviceService(ctx, serial, "shell:"+cmd, 15*time.Second)
	if err != nil {
		return "", err
	}
	defer done()
	out, err := io.ReadAll(io.LimitReader(r, 64<<10))
	return string(out), err
}

// InstallADB descarga las Platform Tools oficiales de Google y extrae adb.
func InstallADB(ctx context.Context, dest string, logf func(string, ...any)) (string, error) {
	var url string
	switch runtime.GOOS {
	case "windows":
		url = "https://dl.google.com/android/repository/platform-tools-latest-windows.zip"
	case "darwin":
		url = "https://dl.google.com/android/repository/platform-tools-latest-darwin.zip"
	default:
		url = "https://dl.google.com/android/repository/platform-tools-latest-linux.zip"
	}
	logf("Descargando %s ...", url)
	ctx, cancel := context.WithTimeout(ctx, 5*time.Minute)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return "", err
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("descarga fallida: %s", resp.Status)
	}
	data, err := io.ReadAll(io.LimitReader(resp.Body, 200<<20))
	if err != nil {
		return "", err
	}
	zr, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		return "", err
	}
	if err := os.MkdirAll(dest, 0o755); err != nil {
		return "", err
	}
	wanted := map[string]bool{adbExe(): true, "AdbWinApi.dll": true, "AdbWinUsbApi.dll": true, "libwinpthread-1.dll": true}
	for _, f := range zr.File {
		base := filepath.Base(f.Name)
		if !wanted[base] || f.FileInfo().IsDir() {
			continue
		}
		rc, err := f.Open()
		if err != nil {
			return "", err
		}
		target := filepath.Join(dest, base)
		out, err := os.OpenFile(target, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o755)
		if err != nil {
			rc.Close()
			return "", err
		}
		_, err = io.Copy(out, io.LimitReader(rc, 100<<20))
		rc.Close()
		out.Close()
		if err != nil {
			return "", err
		}
	}
	p := filepath.Join(dest, adbExe())
	if _, err := os.Stat(p); err != nil {
		return "", fmt.Errorf("el paquete no traía %s", adbExe())
	}
	return p, nil
}
