// Package keys traduce combinaciones de teclas escritas por el usuario
// ("mod+shift+z", "ctrl+alt+s", "espacio") a teclas abstractas y de ahí a los
// códigos de cada sistema operativo.
package keys

import (
	"fmt"
	"sort"
	"strings"
)

// Key es una tecla abstracta, independiente del sistema operativo.
type Key uint16

const (
	None Key = iota
	A
	B
	C
	D
	E
	F
	G
	H
	I
	J
	K
	L
	M
	N
	O
	P
	Q
	R
	S
	T
	U
	V
	W
	X
	Y
	Z
	Digit0
	Digit1
	Digit2
	Digit3
	Digit4
	Digit5
	Digit6
	Digit7
	Digit8
	Digit9
	F1
	F2
	F3
	F4
	F5
	F6
	F7
	F8
	F9
	F10
	F11
	F12
	F13
	F14
	F15
	F16
	F17
	F18
	F19
	F20
	F21
	F22
	F23
	F24
	Ctrl
	Shift
	Alt
	Meta
	Space
	Enter
	Tab
	Escape
	Backspace
	Delete
	Insert
	Home
	End
	PageUp
	PageDown
	Up
	Down
	Left
	Right
	CapsLock
	PrintScreen
	Pause
	ContextMenu
	Minus
	Equal
	LeftBracket
	RightBracket
	Semicolon
	Quote
	Grave
	Backslash
	Comma
	Period
	Slash
	Num0
	Num1
	Num2
	Num3
	Num4
	Num5
	Num6
	Num7
	Num8
	Num9
	NumAdd
	NumSubtract
	NumMultiply
	NumDivide
	NumDecimal
	NumEnter
	numKeys // cantidad total; no es una tecla
)

// Count es el número de teclas abstractas válidas (sin contar None).
const Count = int(numKeys) - 1

// IsModifier indica si la tecla es Ctrl, Shift, Alt o Meta.
func (k Key) IsModifier() bool { return k >= Ctrl && k <= Meta }

// Target indica para qué sistema se interpreta "mod" (Ctrl o Cmd).
type Target int

const (
	TargetWindows Target = iota
	TargetLinux
	TargetMac
)

var names = map[string]Key{}
var display = map[Key]string{}

func reg(k Key, disp string, aliases ...string) {
	display[k] = disp
	for _, a := range aliases {
		names[a] = k
	}
	names[strings.ToLower(disp)] = k
}

func init() {
	for i := 0; i < 26; i++ {
		l := string(rune('A' + i))
		reg(A+Key(i), l, strings.ToLower(l))
	}
	for i := 0; i < 10; i++ {
		d := string(rune('0' + i))
		reg(Digit0+Key(i), d, d)
		reg(Num0+Key(i), "Num"+d, "num"+d, "numpad"+d, "kp"+d)
	}
	for i := 1; i <= 24; i++ {
		reg(F1+Key(i-1), fmt.Sprintf("F%d", i), fmt.Sprintf("f%d", i))
	}
	reg(Ctrl, "Ctrl", "ctrl", "control", "ctl", "strg")
	reg(Shift, "Shift", "shift", "mayús", "mayus", "may", "mayúsculas", "mayusculas")
	reg(Alt, "Alt", "alt", "option", "opt", "opción", "opcion", "⌥")
	reg(Meta, "Meta", "meta", "win", "windows", "super", "cmd", "command", "comando", "⌘", "logo")
	reg(Space, "Espacio", "space", "espacio", "spc", "barra espaciadora")
	reg(Enter, "Enter", "enter", "return", "intro", "entrar", "ret")
	reg(Tab, "Tab", "tab", "tabulador")
	reg(Escape, "Esc", "esc", "escape")
	reg(Backspace, "Retroceso", "backspace", "retroceso", "bksp", "borrar")
	reg(Delete, "Supr", "delete", "del", "supr", "suprimir")
	reg(Insert, "Insert", "insert", "ins", "insertar")
	reg(Home, "Inicio", "home", "inicio")
	reg(End, "Fin", "end", "fin")
	reg(PageUp, "RePág", "pageup", "pgup", "repág", "repag", "re pág")
	reg(PageDown, "AvPág", "pagedown", "pgdn", "pgdown", "avpág", "avpag", "av pág")
	reg(Up, "↑", "up", "arriba", "flecha arriba", "uparrow")
	reg(Down, "↓", "down", "abajo", "flecha abajo", "downarrow")
	reg(Left, "←", "left", "izquierda", "izq", "flecha izquierda", "leftarrow")
	reg(Right, "→", "right", "derecha", "der", "flecha derecha", "rightarrow")
	reg(CapsLock, "BloqMayús", "capslock", "caps", "bloqmayús", "bloqmayus")
	reg(PrintScreen, "ImprPant", "printscreen", "prtsc", "print", "imprpant")
	reg(Pause, "Pausa", "pause", "pausa", "break")
	reg(ContextMenu, "Menú", "menu", "menú", "apps", "contextmenu")
	reg(Minus, "-", "-", "minus", "menos", "guion", "guión")
	reg(Equal, "=", "=", "equal", "equals", "igual", "plus", "más", "mas")
	reg(LeftBracket, "[", "[", "leftbracket", "lbracket", "bracketleft")
	reg(RightBracket, "]", "]", "rightbracket", "rbracket", "bracketright")
	reg(Semicolon, ";", ";", "semicolon", "puntoycoma")
	reg(Quote, "'", "'", "quote", "apostrophe", "apóstrofo", "comilla")
	reg(Grave, "`", "`", "grave", "backtick", "tilde")
	reg(Backslash, "\\", "\\", "backslash", "barrainvertida")
	reg(Comma, ",", ",", "comma", "coma")
	reg(Period, ".", ".", "period", "dot", "punto")
	reg(Slash, "/", "/", "slash", "barra")
	reg(NumAdd, "Num+", "numadd", "numplus", "kpplus", "nummas")
	reg(NumSubtract, "Num-", "numsub", "numsubtract", "numminus", "kpminus", "nummenos")
	reg(NumMultiply, "Num*", "nummul", "nummultiply", "kpmultiply", "numasterisco")
	reg(NumDivide, "Num/", "numdiv", "numdivide", "kpdivide")
	reg(NumDecimal, "Num.", "numdec", "numdecimal", "kpdecimal", "numpunto")
	reg(NumEnter, "NumEnter", "numenter", "kpenter")
}

