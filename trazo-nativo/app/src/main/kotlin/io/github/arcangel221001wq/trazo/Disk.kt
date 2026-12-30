package io.github.arcangel221001wq.trazo

import android.system.ErrnoException
import android.system.OsConstants
import io.github.arcangel221001wq.trazo.engine.GpuMemoryException
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException

/** Un problema que se cuenta tal cual a quien usa la app: qué pasó y qué hacer. */
class Problem(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Qué decir de [t] a quien usa la app ([otherwise] si no es algo conocido). */
fun explain(t: Throwable, otherwise: String): String = when {
    t is Problem -> t.message ?: otherwise
    t is OutOfMemoryError || t is GpuMemoryException -> "La tableta no tiene memoria para eso. Cierra otras apps o prueba con un lienzo más chico."
    noSpace(t) -> "No queda espacio en la tableta. Libera un poco y vuelve a intentarlo."
    else -> otherwise
}

/** No queda espacio en la tableta. */
internal fun noSpace(t: Throwable): Boolean =
    generateSequence(t) { it.cause }.take(5).any { (it is ErrnoException && it.errno == OsConstants.ENOSPC) || it.message?.contains("ENOSPC") == true }

/**
 * Escribir y leer archivos sin romper lo que había: un archivo o queda como estaba o queda entero el nuevo, aunque se acabe el
 * espacio o se apague la tableta. (Es una clase abierta para que las pruebas puedan hacer fallar el disco.)
 */
open class Disk {
    protected open fun output(f: File) = FileOutputStream(f)

    /** Escribe un archivo que todavía no existe y espera a que esté de verdad en el disco. Si falla, lo borra. */
    fun create(f: File, w: (OutputStream) -> Unit) {
        try {
            output(f).use { o ->
                val b = BufferedOutputStream(o, 1 shl 16)
                w(b)
                b.flush()
                o.fd.sync()
            }
        } catch (t: Throwable) { f.delete(); throw t }
    }

    /** Reemplaza un archivo de una sola vez. */
    fun replace(f: File, w: (OutputStream) -> Unit) {
        val tmp = File(f.parentFile, f.name + TMP)
        create(tmp, w)
        try { Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE) } catch (t: Throwable) { tmp.delete(); throw t }
    }

    /** Espera a que lo que se movió a la carpeta [dir] quede anotado en el disco. */
    fun syncFolder(dir: File) { runCatching { FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) } } }

    /** Escribe píxeles comprimidos (el nivel más rápido). */
    fun createPixels(f: File, px: ByteBuffer) = create(f) { out ->
        val def = Deflater(1)
        try {
            val z = DeflaterOutputStream(out, def, 1 shl 16)
            val chunk = ByteArray(1 shl 16)
            px.position(0)
            while (px.hasRemaining()) {
                val n = minOf(chunk.size, px.remaining())
                px.get(chunk, 0, n); z.write(chunk, 0, n)
            }
            z.finish()
        } finally { def.end() }
    }

    /**
     * Llena [px] con lo que escribió [createPixels]. false si el archivo está dañado: queda lo que se alcanzó a leer y el resto
     * transparente. (Si lo que falla es la lectura del disco, la IOException sigue de largo.)
     */
    fun readPixels(f: File, px: ByteBuffer): Boolean {
        val chunk = ByteArray(1 shl 16)
        px.clear()
        val whole = try {
            InflaterInputStream(BufferedInputStream(FileInputStream(f), 1 shl 16)).use { z ->
                while (px.hasRemaining()) {
                    val n = z.read(chunk, 0, minOf(chunk.size, px.remaining()))
                    if (n < 0) break
                    px.put(chunk, 0, n)
                }
                // leer hasta el final comprueba la suma de control
                !px.hasRemaining() && z.read() < 0
            }
        } catch (e: ZipException) { false } catch (e: EOFException) { false }
        chunk.fill(0)
        while (px.hasRemaining()) px.put(chunk, 0, minOf(chunk.size, px.remaining()))
        px.position(0)
        return whole
    }

    companion object { const val TMP = ".tmp" }
}
