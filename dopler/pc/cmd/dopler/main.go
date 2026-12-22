// Dopler: servidor para PC. Recibe el lápiz y el táctil de la tableta y los
// inyecta en el sistema como una tableta de dibujo real.
package main

import (
	"bufio"
	"context"
	"flag"
	"fmt"
	"net"
	"os"
	"os/signal"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"

	"dopler/internal/config"
	"dopler/internal/inject"
	"dopler/internal/protocol"
	"dopler/internal/screen"
	"dopler/internal/server"
)

const appVersion = "1.2.0"

// console escribe mensajes sin romper la línea de estado.
type console struct {
	mu     sync.Mutex
	status string
	tty    bool
}

func (c *console) clearStatus() {
	if c.tty && c.status != "" {
		fmt.Print("\r" + strings.Repeat(" ", len([]rune(c.status))) + "\r")
	}
}

func (c *console) Printf(format string, args ...any) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.clearStatus()
	fmt.Printf(format, args...)
	if c.tty && c.status != "" {
		fmt.Print(c.status)
	}
}

func (c *console) Logf(format string, args ...any) {
	c.Printf("[%s] %s\n", time.Now().Format("15:04:05"), fmt.Sprintf(format, args...))
}

func (c *console) SetStatus(s string) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if !c.tty {
		return
	}
	c.clearStatus()
	c.status = s
	fmt.Print(s)
}

func isTerminal(f *os.File) bool {
	st, err := f.Stat()
	return err == nil && st.Mode()&os.ModeCharDevice != 0
}

func main() {
	os.Exit(run())
}

func run() int {
	port := flag.Int("puerto", protocol.DefaultPort, "puerto TCP/UDP de la sesión")
	name := flag.String("nombre", "", "nombre con el que la tableta ve a esta PC (por defecto, el del equipo)")
	simulate := flag.Bool("simular", false, "no mover nada en la PC: solo mostrar lo que llega (para probar)")
	noUDP := flag.Bool("sin-udp", false, "enviar todo por TCP (si la red bloquea UDP)")
	noADB := flag.Bool("sin-adb", false, "no preparar la conexión por cable USB")
	noOpen := flag.Bool("sin-abrir-app", false, "no abrir la app en la tableta al conectar el cable USB")
	forget := flag.Bool("olvidar", false, "borrar las tabletas emparejadas y salir")
	installADB := flag.Bool("instalar-adb", false, "descargar las herramientas USB oficiales de Google (adb) y salir")
	cursor := flag.String("cursor", "normal", "Windows: cursor del lápiz (normal, indirecto o ninguno)")
	screenSize := flag.String("pantalla", "", "Linux sin xrandr: tamaño del escritorio, p. ej. 2560x1440")
	noMirror := flag.Bool("sin-pantalla", false, "no mostrar la pantalla de esta PC en la tableta")
	cfgPath := flag.String("config", config.DefaultPath(), "archivo de configuración")
	showVersion := flag.Bool("version", false, "mostrar la versión y salir")
	flag.Usage = func() {
		fmt.Fprintf(os.Stderr, "Dopler %s — usa tu tableta como tableta de dibujo para esta PC.\n\nOpciones:\n", appVersion)
		flag.PrintDefaults()
	}
	flag.Parse()

	prepareConsole()
	con := &console{tty: isTerminal(os.Stdout)}
	fail := func(format string, args ...any) int {
		con.Printf("\nERROR: "+format+"\n", args...)
		pauseOnWindows()
		return 1
	}

	if *showVersion {
		fmt.Println("Dopler", appVersion, runtime.GOOS+"/"+runtime.GOARCH)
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
		return 0
	}
	if *installADB {
		p, err := server.InstallADB(context.Background(), server.LocalADBDir(cfg.Path()), con.Logf)
		if err != nil {
			return fail("no se pudo instalar adb: %v", err)
		}
		fmt.Println("adb instalado en", p)
		pauseOnWindows()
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
		return fail("no se pudo preparar la entrada de esta PC:\n  %v\n\nPuedes probar la conexión sin mover nada con: dopler --simular", err)
	}
	defer eng.Stop()

	srv := server.New(server.Options{
		Port: *port, Name: serverName, AppVersion: appVersion, DisableUDP: *noUDP,
		Config: cfg, Engine: eng, Logf: con.Logf, Screen: mirror,
		OnPIN: func(pin, dev string) {
			con.Printf("\a\n  >>> «%s» quiere conectarse. Escribe este PIN en la tableta:  %s %s\n\n", dev, pin[:3], pin[3:])
			callAttention()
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
		},
		OnDisconnected: func(si server.SessionInfo, reason string) {
			con.SetStatus("")
			con.Logf("Desconectada «%s»: %s", si.Device, reason)
		},
	})
	if err := srv.Start(protocol.DiscoveryPort); err != nil {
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
				Path: p, Port: srv.Port(), Logf: con.Logf, OpenApp: !*noOpen,
				Busy: func() bool { _, ok := srv.Current(); return ok },
			}
			a.Run(ctx)
		}
		plug := "Conecta la tableta con «Depuración USB» activada"
		if !*noOpen {
			plug += ": se abre Dopler en ella y se conecta sola"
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
						con.Logf("USB: no se pudo descargar adb (%v). Revisa el internet de esta PC y vuelve a abrir Dopler; mientras, usa Wi-Fi.", err)
					}
					return
				}
				con.Logf("USB: herramientas listas. %s.", plug)
				runADB(p)
			}()
		}
		con.Printf("           Si por cable no aparece «USB: … listo»: usa un cable de datos (no solo de carga), activa\n" +
			"           la depuración USB y toca «Permitir» en la tableta (en Samsung, apaga «Bloqueador automático»;\n" +
			"           si Windows no la reconoce, instala el «controlador USB de Samsung para Android»).\n")
	}
	if runtime.GOOS == "windows" {
		con.Printf("  • Si la tableta no encuentra esta PC por Wi-Fi, escribe F y pulsa Enter (permiso en el firewall).\n")
	}
	con.Printf("\nEsperando a la tableta... (Ctrl+C para salir)\n\n")

	if runtime.GOOS == "windows" {
		fw := &firewallFix{con: con}
		go fw.check(false)
		if isTerminal(os.Stdin) {
			go readCommands(con, fw)
		}
	}
	go statusLoop(ctx, con, srv, eng)

	sig := make(chan os.Signal, 1)
	signal.Notify(sig, os.Interrupt, syscall.SIGTERM)
	<-sig
	con.SetStatus("")
	con.Printf("\nCerrando Dopler... (se suelta el lápiz y las teclas)\n")
	cancel()
	adbWG.Wait()
	return 0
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
	con.Printf("\n  Dopler %s — tu tableta como tableta de dibujo\n", appVersion)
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
	con.Printf("  • Wi-Fi: abre Dopler en la tableta (misma red); esta PC aparece sola.\n")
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

// pauseOnWindows mantiene abierta la ventana cuando se abrió con doble clic.
func pauseOnWindows() {
	if runtime.GOOS != "windows" {
		return
	}
	fmt.Print("\nPresiona Enter para cerrar...")
	_, _ = bufio.NewReader(os.Stdin).ReadString('\n')
}
