package keys

// Tablas de códigos nativos. Viven aquí (y no en los archivos de cada sistema)
// para poder probarlas en cualquier plataforma.

// WinKey es un código de tecla virtual de Windows y si es "extendida".
type WinKey struct {
	VK       uint16
	Extended bool
}

// Windows devuelve el código virtual (VK_*) de la tecla.
func Windows(k Key) (WinKey, bool) {
	switch {
	case k >= A && k <= Z:
		return WinKey{VK: 0x41 + uint16(k-A)}, true
	case k >= Digit0 && k <= Digit9:
		return WinKey{VK: 0x30 + uint16(k-Digit0)}, true
	case k >= F1 && k <= F24:
		return WinKey{VK: 0x70 + uint16(k-F1)}, true
	case k >= Num0 && k <= Num9:
		return WinKey{VK: 0x60 + uint16(k-Num0)}, true
	}
	w, ok := winTable[k]
	return w, ok
}

var winTable = map[Key]WinKey{
	Ctrl:         {VK: 0xA2},                 // VK_LCONTROL
	Shift:        {VK: 0xA0},                 // VK_LSHIFT
	Alt:          {VK: 0xA4},                 // VK_LMENU
	Meta:         {VK: 0x5B, Extended: true}, // VK_LWIN
	Space:        {VK: 0x20},
	Enter:        {VK: 0x0D},
	Tab:          {VK: 0x09},
	Escape:       {VK: 0x1B},
	Backspace:    {VK: 0x08},
	Delete:       {VK: 0x2E, Extended: true},
	Insert:       {VK: 0x2D, Extended: true},
	Home:         {VK: 0x24, Extended: true},
	End:          {VK: 0x23, Extended: true},
	PageUp:       {VK: 0x21, Extended: true},
	PageDown:     {VK: 0x22, Extended: true},
	Up:           {VK: 0x26, Extended: true},
	Down:         {VK: 0x28, Extended: true},
	Left:         {VK: 0x25, Extended: true},
	Right:        {VK: 0x27, Extended: true},
	CapsLock:     {VK: 0x14},
	PrintScreen:  {VK: 0x2C, Extended: true},
	Pause:        {VK: 0x13},
	ContextMenu:  {VK: 0x5D, Extended: true},
	Minus:        {VK: 0xBD}, // VK_OEM_MINUS
	Equal:        {VK: 0xBB}, // VK_OEM_PLUS
	LeftBracket:  {VK: 0xDB}, // VK_OEM_4
	RightBracket: {VK: 0xDD}, // VK_OEM_6
	Semicolon:    {VK: 0xBA}, // VK_OEM_1
	Quote:        {VK: 0xDE}, // VK_OEM_7
	Grave:        {VK: 0xC0}, // VK_OEM_3
	Backslash:    {VK: 0xDC}, // VK_OEM_5
	Comma:        {VK: 0xBC},
	Period:       {VK: 0xBE},
	Slash:        {VK: 0xBF}, // VK_OEM_2
	NumAdd:       {VK: 0x6B},
	NumSubtract:  {VK: 0x6D},
	NumMultiply:  {VK: 0x6A},
	NumDivide:    {VK: 0x6F, Extended: true},
	NumDecimal:   {VK: 0x6E},
	NumEnter:     {VK: 0x0D, Extended: true},
}

// Linux devuelve el código evdev (KEY_*) de la tecla.
func Linux(k Key) (uint16, bool) {
	c, ok := linuxTable[k]
	return c, ok
}

