// Doppel: servidor para PC. Recibe el lápiz y el táctil de la tableta y los
// inyecta en el sistema como una tableta de dibujo real.
package main

import (
	"bytes"
	"context"
	"errors"
	"flag"
	"fmt"
	"net"
	"os"
	"os/signal"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"

	"doppel/internal/autostart"
	"doppel/internal/config"
	"doppel/internal/inject"
	"doppel/internal/instance"
	"doppel/internal/protocol"
	"doppel/internal/screen"
	"doppel/internal/server"
	"doppel/internal/usb"
	"doppel/internal/usbdriver"
)

const appVersion = "1.4.0"

func main() {
	os.Exit(run(os.Args[1:]))
}

// hiddenFlags no aparecen en la ayuda.
var hiddenFlags = map[string]bool{"esperar": true}

// quitReason dice por qué se cierra Doppel.
type quitReason int

const (
	quitWindowClosed quitReason = iota // se cerró la ventana (o Ctrl+C)
	quitFull                           // cerrar del todo
)

func run(args []string) int {
	// Doppel ejecutándose a sí mismo como administrador para el controlador.
	if len(args) > 0 && args[0] == usbdriver.AdminFlag {
		return usbdriver.AdminMain(args[1:])
	}
	fs := flag.NewFlagSet("doppel", flag.ContinueOnError)
	var flagOut bytes.Buffer
	fs.SetOutput(&flagOut) // se escribe cuando ya hay ventana
	port := fs.Int("puerto", protocol.DefaultPort, "puerto TCP/UDP de la sesión")
	name := fs.String("nombre", "", "nombre con el que la tableta ve a esta PC (por defecto, el del equipo)")
	simulate := fs.Bool("simular", false, "no mover nada en la PC: solo mostrar lo que llega (para probar)")
	noUDP := fs.Bool("sin-udp", false, "enviar todo por TCP (si la red bloquea UDP)")
	noADB := fs.Bool("sin-adb", false, "no preparar la conexión por cable USB")
	noOpen := fs.Bool("sin-abrir-app", false, "no abrir la app en la tableta al conectar el cable USB")
	forget := fs.Bool("olvidar", false, "borrar las tabletas emparejadas y salir")
	installADB := fs.Bool("instalar-adb", false, "descargar las herramientas USB oficiales de Google (adb) y salir")
	installDriver := fs.Bool("instalar-controlador", false, "Windows: instalar el controlador USB de Doppel; Linux: la regla USB (y salir)")
	removeDriver := fs.Bool("quitar-controlador", false, "quitar el controlador USB (o la regla USB) de Doppel y salir")
	autoOn := fs.Bool("inicio-automatico", false, "abrir Doppel en segundo plano al iniciar sesión (y salir)")
	autoOff := fs.Bool("sin-inicio-automatico", false, "no abrir Doppel al iniciar sesión (y salir)")
	background := fs.Bool("segundo-plano", false, "sin ventana: esperar a la tableta en segundo plano (así se abre al iniciar sesión)")
	wait := fs.Bool("esperar", false, "esperar a que se cierre el otro Doppel abierto")
	cursor := fs.String("cursor", "normal", "Windows: cursor del lápiz (normal, indirecto o ninguno)")
	screenSize := fs.String("pantalla", "", "Linux sin xrandr: tamaño del escritorio, p. ej. 2560x1440")
	noMirror := fs.Bool("sin-pantalla", false, "no mostrar la pantalla de esta PC en la tableta")
	cfgPath := fs.String("config", config.DefaultPath(), "archivo de configuración")
	showVersion := fs.Bool("version", false, "mostrar la versión y salir")
	fs.Usage = func() {
		out := fs.Output()
		fmt.Fprintf(out, "Doppel %s — usa tu tableta como tableta de dibujo para esta PC.\n\nOpciones:\n", appVersion)
		fs.VisitAll(func(f *flag.Flag) {
			if hiddenFlags[f.Name] {
				return
			}
			typ, usage := flag.UnquoteUsage(f)
			if typ != "" {
				typ = " " + typ
			}
			fmt.Fprintf(out, "  -%s%s\n    \t%s\n", f.Name, typ, usage)
		})
	}
	parseErr := fs.Parse(args)

	// Qué ventana de texto hace falta.
	kind := consoleWindow
	switch {
	case *background && parseErr == nil:
		kind = consoleNone
	case parseErr != nil || *showVersion || *forget || *installADB || *installDriver || *removeDriver || *autoOn || *autoOff:
		kind = consoleParent
	}
	// Si ya hay una ventana de Doppel, se muestra esa (sin abrir otra).
	if kind == consoleWindow && instance.ShowExisting(filepath.Dir(*cfgPath)) {
		return 0
	}
	ownConsole := setupConsole(kind)
	watchConsoleEvents()
	pause := func() {
		if ownConsole {
			pauseConsole()
		}
	}
	if flagOut.Len() > 0 {
		os.Stderr.Write(flagOut.Bytes())
	}
	if parseErr != nil {
		pause()
		if errors.Is(parseErr, flag.ErrHelp) {
			return 0
		}
		return 2
	}

	prepareConsole()
	con := &console{tty: isTerminal(os.Stdout), out: os.Stdout}
	if *background {
		con.out, con.tty = nil, false
	}
	fail := func(format string, args ...any) int {
		con.Printf("\nERROR: "+format+"\n", args...)
		pause()
		return 1
	}

	if *showVersion {
		fmt.Println("Doppel", appVersion, runtime.GOOS+"/"+runtime.GOARCH)
		pause()
		return 0
	}
	exe, _ := os.Executable()
	if p, err := filepath.EvalSymlinks(exe); err == nil {
		exe = p
	}
	defaultConfig := filepath.Clean(*cfgPath) == filepath.Clean(config.DefaultPath())
	h := &helper{con: con, exe: exe, realCopy: exe != "" && !temporaryCopy(exe)}
	// realInstall: la copia de siempre (puede abrirse sola al iniciar sesión).
	realInstall := defaultConfig && h.realCopy

	// Opciones que hacen algo y terminan.
	switch {
	case *installDriver, *removeDriver:
		ok := false
		if *installDriver {
			ok = h.installDriver(true)
		} else {
			ok = h.uninstallDriver(true)
		}
		pause()
		if !ok {
			return 1
		}
		return 0
	case *autoOn, *autoOff:
		ok := h.setAutoStart(*autoOn)
		pause()
		if !ok {
			return 1
		}
		return 0
	}

	cfg, err := config.Load(*cfgPath)
	if err != nil {
		return fail("no se pudo leer la configuración (%s): %v", *cfgPath, err)
	}
	if *forget {
		if err := cfg.Forget(); err != nil {
			return fail("%v", err)
		}
		fmt.Println("Listo: se olvidaron todas las tabletas. La próxima conexión pedirá PIN.")
		pause()
		return 0
	}
	if *installADB {
		p, err := server.InstallADB(context.Background(), server.LocalADBDir(cfg.Path()), con.Logf)
		if err != nil {
			return fail("no se pudo instalar adb: %v", err)
		}
		fmt.Println("adb instalado en", p)
		pause()
		return 0
	}
	if *screenSize != "" {
		w, h, ok := parseSize(*screenSize)
		if !ok {
			return fail("--pantalla debe ser como 1920x1080")
		}
		inject.LinuxScreenOverride = &inject.Monitor{W: w, H: h, Primary: true, Name: "Escritorio"}
	}
	inject.PenFeedback = *cursor

	// Registro (en segundo plano es lo único que queda de lo que pasa).
	dir := filepath.Dir(cfg.Path())
	logFile, logPath := openLog(dir)
	if logFile != nil {
		defer logFile.Close()
		con.log = logFile
		redirectCrashes(logFile, kind)
	}

	// Desde aquí, cerrar la ventana (o Ctrl+C) se atiende al terminar de
	// arrancar: sin esto, si llega antes, Windows cierra Doppel de golpe.
	sig := make(chan os.Signal, 1)
	signal.Notify(sig, exitSignals()...)

	// Doppel se llamaba «Dopler»: si sigue abierto, se cierra (ver oldname.go).
	if defaultConfig {
		takeOverFromOld(con, cfg, realInstall)
	}

	// Un solo Doppel abierto: la ventana toma el lugar del de segundo plano.
	mode := instance.Window
	if *background {
		mode = instance.Background
		ignoreHangup()
	}
	if mode == instance.Window && con.out != nil {
		fmt.Fprintln(con.out, "Abriendo Doppel...")
	}
	lockOpts := instance.Options{Dir: dir, Mode: mode, TakeOver: mode == instance.Window}
	if *wait {
		lockOpts.Wait = 30 * time.Second
	}
	lock, err := instance.Acquire(lockOpts)
	if err != nil {
		var re *instance.RunningError
		switch {
		case errors.As(err, &re) && mode == instance.Background:
			con.Logf("Doppel ya está abierto (%s): este no hace falta.", re.Other.Mode)
			return 0
		case errors.As(err, &re) && re.Shown:
			return 0 // se mostró la ventana que ya estaba abierta
		case errors.As(err, &re):
			con.Printf("\nDoppel ya está abierto en otra ventana (proceso %d): usa esa, o ciérrala y vuelve a abrir Doppel.\n", re.Other.PID)
			pause()
			return 0
		}
		return fail("%v", err)
	}
	defer lock.Release()
	if *background && isTerminal(os.Stdout) {
		fmt.Printf("Doppel sigue en segundo plano. Registro: %s\n", logPath)
	}
	con.Logf("Doppel %s (%s/%s) abierto %s.", appVersion, runtime.GOOS, runtime.GOARCH, map[instance.Mode]string{instance.Window: "en ventana", instance.Background: "en segundo plano"}[mode])

	serverName := *name
	if serverName == "" {
		serverName = cfg.Name
	}
	if serverName == "" {
		serverName, _ = os.Hostname()
	}
	if serverName == "" {
		serverName = "Mi PC"
	}

	// Cómo se cierra: la ventana, Ctrl+C, el icono, otro Doppel o Windows.
	quitCh := make(chan quitReason, 4)
	requestQuit := func(r quitReason) {
		select {
		case quitCh <- r:
		default:
		}
	}
	cleaned := make(chan struct{})
	var bgm *bg
	if *background {
		bgm = newBackground(con, h, logPath, func() {
			requestQuit(quitFull)
			// Si Windows está cerrando la sesión, espera a que Doppel suelte todo.
			select {
			case <-cleaned:
			case <-time.After(4 * time.Second):
			}
		})
		defer bgm.close()
	}

	factory := inject.NewNative
	var mirror screen.Opener
	if screen.Supported() {
		mirror = screen.Open
	}
	if *simulate {
		// La tableta ve una pantalla de prueba donde se dibuja lo que hace el lápiz.
		sim := inject.NewSim(os.Stdout)
		desk := &screen.SimDesktop{}
		sim.OnPen = func(ev inject.PenEvent) {
			if ev.Kind == inject.PenDown || ev.Kind == inject.PenMove {
				desk.Draw(int(ev.X), int(ev.Y))
			}
		}
		factory = func() (inject.Platform, error) { return sim, nil }
		mirror = desk.Open
	}
	if *noMirror {
		mirror = nil
	}
	eng := inject.NewEngine(factory)
	eng.OnError = func(err error) { con.Logf("Aviso de entrada: %v", err) }
	if err := eng.Start(); err != nil {
		if bgm != nil {
			bgm.notify("Doppel no pudo abrirse", err.Error(), bgm.openWindow)
		}
		return fail("no se pudo preparar la entrada de esta PC:\n  %v\n\nPuedes probar la conexión sin mover nada con: doppel --simular", err)
	}
	defer eng.Stop()

	srv := server.New(server.Options{
		Port: *port, Name: serverName, AppVersion: appVersion, DisableUDP: *noUDP,
		Config: cfg, Engine: eng, Logf: con.Logf, Screen: mirror,
		OnPIN: func(pin, dev string) {
			con.Printf("\a\n  >>> «%s» quiere conectarse. Escribe este PIN en la tableta:  %s %s\n\n", dev, pin[:3], pin[3:])
			if bgm != nil {
				bgm.showPIN(dev, pin)
			} else {
				callAttention()
			}
		},
		OnConnected: func(si server.SessionInfo) {
			via := "Wi-Fi/red"
			switch {
			case si.Local:
				via = "cable USB"
			case si.UDP:
				via = "Wi-Fi/red (UDP)"
			}
			pen := "sin lápiz detectado todavía"
			if si.Stylus {
				pen = "lápiz detectado"
			}
			con.Logf("Conectada «%s» por %s · pantalla de %.0f Hz · %s", si.Device, via, si.RefreshHz, pen)
			if bgm != nil {
				bgm.clearPIN("")
				bgm.setStatus(fmt.Sprintf("«%s» conectada por %s", si.Device, via))
				bgm.notify("Tableta conectada", fmt.Sprintf("«%s» por %s: lista para dibujar.", si.Device, via), nil)
			}
		},
		OnDisconnected: func(si server.SessionInfo, reason string) {
			con.SetStatus("")
			con.Logf("Desconectada «%s»: %s", si.Device, reason)
			if bgm != nil {
				bgm.setStatus("Esperando a la tableta")
			}
		},
	})
	if err := srv.Start(protocol.DiscoveryPort); err != nil {
		if bgm != nil {
			bgm.notify("Doppel no pudo abrirse", err.Error(), bgm.openLog)
		}
		return fail("%v", err)
	}
	defer srv.Close()

	printBanner(con, eng, serverName, srv.Port(), *simulate, mirror != nil, *noMirror)

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	var adbWG sync.WaitGroup
	if !*noADB {
		dir := server.LocalADBDir(cfg.Path())
		runADB := func(p string) {
			a := &server.ADB{
				Path: p, Port: srv.Port(), Logf: con.Logf, OpenApp: !*noOpen, OpenOnlyNew: *background,
				Busy: func() bool { _, ok := srv.Current(); return ok },
			}
			if bgm != nil {
				a.OnAttention = func(text string) { bgm.notify("Doppel: tableta por cable", text, bgm.openWindow) }
			}
			a.Run(ctx)
		}
		plug := "Conecta la tableta con «Depuración USB» activada"
		if !*noOpen {
			plug += ": se abre Doppel en ella y se conecta sola"
		}
		adbWG.Add(1)
		if p := server.FindADB(dir); p != "" {
			con.Printf("  • Cable USB (el de menos retraso): listo. %s.\n", plug)
			go func() { defer adbWG.Done(); runADB(p) }()
		} else {
			// Sin adb no funciona el cable: se descarga solo, una vez, de Google.
			con.Printf("  • Cable USB: descargando las herramientas USB de Google (adb, 7 MB, solo esta vez)...\n")
			go func() {
				defer adbWG.Done()
				p, err := server.InstallADB(ctx, dir, func(string, ...any) {})
				if err != nil {
					if ctx.Err() == nil {
						con.Logf("USB: no se pudo descargar adb (%v). Revisa el internet de esta PC y vuelve a abrir Doppel; mientras, usa Wi-Fi.", err)
					}
					return
				}
				con.Logf("USB: herramientas listas. %s.", plug)
				runADB(p)
			}()
		}
		con.Printf("           Si por cable no aparece «USB: … listo»: usa un cable de datos (no solo de carga), activa\n" +
			"           la depuración USB y toca «Permitir» en la tableta (en Samsung, apaga «Bloqueador automático»).\n")
		if st := usbdriver.Check(); st.Supported {
			switch {
			case st.Installed && st.Old && runtime.GOOS == "windows":
				con.Printf("           Controlador USB: el de Dopler (el nombre anterior), que funciona igual. U + Enter lo\n" +
					"           cambia por el de Doppel.\n")
			case st.Installed && st.Old:
				con.Printf("           Regla USB: la de Dopler (el nombre anterior), que funciona igual. U + Enter la cambia\n" +
					"           por la de Doppel.\n")
			case st.Installed:
				con.Printf("           Controlador USB de Doppel: instalado.\n")
			default:
				con.Printf("           Si la PC no reconoce la tableta, Doppel te avisa: con U + Enter instala su controlador USB.\n")
			}
		}
		// Detección directa en el sistema: avisa de lo que adb no puede ver.
		if !*simulate {
			w := &usb.Watcher{Settle: 6 * time.Second, Notice: func(d usb.Device, n usb.Notice) {
				usbMessage(con, d, n)
				if bgm != nil {
					bgm.usbNotice(d, n)
				}
			}}
			adbWG.Add(1)
			go func() { defer adbWG.Done(); w.Run(ctx) }()
		}
	}
	var fw *firewallFix
	if runtime.GOOS == "windows" {
		fw = &firewallFix{con: con}
		if !*background {
			con.Printf("  • Si la tableta no encuentra esta PC por Wi-Fi, escribe F y pulsa Enter (permiso en el firewall).\n")
		}
	}

	// Inicio automático: la primera vez se activa solo (así la PC reconoce la
	// tableta en cuanto se conecta, sin abrir nada); después se respeta lo que
	// se haya elegido.
	if !*background && realInstall {
		autoStartFirstRun(con, cfg, h)
	}
	if !*background {
		st := autostart.Get()
		switch {
		case st.Enabled:
			con.Printf("  • Inicio automático: activado. Al cerrar esta ventana, Doppel sigue %s y se abre solo\n"+
				"           %s (A + Enter lo quita; S + Enter cierra Doppel del todo).\n", whereItWaits(), startsWithSession())
		case st.Supported && !h.realCopy:
			con.Printf("  • Inicio automático: no disponible porque Doppel está en una carpeta temporal (¿abierto dentro\n" +
				"           de un ZIP?). Cópialo a otra carpeta para que la PC reconozca la tableta sin abrir nada.\n")
		case st.Supported:
			con.Printf("  • Inicio automático: apagado. A + Enter hace que Doppel se abra solo y reconozca la tableta al conectarla.\n")
		}
	}
	if !*background {
		con.Printf("\nEsperando a la tableta... (Ctrl+C para salir)\n\n")
	}

	if fw != nil && !*background {
		go fw.check(false)
	}
	if !*background && isTerminal(os.Stdin) {
		go readCommands(con, h, fw, func() { requestQuit(quitFull) })
	}
	go statusLoop(ctx, con, srv, eng)

	reason := quitFull
wait:
	for {
		select {
		case s := <-sig:
			if consoleGone(s) {
				con.Detach()
			}
			reason = quitFull
			if closedWindow(s) {
				reason = quitWindowClosed
			}
			break wait
		case ev := <-consoleClosing:
			// Windows: ya no se puede escribir en la ventana.
			con.Detach()
			reason = quitFull
			if closingWindow(ev) {
				reason = quitWindowClosed
			}
			break wait
		case r := <-quitCh:
			reason = r
			break wait
		case req := <-lock.Requests:
			if req == instance.Show {
				callAttention()
				continue
			}
			con.Logf("Se abrió la ventana de Doppel: este cede su lugar.")
			reason = quitFull
			break wait
		}
	}
	signal.Stop(sig)
	con.SetStatus("")
	// Al cerrar la ventana, Doppel vuelve a segundo plano si se abre solo al
	// iniciar sesión (primero, por si Windows cierra el programa enseguida).
	if reason == quitWindowClosed && !*background && realInstall {
		if st := autostart.Get(); st.Enabled && sameFile(st.Exe, exe) {
			if err := instance.Spawn(exe, autostart.BackgroundFlag, "--esperar"); err != nil {
				con.Logf("No se pudo dejar Doppel en segundo plano: %v", err)
			} else {
				con.Logf("Se cerró la ventana: Doppel sigue %s.", whereItWaits())
			}
		}
	}
	con.Printf("\nCerrando Doppel... (se suelta el lápiz y las teclas)\n")
	cancel()
	adbWG.Wait()
	srv.Close()
	eng.Stop()
	close(cleaned)
	return 0
}

