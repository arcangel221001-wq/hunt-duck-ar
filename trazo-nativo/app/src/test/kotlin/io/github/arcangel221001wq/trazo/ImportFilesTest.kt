package io.github.arcangel221001wq.trazo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Reconocer lo que se importa (por su contenido, no por el botón) y sacar los .abr de un .zip. */
class ImportFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun fixture(name: String) =
        listOf(File("../engine/src/test/resources/abr/$name"), File("engine/src/test/resources/abr/$name")).first { it.exists() }.readBytes()

    private fun kind(b: ByteArray, name: String = "x") = ImportFiles.kind(b.copyOf(minOf(b.size, ImportFiles.HEAD)), name)
    private fun kind(s: String, name: String = "x") = kind(s.toByteArray(Charsets.ISO_8859_1), name)

    private fun zip(cs: Charset = Charsets.UTF_8, vararg entries: Pair<String, ByteArray>): ByteArray {
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo, cs).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return bo.toByteArray()
    }

    private fun scan(b: ByteArray, cap: Long = 1L shl 30) = ImportFiles.scanZip({ ByteArrayInputStream(b) }, tmp.newFolder(), cap)!!

    @Test fun reconoceCadaArchivo() {
        // los .abr, por su contenido, con cualquier nombre (como llegan de la nube o de Descargas)
        for (n in listOf("v1.abr", "v2.abr", "v6-1.abr", "v6-2.abr", "v10.abr", "sin-ajustes.abr", "cortado.abr"))
            assertEquals(n, FileKind.ABR, kind(fixture(n), "msf:1234"))
        assertEquals(FileKind.ZIP, kind(zip(entries = arrayOf("a.abr" to ByteArray(3)))))
        assertEquals(FileKind.ARCHIVE, kind("Rar!\u001a\u0007\u0001\u0000"))
        assertEquals(FileKind.ARCHIVE, kind("7z\u00bc\u00af\u0027\u001c\u0000\u0004"))
        assertEquals(FileKind.ARCHIVE, kind("\u001f\u008b\u0008\u0000"))
        assertEquals(FileKind.PSD, kind("8BPS\u0000\u0001\u0000\u0000"))
        assertEquals("texturas de Photoshop", FileKind.ADOBE, kind("8BPT\u0000\u0001\u0000\u0000", "texturas.pat"))
        assertEquals(FileKind.IMAGE, kind("\u0089PNG\r\n\u001a\n"))
        assertEquals(FileKind.IMAGE, kind("\u00ff\u00d8\u00ff\u00e0\u0000\u0010JFIF"))
        assertEquals(FileKind.IMAGE, kind("RIFF\u0000\u0000\u0000\u0000WEBPVP8 "))
        assertEquals(FileKind.IMAGE, kind("\u0000\u0000\u0000\u0018ftypheic\u0000\u0000"))
        assertEquals("un video no es una imagen", FileKind.VIDEO, kind("\u0000\u0000\u0000\u0018ftypmp42\u0000\u0000"))
        // los videos: MP4, MOV (también los que no empiezan por «ftyp»), WebM o MKV, y AVI
        for (h in listOf("ftypisom", "ftypqt  ", "moov", "mdat", "wide")) assertEquals(h, FileKind.VIDEO, kind("\u0000\u0000\u0000\u0018$h"))
        assertEquals(FileKind.VIDEO, kind("\u001a\u0045\u00df\u00a3\u0001\u0000")); assertEquals(FileKind.VIDEO, kind("RIFF\u0000\u0000\u0000\u0000AVI LIST"))
        assertEquals("por su nombre", FileKind.VIDEO, kind("G@\u0011\u0010", "paseo.MTS"))
        assertEquals(FileKind.PROJECT, kind("{\"app\":\"trazo\",\"v\":2}"))
        assertEquals("con BOM y espacios", FileKind.PROJECT, kind("\u00ef\u00bb\u00bf \n {\"app\":\"trazo\"}"))
        // sin pistas en el contenido, el nombre
        assertEquals(FileKind.ABR, kind("??????????", "Pinceles.ABR"))
        assertEquals(FileKind.PROJECT, kind("??????????", "dibujo.trazo"))
        assertEquals(FileKind.UNKNOWN, kind("no soy un pincel", "nota.txt"))
        assertEquals("vacío, con nombre de .abr: se intenta y avisa", FileKind.ABR, kind(ByteArray(0), "vacío.abr"))
    }

    @Test fun losAbrDeUnZip() {
        // en carpetas, en otro .zip adentro, con las copias de macOS y otras cosas
        val inner = zip(entries = arrayOf("Lápices secos.abr" to fixture("v2.abr")))
        val z = zip(entries = arrayOf("Tintas/Tinta.abr" to fixture("v6-1.abr"), "__MACOSX/Tintas/._Tinta.abr" to ByteArray(40),
            "léeme.txt" to "hola".toByteArray(), "más.zip" to inner, "Tintas/Otra.ABR" to fixture("v10.abr")))
        val r = scan(z)
        assertEquals(listOf("Tinta.abr", "Lápices secos.abr", "Otra.ABR"), r.abrs.map { it.second })
        assertTrue(r.abrs[0].first.readBytes().contentEquals(fixture("v6-1.abr")))
        assertTrue(r.abrs[1].first.readBytes().contentEquals(fixture("v2.abr")))
        assertTrue(!r.otherApp && !r.archives && !r.full && !r.damaged)
    }

    @Test fun nombresDeWindows() {
        // un .zip hecho en Windows: los nombres con acentos no están en UTF-8 (y el lector de Java se queja)
        val z = zip(Charset.forName("IBM437"), "Pinceles ñandú.abr" to fixture("v2.abr"), "Café.abr" to fixture("v1.abr"))
        val r = scan(z)
        assertEquals(listOf("Pinceles ñandú.abr", "Café.abr"), r.abrs.map { it.second })
        assertEquals("los de la primera pasada se borran", 2, r.abrs.first().first.parentFile!!.listFiles()!!.size)
    }

    @Test fun porQueNoHayPinceles() {
        assertTrue("pinceles de otra app", scan(zip(entries = arrayOf("brushset.plist" to ByteArray(4), "A/Brush.archive" to ByteArray(4)))).otherApp)
        assertTrue("otro comprimido", scan(zip(entries = arrayOf("pinceles.rar" to ByteArray(9)))).archives)
        assertTrue("ajustes de herramientas", scan(zip(entries = arrayOf("lápices.tpl" to ByteArray(9)))).presets)
        val full = scan(zip(entries = arrayOf("a.abr" to fixture("v6-2.abr"))), cap = 1000)
        assertTrue("sin espacio", full.full && full.abrs.isEmpty())
        // cortado a la mitad: sirve lo que se alcanzó a sacar
        val z = zip(entries = arrayOf("a.abr" to fixture("v2.abr"), "b.abr" to fixture("v6-2.abr")))
        val cut = scan(z.copyOf(z.size / 2))
        assertTrue("dañado: ${cut.abrs.map { it.second }}", cut.damaged && cut.abrs.map { it.second } == listOf("a.abr"))
    }
}
