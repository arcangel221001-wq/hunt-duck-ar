//go:build windows

package firewall

import (
	"errors"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
	"unsafe"
)

func TestShellExecuteInfoSize(t *testing.T) {
	want := uintptr(112) // 64 bits
	if unsafe.Sizeof(uintptr(0)) == 4 {
		want = 60
	}
	if got := unsafe.Sizeof(shellExecuteInfo{}); got != want {
		t.Fatalf("SHELLEXECUTEINFOW mide %d, debía medir %d", got, want)
	}
}

func isAdmin(t *testing.T) bool {
	out, _, err := runPS(`([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)`, time.Minute)
	if err != nil {
		t.Fatal(err)
	}
	return strings.TrimSpace(out) == "True"
}

// TestRealFirewall usa el firewall de verdad del equipo: diagnostica un
// programa de prueba, le agrega la regla de Doppel (directo y por el aviso de
// administrador) y la quita al terminar.
func TestRealFirewall(t *testing.T) {
	// Como en el uso real: el programa existe y su ruta es la larga (la carpeta
	// temporal del CI es C:\Users\RUNNER~1\…).
	dir, err := filepath.EvalSymlinks(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	exe := filepath.Join(dir, "doppel prueba ñ's.exe") // espacio, ñ y comilla a propósito
	plain := filepath.Join(dir, "doppel-simple.exe")
	for _, p := range []string{exe, plain} {
		if err := os.WriteFile(p, []byte("MZ"), 0o755); err != nil {
			t.Fatal(err)
		}
	}
	res, err := Check(exe)
	if err != nil {
		t.Fatal(err)
	}
	t.Logf("redes: %+v", res.Networks)
	t.Logf("perfiles: %+v", res.Profiles)
	if !res.Supported || len(res.Profiles) != 3 || len(res.Rules) != 0 {
		t.Fatalf("diagnóstico inesperado para un programa nuevo: %+v", res)
	}
	if len(res.OtherFirewalls()) != 0 {
		t.Logf("otros firewalls: %v", res.OtherFirewalls())
	}
	if !isAdmin(t) {
		t.Skip("sin permisos de administrador: no se prueba agregar la regla")
	}
	t.Cleanup(func() {
		for _, p := range []string{exe, plain} {
			_, _, _ = runPS(removeScript(p), time.Minute)
		}
	})
	info, _, _ := runPS(`$s = Get-Service MpsSvc; "servicio del firewall: $($s.Status) ($($s.StartType)); $([Environment]::OSVersion.VersionString)"`, time.Minute)
	t.Logf("equipo: %s", strings.TrimSpace(info))

	// Solo informativo: qué rutas acepta este Windows en una regla.
	short := t.TempDir() // con nombre corto en el CI
	for _, p := range []string{filepath.Join(short, "no-existe.exe"), filepath.Join(dir, "no-existe.exe"), filepath.Join(short, "doppel-simple.exe")} {
		if filepath.Base(p) == "doppel-simple.exe" {
			_ = os.WriteFile(p, []byte("MZ"), 0o755)
		}
		_, _, err := runPS(`New-NetFirewallRule -DisplayName 'prueba de ruta' -Direction Inbound -Action Block -Program `+psQuote(p)+` -Profile Any | Out-Null`, time.Minute)
		if err != nil {
			t.Logf("Windows rechaza la regla para %s: %v", p, err)
		} else {
			t.Logf("Windows acepta la regla para %s", p)
		}
		_, _, _ = runPS(removeScript(p), time.Minute)
	}
	// El camino de Doppel con una ruta corta: Allow debe pasarla a la larga.
	if short != dir && strings.Contains(short, "~") {
		shortExe := filepath.Join(short, "doppel-simple.exe")
		if err := Allow(shortExe); err != nil {
			t.Errorf("Allow con ruta corta %s: %v", shortExe, err)
		} else if res, _ := Check(shortExe); !res.HasDoppelRule() {
			t.Errorf("Allow con ruta corta no dejó la regla de Doppel: %+v", res.Rules)
		}
		_, _, _ = runPS(removeScript(longPath(shortExe)), time.Minute)
	}

	// 0) Reglas de bloqueo (como las que deja «Cancelar») con una ruta simple y
	//    con la difícil, para saber cuál falla si algo falla.
	for _, p := range []string{plain, exe} {
		block := `New-NetFirewallRule -DisplayName 'bloqueo de prueba' -Direction Inbound -Action Block -Program ` + psQuote(p) + ` -Profile Any | Out-Null`
		if _, _, err := runPS(block, time.Minute); err != nil {
			t.Errorf("no se pudo crear la regla de bloqueo de prueba para %s: %v", p, err)
		}
	}
	if t.Failed() {
		t.FailNow()
	}

	verify := func(how string) {
		t.Helper()
		res, err := Check(exe)
		if err != nil {
			t.Fatal(err)
		}
		if !res.HasDoppelRule() || len(res.Rules) != 1 {
			t.Fatalf("%s: se esperaba solo la regla de Doppel: %+v", how, res.Rules)
		}
		for _, n := range res.Networks {
			if n.Blocked && !strings.Contains(n.Why, "todas las conexiones") {
				t.Fatalf("%s: la red %s sigue bloqueada: %s", how, n.Describe(), n.Why)
			}
		}
	}

	// 1) El script tal cual (ya somos administradores) quita el bloqueo, y la
	//    regla que había dejado Dopler (el nombre anterior) para su programa.
	if res, _ := Check(exe); len(res.Rules) != 1 || res.Rules[0].Allow {
		t.Fatalf("la regla de bloqueo de prueba no aparece: %+v", res.Rules)
	}
	countOld := func() string {
		out, _, _ := runPS(`@(Get-NetFirewallRule -DisplayName `+psQuote(OldRuleName)+` -ErrorAction SilentlyContinue).Count`, time.Minute)
		return strings.TrimSpace(out)
	}
	oldExe := filepath.Join(dir, "dopler-windows-amd64.exe")
	if _, _, err := runPS(`New-NetFirewallRule -DisplayName `+psQuote(OldRuleName)+` -Direction Inbound -Action Allow -Program `+psQuote(oldExe)+` -Profile Any -RemoteAddress LocalSubnet | Out-Null`, time.Minute); err != nil {
		t.Fatalf("no se pudo crear la regla de Dopler de prueba: %v", err)
	}
	t.Cleanup(func() { _, _, _ = runPS(removeScript(oldExe), time.Minute) })
	if n := countOld(); n != "1" {
		t.Fatalf("la regla de Dopler de prueba no aparece (%s)", n)
	}
	if out, _, err := runPS(allowScript(exe, ""), time.Minute); err != nil {
		t.Fatalf("allowScript falló: %v %s", err, out)
	}
	verify("allowScript")
	if n := countOld(); n != "0" {
		t.Fatalf("sigue la regla de Dopler (%s)", n)
	}
	if res, _ := Check(plain); len(res.Rules) != 1 || res.Rules[0].Allow {
		t.Fatalf("allowScript tocó las reglas de otro programa: %+v", res.Rules)
	}

	// 2) Por el camino real: ShellExecuteEx con «runas» (sin aviso, porque ya
	//    somos administradores). Repetirlo no debe duplicar la regla.
	for i := 0; i < 2; i++ {
		if err := Allow(exe); err != nil {
			if errors.Is(err, ErrCanceled) {
				t.Fatal("no debía pedir confirmación siendo administrador")
			}
			t.Fatalf("Allow: %v", err)
		}
		verify("Allow")
	}
}