var linuxTable = map[Key]uint16{
	A: 30, B: 48, C: 46, D: 32, E: 18, F: 33, G: 34, H: 35, I: 23, J: 36, K: 37, L: 38, M: 50,
	N: 49, O: 24, P: 25, Q: 16, R: 19, S: 31, T: 20, U: 22, V: 47, W: 17, X: 45, Y: 21, Z: 44,
	Digit1: 2, Digit2: 3, Digit3: 4, Digit4: 5, Digit5: 6, Digit6: 7, Digit7: 8, Digit8: 9, Digit9: 10, Digit0: 11,
	F1: 59, F2: 60, F3: 61, F4: 62, F5: 63, F6: 64, F7: 65, F8: 66, F9: 67, F10: 68, F11: 87, F12: 88,
	F13: 183, F14: 184, F15: 185, F16: 186, F17: 187, F18: 188, F19: 189, F20: 190, F21: 191, F22: 192, F23: 193, F24: 194,
	Ctrl: 29, Shift: 42, Alt: 56, Meta: 125,
	Space: 57, Enter: 28, Tab: 15, Escape: 1, Backspace: 14, Delete: 111, Insert: 110,
	Home: 102, End: 107, PageUp: 104, PageDown: 109, Up: 103, Down: 108, Left: 105, Right: 106,
	CapsLock: 58, PrintScreen: 99, Pause: 119, ContextMenu: 127,
	Minus: 12, Equal: 13, LeftBracket: 26, RightBracket: 27, Semicolon: 39, Quote: 40, Grave: 41,
	Backslash: 43, Comma: 51, Period: 52, Slash: 53,
	Num7: 71, Num8: 72, Num9: 73, NumSubtract: 74, Num4: 75, Num5: 76, Num6: 77, NumAdd: 78,
	Num1: 79, Num2: 80, Num3: 81, Num0: 82, NumDecimal: 83, NumEnter: 96, NumDivide: 98, NumMultiply: 55,
}

// LinuxAll devuelve todos los códigos evdev usados (para registrar el teclado virtual).
func LinuxAll() []uint16 {
	out := make([]uint16, 0, len(linuxTable))
	for _, c := range linuxTable {
		out = append(out, c)
	}
	return out
}

// Mac devuelve el código virtual de macOS (kVK_*). Algunas teclas de PC no
// existen en Mac; se usan las equivalentes habituales (Insert → Help, etc.).
func Mac(k Key) (uint16, bool) {
	c, ok := macTable[k]
	return c, ok
}

var macTable = map[Key]uint16{
	A: 0x00, S: 0x01, D: 0x02, F: 0x03, H: 0x04, G: 0x05, Z: 0x06, X: 0x07, C: 0x08, V: 0x09,
	B: 0x0B, Q: 0x0C, W: 0x0D, E: 0x0E, R: 0x0F, Y: 0x10, T: 0x11, O: 0x1F, U: 0x20, I: 0x22,
	P: 0x23, L: 0x25, J: 0x26, K: 0x28, N: 0x2D, M: 0x2E,
	Digit1: 0x12, Digit2: 0x13, Digit3: 0x14, Digit4: 0x15, Digit6: 0x16, Digit5: 0x17,
	Digit9: 0x19, Digit7: 0x1A, Digit8: 0x1C, Digit0: 0x1D,
	Equal: 0x18, Minus: 0x1B, RightBracket: 0x1E, LeftBracket: 0x21, Quote: 0x27, Semicolon: 0x29,
	Backslash: 0x2A, Comma: 0x2B, Slash: 0x2C, Period: 0x2F, Grave: 0x32,
	Enter: 0x24, Tab: 0x30, Space: 0x31, Backspace: 0x33, Escape: 0x35,
	Meta: 0x37, Shift: 0x38, CapsLock: 0x39, Alt: 0x3A, Ctrl: 0x3B,
	F1: 0x7A, F2: 0x78, F3: 0x63, F4: 0x76, F5: 0x60, F6: 0x61, F7: 0x62, F8: 0x64, F9: 0x65,
	F10: 0x6D, F11: 0x67, F12: 0x6F, F13: 0x69, F14: 0x6B, F15: 0x71, F16: 0x6A, F17: 0x40,
	F18: 0x4F, F19: 0x50, F20: 0x5A,
	Insert: 0x72, Home: 0x73, PageUp: 0x74, Delete: 0x75, End: 0x77, PageDown: 0x79,
	Left: 0x7B, Right: 0x7C, Down: 0x7D, Up: 0x7E,
	PrintScreen: 0x69, Pause: 0x71,
	NumDecimal: 0x41, NumMultiply: 0x43, NumAdd: 0x45, NumDivide: 0x4B, NumEnter: 0x4C, NumSubtract: 0x4E,
	Num0: 0x52, Num1: 0x53, Num2: 0x54, Num3: 0x55, Num4: 0x56, Num5: 0x57, Num6: 0x58, Num7: 0x59,
	Num8: 0x5B, Num9: 0x5C,
}
