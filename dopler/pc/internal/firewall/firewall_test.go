package firewall

import (
	"encoding/base64"
	"encoding/binary"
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
			ruleLine("dopler-windows-amd64.exe", "Inbound", "Allow", "True", "Private")}, defaultProfiles...), true, "públicas"},
		{"permiso en cualquier red", append([]string{wifiPublic,
			ruleLine(RuleName, "Inbound", "Allow", "True", "Any")}, defaultProfiles...), false, ""},
		{"bloqueo por tocar Cancelar gana al permiso", append([]string{wifiPublic,
			ruleLine("dopler-windows-amd64.exe", "Inbound", "Block", "True", "Public"),
			ruleLine(RuleName, "Inbound", "Allow", "True", "Any")}, defaultProfiles...), true, "Cancelar"},
		{"regla de bloqueo desactivada no cuenta", append([]string{wifiPublic,
			ruleLine("x", "Inbound", "Block", "False", "Public"),
			ruleLine(RuleName, "Inbound", "Allow", "True", "Any")}, defaultProfiles...), false, ""},
		{"regla de salida no cuenta", append([]string{wifiPublic,
			ruleLine("x", "Outbound", "Allow", "True", "Any")}, defaultProfiles...), true, "públicas"},
		{"red privada con permiso en privadas", append([]string{wifiPrivate,
			ruleLine("dopler-windows-amd64.exe", "Inbound", "Allow", "True", "Domain, Private")}, defaultProfiles...), false, ""},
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
		ruleLine("dopler", "Inbound", "Allow", "True", "Private"),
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

func TestNamesAndDoplerRule(t *testing.T) {
	r := parse(t, append([]string{
		netLine("Wi-Fi", "Café ñandú", "Public", "Internet"),
		ruleLine(RuleName, "Inbound", "Allow", "True", "Any"),
	}, defaultProfiles...)...)
	if got := r.Networks[0].Describe(); got != "«Café ñandú» (Wi-Fi, red pública)" {
		t.Fatalf("Describe = %q", got)
	}
	if !r.HasDoplerRule() || len(r.Blocked()) != 0 {
		t.Fatalf("la regla de Dopler debía contar: %+v", r)
	}
	if r := parse(t, ruleLine(RuleName, "Inbound", "Allow", "True", "Private")); r.HasDoplerRule() {
		t.Fatal("una regla solo para redes privadas no es la de Dopler")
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
	if got := psQuote(`C:\Users\O'Neil\Descargas\dopler.exe`); got != `'C:\Users\O''Neil\Descargas\dopler.exe'` {
		t.Fatalf("psQuote = %s", got)
	}
	if got := psQuote("a\u2019b"); got != "'a\u2019\u2019b'" {
		t.Fatalf("psQuote con comilla tipográfica = %s", got)
	}
	script := checkScript(`C:\Users\José Ñ\Descargas\dopler-windows-amd64.exe`)
	if !strings.Contains(script, `$exe = 'C:\Users\José Ñ\Descargas\dopler-windows-amd64.exe'`) {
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
	for _, s := range []string{allowScript(`C:\x.exe`), removeScript(`C:\x.exe`)} {
		if !strings.Contains(s, `$exe = 'C:\x.exe'`) {
			t.Fatalf("script sin la ruta:\n%s", s)
		}
	}
	if !strings.Contains(allowScript(`C:\x.exe`), "-RemoteAddress LocalSubnet") {
		t.Fatal("la regla debe limitarse a la subred local")
	}
}