// autoStartFirstRun activa el inicio automático la primera vez que se abre
// Doppel, y lo mantiene apuntando a esta copia.
func autoStartFirstRun(con *console, cfg *config.Config, h *helper) {
	st := autostart.Get()
	if !st.Supported {
		return
	}
	if !cfg.AutoStartChosen() {
		if !st.Enabled {
			if err := autostart.Enable(h.exe); err != nil {
				con.Logf("Inicio automático: no se pudo activar: %v", err)
				return
			}
			con.Printf("  • Listo: Doppel se abrirá solo %s para reconocer la tableta en cuanto la conectes.\n", startsWithSession())
		}
		if err := cfg.ChooseAutoStart(); err != nil {
			con.Logf("No se pudo guardar la configuración: %v", err)
		}
		return
	}
	// Si se abrió otra copia (por ejemplo, una versión nueva descargada en
	// otra carpeta), el inicio automático pasa a abrir esta.
	if st.Enabled && !sameFile(st.Exe, h.exe) {
		if err := autostart.Enable(h.exe); err == nil {
			con.Logf("Inicio automático: ahora abre esta copia de Doppel (%s).", h.exe)
		}
	}
}

// usbMessage explica en la ventana (y en el registro) qué le falta a una
// tableta conectada por cable.
func usbMessage(con *console, d usb.Device, n usb.Notice) {
	switch n {
	case usb.NeedsDriver:
		con.Logf("USB: Windows no tiene el controlador de la depuración USB de «%s», así que el cable no funciona todavía. Escribe U y pulsa Enter para instalar el controlador USB de Doppel (Windows pide permiso una vez).", d.Name())
	case usb.NeedsDebugging:
		con.Logf("USB: «%s» está conectada por cable, pero con la «Depuración USB» apagada. Actívala en la tableta: Ajustes → Opciones de desarrollador → Depuración USB (si no ves «Opciones de desarrollador»: Ajustes → Acerca de la tableta → Información de software → toca 7 veces «Número de compilación»).", d.Name())
	case usb.HasProblem:
		con.Logf("USB: Windows marca un problema (código %d) con la depuración USB de «%s». Desconecta y vuelve a conectar el cable; si sigue igual, escribe U para instalar el controlador USB de Doppel.", d.Problem, d.Name())
	case usb.NeedsAccess:
		// adb ya lo explica («no hay permiso… escribe U»).
	}
}

