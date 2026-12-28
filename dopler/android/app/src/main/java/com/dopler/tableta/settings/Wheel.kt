package com.dopler.tableta.settings

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Lo que se ve en una ranura de la rueda: un icono de la biblioteca (por su
 * id, ver ui.icons.WheelIcons), un emoji o un texto corto. Los iconos y los
 * textos se dibujan en blanco: la rueda no tiene paletas de colores.
 */
data class SlotIcon(val type: Type, val value: String) {
    enum class Type(val key: String) { ICON("icon"), EMOJI("emoji"), TEXT("text") }

    /** «icon:brush», «emoji:⭐», «text:Esc». */
    fun encode(): String = "${type.key}:$value"

    companion object {
        const val MAX_TEXT = 4

        /**
         * Iconos que ya no están en la biblioteca: las paletas de colores, que
         * quitó 1.3.1. Se leen como «sin icono» y la ranura toma el de su acción.
         */
        private val REMOVED_ICONS = setOf("palette", "color_lens")

        fun icon(id: String) = SlotIcon(Type.ICON, id)

        fun decode(s: String?): SlotIcon? {
            if (s.isNullOrBlank()) return null
            val i = s.indexOf(':')
            if (i <= 0 || i == s.length - 1) return null
            val v = s.substring(i + 1)
            return when (s.substring(0, i)) {
                "icon" -> if (v in REMOVED_ICONS) null else SlotIcon(Type.ICON, v.take(40))
                "emoji" -> SlotIcon(Type.EMOJI, v.take(16))
                "text" -> SlotIcon(Type.TEXT, v.take(MAX_TEXT))
                else -> null
            }
        }
    }
}

/** Una ranura: qué hace, cómo se ve y su nombre (aparece al tocarla). */
data class WheelSlot(val action: Action, val icon: SlotIcon, val name: String) {
    val isEmpty: Boolean get() = action == Action.None

    companion object {
        val EMPTY = WheelSlot(Action.None, SlotIcon.icon(""), "")
    }
}

enum class Ring { INNER, OUTER }

/** Una ranura de la rueda: anillo y posición (0 = arriba, en el sentido del reloj). */
data class SlotRef(val ring: Ring, val index: Int)

/** La rueda de 4 dedos: un anillo interior y uno exterior de ranuras. */
data class WheelConfig(val inner: List<WheelSlot>, val outer: List<WheelSlot>) {

    fun ring(r: Ring): List<WheelSlot> = if (r == Ring.INNER) inner else outer

    operator fun get(ref: SlotRef): WheelSlot? = ring(ref.ring).getOrNull(ref.index)

    fun with(ref: SlotRef, slot: WheelSlot): WheelConfig {
        val list = ring(ref.ring)
        if (ref.index !in list.indices) return this
        val changed = list.toMutableList().also { it[ref.index] = slot }
        return if (ref.ring == Ring.INNER) copy(inner = changed) else copy(outer = changed)
    }

    /** Cambia cuántas ranuras tiene cada anillo (las nuevas quedan vacías). */
    fun resized(innerCount: Int, outerCount: Int): WheelConfig = WheelConfig(
        fit(inner, innerCount.coerceIn(MIN_INNER, MAX_INNER)),
        fit(outer, outerCount.coerceIn(MIN_OUTER, MAX_OUTER)),
    )

    companion object {
        const val MIN_INNER = 1
        const val MAX_INNER = 6
        const val MIN_OUTER = 4
        const val MAX_OUTER = 12

        private fun fit(list: List<WheelSlot>, n: Int): List<WheelSlot> =
            if (list.size >= n) list.take(n) else list + List(n - list.size) { WheelSlot.EMPTY }
    }
}

/** La rueda se guarda como JSON: {"v":1,"inner":[{"a":"keys:b","i":"icon:brush","c":-1,"n":"Pincel"}],"outer":[...]}. */
object WheelJson {
    fun encode(w: WheelConfig): String = JSONObject()
        .put("v", 1)
        .put("inner", ring(w.inner))
        .put("outer", ring(w.outer))
        .toString()

