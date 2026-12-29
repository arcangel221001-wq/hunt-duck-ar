package firewall

import (
	"encoding/base64"
	"encoding/binary"
	"strconv"
	"strings"
	"testing"
	"unicode/utf16"
)

func b64(s string) string { return base64.StdEncoding.EncodeToString([]byte(s)) }

func netLine(adapter, name, category, connectivity string) string {
	return strings.Join([]string{"NET", b64(adapter), b64(name), category, connectivity}, "\t")
}

func fwLine(name, enabled, defaultInbound, allowInboundRules string) string {
	return strings.Join([]string{"FW", name, enabled, defaultInbound, allowInboundRules}, "\t")
}

func ruleLine(name, direction, action, enabled, profiles string) string {
	return strings.Join([]string{"RULE", b64(name), direction, action, enabled, profiles}, "\t")
}

// perfiles normales de Windows: firewall encendido y entradas bloqueadas sin regla.
var defaultProfiles = []string{
	fwLine("Domain", "True", "NotConfigured", "NotConfigured"),
	fwLine("Private", "True", "NotConfigured", "NotConfigured"),
	fwLine("Public", "True", "NotConfigured", "NotConfigured"),
}

func report(lines ...string) string {
	return strings.Join(lines, "\r\n") + "\r\nEND\r\n"
}

func parse(t *testing.T, lines ...string) Result {
	t.Helper()
	r, err := Parse(report(lines...))
	if err != nil {
		t.Fatal(err)
	}
	return r
}

func TestBlockedScenarios(t *testing.T) {
	wifiPublic := netLine("Wi-Fi", "Casa", "Public", "Internet")
	wifiPrivate := netLine("Wi-Fi", "Casa", "Private", "Internet")
	cases := []struct {
		name    string
		lines   []string
		blocked bool
		why     string
	}{
		{"red pública sin reglas", append([]string{wifiPublic}, defaultProfiles...), true, "no tiene permiso en las redes públicas"},
		{"permiso solo en privadas (el aviso por defecto)", append([]string{wifiPublic,
			ruleLine("doppel-windows-amd64.exe", "Inbound", "Allow", "True", "Private")}, defaultProfiles...), true, "públicas"},
		{"permiso en cualquier red", append([]string{wifiPublic,
			ruleLine(RuleName, "Inbound", "Allow", "True", "Any")}, defaultProfiles...), false, ""},
		{"bloqueo por tocar Cancelar gana al permiso", append([]string{wifiPublic,
			ruleLine("doppel-windows-amd64.exe", "Inbound", "Block", "True", "Public"),
			ruleLine(RuleName, "Inbound", "Allow", "True", "Any")}, defaultProfiles...), true, "Cancelar"},
		{"regla de bloqueo desactivada no cuenta", append([]string{wifiPublic,
			ruleLine("x", "Inbound", "Block", "False", "Public"),
			ruleLine(RuleName, "Inbound", "Allow", "True", "Any")}, defaultProfiles...), false, ""},
		{"regla de salida no cuenta", append([]string{wifiPublic,
			ruleLine("x", "Outbound", "Allow", "True", "Any")}, defaultProfiles...), true, "públicas"},
		{"red privada con permiso en privadas", append([]string{wifiPrivate,
			ruleLine("doppel-windows-amd64.exe", "Inbound", "Allow", "True", "Domain, Private")}, defaultProfiles...), false, ""},
		{"firewall apagado en redes públicas", []string{wifiPublic,
			fwLine("Private", "True", "NotConfigured", "NotConfigured"),
			fwLine("Public", "False", "NotConfigured", "NotConfigured")}, false, ""},
		{"entradas permitidas por defecto", []string{wifiPublic,
			fwLine("Public", "True", "Allow", "NotConfigured")}, false, ""},
		{"«bloquear todas las conexiones entrantes»", []string{wifiPublic,
			fwLine("Public", "True", "NotConfigured", "False"),
			ruleLine(RuleName, "Inbound", "Allow", "True", "Any")}, true, "todas las conexiones entrantes"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			r := parse(t, c.lines...)
			b := r.Blocked()
			if (len(b) > 0) != c.blocked {
				t.Fatalf("bloqueada=%v, se esperaba %v (%+v)", len(b) > 0, c.blocked, r.Networks)
			}
			if c.blocked && !strings.Contains(b[0].Why, c.why) {
				t.Fatalf("motivo %q no menciona %q", b[0].Why, c.why)
			}
		})
	}
}

