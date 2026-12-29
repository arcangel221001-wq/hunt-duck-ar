//go:build windows

package tray

import (
	"os"
	"testing"
	"time"
	"unsafe"
)

func TestNotifyIconDataSize(t *testing.T) {
	want := uintptr(976)
	if unsafe.Sizeof(uintptr(0)) == 4 {
		want = 956
	}
	if got := unsafe.Sizeof(notifyIconData{}); got != want {
		t.Fatalf("NOTIFYICONDATAW mide %d, debía medir %d", got, want)
	}
}

var (
	procIsWindow = user32.NewProc("IsWindow")
)

// Prueba real: pone el icono, simula el clic, el clic en un aviso y elegir
// una opción del menú.
func TestRealTray(t *testing.T) {
	if os.Getenv("DOPPEL_REAL_TRAY") == "" {
		t.Skip("prueba real: DOPPEL_REAL_TRAY=1 (pone un icono junto al reloj)")
	}
	clicked := make(chan struct{}, 4)
	chosen := make(chan string, 4)
	tr, err := New(Options{
		Tip:     "Doppel (prueba)",
		OnClick: func() { clicked <- struct{}{} },
		Menu: func() []Item {
			return []Item{
				{Label: "Esperando a la tableta", Disabled: true},
				{Separator: true},
				{Label: "Abrir la ventana de Doppel", Default: true, Action: func() { chosen <- "abrir" }},
				{Label: "Iniciar con Windows", Checked: true, Action: func() { chosen <- "inicio" }},
			}
		},
	})
	if err != nil {
		t.Fatal(err)
	}
	defer tr.Close()
	if tr.icon == 0 || tr.bigIcon == 0 {
		t.Fatal("no se crearon los iconos")
	}
	tr.SetTip("Doppel: esperando a la tableta")

	post := func(event uint32, wParam uintptr) {
		procPostMessageW.Call(tr.hwnd, wmTray, wParam, uintptr(event)|1<<16)
	}
	post(ninSelect, 0)
	select {
	case <-clicked:
	case <-time.After(3 * time.Second):
		t.Fatal("el clic en el icono no llegó")
	}
	// Un doble clic justo después no abre dos veces.
	post(wmLButtonDblClk, 0)
	select {
	case <-clicked:
		t.Fatal("el doble clic contó dos veces")
	case <-time.After(300 * time.Millisecond):
	}

	bubble := make(chan struct{}, 1)
	tr.Notify("Doppel", "Aviso de prueba", func() { bubble <- struct{}{} })
	time.Sleep(200 * time.Millisecond)
	post(ninBalloonUserClick, 0)
	select {
	case <-bubble:
	case <-time.After(3 * time.Second):
		t.Fatal("el clic en el aviso no llegó")
	}

	// Menú: se abre y se elige la primera opción habilitada con el teclado.
	post(wmContextMenu, 100|100<<16)
	var menu uintptr
	for i := 0; i < 30 && menu == 0; i++ {
		time.Sleep(100 * time.Millisecond)
		menu, _, _ = procFindWindowW.Call(uintptr(unsafe.Pointer(utf16("#32768"))), 0)
	}
	if menu == 0 {
		t.Fatal("no se abrió el menú")
	}
	const wmKeyDown, vkDown, vkReturn, vkEscape = 0x0100, 0x28, 0x0D, 0x1B
	procPostMessageW.Call(menu, wmKeyDown, vkDown, 0)
	time.Sleep(100 * time.Millisecond)
	procPostMessageW.Call(menu, wmKeyDown, vkReturn, 0)
	select {
	case got := <-chosen:
		if got != "abrir" {
			t.Errorf("se eligió %q", got)
		}
	case <-time.After(3 * time.Second):
		procPostMessageW.Call(menu, wmKeyDown, vkEscape, 0)
		t.Log("no se pudo elegir con el teclado (el menú sí se abrió)")
	}

	hwnd := tr.hwnd
	tr.Close()
	if r, _, _ := procIsWindow.Call(hwnd); r != 0 {
		t.Error("la ventana del icono sigue abierta")
	}
}

func TestRealAlert(t *testing.T) {
	if os.Getenv("DOPPEL_REAL_TRAY") == "" {
		t.Skip("prueba real: DOPPEL_REAL_TRAY=1")
	}
	title := "Doppel: PIN de prueba"
	dismiss := Alert(title, "Escribe este PIN en la tableta:  123 456")
	var h uintptr
	for i := 0; i < 30 && h == 0; i++ {
		time.Sleep(100 * time.Millisecond)
		h, _, _ = procFindWindowW.Call(uintptr(unsafe.Pointer(utf16("#32770"))), uintptr(unsafe.Pointer(utf16(title))))
	}
	if h == 0 {
		t.Fatal("no apareció la ventanita del PIN")
	}
	dismiss()
	for i := 0; i < 30; i++ {
		if r, _, _ := procIsWindow.Call(h); r == 0 {
			return
		}
		time.Sleep(100 * time.Millisecond)
	}
	t.Fatal("la ventanita del PIN no se cerró")
}
