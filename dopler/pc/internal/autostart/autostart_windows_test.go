//go:build windows

package autostart

import (
	"os"
	"testing"
)

// Prueba real en el registro de la cuenta (deja todo como estaba).
func TestRegistryEnableDisable(t *testing.T) {
	if os.Getenv("DOPLER_REAL_AUTOSTART") == "" {
		t.Skip("prueba real: DOPLER_REAL_AUTOSTART=1 (cambia el registro de esta cuenta)")
	}
	before := Get()
	defer func() {
		if before.Enabled {
			_ = Enable(before.Exe)
		} else {
			_ = Disable()
		}
	}()
	exe := `C:\Users\Ana María\Descargas\dopler-windows-amd64 (1).exe`
	if err := Enable(exe); err != nil {
		t.Fatal(err)
	}
	st := Get()
	if !st.Supported || !st.Enabled || st.Exe != exe {
		t.Fatalf("activado: %+v", st)
	}
	v, _ := readValue()
	if v != `"`+exe+`" --segundo-plano` {
		t.Fatalf("valor: %q", v)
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
