// Package firewall revisa si el firewall de Windows deja que la tableta se
// conecte a esta PC por Wi-Fi y, con permiso del usuario, agrega la regla que
// falta. Es la causa más común de «la tableta no encuentra la PC»: Windows 11
// marca las redes nuevas como públicas, y el aviso del firewall que aparece la
// primera vez solo permite las privadas (o bloquea todo si se toca «Cancelar»).
package firewall

import (
	"encoding/base64"
	"encoding/binary"
	"errors"
	"fmt"
	"html"
	"regexp"
	"strconv"
	"strings"
	"unicode/utf16"
)

// RuleName es el nombre con el que aparece la regla de Doppel en el firewall.
const RuleName = "Doppel (tableta de dibujo)"

// OldRuleName es el de la regla de «Dopler», el nombre anterior de Doppel: era
// para su programa, así que sobra y se quita al poner la de Doppel.
const OldRuleName = "Dopler (tableta de dibujo)"

// ErrCanceled indica que no se dio permiso de administrador (se tocó «No»).
var ErrCanceled = errors.New("Windows no dio permiso")

// Network es una red a la que está conectada la PC.
type Network struct {
	Adapter      string // «Wi-Fi», «Ethernet»...
	Name         string // nombre de la red («Casa»)
	Category     string // Public, Private o DomainAuthenticated
	Connectivity string // Internet, LocalNetwork, Subnet, NoTraffic, Disconnected
	Blocked      bool   // la tableta no podría conectarse desde esta red
	Why          string // por qué está bloqueada
}

// Describe da un nombre corto para mostrar: «Casa» (Wi-Fi, pública).
func (n Network) Describe() string {
	name := n.Name
	if name == "" {
		name = n.Adapter
	}
	return fmt.Sprintf("«%s» (%s, %s)", name, n.Adapter, categoryName(n.Category))
}

// Profile es un perfil del firewall: Domain, Private o Public.
type Profile struct {
	Name         string
	Enabled      bool
	DefaultAllow bool // las conexiones entrantes se permiten aunque no haya regla
	BlockAll     bool // «Bloquear todas las conexiones entrantes» (ni las apps permitidas)
}

// Rule es una regla del firewall que nombra al programa.
type Rule struct {
	Name     string
	Inbound  bool
	Allow    bool
	Enabled  bool
	Profiles string // «Any» o una lista como «Private, Public»
}

// Product es otro programa de seguridad con firewall propio (McAfee, Norton,
// Avast...). Esos firewalls tienen sus propias reglas: el permiso de Windows no
// les sirve.
type Product struct {
	Name    string
	Enabled bool
}

// Result es el diagnóstico completo.
type Result struct {
	Supported bool // false fuera de Windows
	Networks  []Network
	Profiles  []Profile
	Rules     []Rule
	Others    []Product // firewalls de otros programas (no se pueden revisar por dentro)
}

// OtherFirewalls da los nombres de los firewalls de otros programas que están
// encendidos.
func (r Result) OtherFirewalls() []string {
	var out []string
	for _, p := range r.Others {
		if p.Enabled && p.Name != "" && !strings.Contains(strings.ToLower(p.Name), "windows") {
			out = append(out, p.Name)
		}
	}
	return out
}

// Blocked devuelve las redes desde las que la tableta no podría conectarse.
func (r Result) Blocked() []Network {
	var out []Network
	for _, n := range r.Networks {
		if n.Blocked {
			out = append(out, n)
		}
	}
	return out
}

// HasDoppelRule dice si ya existe la regla que agrega Allow.
func (r Result) HasDoppelRule() bool {
	for _, rule := range r.Rules {
		if rule.Name == RuleName && rule.Inbound && rule.Allow && rule.Enabled && covers(rule.Profiles, "Public") && covers(rule.Profiles, "Private") {
			return true
		}
	}
	return false
}

// Parse lee el informe de checkScript (una línea por dato, separada por
// tabuladores; los textos libres van en base64 para no depender de la página de
// códigos de la consola) y decide qué redes quedan bloqueadas.
func Parse(report string) (Result, error) {
	res := Result{Supported: true}
	complete := false
	for _, line := range strings.Split(report, "\n") {
		f := strings.Split(strings.TrimRight(line, "\r"), "\t")
		switch f[0] {
		case "NET":
			if len(f) >= 5 {
				res.Networks = append(res.Networks, Network{
					Adapter: unb64(f[1]), Name: unb64(f[2]), Category: f[3], Connectivity: f[4],
				})
			}
		case "FW":
			if len(f) >= 5 {
				res.Profiles = append(res.Profiles, Profile{
					Name: f[1], Enabled: f[2] != "False", DefaultAllow: f[3] == "Allow", BlockAll: f[4] == "False",
				})
			}
		case "RULE":
			if len(f) >= 6 {
				res.Rules = append(res.Rules, Rule{
					Name: unb64(f[1]), Inbound: f[2] == "Inbound", Allow: f[3] == "Allow", Enabled: f[4] == "True", Profiles: f[5],
				})
			}
		case "AVFW":
			if len(f) >= 3 {
				// productState: el segundo byte vale 0x10 u 0x11 si está encendido.
				state, _ := strconv.ParseUint(f[2], 10, 32)
				res.Others = append(res.Others, Product{Name: unb64(f[1]), Enabled: state&0x1000 != 0})
			}
		case "END":
			complete = true
		}
	}
	if !complete {
		return res, errors.New("el informe del firewall llegó incompleto")
	}
	res.evaluate()
	return res, nil
}