// temporaryCopy dice si el programa está en una carpeta temporal (abierto
// dentro de un ZIP, o compilado con «go run»): el inicio automático no
// funcionaría cuando esa carpeta se borre.
func temporaryCopy(exe string) bool {
	tmp := filepath.Clean(os.TempDir())
	low := strings.ToLower(filepath.Clean(exe))
	if strings.Contains(low, "go-build") {
		return true
	}
	return tmp != "" && strings.HasPrefix(low, strings.ToLower(tmp)+string(filepath.Separator))
}

// sameFile dice si dos rutas son el mismo programa.
func sameFile(a, b string) bool {
	if a == "" || b == "" {
		return false
	}
	sa, err1 := os.Stat(a)
	sb, err2 := os.Stat(b)
	if err1 == nil && err2 == nil {
		return os.SameFile(sa, sb)
	}
	return strings.EqualFold(filepath.Clean(a), filepath.Clean(b))
}

func parseSize(s string) (int, int, bool) {
	parts := strings.FieldsFunc(strings.ToLower(s), func(r rune) bool { return r == 'x' || r == '×' || r == '*' })
	if len(parts) != 2 {
		return 0, 0, false
	}
	w, e1 := strconv.Atoi(parts[0])
	h, e2 := strconv.Atoi(parts[1])
	return w, h, e1 == nil && e2 == nil && w > 0 && h > 0
}

