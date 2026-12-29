package keys

import (
	"encoding/json"
	"flag"
	"os"
	"path/filepath"
	"reflect"
	"testing"
)

var update = flag.Bool("update", false, "regenera protocolo/teclas.json")

var namesPath = filepath.Join("..", "..", "..", "protocolo", "teclas.json")

type namesFile struct {
	Comentario string   `json:"comentario"`
	Principal  []string `json:"principal"`
	Teclas     []string `json:"teclas"`
}

// TestNamesFile mantiene protocolo/teclas.json igual a lo que acepta Parse:
// la app de Android lo usa para validar los atajos antes de enviarlos.
func TestNamesFile(t *testing.T) {
	want := namesFile{
		Comentario: "Generado por pc/internal/keys (go test ./internal/keys -run TestNamesFile -update). Nombres de tecla aceptados en los atajos, en minúsculas.",
		Principal:  ModAliases,
		Teclas:     Names(),
	}
	if *update {
		b, err := json.MarshalIndent(want, "", "  ")
		if err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(namesPath, append(b, '\n'), 0o644); err != nil {
			t.Fatal(err)
		}
		return
	}
	b, err := os.ReadFile(namesPath)
	if err != nil {
		t.Fatalf("no se pudo leer %s (ejecuta con -update): %v", namesPath, err)
	}
	var got namesFile
	if err := json.Unmarshal(b, &got); err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(got.Teclas, want.Teclas) || !reflect.DeepEqual(got.Principal, want.Principal) {
		t.Fatalf("protocolo/teclas.json está desactualizado; regenera con -update")
	}
	for _, n := range want.Teclas {
		if _, err := Parse(n, TargetWindows); err != nil {
			t.Errorf("%q está en la lista pero Parse lo rechaza: %v", n, err)
		}
	}
}
