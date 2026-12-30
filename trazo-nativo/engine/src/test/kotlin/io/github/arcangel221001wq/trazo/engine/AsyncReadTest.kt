package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

/** Aceleración por hardware: leer de la GPU sin esperarla (PBO y valla) da lo mismo que la lectura común. */
class AsyncReadTest {
    private val gl = TestGL.gl

    private class Rec : EngineListener {
        val thumbs = ArrayList<Thumb>()
        override fun onThumb(t: Thumb) { thumbs.add(t) }
    }

    private fun engine(l: EngineListener? = null): Engine {
        val e = Engine(gl, l)
        e.newDoc(320, 220)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f; e.view.f = 1f
        return e
    }

    /** Un trazo en ola con el pincel activo. */
    private fun paint(e: Engine, y: Float = 110f) {
        e.color = 0x2050C0
        var t = 1000L
        e.strokeBegin(20f, y, .6f, t)
        for (i in 1..80) {
            val u = i / 80f
            t += 8
            e.strokeMove(20f + 280f * u, y + 60f * sin(u * 2 * PI.toFloat()), .3f + .7f * sin(u * PI.toFloat()), t)
            if (i % 6 == 0) e.flushComposite()
        }
        e.strokeEnd(); e.flushComposite()
    }

    private fun bytes(b: ByteBuffer, n: Int): ByteArray { val a = ByteArray(n); b.position(0); b.get(a); b.position(0); return a }

    /** Espera a la valla mirando sin bloquear (como el hilo de disco). */
    private fun waitReady(r: PendingRead) {
        val t0 = System.nanoTime()
        while (!r.ready()) { assertTrue("la GPU no terminó", System.nanoTime() - t0 < 5_000_000_000L); Thread.sleep(1) }
    }

    @Test fun igualQueLaLecturaComun() {
        val e = engine()
        paint(e)
        val l = e.doc.curLayer
        val sync = l.tex.read()
        val r = l.tex.readAsync()
        waitReady(r)
        val px = r.map()
        assertNotNull("mapear el búfer", px)
        val n = l.tex.w * l.tex.h * 4
        assertTrue("hay pintura", bytes(sync, n).any { it != 0.toByte() })
        assertTrue("los mismos píxeles", bytes(sync, n).contentEquals(bytes(px!!, n)))
        r.release()
        assertTrue(r.released)
        // el búfer de la GPU ya no está puesto: una lectura común sigue funcionando igual
        assertTrue(bytes(sync, n).contentEquals(bytes(l.tex.read(), n)))
        assertEquals(GL.NO_ERROR, gl.getError())
        e.release()
    }

    @Test fun unRectanguloYCopiaPropia() {
        val e = engine()
        paint(e)
        val l = e.doc.curLayer
        val rect = IRect(30, 40, 230, 170)
        val sync = l.tex.read(rect)
        // sin esperar: take() mapea (si hace falta, espera) y copia
        val r = l.tex.readAsync(rect)
        assertEquals(200, r.w); assertEquals(130, r.h)
        val px = r.take()
        assertNotNull(px)
        assertTrue("take() suelta el búfer", r.released)
        val n = rect.w * rect.h * 4
        assertEquals(n, px!!.capacity())
        assertTrue(bytes(sync, n).contentEquals(bytes(px, n)))
        // soltar dos veces no hace nada
        r.release()
        assertEquals(GL.NO_ERROR, gl.getError())
        e.release()
    }

    /** Pide las miniaturas de la capa y del documento y espera a que lleguen todas. */
    private fun allThumbs(e: Engine, rec: Rec) {
        val t0 = System.nanoTime()
        while (e.thumbsPending) {
            e.thumbs()
            assertTrue("tardan demasiado", System.nanoTime() - t0 < 5_000_000_000L)
            Thread.sleep(1)
        }
    }

    @Test fun miniaturasSinEsperarALaGpu() {
        // las mismas miniaturas, con y sin el modo
        fun thumbsOf(async: Boolean): Map<Int, Thumb> {
            val rec = Rec()
            val e = engine(rec)
            e.asyncReads = async
            paint(e)
            allThumbs(e, rec)
            rec.thumbs.clear()
            e.queueThumb(e.doc.curLayer.id, 0L)
            e.queueThumb(-1, 0L)
            e.thumbs()
            // con el modo, las dos salieron y vienen en camino (no se entregan en el mismo momento)
            if (async) assertTrue("en camino desde la GPU", e.thumbsInFlight && rec.thumbs.isEmpty())
            else assertEquals(2, rec.thumbs.size)
            allThumbs(e, rec)
            val out = rec.thumbs.associateBy { it.id }
            for ((id, t) in out) assertEquals("de lo que hay ahora", e.doc.layer(id)?.version ?: e.hist.serial, t.version)
            e.release()
            return out
        }
        val a = thumbsOf(true)
        val s = thumbsOf(false)
        assertEquals(2, s.size); assertTrue(-1 in s.keys)
        assertEquals(s.keys, a.keys)
        val lid = s.keys.first { it != -1 }
        for ((id, t) in s) {
            val u = a.getValue(id)
            assertEquals(t.w, u.w); assertEquals(t.h, u.h)
            val n = t.w * t.h * 4
            assertTrue("miniatura $id igual", bytes(t.px, n).contentEquals(bytes(u.px, n)))
        }
        assertEquals(96, a.getValue(lid).w); assertEquals(66, a.getValue(lid).h)
        assertEquals(256, a.getValue(-1).w); assertEquals(176, a.getValue(-1).h)
        assertTrue("la capa tiene pintura", bytes(a.getValue(lid).px, 96 * 66 * 4).any { it != 0.toByte() })
        assertEquals(GL.NO_ERROR, gl.getError())
    }

    @Test fun otroDibujoDescartaLoQueVenia() {
        val rec = Rec()
        val e = engine(rec)
        e.asyncReads = true
        paint(e)
        allThumbs(e, rec)
        rec.thumbs.clear()
        e.queueThumb(e.doc.curLayer.id, 0L); e.queueThumb(-1, 0L)
        e.thumbs()
        assertTrue(e.thumbsInFlight)
        // abrir otro dibujo suelta lo que venía del anterior: solo llegan miniaturas del nuevo (200 × 160)
        e.newDoc(200, 160)
        allThumbs(e, rec)
        assertTrue(rec.thumbs.isNotEmpty())
        assertTrue("solo del dibujo nuevo: ${rec.thumbs.map { "${it.w}x${it.h}" }}",
            rec.thumbs.all { (it.w == 96 && it.h == 76) || (it.w == 256 && it.h == 204) })
        e.release()
        assertEquals(GL.NO_ERROR, gl.getError())
    }
}
