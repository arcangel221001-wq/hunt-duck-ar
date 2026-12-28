//go:build linux || darwin

package autostart

import (
	"os"
	"path/filepath"
	"testing"
)

func TestEnableDisable(t *testing.T) {
	p := filepath.Join(t.TempDir(), "autostart", "dopler.desktop")
	old := file
	file = func() (string, error) { return p, nil }
	defer func() { file = old }()

	if st := Get(); !st.Supported || st.Enabled {
		t.Fatalf("al principio: %+v", st)
	}
	exe := "/home/ana/Mis programas/dopler"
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
