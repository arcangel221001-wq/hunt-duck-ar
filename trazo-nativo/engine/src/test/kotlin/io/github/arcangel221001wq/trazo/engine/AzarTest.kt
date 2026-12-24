package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.sin

/**
 * Operaciones al azar, una detrás de otra. Lo que tiene que cumplirse siempre: deshacer todo vuelve exactamente al principio y
 * rehacer todo, al final; no se pierde ninguna textura; y si a mitad de algo la GPU se queda sin memoria, no cambia nada.
 */
class AzarTest {
    private val W = 96
    private val H = 72

    private fun art(rnd: Random): ByteBuffer {
        val b = ByteBuffer.allocateDirect(W * H * 4).order(ByteOrder.nativeOrder())
        val c = IntArray(3) { rnd.nextInt(256) }; val k = 3 + rnd.nextInt(20)
        for (y in 0 until H) for (x in 0 until W) {
            val a = if ((x / k + y / k) % 3 == 0) 0 else 100 + (x * 7 + y * 3) % 156
            for (i in 0..2) b.put((c[i] * a / 255).toByte()); b.put(a.toByte())
        }
        b.flip(); return b
    }

    private fun open(rnd: Random, gl: GL): Engine {
        val e = Engine(gl)
        val n = 1 + rnd.nextInt(3)
        e.loadDoc(W, H, List(n) { i ->
            LoadedLayer("c$i", .5f + rnd.nextFloat() / 2, true, Blend.entries[rnd.nextInt(16)], rnd.nextInt(4) == 0, i > 0 && rnd.nextBoolean(), art(rnd),
                if (rnd.nextInt(3) == 0) art(rnd) else null, extra = "x$i", source = if (rnd.nextInt(3) == 0) "s$i" else null)
        }, rnd.nextInt(n))
        e.view.s = 1f; e.view.x = 0f; e.view.y = 0f
        e.flushComposite()
        return e
    }

    private fun hash(b: ByteBuffer): Int { b.rewind(); return b.hashCode() }

    /** Todo lo que se puede deshacer (y lo que se ve). */
    private fun print(e: Engine): String {
        e.flushComposite()
        val d = e.doc
        return "${d.w}×${d.h} papel ${d.paper} ${d.paperOn} capa ${d.cur} sel ${e.sel.saved?.let { "${it.area} ${hash(it.tex.read())}" }} ve ${hash(e.comp.comp!!.read())}\n" +
            d.layers.joinToString("\n") { l -> "${l.id} ${LayerProps.of(l)} ${hash(l.tex.read())} ${l.mask?.let { hash(it.read()) }} ${l.source} ${l.extra}" }
    }

    private val W2 = 128f

