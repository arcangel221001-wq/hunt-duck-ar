//go:build windows

package firewall

import (
	"errors"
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
// programa de prueba, le agrega la regla de Dopler (directo y por el aviso de
// administrador) y la quita al terminar.
func TestRealFirewall(t *testing.T) {
	dir := t.TempDir()
	exe := filepath.Join(dir, "dopler prueba ñ's.exe") // espacio, ñ y comilla a propósito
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
	plain := filepath.Join(dir, "dopler-simple.exe")
	t.Cleanup(func() {
		for _, p := range []string{exe, plain} {
			_, _, _ = runPS(removeScript(p), time.Minute)
		}
	})
	info, _, _ := runPS(`$s = Get-Service MpsSvc; "servicio del firewall: $($s.Status) ($($s.StartType)); $([Environment]::OSVersion.VersionString)"`, time.Minute)
	t.Logf("equipo: %s", strings.TrimSpace(info))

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
		if !res.HasDoplerRule() || len(res.Rules) != 1 {
			t.Fatalf("%s: se esperaba solo la regla de Dopler: %+v", how, res.Rules)
		}
		for _, n := range res.Networks {
			if n.Blocked && !strings.Contains(n.Why, "todas las conexiones") {
				t.Fatalf("%s: la red %s sigue bloqueada: %s", how, n.Describe(), n.Why)
			}
		}
	}

	// 1) El script tal cual (ya somos administradores) quita el bloqueo.
	if res, _ := Check(exe); len(res.Rules) != 1 || res.Rules[0].Allow {
		t.Fatalf("la regla de bloqueo de prueba no aparece: %+v", res.Rules)
	}
	if out, _, err := runPS(allowScript(exe, ""), time.Minute); err != nil {
		t.Fatalf("allowScript falló: %v %s", err, out)
	}
	verify("allowScript")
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