func TestOnlyRealNetworksCount(t *testing.T) {
	// WSL y Hyper-V crean redes públicas sin internet: no son la de la tableta.
	r := parse(t, append([]string{
		netLine("vEthernet (WSL)", "Red no identificada", "Public", "NoTraffic"),
		netLine("Wi-Fi", "Casa", "Private", "Internet"),
		ruleLine("doppel", "Inbound", "Allow", "True", "Private"),
	}, defaultProfiles...)...)
	if b := r.Blocked(); len(b) != 0 {
		t.Fatalf("solo cuenta el Wi-Fi con internet: %+v", b)
	}

	// Sin internet (zona Wi-Fi de la PC): cuentan las redes con tráfico, menos las virtuales.
	r = parse(t, append([]string{
		netLine("vEthernet (Default Switch)", "Red no identificada", "Public", "LocalNetwork"),
		netLine("Conexión de área local* 10", "Zona", "Public", "LocalNetwork"),
		netLine("Ethernet", "", "Public", "Disconnected"),
	}, defaultProfiles...)...)
	b := r.Blocked()
	if len(b) != 1 || b[0].Adapter != "Conexión de área local* 10" {
		t.Fatalf("debía quedar solo la zona Wi-Fi: %+v", b)
	}
}

func TestNamesAndDoppelRule(t *testing.T) {
	r := parse(t, append([]string{
		netLine("Wi-Fi", "Café ñandú", "Public", "Internet"),
		ruleLine(RuleName, "Inbound", "Allow", "True", "Any"),
	}, defaultProfiles...)...)
	if got := r.Networks[0].Describe(); got != "«Café ñandú» (Wi-Fi, red pública)" {
		t.Fatalf("Describe = %q", got)
	}
	if !r.HasDoppelRule() || len(r.Blocked()) != 0 {
		t.Fatalf("la regla de Doppel debía contar: %+v", r)
	}
	if r := parse(t, ruleLine(RuleName, "Inbound", "Allow", "True", "Private")); r.HasDoppelRule() {
		t.Fatal("una regla solo para redes privadas no es la de Doppel")
	}
}

func TestIncompleteReport(t *testing.T) {
	if _, err := Parse(netLine("Wi-Fi", "Casa", "Public", "Internet")); err == nil {
		t.Fatal("un informe sin END debía fallar (PowerShell se cortó)")
	}
	if _, err := Parse(""); err == nil {
		t.Fatal("un informe vacío debía fallar")
	}
}

func TestQuoteAndEncode(t *testing.T) {
	if got := psQuote(`C:\Users\O'Neil\Descargas\doppel.exe`); got != `'C:\Users\O''Neil\Descargas\doppel.exe'` {
		t.Fatalf("psQuote = %s", got)
	}
	if got := psQuote("a\u2019b"); got != "'a\u2019\u2019b'" {
		t.Fatalf("psQuote con comilla tipográfica = %s", got)
	}
	script := checkScript(`C:\Users\José Ñ\Descargas\doppel-windows-amd64.exe`)
	if !strings.Contains(script, `$exe = 'C:\Users\José Ñ\Descargas\doppel-windows-amd64.exe'`) {
		t.Fatal("el script no lleva la ruta del programa")
	}
	raw, err := base64.StdEncoding.DecodeString(encodeCommand(script))
	if err != nil || len(raw)%2 != 0 {
		t.Fatalf("base64 inválido: %v", err)
	}
	u := make([]uint16, len(raw)/2)
	for i := range u {
		u[i] = binary.LittleEndian.Uint16(raw[2*i:])
	}
	if string(utf16.Decode(u)) != script {
		t.Fatal("encodeCommand no conserva el script")
	}
	for _, s := range []string{allowScript(`C:\x.exe`, ""), removeScript(`C:\x.exe`)} {
		if !strings.Contains(s, `$exe = 'C:\x.exe'`) {
			t.Fatalf("script sin la ruta:\n%s", s)
		}
	}
	allow := allowScript(`C:\x.exe`, `C:\Users\O'Neil\AppData\Local\Temp\doppel-1.txt`)
	if !strings.Contains(allow, "-RemoteAddress LocalSubnet") {
		t.Fatal("la regla debe limitarse a la subred local")
	}
	if !strings.Contains(allow, `Get-NetFirewallRule -DisplayName 'Dopler (tableta de dibujo)' -ErrorAction SilentlyContinue | Remove-NetFirewallRule`) {
		t.Fatal("el script debe quitar la regla de Dopler, el nombre anterior")
	}
	if !strings.Contains(allow, `$errFile = 'C:\Users\O''Neil\AppData\Local\Temp\doppel-1.txt'`) {
		t.Fatal("el script debe dejar el error en el archivo indicado")
	}
}

