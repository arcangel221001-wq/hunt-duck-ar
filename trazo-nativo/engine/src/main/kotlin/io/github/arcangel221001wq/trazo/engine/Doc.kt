package io.github.arcangel221001wq.trazo.engine

/** Modos de mezcla de capa (mismos nombres que la versión web, para abrir y guardar .trazo). */
enum class Blend(val key: String, val label: String, val code: Int) {
    NORMAL("source-over", "Normal", 0),
    MULTIPLY("multiply", "Multiplicar", 1),
    SCREEN("screen", "Trama", 2),
    OVERLAY("overlay", "Superponer", 3),
    DARKEN("darken", "Oscurecer", 4),
    LIGHTEN("lighten", "Aclarar", 5),
    DODGE("color-dodge", "Sobreexponer color", 6),
    BURN("color-burn", "Subexponer color", 7),
    SOFT("soft-light", "Luz suave", 8),
    HARD("hard-light", "Luz fuerte", 9),
    DIFFERENCE("difference", "Diferencia", 10),
    EXCLUSION("exclusion", "Exclusión", 11),
    HUE("hue", "Tono", 12),
    SATURATION("saturation", "Saturación", 13),
    COLOR("color", "Color", 14),
    LUMINOSITY("luminosity", "Luminosidad", 15);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

class Layer(val id: Int, var name: String, var tex: Tex) {
    var opacity = 1f
    var visible = true
    var blend = Blend.NORMAL
    /** Bloquear transparencia: se pinta solo donde ya hay color. */
    var lockAlpha = false
    /** Máscara de recorte: se ve solo dentro de la capa de abajo. */
    var clip = false
    /** Bloqueada: no se puede pintar ni cambiar su contenido. */
    var locked = false
    /** Máscara de capa (blanco con alfa = visible) y si está activa. */
    var mask: Tex? = null
    var maskOn = true
    /** Datos de la versión web que aquí no se editan (texto, estilos, 3D): se guardan tal cual. */
    var extra: String? = null
    /** Sube cada vez que cambian sus píxeles (para guardar y para la miniatura). */
    var version = 1L
    var savedVersion = 0L
    /** La máscara ya está guardada (las máscaras todavía no se editan aquí). */
    var maskSaved = false

    fun touch() { version++ }
}

/** Documento en la GPU. Sus métodos se llaman solo desde el hilo de dibujo. */
class Doc(val gl: GL, w: Int, h: Int) {
    var w = w
        private set
    var h = h
        private set
    var id = ""
    var name = "Sin título"
    var dpi = 72f
    /** Color del papel (RGB) y si se ve; sin papel, el fondo es transparente. */
    var paper = 0xFFFFFF
    var paperOn = true
    val layers = ArrayList<Layer>()
    var cur = 0
    private var nextId = 1
    var created = System.currentTimeMillis()
    /** Sube con cualquier cambio de capas o propiedades (no de píxeles). */
    var metaVersion = 1L
    var savedMetaVersion = 0L

    val curLayer get() = layers[cur.coerceIn(0, layers.size - 1)]

    fun newId() = nextId++
    fun noteId(id: Int) { if (id >= nextId) nextId = id + 1 }

    fun newLayer(name: String): Layer {
        val t = Tex(gl, w, h)
        t.clear()
        return Layer(newId(), name, t)
    }

    fun nextLayerName(): String {
        var n = layers.size + 1
        while (layers.any { it.name == "Capa $n" }) n++
        return "Capa $n"
    }

    fun indexOf(id: Int) = layers.indexOfFirst { it.id == id }
    fun layer(id: Int) = layers.firstOrNull { it.id == id }

    /** Cambia el tamaño en memoria (al abrir otro documento o cambiar el lienzo). */
    fun resizeTo(nw: Int, nh: Int) { w = nw; h = nh }

    fun release() { layers.forEach { it.tex.release(); it.mask?.release() }; layers.clear() }

    fun dirtyMeta() { metaVersion++ }
    val paperR get() = ((paper shr 16) and 255) / 255f
    val paperG get() = ((paper shr 8) and 255) / 255f
    val paperB get() = (paper and 255) / 255f
}
