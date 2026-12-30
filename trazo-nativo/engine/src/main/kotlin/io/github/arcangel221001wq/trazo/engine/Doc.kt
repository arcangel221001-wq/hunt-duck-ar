package io.github.arcangel221001wq.trazo.engine

import java.util.concurrent.atomic.AtomicLong

/** Modos de mezcla de capa (mismos nombres que la versión completa, para abrir y guardar .trazo). */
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
        set(v) { if (v !== field) { field = v; maskVersion++ } }
    var maskOn = true

    /**
     * De dónde salen sus píxeles en la versión completa (el texto o la escena 3D que se puede volver a editar allá). Vale
     * mientras los píxeles sean los suyos: si aquí se cambian, se quita (y al deshacer vuelve).
     */
    var source: String? = null
    /** Otros datos de la versión completa que aquí no se usan (estilos de capa…): se guardan tal cual. */
    var extra: String? = null

    /**
     * Cuál es este contenido (para guardar, para la miniatura…): es otra cada vez que cambian sus píxeles, y no se repite en ninguna
     * capa ni en ningún cuadro. Donde esté la misma, los píxeles son los mismos.
     */
    var version = nextVersion()
        private set
    /** Sube cada vez que cambia la máscara. */
    var maskVersion = 1L
        private set

    /**
     * Lo que tiene en cada cuadro de la animación, por el número del cuadro (en el que falta, nada). null: es fija, tiene lo mismo en
     * todos. En el cuadro que se ve vale lo que está en [tex]: lo de aquí puede ser lo que tenía antes de cambiarla.
     */
    var cels: Map<Int, Cel>? = null
        internal set
    /** Es el video sobre el que se dibuja: no se ve en el papel cebolla. */
    var video = false
    /** Lo último que se guardó o se trajo de ella. Mientras tenga la misma versión, es igual a [tex]. */
    internal var home: Cel? = null

    val animated get() = cels != null

    /** La máscara, si se está usando. */
    val shownMask get() = if (maskOn) mask else null
    /** Memoria de la GPU que ocupa. */
    val bytes: Long get() = tex.bytes + (mask?.bytes ?: 0L)

    fun touch() { version = nextVersion() }
    /** Sus píxeles volvieron a ser los de la versión [v]. */
    internal fun back(v: Long) { version = v }
    /** Pasa a tener lo de [c], que está en [t]. */
    internal fun show(c: Cel, t: Tex) { tex = t; source = c.source; version = c.version; home = c }
    fun touchMask() { maskVersion++ }
    fun release() { tex.release(); mask?.release() }

    companion object {
        private val versions = AtomicLong()
        internal fun nextVersion() = versions.incrementAndGet()
    }
}

/** Documento en la GPU. Sus métodos se llaman solo desde el hilo de dibujo. */
class Doc(private val g: Gfx, w: Int, h: Int) {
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
    var created = System.currentTimeMillis()
    val layers = ArrayList<Layer>()
    /** La capa activa (su lugar en [layers]). */
    var cur = 0
    /**
     * Sube cuando un paso cambia más de una capa, o una capa entera (combinar, voltear, cortar y pegar…). Quien lee las capas de a
     * una, como al guardar, sabe así que lo que leyó antes no va con lo de después.
     */
    var epoch = 0L
        internal set
    /** Los cuadros, si es una animación. */
    var anim: Anim? = null
        internal set
    private var nextId = 1
    private var nextFrame = 1

    /** Ya tiene capas (recién creado, o a medio abrir, todavía no). */
    val ready get() = layers.isNotEmpty()
    val curLayer: Layer get() = layers[cur.coerceIn(0, maxOf(0, layers.size - 1))]
    val full get() = IRect(0, 0, w, h)
    /** El píxel (x, y) está en el lienzo. */
    fun contains(x: Int, y: Int) = x in 0 until w && y in 0 until h

    fun newLayer(name: String): Layer = Layer(nextId++, name, g.tex(w, h).also { it.clear() })
    fun newFrame(hold: Int = 1) = Frame(nextFrame++, hold)

    fun nextLayerName(): String {
        var n = layers.size + 1
        while (layers.any { it.name == "Capa $n" }) n++
        return "Capa $n"
    }

    fun layer(id: Int) = layers.firstOrNull { it.id == id }

    /**
     * La capa que recorta a la que está en [i] (la primera sin recorte hacia abajo), o null si esa no es máscara de recorte
     * o no tiene ninguna debajo.
     */
    fun baseOf(i: Int): Layer? {
        if (!layers[i].clip) return null
        for (j in i - 1 downTo 0) if (!layers[j].clip || j == 0) return layers[j]
        return null
    }

    /** El lugar encima de la capa activa y de las máscaras de recorte que tenga encima (metida entre ellas, las recortaría la capa nueva). */
    fun aboveGroup(): Int { var i = cur + 1; while (i < layers.size && layers[i].clip) i++; return i }

    /** El lienzo pasa a medir [nw] × [nh] (las texturas las cambia quien llama). */
    internal fun resizeTo(nw: Int, nh: Int) { w = nw; h = nh }

    fun release() { layers.forEach { it.release() }; layers.clear(); anim = null }

    val paperR get() = Rgb.r(paper)
    val paperG get() = Rgb.g(paper)
    val paperB get() = Rgb.b(paper)
}