    private fun ring(list: List<WheelSlot>): JSONArray {
        val arr = JSONArray()
        for (s in list) {
            val o = JSONObject().put("a", s.action.encode())
            if (!s.isEmpty) o.put("i", s.icon.encode()).put("n", s.name)
            arr.put(o)
        }
        return arr
    }

    fun decode(s: String?): WheelConfig? {
        if (s.isNullOrBlank()) return null
        return try {
            val o = JSONObject(s)
            val inner = ring(o.optJSONArray("inner"), WheelConfig.MAX_INNER)
            val outer = ring(o.optJSONArray("outer"), WheelConfig.MAX_OUTER)
            WheelConfig(inner, outer).resized(inner.size, outer.size)
        } catch (e: JSONException) {
            null
        }
    }

    private fun ring(arr: JSONArray?, max: Int): List<WheelSlot> {
        if (arr == null) return emptyList()
        val out = ArrayList<WheelSlot>()
        for (i in 0 until minOf(arr.length(), max)) {
            val o = arr.optJSONObject(i)
            val action = if (o == null) Action.None else Action.decode(o.optString("a"))
            out += if (o == null || action == Action.None || action == Action.Menu) {
                WheelSlot.EMPTY
            } else {
                // El color que guardaba Dopler 1.3.0 («c») ya no se usa.
                val icon = SlotIcon.decode(o.optString("i")) ?: Wheels.defaultIcon(action)
                WheelSlot(action, icon, o.optString("n").trim().take(40))
            }
        }
        return out
    }
}

/** Ruedas iniciales e iconos de cada acción. */
object Wheels {
    const val INNER = 3
    const val OUTER = 8

    /** La rueda inicial de un programa: sus herramientas más usadas. */
    fun forPreset(p: Preset): WheelConfig {
        fun pick(ids: List<String>) = ids.map { id ->
            val key = if (':' in id) id else "icon:$id"
            p.items.firstOrNull { it.icon == key }?.let(::fromItem) ?: WheelSlot.EMPTY
        }
        return WheelConfig(pick(p.wheelInner), pick(p.wheelOuter)).resized(INNER, OUTER)
    }

    fun fromItem(m: MenuItem): WheelSlot =
        WheelSlot(m.action, SlotIcon.decode(m.icon) ?: defaultIcon(m.action), m.label)

    /** El icono de una acción cuando no se eligió otro. */
    fun defaultIcon(a: Action): SlotIcon = SlotIcon.icon(
        when (a) {
            Action.Undo -> "undo"
            Action.Redo -> "redo"
            Action.EraserToggle -> "eraser"
            Action.TouchToggle -> "touch_off"
            Action.NextMonitor -> "monitor"
            Action.MirrorToggle -> "pc_screen"
            Action.OpenSettings -> "settings"
            Action.Disconnect -> "disconnect"
            Action.Grid -> "grid_menu"
            Action.Menu -> "more"
            is Action.Keys, is Action.Hold -> "keyboard"
            Action.None -> ""
        },
    )

    /** Acciones de Dopler que se pueden poner en la rueda. */
    val doplerActions: List<Pair<String, Action>> = listOf(
        "Lápiz borrador sí/no" to Action.EraserToggle,
        "Tacto en la PC sí/no" to Action.TouchToggle,
        "Pantalla de la PC sí/no" to Action.MirrorToggle,
        "Cambiar de monitor" to Action.NextMonitor,
        "Menú de botones" to Action.Grid,
        "Ajustes de Dopler" to Action.OpenSettings,
        "Desconectar" to Action.Disconnect,
    )
}

/** Tamaño de la rueda en la pantalla. */
enum class WheelSize(val label: String, val scale: Float) {
    SMALL("Chica", 0.82f),
    MEDIUM("Mediana", 1f),
    LARGE("Grande", 1.2f),
}

/** Estilo de los iconos de la biblioteca. */
enum class IconStyle(val label: String) {
    ROUNDED("Redondeado"),
    FILLED("Relleno"),
    OUTLINED("Contorno"),
    TWO_TONE("Dos tonos"),
}