func (r *Result) evaluate() {
	profiles := map[string]Profile{}
	for _, p := range r.Profiles {
		profiles[p.Name] = p
	}
	// Importan las redes con internet (ahí suele estar la tableta). Si ninguna
	// tiene, por ejemplo con la zona Wi-Fi de la PC, cuentan las demás con
	// tráfico, salvo los adaptadores virtuales (WSL, Hyper-V, VPN...).
	relevant := func(n Network) bool { return n.Connectivity == "Internet" }
	withInternet := false
	for _, n := range r.Networks {
		withInternet = withInternet || relevant(n)
	}
	if !withInternet {
		relevant = func(n Network) bool {
			return n.Connectivity != "Disconnected" && n.Connectivity != "NoTraffic" && !virtualAdapter(n.Adapter)
		}
	}
	for i := range r.Networks {
		n := &r.Networks[i]
		if !relevant(*n) {
			continue
		}
		p, ok := profiles[profileFor(n.Category)]
		if !ok || !p.Enabled {
			continue
		}
		n.Blocked, n.Why = r.decide(p)
	}
}

func (r Result) decide(p Profile) (bool, string) {
	if p.BlockAll {
		return true, "Windows bloquea todas las conexiones entrantes en las redes " + kindName(p.Name)
	}
	allowed := false
	for _, rule := range r.Rules {
		if !rule.Inbound || !rule.Enabled || !covers(rule.Profiles, p.Name) {
			continue
		}
		if !rule.Allow {
			// Una regla de bloqueo gana a cualquier permiso.
			return true, "una regla del firewall bloquea a Doppel (se crea al tocar «Cancelar» en el aviso de Windows)"
		}
		allowed = true
	}
	if allowed || p.DefaultAllow {
		return false, ""
	}
	return true, "Doppel no tiene permiso en las redes " + kindName(p.Name)
}

func covers(list, profile string) bool {
	for _, p := range strings.Split(list, ",") {
		p = strings.TrimSpace(p)
		if p == "Any" || p == profile {
			return true
		}
	}
	return false
}

func profileFor(category string) string {
	switch category {
	case "DomainAuthenticated":
		return "Domain"
	case "Private":
		return "Private"
	default:
		return "Public"
	}
}

func categoryName(category string) string {
	switch category {
	case "DomainAuthenticated":
		return "red de dominio"
	case "Private":
		return "red privada"
	default:
		return "red pública"
	}
}

func kindName(profile string) string {
	switch profile {
	case "Domain":
		return "de dominio"
	case "Private":
		return "privadas"
	default:
		return "públicas"
	}
}

func virtualAdapter(alias string) bool {
	a := strings.ToLower(alias)
	for _, v := range []string{"vethernet", "virtualbox", "vmware", "hyper-v", "wsl", "loopback", "bluetooth", "vpn", "tailscale", "zerotier", "hamachi"} {
		if strings.Contains(a, v) {
			return true
		}
	}
	return false
}

func unb64(s string) string {
	b, err := base64.StdEncoding.DecodeString(s)
	if err != nil {
		return s
	}
	return string(b)
}

// psQuote escribe s como texto literal de PowerShell entre comillas simples.
// PowerShell también trata como comillas simples a ‘ ’ ‚ ‛, así que se doblan.
func psQuote(s string) string {
	r := strings.NewReplacer("'", "''", "\u2018", "\u2018\u2018", "\u2019", "\u2019\u2019", "\u201A", "\u201A\u201A", "\u201B", "\u201B\u201B")
	return "'" + r.Replace(s) + "'"
}

// encodeCommand prepara un script para «powershell -EncodedCommand»
// (UTF-16LE en base64): así ninguna ruta ni comilla rompe la línea de comandos.
func encodeCommand(script string) string {
	u := utf16.Encode([]rune(script))
	b := make([]byte, 2*len(u))
	for i, c := range u {
		binary.LittleEndian.PutUint16(b[2*i:], c)
	}
	return base64.StdEncoding.EncodeToString(b)
}

// rulesForExe deja en $rules las reglas cuyo programa es $exe. Nunca se pasa
// una lista vacía por tubería a los comandos del firewall: así no hay forma de
// que uno de ellos tome «todas las reglas» del equipo.
const rulesForExe = `$filters = @(Get-NetFirewallApplicationFilter | Where-Object { $_.Program -ieq $exe })
$rules = @()
if ($filters.Count -gt 0) { $rules = @($filters | Get-NetFirewallRule) }`

