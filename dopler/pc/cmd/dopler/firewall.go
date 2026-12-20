package main

import (
	"bufio"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"sync"

	"dopler/internal/firewall"
)

// firewallFix avisa si el firewall de Windows no deja entrar a la tableta por
// Wi-Fi y, cuando se escribe F, agrega el permiso (Windows pide confirmación).
type firewallFix struct {
	con  *console
	mu   sync.Mutex
	busy bool
}

func (f *firewallFix) exe() string {
	p, err := os.Executable()
	if err != nil {
		return ""
	}
	return p
}

// check revisa el firewall. after indica que se acaba de agregar el permiso.
func (f *firewallFix) check(after bool) {
	exe := f.exe()
	if exe == "" {
		return
	}
	res, err := firewall.Check(exe)
	if err != nil || !res.Supported {
		if after {
			f.con.Logf("Firewall: se agregó el permiso, pero no se pudo comprobar (%v).", err)
		}
		return
	}
	blocked := res.Blocked()
	switch {
	case len(blocked) == 0 && after:
		f.con.Logf("Firewall: listo. La tableta ya puede conectarse por Wi-Fi.")
	case len(blocked) == 0:
	case after:
		for _, n := range blocked {
			f.con.Logf("Firewall: Windows sigue bloqueando la red %s: %s. Revísalo en Seguridad de Windows → Firewall y protección de red.", n.Describe(), n.Why)
		}
	default:
		for _, n := range blocked {
			f.con.Logf("ATENCIÓN: el firewall de Windows no deja que la tableta se conecte por la red %s: %s.", n.Describe(), n.Why)
		}
		f.con.Logf("  → Escribe F y pulsa Enter para permitir a Dopler en el firewall (Windows pedirá confirmación).")
	}
	// El permiso de Windows no sirve con el firewall de un antivirus (McAfee,
	// Norton...): ese hay que ajustarlo en el propio antivirus.
	if others := res.OtherFirewalls(); len(others) > 0 {
		f.con.Logf("Aviso: %s también tiene firewall. Si la tableta no encuentra esta PC por Wi-Fi, permite a Dopler (%s) en ese programa, o páusalo unos minutos para probar.", strings.Join(others, " y "), filepath.Base(exe))
	}
}

// fix agrega el permiso en el firewall y vuelve a revisar.
func (f *firewallFix) fix() {
	f.mu.Lock()
	if f.busy {
		f.mu.Unlock()
		return
	}
	f.busy = true
	f.mu.Unlock()
	defer func() {
		f.mu.Lock()
		f.busy = false
		f.mu.Unlock()
	}()

	f.con.Logf("Firewall: Windows va a pedir permiso; toca «Sí» (si no ves el aviso, búscalo en la barra de tareas).")
	if err := firewall.Allow(f.exe()); err != nil {
		if errors.Is(err, firewall.ErrCanceled) {
			f.con.Logf("Firewall: no se cambió nada porque no se dio permiso. Escribe F para intentarlo otra vez.")
		} else {
			f.con.Logf("Firewall: no se pudo agregar el permiso: %v", err)
		}
		return
	}
	f.check(true)
}

// readCommands atiende lo que se escribe en la ventana: F = permiso en el firewall.
func readCommands(con *console, fw *firewallFix) {
	sc := bufio.NewScanner(os.Stdin)
	for sc.Scan() {
		switch strings.ToLower(strings.TrimSpace(sc.Text())) {
		case "":
		case "f":
			go fw.fix()
		default:
			con.Logf("Escribe F y pulsa Enter para permitir a Dopler en el firewall de Windows; para salir, Ctrl+C.")
		}
	}
}
