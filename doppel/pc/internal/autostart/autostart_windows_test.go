//go:build windows

package autostart

import (
	"os"
	"testing"
)

// Prueba real en el registro de la cuenta (deja todo como estaba).
func TestRegistryEnableDisable(t *testing.T) {
	if os.Getenv("DOPPEL_REAL_AUTOSTART") == "" {
		t.Skip("prueba real: DOPPEL_REAL_AUTOSTART=1 (cambia el registro de esta cuenta)")
	}
	before := Get()
	defer func() {
		if before.Enabled {
			_ = Enable(before.Exe)
		} else {
			_ = Disable()
		}
	}()
	exe := `C:\Users\Ana María\Descargas\doppel-windows-amd64 (1).exe`
	if err := Enable(exe); err != nil {
		t.Fatal(err)
	}
	st := Get()
	if !st.Supported || !st.Enabled || st.Exe != exe {
		t.Fatalf("activado: %+v", st)
	}
	v, _ := readValue(valueName)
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

// Prueba real: el inicio automático que dejaba «Dopler» (el nombre anterior)
// se reconoce y se quita sin tocar el de Doppel.
func TestRegistryOldName(t *testing.T) {
	if os.Getenv("DOPPEL_REAL_AUTOSTART") == "" {
		t.Skip("prueba real: DOPPEL_REAL_AUTOSTART=1 (cambia el registro de esta cuenta)")
	}
	before, beforeOld := Get(), GetOld()
	defer func() {
		if before.Enabled {
			_ = Enable(before.Exe)
		} else {
			_ = Disable()
		}
		if beforeOld.Enabled {
			_ = setValue(oldValueName, runValue(beforeOld.Exe))
		} else {
			_ = DisableOld()
		}
	}()
	oldExe := `C:\Users\Ana\Downloads\dopler-windows-amd64.exe`
	newExe := `C:\Users\Ana\Downloads\doppel-windows-amd64.exe`
	if err := setValue(oldValueName, runValue(oldExe)); err != nil {
		t.Fatal(err)
	}
	if err := Enable(newExe); err != nil {
		t.Fatal(err)
	}
	if st := GetOld(); !st.Enabled || st.Exe != oldExe {
		t.Fatalf("el de Dopler: %+v", st)
	}
	if err := DisableOld(); err != nil {
		t.Fatal(err)
	}
	if GetOld().Enabled {
		t.Fatal("sigue el de Dopler")
	}
	if st := Get(); !st.Enabled || st.Exe != newExe {
		t.Fatalf("se perdió el de Doppel: %+v", st)
	}
	if err := DisableOld(); err != nil {
		t.Fatalf("quitarlo dos veces: %v", err)
	}
}