func printBanner(con *console, eng *inject.Engine, name string, port int, simulate, mirror, mirrorOff bool) {
	con.Printf("\n  Doppel %s — tu tableta como tableta de dibujo\n", appVersion)
	con.Printf("  %s\n\n", strings.Repeat("─", 48))
	con.Printf("  Esta PC:   %s\n", name)
	con.Printf("  Entrada:   %s\n", eng.Name())
	if simulate {
		con.Printf("             (modo --simular: no se moverá nada, solo se muestra lo que llega)\n")
	}
	var mons []string
	for i, m := range eng.Monitors() {
		p := ""
		if m.Primary {
			p = ", principal"
		}
		mons = append(mons, fmt.Sprintf("[%d] %s %d×%d%s", i+1, m.Name, m.W, m.H, p))
	}
	con.Printf("  Pantallas: %s\n", strings.Join(mons, "  "))
	switch {
	case mirror && simulate:
		con.Printf("  En la tableta: una pantalla de prueba (lo que dibujes aparece en ella)\n\n")
	case mirror:
		con.Printf("  En la tableta: se ve la pantalla elegida, para dibujar viéndola ahí mismo\n\n")
	case mirrorOff:
		con.Printf("  En la tableta: sin imagen de la PC (opción --sin-pantalla)\n\n")
	default:
		con.Printf("  En la tableta: sin imagen de la PC (por ahora solo Windows puede enviarla)\n\n")
	}
	con.Printf("  Cómo conectar:\n")
	con.Printf("  • Wi-Fi: abre Doppel en la tableta (misma red); esta PC aparece sola.\n")
	if ips := localIPs(); len(ips) > 0 {
		con.Printf("           Si no aparece, escribe la IP: %s (puerto %d)\n", strings.Join(ips, ", "), port)
	}
}

