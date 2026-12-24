package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Pinta muestras de pinceles para la interfaz. Guarda lo necesario para los últimos tamaños pedidos (se repiten mucho). */
internal class BrushSampler(private val e: Engine) {
    private val g = e.g
    private val renderers = LinkedHashMap<Pair<Int, Int>, StrokeRenderer>()

    private fun renderer(w: Int, h: Int): StrokeRenderer {
        val r = renderers.remove(w to h) ?: StrokeRenderer(g)
        renderers[w to h] = r
        while (renderers.size > 3) renderers.remove(renderers.keys.first())?.release()
        r.ensure(w, h)
        return r
    }

    fun sample(s0: BrushSettings, kind: BrushKind, w: Int, h: Int, rgb: Int, strokes: List<List<PenPoint>>, seed: Long, boost: Boolean): ByteBuffer {
        val r = renderer(w, h)
        // en una muestra el pincel no puede ser más grande que el dibujo
        val s = s0.copy(size = s0.size.coerceAtMost(h * .5f))
        val style = StrokeStyle("", kind, s, rgb, if (kind == BrushKind.SMUDGE) null else e.textures.tip(s.tip),
            if (kind == BrushKind.SMUDGE) null else e.textures.grain(s), gamma = e.gamma, seed = seed)
        val px = g.scope {
            val t = tex(w, h)
            background(t, kind, rgb)
            val layer = Layer(-7, "muestra", t)
            for (path in strokes) {
                if (path.isEmpty()) continue
                r.begin(layer, style, path[0])
                for (i in 1 until path.size) r.move(path[i])
                r.end()?.before?.release()
            }
            t.read()
        }
        if (boost && kind == BrushKind.PAINT) strengthen(px)
        return px
    }

    /** El borrador se ve sobre una franja de tinta, y el dedo sobre franjas de colores. */
    private fun background(t: Tex, kind: BrushKind, rgb: Int) {
        t.clear()
        fun band(x0: Int, x1: Int, c: Int) = t.clear(IRect(x0, t.h / 5, x1, t.h - t.h / 5), Rgb.r(c), Rgb.g(c), Rgb.b(c), 1f)
        when (kind) {
            BrushKind.PAINT -> {}
            BrushKind.ERASE -> band(0, t.w, rgb)
            BrushKind.SMUDGE -> {
                val cols = intArrayOf(0xFF5A36, 0x3B85FF, rgb, 0xFAC733)
                for (i in 0 until 8) band(i * t.w / 8, (i + 1) * t.w / 8, cols[i % 4])
            }
        }
    }

    /** Un pincel muy tenue (que se usa a pasadas) casi no se vería: se refuerza para que se note su forma. */
    private fun strengthen(px: ByteBuffer) {
        val n = px.capacity()
        var top = 0
        for (i in 3 until n step 4) top = max(top, px.get(i).toInt() and 255)
        if (top !in 1 until 140) return
        val k = min(140f / top, 40f)
        for (i in 0 until n) px.put(i, min(255f, (px.get(i).toInt() and 255) * k + .5f).toInt().toByte())
    }

    fun release() { renderers.values.forEach { it.release() }; renderers.clear() }
}

/**
 * Una muestra del pincel para la interfaz: los trazos [strokes] (px de la imagen) o, si no hay, una curva de ejemplo con la
 * presión subiendo y bajando, pintados con [s] en una imagen [w] × [h] con la tinta [rgb]. Devuelve RGBA premultiplicado (fila 0
 * arriba). [boost]: refuerza los pinceles muy tenues para que se vean.
 */
fun Engine.brushSample(s: BrushSettings, kind: BrushKind, w: Int, h: Int, rgb: Int, strokes: List<List<PenPoint>>? = null,
                       seed: Long = 3L, boost: Boolean = false): ByteBuffer =
    sampler.sample(s, kind, w, h, rgb, strokes ?: listOf(samplePath(w, h)), seed, boost)

/** La curva de ejemplo: una ese, con la presión subiendo y bajando. */
private fun samplePath(w: Int, h: Int): List<PenPoint> {
    val n = 90
    return List(n + 1) { i ->
        val u = i / n.toFloat()
        val p = (.25f + .75f * sin(u * PI).toFloat()).coerceIn(.05f, 1f)
        PenPoint(w * (.07f + .86f * u), h / 2f + sin(u * PI * 2).toFloat() * h * .2f, p, i * 8L)
    }
}