// checkScript informa las redes conectadas, los perfiles del firewall y las
// reglas que nombran al programa. Solo lee: no necesita permisos.
func checkScript(exe string) string {
	return `$ErrorActionPreference = 'SilentlyContinue'
$T = [char]9
function E([string]$s) { [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($s)) }
$exe = ` + psQuote(exe) + `
foreach ($p in @(Get-NetConnectionProfile)) { "NET$T$(E $p.InterfaceAlias)$T$(E $p.Name)$T$($p.NetworkCategory)$T$($p.IPv4Connectivity)" }
foreach ($f in @(Get-NetFirewallProfile)) { "FW$T$($f.Name)$T$($f.Enabled)$T$($f.DefaultInboundAction)$T$($f.AllowInboundRules)" }
` + rulesForExe + `
foreach ($r in $rules) { "RULE$T$(E $r.DisplayName)$T$($r.Direction)$T$($r.Action)$T$($r.Enabled)$T$($r.Profile)" }
try { foreach ($a in @(Get-CimInstance -Namespace root/SecurityCenter2 -ClassName FirewallProduct -ErrorAction Stop)) { "AVFW$T$(E $a.displayName)$T$($a.productState)" } } catch {}
'END'
`
}

// allowScript (con permisos de administrador) quita las reglas que bloquean al
// programa y agrega una que lo permite en cualquier red, pero solo desde la
// misma subred: la de la tableta. Si algo falla, escribe el mensaje de Windows
// en la salida y en errFile (si no está vacío): con el aviso de administrador
// no hay otra forma de leerlo.
func allowScript(exe, errFile string) string {
	return `$ErrorActionPreference = 'Stop'
try {
	$exe = ` + psQuote(exe) + `
	$name = ` + psQuote(RuleName) + `
	` + rulesForExe + `
	$old = @($rules | Where-Object { $_.Direction -eq 'Inbound' -and ($_.Action -eq 'Block' -or $_.DisplayName -eq $name) } | ForEach-Object { $_.Name })
	if ($old.Count -gt 0) { Remove-NetFirewallRule -Name $old }
	New-NetFirewallRule -DisplayName $name -Description 'Deja que la tableta se conecte a Doppel desde la misma red.' -Direction Inbound -Action Allow -Program $exe -Profile Any -RemoteAddress LocalSubnet | Out-Null
	Get-NetFirewallRule -DisplayName ` + psQuote(OldRuleName) + ` -ErrorAction SilentlyContinue | Remove-NetFirewallRule -ErrorAction SilentlyContinue
	exit 0
} catch {
	$msg = "$($_.Exception.Message)"
	$msg
	$errFile = ` + psQuote(errFile) + `
	if ($errFile) { try { [IO.File]::WriteAllText($errFile, $msg) } catch {} }
	exit 3
}
`
}

// removeScript (con permisos de administrador) quita las reglas de Doppel para
// el programa. Lo usan las pruebas para dejar el equipo como estaba.
func removeScript(exe string) string {
	return `$ErrorActionPreference = 'SilentlyContinue'
$exe = ` + psQuote(exe) + `
` + rulesForExe + `
$old = @($rules | ForEach-Object { $_.Name })
if ($old.Count -gt 0) { Remove-NetFirewallRule -Name $old }
exit 0
`
}

var (
	clixmlError = regexp.MustCompile(`<S S="Error">([^<]*)</S>`)
	clixmlChar  = regexp.MustCompile(`_x([0-9A-Fa-f]{4})_`)
	spaces      = regexp.MustCompile(`\s+`)
)

// readableErrors convierte en una línea lo que PowerShell escribió como error.
// Con -EncodedCommand y la salida redirigida lo manda en CLIXML («#< CLIXML» y
// luego <S S="Error">…</S>, con los saltos de línea como _x000D__x000A_); del
// CLIXML se quedan solo los errores, no el progreso.
func readableErrors(s string) string {
	s = strings.TrimSpace(s)
	if rest, ok := strings.CutPrefix(s, "#< CLIXML"); ok {
		var b strings.Builder
		for _, m := range clixmlError.FindAllStringSubmatch(rest, -1) {
			text := html.UnescapeString(m[1])
			b.WriteString(clixmlChar.ReplaceAllStringFunc(text, func(c string) string {
				n, _ := strconv.ParseUint(c[2:6], 16, 16)
				return string(rune(n))
			}))
		}
		s = b.String()
	}
	return oneLine(s)
}

// oneLine junta un texto en una sola línea y lo recorta si es muy largo.
func oneLine(s string) string {
	s = strings.TrimSpace(spaces.ReplaceAllString(s, " "))
	if r := []rune(s); len(r) > 500 {
		s = string(r[:500]) + "…"
	}
	return s
}