func localIPs() []string {
	var out []string
	ifs, err := net.Interfaces()
	if err != nil {
		return nil
	}
	for _, it := range ifs {
		if it.Flags&net.FlagUp == 0 || it.Flags&net.FlagLoopback != 0 {
			continue
		}
		low := strings.ToLower(it.Name)
		if strings.Contains(low, "vethernet") || strings.Contains(low, "virtualbox") || strings.Contains(low, "vmware") ||
			strings.HasPrefix(low, "docker") || strings.HasPrefix(low, "br-") || strings.HasPrefix(low, "veth") {
			continue
		}
		addrs, _ := it.Addrs()
		for _, a := range addrs {
			ipn, ok := a.(*net.IPNet)
			if !ok || ipn.IP.To4() == nil || ipn.IP.IsLinkLocalUnicast() {
				continue
			}
			out = append(out, fmt.Sprintf("%s (%s)", ipn.IP, it.Name))
		}
	}
	return out
}

func statusLoop(ctx context.Context, con *console, srv *server.Server, eng *inject.Engine) {
	t := time.NewTicker(time.Second)
	defer t.Stop()
	var lastPen uint64
	var lastFrames, lastBytes int64
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
		}
		pen := eng.Stats.PenSamples.Load()
		rate := pen - lastPen
		lastPen = pen
		si, ok := srv.Current()
		if !ok {
			continue
		}
		rtt := float64(srv.RTTMicros.Load()) / 1000
		line := fmt.Sprintf("  Lápiz: %3d muestras/s · red: %.1f ms ida y vuelta", rate, rtt)
		if gaps := eng.Stats.PenGaps.Load(); gaps > 0 && si.UDP {
			line += fmt.Sprintf(" · %d muestras perdidas", gaps)
		}
		if frames, _, bytes, ok := srv.ScreenStats(); ok {
			if frames < lastFrames || bytes < lastBytes { // transmisión nueva
				lastFrames, lastBytes = 0, 0
			}
			line += fmt.Sprintf(" · pantalla: %d cuadros/s, %.1f MB/s", frames-lastFrames, float64(bytes-lastBytes)/1e6)
			lastFrames, lastBytes = frames, bytes
		} else {
			lastFrames, lastBytes = 0, 0
		}
		con.SetStatus(line)
	}
}
