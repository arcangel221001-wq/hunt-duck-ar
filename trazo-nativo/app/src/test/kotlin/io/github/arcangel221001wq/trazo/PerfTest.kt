package io.github.arcangel221001wq.trazo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las medidas del modo de aceleración por hardware: cuadros por segundo, muestras del lápiz y modo de la pantalla. */
class PerfTest {
    @Test fun cuadrosPorSegundo() {
        val fm = FrameMeter()
        val out = ArrayList<Perf>()
        var t = 1_000_000_000L
        // 120 Hz: un cuadro cada 8,33 ms que tarda 2 ms
        repeat(70) { fm.frame(t, 2_000_000L)?.let(out::add); t += 8_333_333L }
        assertEquals(1, out.size)
        assertEquals(120f, out[0].fps, .5f)
        assertEquals(2f, out[0].avgMs, .01f); assertEquals(2f, out[0].maxMs, .01f)
        // una pausa (nada que dibujar) no cuenta como un cuadro lento
        t += 2_000_000_000L
        // después, a 60 Hz con un cuadro lento de 9 ms
        repeat(70) { i -> fm.frame(t, if (i == 30) 9_000_000L else 3_000_000L)?.let(out::add); t += 16_666_667L }
        assertTrue(out.size >= 3)
        // la medida que cruza la pausa sigue en 120 (solo cuenta cuadros seguidos)
        assertEquals(120f, out[1].fps, .5f)
        val last = out.last()
        assertEquals(60f, last.fps, .5f)
        assertTrue("el cuadro lento se ve en el máximo: $out", out.drop(2).any { it.maxMs > 8.9f })
    }

    @Test fun cuadrosSueltosNoDanUnaCifra() {
        val fm = FrameMeter()
        var t = 1_000_000_000L
        val out = ArrayList<Perf>()
        // el lápiz flota y cada tanto se redibuja el contorno: cuadros sueltos, separados por más de 100 ms
        repeat(10) { fm.frame(t, 1_000_000L)?.let(out::add); t += 300_000_000L }
        assertTrue(out.isNotEmpty())
        assertTrue("sin cuadros seguidos, 0 (en reposo)", out.all { it.fps == 0f })
    }

    @Test fun muestrasDelLapiz() {
        val r = RateMeter()
        val out = ArrayList<Int>()
        // un evento cada 4 ms con una muestra (250 por segundo)
        var t = 10_000L
        repeat(300) { r.add(1, t)?.let(out::add); t += 4 }
        assertTrue(out.isNotEmpty())
        assertTrue("250/s: $out", out.all { it == 250 })
        // un evento cada 8 ms con 2 muestras (lo mismo, agrupado)
        t += 1000
        out.clear()
        repeat(150) { r.add(2, t)?.let(out::add); t += 8 }
        assertTrue("250/s agrupado: $out", out.isNotEmpty() && out.all { it == 250 })
        // levantar el lápiz no cuenta como lento
        assertNull(r.add(1, t + 5000))
    }

    @Test fun elModoDeMasCuadrosPorSegundo() {
        val now = Refresh.Mode(1, 2560, 1600, 60f)
        val modes = listOf(now, Refresh.Mode(2, 2560, 1600, 120f), Refresh.Mode(3, 2560, 1600, 96f), Refresh.Mode(4, 1920, 1200, 144f))
        // la de más Hz con la misma resolución (cambiar de resolución parpadea)
        assertEquals(2, Refresh.best(now, modes).id)
        // ya está en la más alta, o la pantalla solo tiene 60 Hz: se queda como está
        assertEquals(2, Refresh.best(modes[1], modes).id)
        assertEquals(1, Refresh.best(now, listOf(now)).id)
        assertEquals(1, Refresh.best(now, emptyList()).id)
        assertEquals("120 Hz", Refresh.label(119.88f))
        assertEquals("60 Hz", Refresh.label(60f))
    }
}
