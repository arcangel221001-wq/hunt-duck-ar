package com.doppel.tableta

import com.doppel.tableta.license.Trial
import com.doppel.tableta.license.remainingText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La prueba gratis de 3 días, sin Android. */
class TrialLogicTest {
    private val day = 24L * 60 * 60 * 1000
    private val hour = 60L * 60 * 1000
    private val t0 = 1_800_000_000_000L // una fecha cualquiera (2027)

    @Test
    fun beforeTheFirstConnectionTheWholeTrialIsLeft() {
        val t = Trial()
        assertFalse(t.started)
        assertFalse(t.expired(t0))
        assertEquals(3 * day, t.remainingMs(t0))
        // Mirar la hora no la empieza: solo conectarse.
        assertEquals(t, t.seen(t0 + 10 * day))
    }

    @Test
    fun itStartsAtTheFirstConnectionAndLastsThreeDays() {
        var t = Trial().connected(t0)
        assertTrue(t.started)
        assertEquals(3 * day, t.remainingMs(t0))
        assertEquals(2 * day, t.remainingMs(t0 + day))
        // Conectarse otra vez no la reinicia.
        t = t.connected(t0 + 2 * day)
        assertEquals(t0, t.firstConnectionMs)
        assertEquals(hour, t.remainingMs(t0 + 3 * day - hour))
        assertFalse(t.expired(t0 + 3 * day - 1))
        assertTrue(t.expired(t0 + 3 * day))
        assertTrue(t.expired(t0 + 30 * day))
    }

    @Test
    fun turningTheClockBackDoesNotGiveMoreTime() {
        val t = Trial().connected(t0).seen(t0 + 2 * day)
        // Un día atrás: cuenta la hora más adelantada que ya se vio.
        assertEquals(day, t.remainingMs(t0 + day))
        assertEquals(day, t.remainingMs(t0 + 2 * day))
        // Muy atrás (más de un día): se da por terminada mientras el reloj siga así.
        assertTrue(t.expired(t0 - 5 * day))
        assertTrue(t.expired(t0 + 2 * day - 25 * hour))
        // Con el reloj bien otra vez, sigue donde iba.
        assertEquals(day - hour, t.remainingMs(t0 + 2 * day + hour))
    }

    @Test
    fun startingItInTheFutureAndGoingBackEndsIt() {
        // Alguien adelanta el reloj un año, se conecta y lo regresa.
        val t = Trial().connected(t0 + 365 * day)
        assertTrue(t.expired(t0))
        assertTrue(t.expired(t0 + 300 * day))
    }

    @Test
    fun theTimeLeftReadsNaturally() {
        assertEquals("3 días", remainingText(3 * day))
        assertEquals("2 días y 5 horas", remainingText(2 * day + 5 * hour + 59_000))
        assertEquals("1 día y 1 hora", remainingText(day + hour))
        assertEquals("5 horas y 12 minutos", remainingText(5 * hour + 12 * 60_000))
        assertEquals("1 hora", remainingText(hour))
        assertEquals("1 minuto", remainingText(60_000))
        assertEquals("menos de un minuto", remainingText(59_000))
    }
}
