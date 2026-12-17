package io.github.arcangel221001wq.trazo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivosTest {

    @Test
    fun nombreSeguroQuitaCarpetasYCaracteresReservados() {
        assertEquals("a b c d.png", Archivos.nombreSeguro("a/b\\c:d.png"))
        assertEquals("Mi dibujo.png", Archivos.nombreSeguro("  Mi\tdibujo.png "))
        assertEquals("ojo x.jpg", Archivos.nombreSeguro("ojo*?\"<>|x.jpg"))
        assertEquals("oculto.trazo", Archivos.nombreSeguro("..oculto.trazo"))
    }

    @Test
    fun nombreSeguroNuncaQuedaVacio() {
        assertEquals("trazo", Archivos.nombreSeguro(""))
        assertEquals("trazo", Archivos.nombreSeguro("   "))
        assertEquals("trazo", Archivos.nombreSeguro("../.."))
        assertEquals("trazo", Archivos.nombreSeguro("/\\:"))
    }

    @Test
    fun nombreLargoSeAcortaYConservaLaExtension() {
        val nombre = Archivos.nombreSeguro("x".repeat(300) + ".webp")
        assertEquals(120, nombre.length)
        assertTrue(nombre.endsWith(".webp"))
        val sinExtension = Archivos.nombreSeguro("y".repeat(300))
        assertEquals(120, sinExtension.length)
    }

    @Test
    fun mimeYDestinoSegunExtension() {
        assertEquals("image/png", Archivos.mime("a.png"))
        assertEquals("image/jpeg", Archivos.mime("a.JPG"))
        assertEquals("image/webp", Archivos.mime("dibujo.final.webp"))
        assertEquals("application/octet-stream", Archivos.mime("obra.trazo"))
        assertEquals("application/octet-stream", Archivos.mime("sin-extension"))
        assertEquals("application/octet-stream", Archivos.mime("Capa 3D.glb"))
        assertEquals(Destino.IMAGENES, Archivos.destino("a.jpeg"))
        assertEquals(Destino.DESCARGAS, Archivos.destino("obra.trazo"))
        assertEquals(Destino.DESCARGAS, Archivos.destino("Capa 3D.glb"))
    }

    @Test
    fun selectorMuestraImagenesSoloSiLaPaginaPideImagenes() {
        assertEquals("image/*", Archivos.tipoSelector(arrayOf("image/*")))
        assertEquals("image/*", Archivos.tipoSelector(arrayOf("image/png", ".jpg")))
        assertEquals("image/*", Archivos.tipoSelector(arrayOf("image/png,image/webp")))
        assertEquals("*/*", Archivos.tipoSelector(arrayOf(".abr", "application/octet-stream")))
        assertEquals("*/*", Archivos.tipoSelector(arrayOf(".trazo,application/json")))
        assertEquals("*/*", Archivos.tipoSelector(arrayOf("")))
        assertEquals("*/*", Archivos.tipoSelector(emptyArray()))
        assertEquals("*/*", Archivos.tipoSelector(null))
    }
}
