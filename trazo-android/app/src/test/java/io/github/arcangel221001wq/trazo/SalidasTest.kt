package io.github.arcangel221001wq.trazo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class SalidasTest {

    @get:Rule
    val temporal = TemporaryFolder()

    private fun trozos(datos: ByteArray, tam: Int = 786_432): List<String> =
        (datos.indices step tam).map {
            Base64.getEncoder().encodeToString(datos.copyOfRange(it, minOf(it + tam, datos.size)))
        }

    @Test
    fun juntaLosTrozosEnElArchivo() {
        val salidas = Salidas(temporal.root)
        val id = salidas.abrir("dibujo.png", "save")
        assertTrue(id.isNotEmpty())
        val datos = ByteArray(2_000_003) { (it * 31 + 7).toByte() }
        trozos(datos).forEach { assertTrue(salidas.escribir(id, it)) }
        val listo = salidas.cerrar(id)
        assertNotNull(listo)
        assertEquals("save", listo!!.modo)
        assertEquals("dibujo.png", listo.archivo.name)
        assertArrayEquals(datos, listo.archivo.readBytes())
        assertNull("un id solo se cierra una vez", salidas.cerrar(id))
    }

    @Test
    fun archivoVacioTambienSirve() {
        val salidas = Salidas(temporal.root)
        val id = salidas.abrir("vacio.trazo", "share")
        val listo = salidas.cerrar(id)
        assertEquals(0L, listo!!.archivo.length())
        assertEquals("share", listo.modo)
    }

    @Test
    fun datosInvalidosDescartanElArchivo() {
        val salidas = Salidas(temporal.root)
        val id = salidas.abrir("a.png", "save")
        assertFalse(salidas.escribir(id, "%%% no es base64"))
        assertNull(salidas.cerrar(id))
        assertEquals(0, temporal.root.listFiles()!!.size)
    }

    @Test
    fun idDesconocidoNoHaceNada() {
        val salidas = Salidas(temporal.root)
        assertFalse(salidas.escribir("no-existe", "AAAA"))
        assertNull(salidas.cerrar("no-existe"))
        salidas.descartar("no-existe")
    }

    @Test
    fun descartarBorraLoEscrito() {
        val salidas = Salidas(temporal.root)
        val id = salidas.abrir("a.png", "save")
        assertTrue(salidas.escribir(id, "AAAA"))
        salidas.descartar(id)
        assertFalse(File(temporal.root, id).exists())
        assertFalse(salidas.escribir(id, "AAAA"))
    }

    @Test
    fun nombresPeligrososQuedanDentroDeSuCarpeta() {
        val salidas = Salidas(temporal.root)
        val id = salidas.abrir("../../fuera.png", "save")
        val listo = salidas.cerrar(id)!!
        assertEquals(File(temporal.root, id).canonicalPath, listo.archivo.parentFile!!.canonicalPath)
    }

    @Test
    fun limpiarBorraLoViejoYRespetaLoAbierto() {
        val salidas = Salidas(temporal.root)
        val viejo = File(temporal.root, "viejo").apply { mkdirs() }
        File(viejo, "a.png").writeText("x")
        viejo.setLastModified(1_000L)
        val id = salidas.abrir("abierto.png", "save")
        File(temporal.root, id).setLastModified(1_000L)
        salidas.limpiar(System.currentTimeMillis())
        assertFalse(viejo.exists())
        assertTrue(File(temporal.root, id).exists())
        assertTrue(salidas.escribir(id, "AAAA"))
    }

    @Test
    fun sinCarpetaDevuelveIdVacio() {
        val archivo = temporal.newFile("no-es-carpeta")
        assertEquals("", Salidas(archivo).abrir("a.png", "save"))
    }
}
