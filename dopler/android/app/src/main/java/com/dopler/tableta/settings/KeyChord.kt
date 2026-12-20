package com.dopler.tableta.settings

import com.dopler.tableta.net.Wire

/**
 * Atajos de teclado como texto ("mod+shift+z"). La PC es la que los
 * interpreta (pc/internal/keys); aquí se validan con la misma tabla de
 * nombres para avisar antes de enviar algo que la PC rechazaría. Una prueba
 * compara esta tabla con protocolo/teclas.json, generado desde Go.
 */
object KeyChord {
    const val MAX_KEYS = 6

    private val names = HashMap<String, String>()
    private val modifiers = listOf("Ctrl", "Alt", "Shift", "Meta")
    val modAliases = listOf("mod", "primary", "principal", "cmdorctrl", "ctrlocmd")

    init {
        for (c in 'A'..'Z') reg(c.toString(), c.lowercase())
        for (d in 0..9) {
            reg("$d", "$d")
            reg("Num$d", "num$d", "numpad$d", "kp$d")
        }
        for (i in 1..24) reg("F$i", "f$i")
        reg("Ctrl", "ctrl", "control", "ctl", "strg")
        reg("Shift", "shift", "mayús", "mayus", "may", "mayúsculas", "mayusculas")
        reg("Alt", "alt", "option", "opt", "opción", "opcion", "⌥")
        reg("Meta", "meta", "win", "windows", "super", "cmd", "command", "comando", "⌘", "logo")
        reg("Espacio", "space", "espacio", "spc", "barra espaciadora")
        reg("Enter", "enter", "return", "intro", "entrar", "ret")
        reg("Tab", "tab", "tabulador")
        reg("Esc", "esc", "escape")
        reg("Retroceso", "backspace", "retroceso", "bksp", "borrar")
        reg("Supr", "delete", "del", "supr", "suprimir")
        reg("Insert", "insert", "ins", "insertar")
        reg("Inicio", "home", "inicio")
        reg("Fin", "end", "fin")
        reg("RePág", "pageup", "pgup", "repág", "repag", "re pág")
        reg("AvPág", "pagedown", "pgdn", "pgdown", "avpág", "avpag", "av pág")
        reg("↑", "up", "arriba", "flecha arriba", "uparrow")
        reg("↓", "down", "abajo", "flecha abajo", "downarrow")
        reg("←", "left", "izquierda", "izq", "flecha izquierda", "leftarrow")
        reg("→", "right", "derecha", "der", "flecha derecha", "rightarrow")
        reg("BloqMayús", "capslock", "caps", "bloqmayús", "bloqmayus")
        reg("ImprPant", "printscreen", "prtsc", "print", "imprpant")
        reg("Pausa", "pause", "pausa", "break")
        reg("Menú", "menu", "menú", "apps", "contextmenu")
        reg("-", "-", "minus", "menos", "guion", "guión")
        reg("=", "=", "equal", "equals", "igual", "plus", "más", "mas")
        reg("[", "[", "leftbracket", "lbracket", "bracketleft")
        reg("]", "]", "rightbracket", "rbracket", "bracketright")
        reg(";", ";", "semicolon", "puntoycoma")
        reg("'", "'", "quote", "apostrophe", "apóstrofo", "comilla")
        reg("`", "`", "grave", "backtick", "tilde")
        reg("\\", "\\", "backslash", "barrainvertida")
        reg(",", ",", "comma", "coma")
        reg(".", ".", "period", "dot", "punto")
        reg("/", "/", "slash", "barra")
        reg("Num+", "numadd", "numplus", "kpplus", "nummas")
        reg("Num-", "numsub", "numsubtract", "numminus", "kpminus", "nummenos")
        reg("Num*", "nummul", "nummultiply", "kpmultiply", "numasterisco")
        reg("Num/", "numdiv", "numdivide", "kpdivide")
        reg("Num.", "numdec", "numdecimal", "kpdecimal", "numpunto")
        reg("NumEnter", "numenter", "kpenter")
    }

    private fun reg(display: String, vararg aliases: String) {
        for (a in aliases) names[a] = display
        names[display.lowercase()] = display
    }

    /** Nombres aceptados que se pueden escribir en un atajo (para la prueba contra Go). */
    fun acceptedNames(): Set<String> = names.keys.filterTo(HashSet()) { !it.contains('+') }

    /** Resultado de interpretar un atajo: teclas en el orden en que se presionan. */
    class Parsed(val keys: List<String>)

    class Invalid(message: String) : Exception(message)

    /** Igual que keys.Parse en Go. "mod" queda como "Mod" (Ctrl o Cmd según la PC). */
    fun parse(chord: String): Parsed {
        var s = chord.trim().lowercase()
        if (s.isEmpty()) throw Invalid("El atajo está vacío.")
        if (s == "+") s = "plus" else if (s.endsWith("++")) s = s.dropLast(2) + "+plus"
        val mods = BooleanArray(5) // Ctrl, Alt, Shift, Meta, Mod
        val rest = ArrayList<String>()
        for (raw in s.split('+')) {
            val tok = raw.trim()
            if (tok.isEmpty()) throw Invalid("Atajo inválido: «$chord».")
            if (tok in modAliases) {
                mods[4] = true
                continue
            }
            val k = names[tok] ?: throw Invalid("No conozco la tecla «${raw.trim()}».")
            val mi = modifiers.indexOf(k)
            if (mi >= 0) {
                mods[mi] = true
                continue
            }
            if (k !in rest) rest += k
        }
        val out = ArrayList<String>()
        if (mods[4]) out += "Mod"
        for (i in modifiers.indices) if (mods[i]) out += modifiers[i]
        out += rest
        if (out.size > MAX_KEYS) throw Invalid("Demasiadas teclas (máximo $MAX_KEYS).")
        return Parsed(out)
    }

    /** null si el atajo es válido; si no, el motivo. */
    fun validate(chord: String): String? = try {
        parse(chord)
        null
    } catch (e: Invalid) {
        e.message
    }

    /** Texto bonito para mostrar: "Ctrl+Shift+Z" (o "Cmd+Shift+Z" en Mac). */
    fun pretty(chord: String, os: Int = Wire.OS_OTHER): String {
        val p = try {
            parse(chord)
        } catch (e: Invalid) {
            return chord
        }
        val mac = os == Wire.OS_MAC
        return p.keys.joinToString("+") { k ->
            when (k) {
                "Mod" -> if (mac) "Cmd" else "Ctrl"
                "Meta" -> when (os) {
                    Wire.OS_MAC -> "Cmd"
                    Wire.OS_WINDOWS -> "Win"
                    else -> "Super"
                }
                "Alt" -> if (mac) "Option" else "Alt"
                else -> k
            }
        }
    }

    /** Ejemplos para el editor. */
    val examples = listOf("b", "e", "mod+z", "mod+shift+z", "mod+s", "espacio", "[", "]", "mod+=", "mod+-", "shift", "alt", "f5")
}