    /** Una operación completa al azar. */
    private fun step(e: Engine, r: Random): String {
        fun x() = r.nextFloat() * W2 - 16f
        fun y() = r.nextFloat() * 100f - 14f
        val brush = Brushes.all[r.nextInt(Brushes.all.size)].id
        fun mode() = SelMode.entries[r.nextInt(SelMode.entries.size)].let { if (it == SelMode.INVERT) SelMode.ADD else it }
        e.color = r.nextInt(0x1000000); e.symmetry = Symmetry(r.nextInt(5), r.nextBoolean())
        when (r.nextInt(35)) {
            0, 1, 2 -> {
                if (e.strokeBegin(x(), y(), .8f, 0L, brush)) {
                    val cx = x(); val cy = y()
                    for (i in 1..12) { e.strokeMove(cx + i * 5f, cy + 20f * sin(i / 3f), .3f + r.nextFloat() * .7f, i * 8L); if (i % 4 == 0) e.flushComposite() }
                    if (r.nextInt(6) == 0) e.strokeCancel() else e.strokeEnd()
                }
                return "trazo $brush"
            }
            3 -> { e.shapeStroke(List(10) { P2(it * 9.0, 30 + 20 * sin(it.toDouble())) }, .7f, brush, pointed = r.nextBoolean()); e.flushComposite(); e.strokeEnd(); return "forma $brush" }
            4 -> { e.shapeFill(listOf(P2(x().toDouble(), 5.0), P2(90.0, y().toDouble()), P2(20.0, 60.0))); e.flushComposite(); e.strokeEnd(); return "forma rellena" }
            5 -> { Fill.at(e, x(), y(), e.color, r.nextInt(60), r.nextBoolean(), r.nextBoolean()); return "bote" }
            6 -> { val px = x(); val py = y(); repeat(3) { e.colorDrop(px, py, e.color, it * 9f, false); e.flushComposite() }; if (r.nextBoolean()) e.strokeEnd() else e.strokeCancel(); return "soltar color" }
            7 -> { e.selectRect(x(), y(), x(), y(), mode()); return "rectángulo" }
            8 -> { e.selectEllipse(x(), y(), x(), y(), mode(), final = false); e.flushComposite(); if (r.nextBoolean()) e.selectCommit() else e.selectCancel(); return "elipse a medias" }
            9 -> { e.selectAuto(x(), y(), r.nextFloat() * 60, mode()); return "automática" }
            10 -> { e.selectInvert(); return "invertir selección" }
            11 -> { e.selectNone(); return "deseleccionar" }
            12 -> { e.selectFeather(r.nextFloat() * 20); return "desvanecer" }
            13 -> { e.selectFromLayer(e.doc.layers[r.nextInt(e.doc.layers.size)].id, mode()); return "seleccionar capa" }
            14 -> { e.copySelection(r.nextBoolean()); e.paste(); return "copiar y pegar" }
            15 -> { e.cutAndPaste(); return "cortar y pegar" }
            16 -> { e.cutSelection(); return "cortar" }
            17, 18 -> {
                val k = AdjKind.entries[r.nextInt(AdjKind.entries.size)]
                if (e.adjustBegin(k)) { repeat(2) { e.adjustSet(AdjParams(r.nextFloat(), FloatArray(4) { r.nextFloat() - .5f })); e.flushComposite() }; e.adjustEnd(r.nextInt(5) != 0) }
                return "ajuste $k"
            }
            19, 20 -> {
                val q = e.transformBegin()
                if (q != null) { e.transformSmooth(r.nextBoolean()); repeat(2) { e.transformSet(FloatArray(8) { i -> q[i] * (.6f + r.nextFloat() * .1f) + r.nextFloat() * 12 }); e.flushComposite() }; e.transformEnd(r.nextInt(5) != 0) }
                return "transformar"
            }
            21 -> { e.addLayer(); return "capa nueva" }
            22 -> { e.duplicateLayer(); return "duplicar" }
            23 -> { e.deleteLayer(); return "borrar capa" }
            24 -> { e.moveLayer(r.nextInt(e.doc.layers.size), r.nextInt(e.doc.layers.size)); return "mover capa" }
            25, 26 -> { e.mergeDown(); return "combinar" }
            27 -> {
                val l = e.doc.layers[r.nextInt(e.doc.layers.size)]
                e.setProps(l.id, final = false) { it.opacity = r.nextFloat() }; e.flushComposite()
                e.setProps(l.id) { when (r.nextInt(6)) { 0 -> it.visible = !it.visible; 1 -> it.clip = !it.clip; 2 -> it.lockAlpha = !it.lockAlpha; 3 -> it.locked = !it.locked; 4 -> it.maskOn = !it.maskOn; else -> it.blend = Blend.entries[r.nextInt(16)] } }
                return "propiedades"
            }
            28 -> { e.flipCanvas(r.nextBoolean()); return "voltear" }
            29 -> { e.resizeCanvas(40 + r.nextInt(100), 40 + r.nextInt(80), r.nextInt(30) - 15, r.nextInt(30) - 15, r.nextBoolean()); return "tamaño" }
            30 -> { if (r.nextBoolean()) e.fillLayer() else e.clearLayer(); return "rellenar o borrar" }
            31, 32, 33 -> {
                if (!e.liquifyBegin()) return "licuar (no se puede)"
                var t = 0L
                repeat(1 + r.nextInt(4)) {
                    e.liquifyDown(x(), y(), r.nextFloat(), t, LiquifyBrush(LiquifyMode.entries[r.nextInt(5)], 10f + r.nextFloat() * 90f, r.nextFloat(), r.nextBoolean()))
                    repeat(6) {
                        t += 8L + r.nextInt(40)
                        if (r.nextBoolean()) e.liquifyMove(x(), y(), r.nextFloat(), t) else e.liquifyHold(t)
                        if (r.nextInt(3) == 0) e.flushComposite()
                    }
                    // a veces el lápiz queda apoyado: empezar otro trazo o terminar lo cierra
                    when (r.nextInt(8)) { 0 -> e.liquifyCancel(); 1 -> {} else -> e.liquifyUp() }
                    when (r.nextInt(8)) { 0 -> e.undo(); 1 -> { e.undo(); e.flushComposite(); e.redo() }; 2 -> e.liquifyReset() }
                }
                when (r.nextInt(5)) { 0 -> e.liquifyEnd(false); 1 -> e.finishPending(); else -> e.liquifyEnd(true) }
                return "licuar"
            }
            else -> { e.setPaper(r.nextInt(0x1000000), r.nextBoolean()); e.selectLayer(r.nextInt(e.doc.layers.size)); return "papel" }
        }
    }

