//go:build linux || darwin

package main

import (
	"bytes"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"doppel/internal/autostart"
	"doppel/internal/config"
)

// oldSetup arma una cuenta de prueba en la que se usó Dopler (el nombre
// anterior): su configuración, su adb y, si autoStart, su inicio automático.
// Devuelve la configuración nueva de Doppel.
func oldSetup(t *testing.T, oldConfig string, autoStart bool) *config.Config {
	t.Helper()
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("XDG_CONFIG_HOME", filepath.Join(home, ".config"))
	base := filepath.Join(home, "config")
	old := filepath.Join(base, "Dopler")
	for name, data := range map[string]string{
		"config.json":                  oldConfig,
		"platform-tools/adb":           "#!/bin/sh\necho adb\n",
		"platform-tools/lib64/libc.so": "biblioteca",
	} {
		p := filepath.Join(old, name)
		if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, []byte(data), 0o755); err != nil {
			t.Fatal(err)
		}
	}
	if autoStart {
		// El archivo que dejaba Dopler 1.3.0 (mismo formato, otro nombre).
		if err := autostart.Enable("/home/ana/dopler-linux-amd64"); err != nil {
			t.Fatal(err)
		}
		st := autostart.Get()
		oldPath := strings.Replace(st.Where, "doppel.desktop", "dopler.desktop", 1)
		oldPath = strings.Replace(oldPath, "com.doppel.pc.plist", "com.dopler.pc.plist", 1)
		if err := os.Rename(st.Where, oldPath); err != nil {
			t.Fatal(err)
		}
		if !autostart.GetOld().Enabled || autostart.Get().Enabled {
			t.Fatal("el inicio automático de prueba no quedó como el de Dopler")
		}
	}
	cfg, err := config.Load(filepath.Join(base, "Doppel", "config.json"))
	if err != nil {
		t.Fatal(err)
	}
	return cfg
}

func TestTakeOverFromOld(t *testing.T) {
	cfg := oldSetup(t, `{"id_servidor":"00112233445566778899aabbccddeeff","nombre":"Estudio","tabletas":[{"id":"aa","nombre":"Tab S9","token":"bb"}],"inicio_automatico_decidido":true}`, true)
	var log bytes.Buffer
	takeOverFromOld(&console{log: &log}, cfg, true)

	if cfg.Name != "Estudio" || cfg.AutoStartChosen() || !cfg.OldNameDone() || len(cfg.Devices) != 0 {
		t.Fatalf("configuración: nombre %q, inicio decidido %v, revisado %v, tabletas %d",
			cfg.Name, cfg.AutoStartChosen(), cfg.OldNameDone(), len(cfg.Devices))
	}
	if again, err := config.Load(cfg.Path()); err != nil || again.Name != "Estudio" || !again.OldNameDone() {
		t.Fatalf("no se guardó: %+v %v", again, err)
	}
	adb := filepath.Join(filepath.Dir(cfg.Path()), "platform-tools", "adb")
	if fi, err := os.Stat(adb); err != nil || fi.Mode().Perm()&0o100 == 0 {
		t.Fatalf("adb copiado: %v %v", fi, err)
	}
	if _, err := os.Stat(filepath.Join(filepath.Dir(cfg.Path()), "platform-tools", "lib64", "libc.so")); err != nil {
		t.Fatal(err)
	}
	if autostart.GetOld().Enabled {
		t.Fatal("sigue el inicio automático de Dopler")
	}
	for _, want := range []string{"Se copió el adb", "se quitó el de Dopler"} {
		if !strings.Contains(log.String(), want) {
			t.Fatalf("falta %q en el registro:\n%s", want, log.String())
		}
	}

	// La segunda vez ya no se toma nada (aunque Dopler haya vuelto a ponerse).
	cfg.Name = "Otro"
	takeOverFromOld(&console{log: &log}, cfg, true)
	if cfg.Name != "Otro" {
		t.Fatal("se volvió a tomar la configuración de Dopler")
	}
}

// Si la persona había quitado el inicio automático de Dopler, Doppel tampoco
// lo pone solo.
func TestTakeOverFromOldKeepsAutoStartOff(t *testing.T) {
	cfg := oldSetup(t, `{"id_servidor":"00112233445566778899aabbccddeeff","inicio_automatico_decidido":true}`, false)
	takeOverFromOld(&console{}, cfg, true)
	if !cfg.AutoStartChosen() {
		t.Fatal("Doppel pondría el inicio automático que la persona quitó")
	}
}

// Una copia de Doppel en una carpeta temporal no puede abrirse sola: el inicio
// automático de Dopler se queda (al abrir la copia de siempre se quita).
func TestTakeOverFromOldTemporaryCopy(t *testing.T) {
	cfg := oldSetup(t, `{}`, true)
	takeOverFromOld(&console{}, cfg, false)
	if !autostart.GetOld().Enabled {
		t.Fatal("se quitó el inicio automático de Dopler sin poner el de Doppel")
	}
}

// Sin Dopler en la PC no pasa nada (y no se vuelve a mirar).
func TestTakeOverWithoutOld(t *testing.T) {
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("XDG_CONFIG_HOME", filepath.Join(home, ".config"))
	cfg, err := config.Load(filepath.Join(home, "config", "Doppel", "config.json"))
	if err != nil {
		t.Fatal(err)
	}
	var log bytes.Buffer
	takeOverFromOld(&console{log: &log}, cfg, true)
	if !cfg.OldNameDone() || log.Len() != 0 {
		t.Fatalf("revisado %v, registro %q", cfg.OldNameDone(), log.String())
	}
	if _, err := os.Stat(filepath.Join(home, "config", "Dopler")); !os.IsNotExist(err) {
		t.Fatal("se creó la carpeta de Dopler")
	}
}
