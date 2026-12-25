package com.dopler.tableta.settings

import org.json.JSONArray
import org.json.JSONObject

/**
 * Un botón del menú de botones. [icon] es su icono para la rueda de 4 dedos
 * (ver [SlotIcon.decode]), o null para el de su acción.
 */
data class MenuItem(val label: String, val action: Action, val icon: String? = null)

/**
 * Perfil de un programa de dibujo: deshacer, rehacer, el menú inicial y qué
 * va en la rueda de 4 dedos ([wheelInner] y [wheelOuter]: iconos de [items]).
 */
class Preset(
    val id: String,
    val name: String,
    val undo: String,
    val redo: String,
    val items: List<MenuItem>,
    val wheelInner: List<String> = listOf("brush", "eraser", "eyedropper"),
    val wheelOuter: List<String> = listOf("lasso", "move", "transform", "fill", "hand", "zoom_in", "zoom_out", "layer_add"),
)

object Presets {
    private fun k(label: String, chord: String, icon: String) = MenuItem(label, Action.Keys(chord), iconKey(icon))
    private fun h(label: String, chord: String, icon: String) = MenuItem(label, Action.Hold(chord), iconKey(icon))
    private fun iconKey(id: String) = if (':' in id) id else "icon:$id"
    private val undo = MenuItem("Deshacer", Action.Undo, "icon:undo")
    private val redo = MenuItem("Rehacer", Action.Redo, "icon:redo")

    val PHOTOSHOP = Preset(
        "photoshop", "Photoshop", "mod+z", "mod+shift+z",
        listOf(
            k("Pincel", "b", "brush"), k("Borrador", "e", "eraser"), k("Lazo", "l", "lasso"), k("Mover", "v", "move"),
            k("Cuentagotas", "i", "eyedropper"), k("Bote / degradado", "g", "fill"), h("Mano (mantener)", "espacio", "hand"), k("Rotar vista", "r", "rotate_view"),
            k("Pincel −", "[", "brush_smaller"), k("Pincel +", "]", "brush_bigger"), k("Zoom +", "mod+=", "zoom_in"), k("Zoom −", "mod+-", "zoom_out"),
            k("Ajustar a pantalla", "mod+0", "fit_screen"), k("Nueva capa", "mod+shift+alt+n", "layer_add"), k("Transformar", "mod+t", "transform"), k("Deseleccionar", "mod+d", "deselect"),
            k("Intercambiar colores", "x", "swap_colors"), k("Guardar", "mod+s", "save"), undo, redo,
        ),
    )

    val KRITA = Preset(
        "krita", "Krita", "mod+z", "mod+shift+z",
        listOf(
            k("Pincel", "b", "brush"), k("Modo borrador", "e", "eraser"), k("Mover", "t", "move"), k("Transformar", "mod+t", "transform"),
            k("Relleno", "f", "fill"), k("Cuentagotas", "p", "eyedropper"), k("Selección rect.", "mod+r", "select_rect"), k("Deseleccionar", "mod+shift+a", "deselect"),
            h("Mano (mantener)", "espacio", "hand"), k("Pincel −", "[", "brush_smaller"), k("Pincel +", "]", "brush_bigger"), k("Espejo de vista", "m", "mirror"),
            k("Girar ⟲", "4", "rotate_left"), k("Girar ⟳", "6", "rotate_right"), k("Quitar giro", "5", "rotate_reset"), k("Zoom +", "=", "zoom_in"),
            k("Zoom −", "-", "zoom_out"), k("Nueva capa", "insert", "layer_add"), k("Intercambiar colores", "x", "swap_colors"), k("Guardar", "mod+s", "save"),
            undo, redo,
        ),
        wheelOuter = listOf("select_rect", "move", "transform", "fill", "hand", "zoom_in", "zoom_out", "layer_add"),
    )