func TestOtherFirewalls(t *testing.T) {
	avfw := func(name string, state int) string {
		return strings.Join([]string{"AVFW", b64(name), strconv.Itoa(state)}, "\t")
	}
	r := parse(t,
		netLine("Wi-Fi", "Casa", "Private", "Internet"),
		fwLine("Domain", "False", "NotConfigured", "NotConfigured"),
		fwLine("Private", "False", "NotConfigured", "NotConfigured"),
		fwLine("Public", "False", "NotConfigured", "NotConfigured"),
		avfw("McAfee Firewall", 0x041000),     // encendido
		avfw("Norton Firewall", 0x061100),     // encendido (con otro byte de estado)
		avfw("Avast Firewall", 0x040000),      // apagado
		avfw("ESET Firewall", 0x040100),       // apagado (en pausa)
		avfw("Firewall de Windows", 0x041000), // nunca se cuenta como otro programa
	)
	if len(r.Blocked()) != 0 {
		t.Fatalf("con el firewall de Windows apagado no debía bloquear: %+v", r.Blocked())
	}
	got := strings.Join(r.OtherFirewalls(), ", ")
	if got != "McAfee Firewall, Norton Firewall" {
		t.Fatalf("OtherFirewalls = %q", got)
	}
	if n := len(parse(t, netLine("Wi-Fi", "Casa", "Private", "Internet")).OtherFirewalls()); n != 0 {
		t.Fatalf("sin AVFW no debía haber otros firewalls (%d)", n)
	}
}

func TestReadableErrors(t *testing.T) {
	clixml := "#< CLIXML\r\n<Objs Version=\"1.1.0.1\" xmlns=\"http://schemas.microsoft.com/powershell/2004/04\">" +
		"<Obj S=\"progress\" RefId=\"0\"><TN RefId=\"0\"><T>System.Management.Automation.PSCustomObject</T></TN>" +
		"<MS><I64 N=\"SourceId\">1</I64><PR N=\"Record\"><AV>Preparando módulos para el primer uso.</AV></PR></MS></Obj>" +
		"<S S=\"Error\">New-NetFirewallRule : Acceso denegado. _x000D__x000A_</S>" +
		"<S S=\"Error\">En línea: 1 Carácter: 1 &lt;regla&gt; _x005F_x0041_ _x000D__x000A_</S></Objs>"
	want := "New-NetFirewallRule : Acceso denegado. En línea: 1 Carácter: 1 <regla> _x0041_"
	if got := readableErrors(clixml); got != want {
		t.Fatalf("readableErrors(CLIXML)\n got %q\nwant %q", got, want)
	}
	if got := readableErrors("  Error normal\r\n  en dos líneas \n"); got != "Error normal en dos líneas" {
		t.Fatalf("readableErrors(texto) = %q", got)
	}
	if got := readableErrors(strings.Repeat("ñ", 600)); len([]rune(got)) != 501 {
		t.Fatalf("no recortó un error muy largo (%d)", len([]rune(got)))
	}
}
