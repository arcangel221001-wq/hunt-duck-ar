//go:build linux || darwin

package autostart

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestEnableDisable(t *testing.T) {
	p := filepath.Join(t.TempDir(), "autostart", "doppel.desktop")
	old := file
	file = func() (string, error) { return p, nil }
	defer func() { file = old }()

	if st := Get(); !st.Supported || st.Enabled {
		t.Fatalf("al principio: %+v", st)
	}
	exe := "/home/ana/Mis programas/doppel"
	if err := Enable(exe); err != nil {
		t.Fatal(err)
	}
	st := Get()
	if !st.Enabled || st.Exe != exe || st.Where != p {
		t.Fatalf("activado: %+v", st)
	}
	if fi, _ := os.Stat(p); fi.Mode().Perm() != 0o644 {
		t.Errorf("permisos %v", fi.Mode().Perm())
	}
	if err := Enable(exe + "2"); err != nil || Get().Exe != exe+"2" {
		t.Fatalf("cambiar el programa: %v %+v", err, Get())
	}
	if err := Disable(); err != nil {
		t.Fatal(err)
	}
	if Get().Enabled {
		t.Fatal("sigue activado")
	}
	if err := Disable(); err != nil {
		t.Fatalf("quitarlo dos veces: %v", err)
	}
}

// El inicio automático de «Dopler» (el nombre anterior) se reconoce y se
// quita sin tocar el de Doppel.
func TestOldName(t *testing.T) {
	dir := t.TempDir()
	p, oldP := filepath.Join(dir, "doppel.desktop"), filepath.Join(dir, "dopler.desktop")
	saved, savedOld := file, oldFile
	file = func() (string, error) { return p, nil }
	oldFile = func() (string, error) { return oldP, nil }
	defer func() { file, oldFile = saved, savedOld }()

	if GetOld().Enabled {
		t.Fatal("no hay ninguno todavía")
	}
	// Como lo escribía Dopler 1.3.0.
	oldExe := "/home/ana/Descargas/dopler-linux-amd64"
	entry := strings.ReplaceAll(content(oldExe), "Name=Doppel", "Name=Dopler")
	if err := os.WriteFile(oldP, []byte(entry), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := Enable("/home/ana/Descargas/doppel-linux-amd64"); err != nil {
		t.Fatal(err)
	}
	if st := GetOld(); !st.Enabled || st.Exe != oldExe || st.Where != oldP {
		t.Fatalf("el de Dopler: %+v", st)
	}
	if err := DisableOld(); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(oldP); !os.IsNotExist(err) {
		t.Fatalf("sigue el archivo de Dopler: %v", err)
	}
	if !Get().Enabled {
		t.Fatal("se quitó el de Doppel")
	}
	if err := DisableOld(); err != nil {
		t.Fatalf("quitarlo dos veces: %v", err)
	}
}
