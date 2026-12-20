package keys

import (
	"reflect"
	"testing"
)

func TestParse(t *testing.T) {
	cases := []struct {
		in     string
		target Target
		want   []Key
	}{
		{"mod+shift+z", TargetWindows, []Key{Ctrl, Shift, Z}},
		{"mod+shift+z", TargetMac, []Key{Shift, Meta, Z}},
		{"Shift+Ctrl+Z", TargetLinux, []Key{Ctrl, Shift, Z}},
		{"ctrl++", TargetWindows, []Key{Ctrl, Equal}},
		{"+", TargetWindows, []Key{Equal}},
		{"ctrl+-", TargetWindows, []Key{Ctrl, Minus}},
		{"espacio", TargetWindows, []Key{Space}},
		{" Alt ", TargetWindows, []Key{Alt}},
		{"[", TargetWindows, []Key{LeftBracket}},
		{"ctrl+alt+supr", TargetWindows, []Key{Ctrl, Alt, Delete}},
		{"Mayús+F5", TargetWindows, []Key{Shift, F5}},
		{"cmd+opción+i", TargetMac, []Key{Alt, Meta, I}},
		{"num5", TargetWindows, []Key{Num5}},
		{"a+a", TargetWindows, []Key{A}},
		{"ctrl+ctrl+s", TargetWindows, []Key{Ctrl, S}},
	}
	for _, c := range cases {
		got, err := Parse(c.in, c.target)
		if err != nil {
			t.Errorf("Parse(%q): %v", c.in, err)
			continue
		}
		if !reflect.DeepEqual(got, c.want) {
			t.Errorf("Parse(%q) = %v, quiero %v", c.in, got, c.want)
		}
	}
	for _, bad := range []string{"", "ctrl+", "+ctrl", "ctrl+ +z", "hiper+z", "a+b+c+d+e+f+g"} {
		if _, err := Parse(bad, TargetWindows); err == nil {
			t.Errorf("Parse(%q) debió fallar", bad)
		}
	}
}

func TestFormat(t *testing.T) {
	ks, _ := Parse("mod+shift+z", TargetMac)
	if got := Format(ks, TargetMac); got != "Shift+Cmd+Z" {
		t.Errorf("Format mac = %q", got)
	}
	ks, _ = Parse("mod+alt+s", TargetWindows)
	if got := Format(ks, TargetWindows); got != "Ctrl+Alt+S" {
		t.Errorf("Format win = %q", got)
	}
}

// Todas las teclas deben tener código en Windows y Linux; en Mac solo faltan
// las que no existen en ese teclado.
func TestTablesComplete(t *testing.T) {
	macMissing := map[Key]bool{ContextMenu: true, F21: true, F22: true, F23: true, F24: true}
	for k := Key(1); k < numKeys; k++ {
		if _, ok := Windows(k); !ok {
			t.Errorf("sin VK de Windows para %v", k)
		}
		if _, ok := Linux(k); !ok {
			t.Errorf("sin código Linux para %v", k)
		}
		if _, ok := Mac(k); !ok && !macMissing[k] {
			t.Errorf("sin código Mac para %v", k)
		}
		if _, ok := display[k]; !ok {
			t.Errorf("sin nombre para la tecla %d", k)
		}
	}
	// Ningún código evdev repetido (salvo los que realmente comparten tecla).
	seen := map[uint16]Key{}
	for k, c := range linuxTable {
		if prev, dup := seen[c]; dup {
			t.Errorf("código Linux %d repetido: %v y %v", c, prev, k)
		}
		seen[c] = k
	}
	if Count != len(linuxTable) {
		t.Errorf("Count=%d pero la tabla Linux tiene %d", Count, len(linuxTable))
	}
}