    val CLIP_STUDIO = Preset(
        "clipstudio", "Clip Studio Paint", "mod+z", "mod+y",
        listOf(
            k("Pluma / lápiz", "p", "pencil"), k("Pincel", "b", "brush"), k("Borrador", "e", "eraser"), k("Selección", "m", "select_rect"),
            k("Mover capa", "k", "move"), k("Cuentagotas", "i", "eyedropper"), k("Relleno", "g", "fill"), h("Mano (mantener)", "espacio", "hand"),
            k("Pincel −", "[", "brush_smaller"), k("Pincel +", "]", "brush_bigger"), k("Zoom +", "mod+=", "zoom_in"), k("Zoom −", "mod+-", "zoom_out"),
            k("Ajustar a pantalla", "mod+0", "fit_screen"), k("Transformar", "mod+t", "transform"), k("Deseleccionar", "mod+d", "deselect"), k("Nueva capa", "mod+shift+n", "layer_add"),
            k("Intercambiar colores", "x", "swap_colors"), k("Guardar", "mod+s", "save"), undo, redo,
        ),
        wheelInner = listOf("pencil", "brush", "eraser"),
        wheelOuter = listOf("select_rect", "move", "transform", "fill", "eyedropper", "hand", "zoom_in", "layer_add"),
    )

    val MEDIBANG = Preset(
        "medibang", "MediBang Paint", "mod+z", "mod+y",
        listOf(
            k("Pincel", "b", "brush"), k("Borrador", "e", "eraser"), h("Mano (mantener)", "espacio", "hand"), k("Guardar", "mod+s", "save"),
            k("Copiar", "mod+c", "copy"), k("Pegar", "mod+v", "paste"), k("Seleccionar todo", "mod+a", "select_all"), undo, redo,
        ),
        wheelInner = listOf("brush", "eraser", "hand"),
        wheelOuter = listOf("copy", "paste", "select_all", "save", "undo", "redo"),
    )

    val GIMP = Preset(
        "gimp", "GIMP", "mod+z", "mod+y",
        listOf(
            k("Pincel", "p", "brush"), k("Lápiz", "n", "pencil"), k("Borrador", "shift+e", "eraser"), k("Mover", "m", "move"),
            k("Selección rect.", "r", "select_rect"), k("Selección libre", "f", "lasso"), k("Cuentagotas", "o", "eyedropper"), k("Relleno", "shift+b", "fill"),
            h("Mano (mantener)", "espacio", "hand"), k("Pincel −", "[", "brush_smaller"), k("Pincel +", "]", "brush_bigger"), k("Zoom 100 %", "1", "text:1:1"),
            k("Ajustar a ventana", "mod+shift+j", "fit_screen"), k("Nueva capa", "mod+shift+n", "layer_add"), k("Deseleccionar", "mod+shift+a", "deselect"), k("Intercambiar colores", "x", "swap_colors"),
            k("Colores por defecto", "d", "default_colors"), k("Guardar", "mod+s", "save"), undo, redo,
        ),
        wheelOuter = listOf("lasso", "select_rect", "move", "fill", "hand", "text:1:1", "fit_screen", "layer_add"),
    )

    val GENERIC = Preset(
        "generico", "Genérico", "mod+z", "mod+y",
        listOf(
            k("Copiar", "mod+c", "copy"), k("Pegar", "mod+v", "paste"), k("Cortar", "mod+x", "cut"), k("Seleccionar todo", "mod+a", "select_all"),
            k("Guardar", "mod+s", "save"), k("Zoom +", "mod+=", "zoom_in"), k("Zoom −", "mod+-", "zoom_out"), k("Esc", "esc", "text:Esc"),
            k("Enter", "enter", "enter"), k("Supr", "supr", "text:Supr"), h("Espacio (mantener)", "espacio", "space"), h("Shift (mantener)", "shift", "shift"),
            h("Ctrl (mantener)", "ctrl", "ctrl"), h("Alt (mantener)", "alt", "alt"), undo, redo,
        ),
        wheelInner = listOf("undo", "redo", "save"),
        wheelOuter = listOf("copy", "paste", "cut", "select_all", "zoom_in", "zoom_out", "text:Esc", "enter"),
    )

    val all = listOf(PHOTOSHOP, KRITA, CLIP_STUDIO, MEDIBANG, GIMP, GENERIC)

    fun byId(id: String?): Preset = all.firstOrNull { it.id == id } ?: PHOTOSHOP
}

/** El menú se guarda como JSON: [{"label":"Pincel","action":"keys:b"}, ...]. */
object MenuJson {
    fun encode(items: List<MenuItem>): String {
        val arr = JSONArray()
        for (it in items) {
            val o = JSONObject().put("label", it.label).put("action", it.action.encode())
            if (it.icon != null) o.put("icon", it.icon)
            arr.put(o)
        }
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
                out += MenuItem(label.take(40), action, o.optString("icon").takeIf { it.isNotBlank() })
            }
            out
        } catch (e: org.json.JSONException) {
            null
        }
    }
}
