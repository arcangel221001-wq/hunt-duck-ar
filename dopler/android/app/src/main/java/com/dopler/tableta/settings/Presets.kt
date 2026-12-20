package com.dopler.tableta.settings

import org.json.JSONArray
import org.json.JSONObject

/** Un botón del menú rápido. */
data class MenuItem(val label: String, val action: Action)

/** Perfil de un programa de dibujo: deshacer, rehacer y el menú inicial. */
class Preset(
    val id: String,
    val name: String,
    val undo: String,
    val redo: String,
    val items: List<MenuItem>,
)

object Presets {
    private fun k(label: String, chord: String) = MenuItem(label, Action.Keys(chord))
    private fun h(label: String, chord: String) = MenuItem(label, Action.Hold(chord))
    private val undo = MenuItem("Deshacer", Action.Undo)
    private val redo = MenuItem("Rehacer", Action.Redo)

    val PHOTOSHOP = Preset(
        "photoshop", "Photoshop", "mod+z", "mod+shift+z",
        listOf(
            k("Pincel", "b"), k("Borrador", "e"), k("Lazo", "l"), k("Mover", "v"),
            k("Cuentagotas", "i"), k("Bote / degradado", "g"), h("Mano (mantener)", "espacio"), k("Rotar vista", "r"),
            k("Pincel −", "["), k("Pincel +", "]"), k("Zoom +", "mod+="), k("Zoom −", "mod+-"),
            k("Ajustar a pantalla", "mod+0"), k("Nueva capa", "mod+shift+alt+n"), k("Transformar", "mod+t"), k("Deseleccionar", "mod+d"),
            k("Intercambiar colores", "x"), k("Guardar", "mod+s"), undo, redo,
        ),
    )

    val KRITA = Preset(
        "krita", "Krita", "mod+z", "mod+shift+z",
        listOf(
            k("Pincel", "b"), k("Modo borrador", "e"), k("Mover", "t"), k("Transformar", "mod+t"),
            k("Relleno", "f"), k("Cuentagotas", "p"), k("Selección rect.", "mod+r"), k("Deseleccionar", "mod+shift+a"),
            h("Mano (mantener)", "espacio"), k("Pincel −", "["), k("Pincel +", "]"), k("Espejo de vista", "m"),
            k("Girar ⟲", "4"), k("Girar ⟳", "6"), k("Quitar giro", "5"), k("Zoom +", "="),
            k("Zoom −", "-"), k("Nueva capa", "insert"), k("Intercambiar colores", "x"), k("Guardar", "mod+s"),
            undo, redo,
        ),
    )

    val CLIP_STUDIO = Preset(
        "clipstudio", "Clip Studio Paint", "mod+z", "mod+y",
        listOf(
            k("Pluma / lápiz", "p"), k("Pincel", "b"), k("Borrador", "e"), k("Selección", "m"),
            k("Mover capa", "k"), k("Cuentagotas", "i"), k("Relleno", "g"), h("Mano (mantener)", "espacio"),
            k("Pincel −", "["), k("Pincel +", "]"), k("Zoom +", "mod+="), k("Zoom −", "mod+-"),
            k("Ajustar a pantalla", "mod+0"), k("Transformar", "mod+t"), k("Deseleccionar", "mod+d"), k("Nueva capa", "mod+shift+n"),
            k("Intercambiar colores", "x"), k("Guardar", "mod+s"), undo, redo,
        ),
    )

    val MEDIBANG = Preset(
        "medibang", "MediBang Paint", "mod+z", "mod+y",
        listOf(
            k("Pincel", "b"), k("Borrador", "e"), h("Mano (mantener)", "espacio"), k("Guardar", "mod+s"),
            k("Copiar", "mod+c"), k("Pegar", "mod+v"), k("Seleccionar todo", "mod+a"), undo, redo,
        ),
    )

    val GIMP = Preset(
        "gimp", "GIMP", "mod+z", "mod+y",
        listOf(
            k("Pincel", "p"), k("Lápiz", "n"), k("Borrador", "shift+e"), k("Mover", "m"),
            k("Selección rect.", "r"), k("Selección libre", "f"), k("Cuentagotas", "o"), k("Relleno", "shift+b"),
            h("Mano (mantener)", "espacio"), k("Pincel −", "["), k("Pincel +", "]"), k("Zoom 100 %", "1"),
            k("Ajustar a ventana", "mod+shift+j"), k("Nueva capa", "mod+shift+n"), k("Deseleccionar", "mod+shift+a"), k("Intercambiar colores", "x"),
            k("Colores por defecto", "d"), k("Guardar", "mod+s"), undo, redo,
        ),
    )

    val GENERIC = Preset(
        "generico", "Genérico", "mod+z", "mod+y",
        listOf(
            k("Copiar", "mod+c"), k("Pegar", "mod+v"), k("Cortar", "mod+x"), k("Seleccionar todo", "mod+a"),
            k("Guardar", "mod+s"), k("Zoom +", "mod+="), k("Zoom −", "mod+-"), k("Esc", "esc"),
            k("Enter", "enter"), k("Supr", "supr"), h("Espacio (mantener)", "espacio"), h("Shift (mantener)", "shift"),
            h("Ctrl (mantener)", "ctrl"), h("Alt (mantener)", "alt"), undo, redo,
        ),
    )

    val all = listOf(PHOTOSHOP, KRITA, CLIP_STUDIO, MEDIBANG, GIMP, GENERIC)

    fun byId(id: String?): Preset = all.firstOrNull { it.id == id } ?: PHOTOSHOP
}

/** El menú se guarda como JSON: [{"label":"Pincel","action":"keys:b"}, ...]. */
object MenuJson {
    fun encode(items: List<MenuItem>): String {
        val arr = JSONArray()
        for (it in items) arr.put(JSONObject().put("label", it.label).put("action", it.action.encode()))
        return arr.toString()
    }

    fun decode(s: String?): List<MenuItem>? {
        if (s.isNullOrBlank()) return null
        return try {
            val arr = JSONArray(s)
            val out = ArrayList<MenuItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val label = o.optString("label").trim()
                val action = Action.decode(o.optString("action"))
                if (label.isEmpty() || action == Action.None) continue
                out += MenuItem(label.take(40), action)
            }
            out
        } catch (e: org.json.JSONException) {
            null
        }
    }
}
