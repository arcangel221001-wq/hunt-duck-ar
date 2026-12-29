package io.github.arcangel221001wq.trazo

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** El botón del lápiz: lo que manda cada tableta, y lo que le llega al resto de la app. (Lo que hace, en LienzoTest y ActividadTest.) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BotonTest {
    private val pen = PenButton()
    /** Lo que le llegó a la app: copias, porque lo que se entrega se vuelve a usar. */
    private val got = ArrayList<MotionEvent>()
    /** Lo que se supo del botón en el aire. */
    private val said = ArrayList<String>()

    private fun touch(e: MotionEvent, web: Boolean = false): Boolean = pen.touch(e, web) { got += MotionEvent.obtain(it); true }
    private fun air(e: MotionEvent, web: Boolean = false): Boolean =
        pen.air(e, web, { on, click, x, y -> said += "${if (click) "clic" else if (on) "apretado" else "suelto"} ${x.toInt()},${y.toInt()}" }) { got += MotionEvent.obtain(it); true }

    private fun MotionEvent.tip(k: Int = -1) =
        if (k < 0) listOf(x, y, rawX, rawY, pressure, eventTime) else listOf(getHistoricalX(k), getHistoricalY(k), getHistoricalPressure(k), getHistoricalEventTime(k))

    /** Las Samsung con Android 13 o anterior le cambian el número a la acción: 211 es apoyar; 213, mover; 212, levantar; 214, cancelar. */
    @Test fun losNumerosDeSamsungSonLosDeSiempre() {
        val past = listOf(Tip(31f, 42f, 108, .31f), Tip(33f, 45f, 112, .42f))
        for ((own, plain) in listOf(211 to MotionEvent.ACTION_DOWN, 213 to MotionEvent.ACTION_MOVE, 212 to MotionEvent.ACTION_UP, 214 to MotionEvent.ACTION_CANCEL)) {
            for (buttons in listOf(0, MotionEvent.BUTTON_STYLUS_PRIMARY)) {
                got.clear()
                val e = penEvent(own, Tip(36f, 48f, 116, .5f), buttons, past, down = 100, window = 200f to 80f, meta = KeyEvent.META_SHIFT_ON)
                assertTrue(PenButton.touches(e))
                assertTrue(touch(e))
                val r = got.single()
                assertEquals("$own", plain, r.action)
                assertEquals("con el botón apretado, lo diga o no", MotionEvent.BUTTON_STYLUS_PRIMARY, r.buttonState)
                assertEquals(e.tip(), r.tip()); assertEquals(listOf(36f, 48f, 236f, 128f, .5f, 116L), r.tip())
                assertEquals("con todas sus muestras", 2, r.historySize)
                for (k in 0..1) { assertEquals(e.tip(k), r.tip(k)); assertEquals(listOf(past[k].x, past[k].y, past[k].p, past[k].t), r.tip(k)) }
                assertEquals(listOf(100L, 7, InputDevice.SOURCE_STYLUS, MotionEvent.TOOL_TYPE_STYLUS, KeyEvent.META_SHIFT_ON),
                    listOf(r.downTime, r.deviceId, r.source, r.getToolType(0), r.metaState))
            }
        }
        // ningún otro número es suyo, ni los suyos con un dedo
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_HOVER_MOVE, 210, 215)) assertFalse("$a", PenButton.touches(penEvent(a, Tip(1f, 1f, 0))))
        assertFalse(PenButton.touches(penEvent(211, Tip(1f, 1f, 0), tool = MotionEvent.TOOL_TYPE_FINGER)))
    }

    /** Lo que ya está bien pasa como viene, sin copiarlo: son cientos de toques por segundo. */
    @Test fun loQueYaEstaBienNoSeToca() {
        val s = MotionEvent.BUTTON_STYLUS_PRIMARY
        fun same(e: MotionEvent, web: Boolean) = pen.touch(e, web) { assertSame(e, it); true }
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)) {
            assertTrue(same(penEvent(a, Tip(1f, 1f, 0), s), false))
            for (web in listOf(false, true)) {
                assertTrue(same(penEvent(a, Tip(1f, 1f, 0)), web))
                assertTrue(same(penEvent(a, Tip(1f, 1f, 0), tool = MotionEvent.TOOL_TYPE_FINGER), web))
                assertTrue("el botón derecho de un ratón es de la página", same(penEvent(a, Tip(1f, 1f, 0), MotionEvent.BUTTON_SECONDARY, tool = MotionEvent.TOOL_TYPE_MOUSE), web))
            }
        }
        val before = pen.times
        for (web in listOf(false, true)) for (a in listOf(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_SCROLL))
            assertTrue(pen.air(penEvent(a, Tip(1f, 1f, 0), s, tool = MotionEvent.TOOL_TYPE_MOUSE), web) { true })
        assertEquals("un ratón no cuenta", before, pen.times)
    }

    /** El navegador se queda con los toques que traen el botón: a la página le llegan sin él, y con la tecla Meta. */
    @Test fun aLaPaginaLeLlegaConLaTeclaMeta() {
        fun last() = got.last().let { Triple(it.action, it.buttonState, it.metaState and KeyEvent.META_META_ON != 0) }
        for (b in listOf(MotionEvent.BUTTON_STYLUS_PRIMARY, MotionEvent.BUTTON_STYLUS_SECONDARY, MotionEvent.BUTTON_SECONDARY)) {
            touch(penEvent(MotionEvent.ACTION_DOWN, Tip(5f, 5f, 0), b), true); assertEquals(Triple(MotionEvent.ACTION_DOWN, 0, true), last())
        }
        touch(penEvent(213, Tip(9f, 5f, 8), MotionEvent.BUTTON_STYLUS_PRIMARY, listOf(Tip(7f, 5f, 4))), true)
        assertEquals(Triple(MotionEvent.ACTION_MOVE, 0, true), last()); assertEquals(1, got.last().historySize)
        // si se suelta el botón a mitad del trazo, deja de traerla
        touch(penEvent(MotionEvent.ACTION_MOVE, Tip(9f, 5f, 16)), true); assertEquals(Triple(MotionEvent.ACTION_MOVE, 0, false), last())
        touch(penEvent(212, Tip(9f, 5f, 24)), true); assertEquals(Triple(MotionEvent.ACTION_UP, 0, true), last())
    }

    /** En el aire, el navegador lo tomaría por el clic de un ratón: no le llega, pero sí por dónde anda el lápiz. */
    @Test fun enElAireLaPaginaNoVeElBoton() {
        val s = MotionEvent.BUTTON_STYLUS_PRIMARY
        air(penEvent(MotionEvent.ACTION_HOVER_ENTER, Tip(5f, 5f, 0)), true)
        assertTrue(air(penEvent(MotionEvent.ACTION_BUTTON_PRESS, Tip(5f, 5f, 8), s), true))
        air(penEvent(MotionEvent.ACTION_HOVER_MOVE, Tip(6f, 5f, 16), s), true)
        assertTrue(air(penEvent(MotionEvent.ACTION_BUTTON_RELEASE, Tip(6f, 5f, 24)), true))
        assertEquals(listOf(MotionEvent.ACTION_HOVER_ENTER to 0, MotionEvent.ACTION_HOVER_MOVE to 0), got.map { it.action to it.buttonState })
        assertEquals(listOf("apretado 5,5", "clic 6,5"), said)
        // a la versión tablet le llega todo
        got.clear()
        for (a in listOf(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_HOVER_MOVE)) air(penEvent(a, Tip(5f, 5f, 200), s))
        assertEquals(listOf(MotionEvent.ACTION_BUTTON_PRESS to s, MotionEvent.ACTION_HOVER_MOVE to s), got.map { it.action to it.buttonState })
    }

    // ---------- un apretón, una sola cosa ----------

    private val s = MotionEvent.BUTTON_STYLUS_PRIMARY
    private fun hover(t: Long, buttons: Int = 0, action: Int = MotionEvent.ACTION_HOVER_MOVE) = air(penEvent(action, Tip(5f, 5f, t), buttons))
    private fun enter(t: Long, buttons: Int = 0) = hover(t, buttons, MotionEvent.ACTION_HOVER_ENTER)
    private fun exit(t: Long, buttons: Int = 0) = hover(t, buttons, MotionEvent.ACTION_HOVER_EXIT)
    private fun down(t: Long, buttons: Int = 0) = touch(penEvent(MotionEvent.ACTION_DOWN, Tip(5f, 5f, t), buttons))
    private fun drag(t: Long, buttons: Int = 0) = touch(penEvent(MotionEvent.ACTION_MOVE, Tip(5f, 5f, t), buttons))
    private fun up(t: Long, buttons: Int = 0) = touch(penEvent(MotionEvent.ACTION_UP, Tip(5f, 5f, t), buttons))
    private fun clicks() = said.count { it.startsWith("clic") }

    /** Sin tocar la pantalla, cuenta al soltarlo. */
    @Test fun cadaApretonCuentaUnaVez() {
        enter(0); assertEquals(emptyList<String>(), said)
        // hay tabletas que avisan con su propio evento, y todas lo dicen al moverse
        hover(10, s, MotionEvent.ACTION_BUTTON_PRESS); for (t in 20L..200L step 10) hover(t, s); assertEquals(listOf("apretado 5,5"), said)
        hover(210, action = MotionEvent.ACTION_BUTTON_RELEASE); hover(220); assertEquals(listOf("apretado 5,5", "clic 5,5"), said)
        // el contacto rebota: se suelta, y se aprieta y se suelta en nada de tiempo
        hover(300, s); hover(320); hover(335, s); hover(350); assertEquals(2, clicks())
        // quieto mucho rato con el botón apretado, el lápiz no se fue
        hover(500, s); hover(6000, s); assertTrue(pen.on); hover(6010); assertEquals(3, clicks())
        assertFalse(pen.on); assertEquals("lo que se ve en la prueba", 4, pen.times)
    }

    /** Android junta los avisos de cada cuadro: si se suelta y se aleja enseguida, el primero que lo trae suelto es el que dice que se fue. */
    @Test fun soltarloYAlejarseEnseguidaTambienEsUnClic() {
        enter(0); hover(10, s); exit(60); assertEquals(listOf("apretado 5,5", "clic 5,5"), said)
        // y es uno solo: ni al volver, ni al tocar, ni al irse otra vez se repite
        enter(100); hover(110); exit(120); down(130); up(140); enter(150); exit(160); assertEquals(1, clicks())
        // si el apretón fue de un toque, alejarse después con el botón suelto no agrega nada
        enter(300); hover(310, s); exit(320, s); down(330, s); up(340, s); enter(350, s); exit(360); assertEquals(1, clicks())
        enter(500); hover(510, s); exit(560); assertEquals(2, clicks())
    }

    /** Si mientras se aprieta el lápiz toca la pantalla, el apretón es de ese toque: al soltarlo ya no hace nada más. */
    @Test fun siTocaLaPantallaElApretonEsDeEseToque() {
        // en el orden en que lo manda Android: al tocar, el lápiz deja de estar en el aire
        enter(0); hover(10, s); exit(20, s); down(30, s); drag(40, s); up(50, s); enter(55, s); hover(60, s); hover(70); assertEquals(0, clicks())
        // lo mismo si se suelta mientras toca, y con los números de Samsung
        hover(200, s); exit(210, s); down(220, s); drag(230); up(240); enter(245); hover(250); assertEquals(0, clicks())
        hover(400, s); touch(penEvent(211, Tip(5f, 5f, 410), s)); touch(penEvent(212, Tip(5f, 5f, 420))); hover(430, s); hover(440); assertEquals(0, clicks())
        // y después, uno en el aire cuenta
        hover(600, s); hover(650); assertEquals(1, clicks())
    }

    @Test fun apretarloAMitadDeUnTrazoNoHaceNada() {
        hover(0); down(10); hover(20, s, MotionEvent.ACTION_BUTTON_PRESS); drag(30, s); hover(35, s); drag(40, s); up(50, s)
        enter(60, s); hover(70, s); hover(80); assertEquals("es del trazo, aunque se suelte después", 0, clicks())
        hover(200, s); hover(260); assertEquals(1, clicks())
        // apretarlo y soltarlo sin levantar el lápiz, tampoco
        down(400); hover(410, s, MotionEvent.ACTION_BUTTON_PRESS); hover(500, action = MotionEvent.ACTION_BUTTON_RELEASE); drag(510); up(520); hover(530); assertEquals(1, clicks())
        // si tocó un cuadro que se cerró en ese momento, nadie avisa que se levantó: uno en el aire cuenta igual
        down(700); enter(800); hover(810, s); hover(860); assertEquals(2, clicks())
    }

    /** Si el lápiz se fue con el botón apretado, nadie dijo si se soltó: eso no fue un clic. */
    @Test fun siElLapizSeFueNoEsUnClic() {
        hover(0); hover(10, s); exit(20, s); assertEquals(listOf("apretado 5,5", "suelto 5,5"), said)
        enter(200); assertEquals("se levantó un momento, y volvió suelto", 1, clicks())
        hover(500, s); exit(510, s); enter(1500); assertEquals("estuvo lejos", 1, clicks())
        hover(1510, s); hover(1600); assertEquals("y el que sigue ya es otro", 2, clicks())
        // vuelve con el botón apretado, y lo suelta cerca de la pantalla: ahora sí se sabe
        hover(1700, s); exit(1710, s); enter(2600, s); hover(2650); assertEquals(3, clicks())
        // pero si antes de irse había tocado, ese apretón ya hizo lo suyo
        exit(2700); down(3000, s); up(3010, s); enter(4000, s); hover(4100, s); hover(4200); assertEquals(3, clicks())
        exit(4300); assertFalse(pen.on)
    }

    @Test fun laPruebaSeEnciendeMientrasSeAprieta() {
        down(0); assertFalse(pen.on); assertEquals(0, pen.times)
        drag(10, s); assertTrue("también a mitad de un toque", pen.on); assertEquals(1, pen.times)
        up(20, s); assertFalse(pen.on)
        touch(penEvent(211, Tip(5f, 5f, 100))); assertTrue(pen.on); assertEquals(2, pen.times)
        touch(penEvent(212, Tip(5f, 5f, 120))); assertFalse(pen.on); assertEquals(2, pen.times)
        down(200, s); touch(penEvent(MotionEvent.ACTION_CANCEL, Tip(5f, 5f, 210), s)); assertFalse(pen.on)
    }

    /** Todo lo que se puede elegir se llama distinto y se conoce por su clave; lo que no existe es el cuentagotas. */
    @Test fun lasAcciones() {
        val all = PenActions.held + PenActions.once
        assertEquals(all.size, all.map { it.id }.toSet().size); assertEquals(all.size, all.map { it.name }.toSet().size)
        for (a in all) { assertTrue(PenActions.known(a.id)); assertSame(a, PenActions.of(a.id)) }
        assertTrue("el menú radial es de la versión completa", PenActions.known("radial")); assertEquals("color", PenActions.of("radial").id)
        for (x in listOf("", "otra")) { assertFalse(PenActions.known(x)); assertEquals("pick", PenActions.of(x).id) }
        assertFalse(PenActions.known(null))
    }
}
