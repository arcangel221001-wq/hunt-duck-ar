package io.github.arcangel221001wq.trazo

import io.github.arcangel221001wq.trazo.engine.*
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Los dibujos en el disco, con el motor de verdad: pintar, guardar, salir y volver a abrir. Lo que se ve al volver tiene que ser
 * lo mismo que se dejó, pase lo que pase en el medio.
 */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DibujosTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val m by lazy { AppModel(app, MesaGpu()) }

    @After fun close() { m.settle(); m.close(); m.rt.join(5000) }

    private fun newDrawing(name: String = "Prueba", w: Int = 64, h: Int = 48) {
        m.newDrawing(w, h, 72f, 0xFFFFFF, name)
        m.waitFor("la pantalla del lienzo") { m.screen == Screen.CANVAS }
        show()
        m.waitFor("el lienzo") { m.doc?.name == name }
    }

    /** Llena la capa activa de un color. */
    private fun fill(rgb: Int) { m.act { it.fillLayer(rgb) }; m.settle() }
    /** Una capa nueva, llena de un color. */
    private fun layer(rgb: Int) { m.act { it.addLayer(); it.fillLayer(rgb) }; m.settle() }

    /** El color del primer píxel de cada capa, de abajo hacia arriba (−1: transparente). */
    private fun colors(): List<Int> = m.rt.get { e ->
        e.doc.layers.map { l -> val p = e.readLayer(l); if (p.get(3).toInt() == 0) -1 else ((p.get(0).toInt() and 255) shl 16) or ((p.get(1).toInt() and 255) shl 8) or (p.get(2).toInt() and 255) }
    }

    private fun save() { var ok: Boolean? = null; m.store.save(m.rt) { ok = it }; m.waitFor("guardar") { ok != null }; assertEquals("se guardó", true, ok) }
    private fun dir(id: String) = File(m.store.root, id)
    private fun id() = m.rt.get { it.doc.id }

    /** Lo que hace la pantalla del lienzo al aparecer y al irse. */
    private fun show() = m.rt.setSurface(fakeSurface(), 400, 300)
    private fun home() { m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY }; m.rt.dropSurface() }
    private fun open(id: String) { m.openDrawing(id); m.waitFor("abrir") { m.screen == Screen.CANVAS && m.busy == null }; show(); m.settle() }

    @Test fun seGuardaYSeVuelveAAbrir() {
        newDrawing()
        fill(0xFF0000); layer(0x00FF00); layer(0x0000FF)
        m.act { e -> e.setProps(e.doc.layers[1].id) { it.opacity = .5f; it.blend = Blend.MULTIPLY; it.locked = true } }
        val id = id()
        home(); open(id)
        assertEquals(listOf(0xFF0000, 0x00FF00, 0x0000FF), colors())
        val l = m.rt.get { e -> e.info().layers[1] }
        assertEquals(.5f, l.opacity, 0f); assertEquals(Blend.MULTIPLY, l.blend); assertTrue(l.locked)
        assertEquals(1, m.store.list().size)
    }

    /** Las capas de un dibujo abierto se numeran de nuevo: guardar otra vez no puede perder ninguna. */
    @Test fun borrarUnaCapaNoSeLlevaOtraAlVolverAAbrir() {
        newDrawing()
        fill(0xFF0000); layer(0x00FF00); layer(0x0000FF)
        m.act { it.selectLayer(1); it.deleteLayer() }
        val id = id()
        home(); open(id)
        assertEquals(listOf(0xFF0000, 0x0000FF), colors())
        // un guardado cualquiera (hasta mover la vista guarda), sin cambiar las capas
        save()
        home(); open(id)
        assertEquals(listOf(0xFF0000, 0x0000FF), colors())
    }

    /** Se borra una capa, se guarda solo, y se deshace: la capa sigue estando al volver a abrir. */
    @Test fun deshacerDespuesDeGuardarSinLaCapa() {
        newDrawing()
        fill(0xFF0000); layer(0x00FF00)
        save()
        m.act { it.deleteLayer() }
        save()
        m.undo()
        assertEquals(listOf(0xFF0000, 0x00FF00), colors())
        val id = id()
        home(); open(id)
        assertEquals(listOf(0xFF0000, 0x00FF00), colors())
    }

    /** Si falla escribir una capa, lo guardado antes sigue entero, se avisa, y el próximo guardado la vuelve a escribir. */
    @Test fun unGuardadoQueFallaNoRompeElAnterior() {
        newDrawing()
        fill(0xFF0000); layer(0x00FF00)
        save()
        val id = id()
        val before = dir(id).listFiles()!!.associate { it.name to it.readBytes().toList() }
        fill(0x0000FF)
        // la carpeta no deja escribir (como con el almacenamiento lleno)
        assertTrue(dir(id).setWritable(false))
        val blocked = runCatching { File(dir(id), "x").createNewFile() }.isFailure
        if (blocked) {
            var ok: Boolean? = null
            m.store.save(m.rt) { ok = it }
            m.waitFor("el guardado que falla") { ok != null }
            assertEquals(false, ok)
            assertEquals(before, dir(id).listFiles()!!.associate { it.name to it.readBytes().toList() })
        }
        dir(id).setWritable(true)
        save()
        home(); open(id)
        assertEquals(listOf(0xFF0000, 0x0000FF), colors())
    }

    /** Una capa dañada (un archivo cortado) no impide abrir el resto del dibujo. */
    @Test fun unaCapaDanadaNoSeLlevaElDibujo() {
        newDrawing()
        fill(0xFF0000); layer(0x00FF00); layer(0x0000FF)
        val id = id()
        home()
        val j = JSONObject(File(dir(id), "doc.json").readText())
        val f = File(dir(id), j.getJSONArray("layers").getJSONObject(1).getString("file"))
        f.writeBytes(f.readBytes().copyOf(10))
        m.openDrawing(id)
        m.waitFor("abrir") { m.busy == null }
        assertEquals(Screen.CANVAS, m.screen)
        val c = colors()
        assertEquals(3, c.size); assertEquals(0xFF0000, c[0]); assertEquals(0x0000FF, c[2])
    }

    /** Falta un archivo de capa: se abre lo demás y se dice cuál falta. */
    @Test fun unDocJsonIlegibleNoDejaElLienzoAMedias() {
        newDrawing("Uno"); fill(0xFF0000)
        val a = id()
        home()
        newDrawing("Dos"); fill(0x00FF00)
        val b = id()
        home()
        File(dir(a), "doc.json").writeText("{ roto")
        m.openDrawing(a)
        m.waitFor("el aviso") { m.busy == null }
        assertEquals("se queda en la galería", Screen.GALLERY, m.screen)
        assertNotNull("y dice que no se pudo", m.toast ?: m.notice)
        open(b)
        assertEquals(listOf(0x00FF00), colors())
    }

    /** Borrar un dibujo recién cerrado lo borra de verdad: un guardado pendiente no lo revive. */
    @Test fun unDibujoBorradoNoVuelve() {
        newDrawing(); fill(0xFF0000)
        val id = id()
        home()
        m.store.io.submit { m.store.delete(id) }.get()
        m.act { it.redraw(); it.publish() }
        m.later(4000)
        var done = false
        m.store.save(m.rt) { done = true }
        m.waitFor("guardar") { done }
        assertTrue("no vuelve: ${dir(id).list()?.toList()}", !dir(id).exists())
    }

    /** Lo que esté a medias (transformar, un ajuste) se aplica antes de salir. */
    @Test fun salirConUnAjusteAMediasLoAplica() {
        newDrawing(); fill(0x000000)
        m.studio.adjustStart(AdjKind.INVERT)
        m.settle()
        m.studio.adjustStart(AdjKind.HSB)
        m.settle()
        val id = id()
        val seen = colors()
        home(); open(id)
        assertEquals(seen, colors())
    }
}