// MaxChord es el máximo de teclas en una combinación.
const MaxChord = 6

// Parse convierte "mod+shift+z" en teclas. Los modificadores quedan primero,
// en el orden Ctrl, Alt, Shift, Meta, y luego las demás teclas en el orden escrito.
// "mod" (o "principal") es Cmd en macOS y Ctrl en Windows/Linux.
func Parse(chord string, target Target) ([]Key, error) {
	s := strings.TrimSpace(strings.ToLower(chord))
	if s == "" {
		return nil, fmt.Errorf("combinación vacía")
	}
	// "+" solo o al final ("ctrl++") es la tecla más.
	if s == "+" {
		s = "plus"
	} else if strings.HasSuffix(s, "++") {
		s = s[:len(s)-2] + "+plus"
	}
	var mods [4]bool
	var rest []Key
	for _, raw := range strings.Split(s, "+") {
		tok := strings.TrimSpace(raw)
		if tok == "" {
			return nil, fmt.Errorf("combinación inválida: %q", chord)
		}
		var k Key
		switch tok {
		case "mod", "primary", "principal", "cmdorctrl", "ctrlocmd":
			if target == TargetMac {
				k = Meta
			} else {
				k = Ctrl
			}
		default:
			var ok bool
			if k, ok = names[tok]; !ok {
				return nil, fmt.Errorf("tecla desconocida: %q", raw)
			}
		}
		if k.IsModifier() {
			mods[k-Ctrl] = true
			continue
		}
		dup := false
		for _, r := range rest {
			dup = dup || r == k
		}
		if !dup {
			rest = append(rest, k)
		}
	}
	var out []Key
	for _, m := range []Key{Ctrl, Alt, Shift, Meta} {
		if mods[m-Ctrl] {
			out = append(out, m)
		}
	}
	out = append(out, rest...)
	if len(out) > MaxChord {
		return nil, fmt.Errorf("demasiadas teclas en %q (máximo %d)", chord, MaxChord)
	}
	return out, nil
}

// Format devuelve una representación legible ("Ctrl+Shift+Z").
func Format(ks []Key, target Target) string {
	parts := make([]string, 0, len(ks))
	for _, k := range ks {
		name := display[k]
		if k == Meta {
			switch target {
			case TargetMac:
				name = "Cmd"
			case TargetWindows:
				name = "Win"
			default:
				name = "Super"
			}
		}
		if k == Alt && target == TargetMac {
			name = "Option"
		}
		parts = append(parts, name)
	}
	return strings.Join(parts, "+")
}

// Name devuelve el nombre legible de una tecla.
func (k Key) String() string {
	if n, ok := display[k]; ok {
		return n
	}
	return fmt.Sprintf("Key(%d)", int(k))
}

// ModAliases son los nombres de la tecla principal (Ctrl, o Cmd en Mac).
var ModAliases = []string{"mod", "primary", "principal", "cmdorctrl", "ctrlocmd"}

// Names devuelve, ordenados, todos los nombres de tecla que acepta Parse
// (sin contar ModAliases). La app de la tableta valida contra esta lista.
func Names() []string {
	out := make([]string, 0, len(names))
	for n := range names {
		if strings.Contains(n, "+") {
			continue // "num+" no se puede escribir: "+" separa las teclas (usar "numadd")
		}
		out = append(out, n)
	}
	sort.Strings(out)
	return out
}