    @Test fun deshacerYRehacerTodo() {
        for (seed in 1L..14L) {
            val rnd = Random(seed)
            val mem = MemGL(TestGL.gl)
            val e = open(rnd, mem)
            e.hist.maxSteps = 1000
            val names = ArrayList<String>()
            // cómo estaba todo con cada cantidad de pasos (elegir otra capa no es un paso: no se compara)
            val states = ArrayList<String>()
            fun look() = print(e).replaceFirst(Regex("capa \\d+"), "")
            states.add(look())
            repeat(45) {
                val n = e.hist.size
                val name = step(e, rnd)
                val now = look()
                if (e.hist.size == n) assertEquals("semilla $seed, $name: sin paso en el historial no puede cambiar nada", states.last(), now)
                else { assertEquals("semilla $seed, $name: un solo paso", n + 1, e.hist.size); names.add(name); states.add(now) }
            }
            fun compare(what: String) { val i = e.hist.size; assertEquals("semilla $seed: $what hasta $i (${names.getOrNull(i)})", states[i], look()) }
            while (e.hist.canUndo) { e.undo(); compare("deshacer") }
            while (e.hist.canRedo) { e.redo(); compare("rehacer") }
            repeat(names.size / 2) { e.undo() }; compare("deshacer la mitad")
            // al cerrar no queda ninguna textura del dibujo
            e.release()
            assertTrue("semilla $seed: quedaron ${mem.textures} texturas", mem.textures <= 2)
        }
    }

    @Test fun sinMemoriaTodoONada() {
        var failed = 0
        for (seed in 1L..14L) {
            val rnd = Random(seed * 77)
            val mem = MemGL(TestGL.gl)
            val e = open(rnd, mem)
            repeat(45) {
                val before = print(e)
                val free = longArrayOf(0L, 500L, 7_000L, 30_000L, 60_000L, 200_000L)[rnd.nextInt(6)]
                val limited = rnd.nextInt(3) != 0
                if (limited) { e.hist.clear(); mem.limit = mem.used + free }
                var name = "?"
                val error = try { name = step(e, rnd); null } catch (x: GpuMemoryException) { x }
                mem.limit = Long.MAX_VALUE
                if (error != null) {
                    failed++
                    e.recover()
                    assertEquals("semilla $seed: $error", before.replace(Regex(" sel .* ve "), " ve ").replaceFirst(Regex("capa \\d+"), ""),
                        print(e).replace(Regex(" sel .* ve "), " ve ").replaceFirst(Regex("capa \\d+"), ""))
                }
                // después de todo se puede seguir dibujando y no hay errores de OpenGL
                assertEquals("semilla $seed, $name", 0, mem.getError())
            }
            e.release()
            assertTrue("semilla $seed: quedaron ${mem.textures} texturas", mem.textures <= 2)
        }
        assertTrue("faltó memoria $failed veces", failed > 60)
    }
}
