package io.github.arcangel221001wq.trazo

import android.content.Intent
import android.net.Uri
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Pinceles de Photoshop que llegan de otra app (Archivos, Compartir): un .abr suelto o un .zip con varios. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class AbrIntentTest {
    @After fun clean() { MainActivity.Holder.model = null }

    /** Los .abr de prueba del motor (los escribe engine/src/test/abr-fixtures/make.js). */
    private fun fixture(name: String) =
        listOf(File("../engine/src/test/resources/abr/$name"), File("engine/src/test/resources/abr/$name")).first { it.exists() }

    private fun downloads() = File(RuntimeEnvironment.getApplication().filesDir, "descargas").also { it.mkdirs() }

    /** Espera al hilo de archivos y a lo que este le devuelve al principal, hasta que se cumpla [ok]. */
    private fun waitFor(m: AppModel, ok: () -> Boolean) {
        val t0 = System.currentTimeMillis()
        while (!ok() && System.currentTimeMillis() - t0 < 30_000) { m.store.io.submit {}.get(); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue("terminó", ok())
    }

    @Test fun abrirUnAbr() {
        val f = fixture("v6-2.abr").copyTo(File(downloads(), "Mis_tintas.abr"), true)
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.fromFile(f))).setup().get()
        val m = MainActivity.Holder.model!!
        waitFor(m) { m.brushLib.groups().size == 3 && m.busy == null }
        assertEquals(listOf("Tintas", "Viejas", "Mis tintas"), m.brushLib.groups().map { it.first })
        assertEquals("abrDone", m.dialog)
        assertTrue("el original no se toca", f.exists())
        assertTrue("sin copias en la caché", File(a.cacheDir, "importar").listFiles().isNullOrEmpty())
    }

    @Test fun compartirUnZipConVarios() {
        // dos .abr (uno en una carpeta), la copia que agrega macOS y un texto
        val zf = File(downloads(), "paquete.zip")
        ZipOutputStream(zf.outputStream()).use { z ->
            fun put(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
            put("Lápices.abr", fixture("v2.abr").readBytes())
            put("extra/Secos.abr", fixture("v6-1.abr").readBytes())
            put("__MACOSX/extra/._Secos.abr", ByteArray(40))
            put("léeme.txt", "hola".toByteArray())
        }
        val i = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, Uri.fromFile(zf))
        Robolectric.buildActivity(MainActivity::class.java, i).setup()
        val m = MainActivity.Holder.model!!
        waitFor(m) { m.brushLib.groups().size == 2 && m.busy == null }
        assertEquals(listOf("Lápices", "Secos"), m.brushLib.groups().map { it.first })
        assertEquals(5, m.brushLib.list.size)
        assertTrue("todos se leyeron: ${m.abrReport?.failed}", m.abrReport!!.failed.isEmpty())
    }

    @Test fun unArchivoQueNoEsDePinceles() {
        val f = File(downloads(), "nota.txt").also { it.writeText("no soy un pincel") }
        Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.fromFile(f))).setup()
        val m = MainActivity.Holder.model!!
        waitFor(m) { m.dialog == "notice" }
        assertEquals("Trazo no reconoce este archivo", m.notice!!.title)
        assertTrue(m.notice!!.text.contains("nota.txt") && m.brushLib.list.isEmpty() && m.busy == null)
    }

    /** Elige [f] en el selector de archivos que abrió la actividad. */
    private fun pick(a: MainActivity, f: File) {
        val sa = shadowOf(a)
        val started = sa.nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
        sa.receiveResult(started.intent, android.app.Activity.RESULT_OK, Intent().setData(Uri.fromFile(f)))
    }

    @Test fun unAbrDesdeElImportarDeLaGaleria() {
        // «Importar» → «Proyecto de Trazo» en la galería, eligiendo un .abr: se importan los pinceles (antes: «no es un
        // proyecto de Trazo válido»)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val m = MainActivity.Holder.model!!
        a.openProject()
        pick(a, fixture("v6-1.abr").copyTo(File(downloads(), "Pinceles secos.abr"), true))
        waitFor(m) { m.dialog == "abrDone" && m.busy == null }
        assertEquals(listOf("Pinceles secos"), m.brushLib.groups().map { it.first })
        assertEquals(3, m.brushLib.list.size)
    }

    @Test fun unAbrSinNombreNiExtension() {
        // de la nube o de Descargas puede llegar sin nombre: se reconoce por su contenido
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val m = MainActivity.Holder.model!!
        a.importBrush()
        pick(a, fixture("v10.abr").copyTo(File(downloads(), "1234"), true))
        waitFor(m) { m.dialog == "abrDone" && m.busy == null }
        assertEquals(3, m.brushLib.list.size)
    }

    @Test fun losQueNoSePuedenAbrirDicenPorQue() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val m = MainActivity.Holder.model!!
        val cases = listOf(
            File(downloads(), "pinceles.rar").also { it.writeBytes("Rar!\u001a\u0007\u0001\u0000basura".toByteArray(Charsets.ISO_8859_1)) } to "Archivo comprimido",
            File(downloads(), "retrato.psd").also { it.writeBytes("8BPS\u0000\u0001\u0000\u0000\u0000\u0000".toByteArray(Charsets.ISO_8859_1)) } to "Es un dibujo de Photoshop",
            File(downloads(), "otros.zip").also { f ->
                ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry("Lápices.brushset")); z.write(ByteArray(9)); z.closeEntry() }
            } to "Pinceles de otra app",
            File(downloads(), "roto.abr").also { it.writeBytes(ByteArray(64) { 7 }) } to "No se pudieron leer los pinceles",
        )
        for ((f, title) in cases) {
            m.dialog = null; m.notice = null
            a.importBrush()
            pick(a, f)
            waitFor(m) { m.dialog == "notice" && m.busy == null }
            assertEquals(f.name, title, m.notice!!.title)
            assertTrue(m.notice!!.text.contains(f.name))
        }
        // una imagen desde el botón de pinceles: explica cómo usarla como punta
        m.dialog = null
        a.importBrush()
        pick(a, File(downloads(), "foto.png").also { it.writeBytes(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)) })
        waitFor(m) { m.dialog == "notice" && m.busy == null }
        assertEquals("Es una imagen", m.notice!!.title)
        assertTrue(m.brushLib.list.isEmpty())
    }
}
