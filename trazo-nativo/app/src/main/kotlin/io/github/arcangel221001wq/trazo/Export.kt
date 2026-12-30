package io.github.arcangel221001wq.trazo

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import io.github.arcangel221001wq.trazo.engine.*
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------- algo que tarda ----------

/** Se dejó de hacer algo largo porque se tocó «Cancelar»: no hay nada que explicar. */
internal class Stopped : Exception()

/** Algo que tarda: mientras dura se ve [label] y cuánto va, y se puede cancelar. */
internal class Work(private val m: AppModel, private val label: String) {
    @Volatile var stopped = false
        private set
    private var said = 0

    init { m.busy = label; m.busyStop = { stopped = true; m.busyStop = null; m.busy = "Cancelando…" } }

    /** Va por la parte [f] (0..1). false: se canceló, y hay que dejarlo. */
    fun at(f: Float): Boolean {
        val n = (f * 100).toInt()
        if (n != said) { said = n; m.main.post { if (m.busyStop != null) m.busy = "$label $n %" } }
        return !stopped
    }
    /** Desde aquí ya no se puede cancelar (o ya terminó). */
    fun last() { m.main.post { m.busyStop = null } }
}

// ---------- dónde queda ----------

/** Las carpetas de la tableta donde queda lo que se guarda para otras apps, y cómo se llaman. */
internal enum class Folder(val dir: String, val label: String) {
    PICTURES(Environment.DIRECTORY_PICTURES, "Imágenes"), MOVIES(Environment.DIRECTORY_MOVIES, "Películas"), DOWNLOADS(Environment.DIRECTORY_DOWNLOADS, "Descargas");

    fun uri(): Uri = MediaStore.VOLUME_EXTERNAL_PRIMARY.let {
        when (this) { PICTURES -> MediaStore.Images.Media.getContentUri(it); MOVIES -> MediaStore.Video.Media.getContentUri(it); DOWNLOADS -> MediaStore.Downloads.getContentUri(it) }
    }
}

/** Guarda un archivo que se llama [name] en [to] › Trazo. Si algo falla, no queda a medias. */
internal fun Context.keep(to: Folder, name: String, type: String, write: (OutputStream) -> Unit): Uri {
    val r = contentResolver
    val uri = r.insert(to.uri(), ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, type)
        put(MediaStore.MediaColumns.RELATIVE_PATH, to.dir + "/Trazo")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }) ?: throw IOException("MediaStore")
    try {
        (r.openOutputStream(uri) ?: throw IOException("MediaStore")).use(write)
        r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (t: Throwable) { runCatching { r.delete(uri, null, null) }; throw t }
    return uri
}

// ---------- la animación ----------

/** En qué se guarda una animación; [side]: el lado más largo con que se ofrece. */
enum class FilmKind(val label: String, val ext: String, internal val type: String, internal val to: Folder, val side: Int) {
    VIDEO("Video (MP4)", ".mp4", "video/mp4", Folder.MOVIES, 1920),
    GIF("GIF", ".gif", "image/gif", Folder.PICTURES, 720),
    FRAMES("Cuadros (PNG)", ".zip", "application/zip", Folder.DOWNLOADS, 65536);

    /** Los tamaños para elegir en un lienzo de [w] × [h], del más grande al más chico. */
    fun sizes(w: Int, h: Int): List<Pair<Int, Int>> {
        val long = max(w, h)
        val all = ArrayList<Pair<Int, Int>>()
        for (s in listOf(long) + SIDES.filter { it < long }) {
            val k = s / long.toFloat()
            val a = max(1, (w * k).roundToInt()); val b = max(1, (h * k).roundToInt())
            // un video tiene que medir lo que sepa hacer la tableta
            val p = if (this == VIDEO) Mp4.size(a, b) else a to b
            // dos casi iguales no ayudan a elegir
            if (all.isEmpty() || max(p.first, p.second) < all.last().let { max(it.first, it.second) } * .85f) all.add(p)
        }
        return all
    }
    /** El que se ofrece de entrada: el más grande que no se pasa. */
    fun usual(sizes: List<Pair<Int, Int>>) = sizes.firstOrNull { max(it.first, it.second) <= side + 8 } ?: sizes.last()

    private companion object { val SIDES = listOf(3840, 1920, 1280, 720, 480) }
}

/** Cómo se exporta una animación: a [w] × [h], con el video de abajo o sin él, y [turns] veces seguidas. */
class FilmWay(val kind: FilmKind, val w: Int, val h: Int, val video: Boolean, val turns: Int)

/** Escribe en [f] la animación del dibujo abierto. */
internal fun Store.writeFilm(f: File, way: FilmWay, work: Work) {
    val (a, paper) = rt.get { e -> (e.doc.anim ?: throw Problem("Este dibujo no es una animación")) to e.doc.paperOn }
    // qué cuadro se ve, y por cuántos tiempos
    val turn = ArrayList<IntArray>()
    for (i in a.turn()) if (turn.lastOrNull()?.get(0) == i) turn.last()[1]++ else turn.add(intArrayOf(i, 1))
    val runs = List(if (way.kind == FilmKind.VIDEO) way.turns.coerceAtLeast(1) else 1) { turn }.flatten()
    val out: FilmFile = when (way.kind) {
        FilmKind.VIDEO -> video(f, way.w, way.h, a.fps)
        FilmKind.GIF -> GifFile(f, way.w, way.h, a.loop != Loop.ONCE, !paper, Gif.times(runs.map { it[1] }, a.fps))
        FilmKind.FRAMES -> ZipFrames(f, way.w, way.h, paper)
    }
    // mientras se guarda un cuadro se va preparando el que sigue
    val ahead = Executors.newSingleThreadExecutor()
    fun read(k: Int) = ahead.submit(Callable { rt.get { e -> e.readFrame(runs[k][0], way.w, way.h, video = way.video) } })
    try {
        var next = read(0)
        for (k in runs.indices) {
            val px = try { next.get() } catch (x: ExecutionException) { throw x.cause ?: x }
            if (k + 1 < runs.size) next = read(k + 1)
            out.add(px, runs[k][1])
            if (!work.at((k + 1f) / runs.size)) throw Stopped()
        }
        work.last()
        out.finish()
    } finally { ahead.shutdown(); out.close() }
}

/** Guarda la animación donde la ven las otras apps. Devuelve en qué carpeta. */
internal fun Store.keepFilm(name: String, way: FilmWay, work: Work): Folder {
    val f = filmFile(name, way)
    try {
        writeFilm(f, way, work)
        ctx.keep(way.kind.to, f.name, way.kind.type) { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) } }
    } finally { f.delete() }
    return way.kind.to
}

/** Escribe la animación en la caché, para compartirla. */
internal fun Store.filmForShare(name: String, way: FilmWay, work: Work): File =
    filmFile(name, way).also { f -> try { writeFilm(f, way, work) } catch (t: Throwable) { f.delete(); throw t } }

private fun Store.filmFile(name: String, way: FilmWay): File {
    val dir = File(ctx.cacheDir, "share")
    dir.deleteRecursively(); dir.mkdirs()
    return File(dir, Store.safeName(name) + way.kind.ext)
}

private class GifFile(f: File, w: Int, h: Int, forever: Boolean, clear: Boolean, private val times: IntArray) : FilmFile {
    private val out = BufferedOutputStream(FileOutputStream(f), 1 shl 16)
    private val gif = Gif(out, w, h, forever, clear)
    private var k = 0
    override fun add(px: ByteBuffer, ticks: Int) = gif.add(px, times[k++])
    override fun finish() = gif.finish()
    override fun close() = out.close()
}

/** Un .zip con una imagen por tiempo, numeradas: así las toman los programas de edición, con la velocidad de la animación. */
private class ZipFrames(f: File, private val w: Int, private val h: Int, private val opaque: Boolean) : FilmFile {
    private val out = ZipOutputStream(BufferedOutputStream(FileOutputStream(f), 1 shl 16)).also { it.setLevel(Deflater.NO_COMPRESSION) }
    private var n = 0
    override fun add(px: ByteBuffer, ticks: Int) {
        val png = ByteArrayOutputStream(min(w * h, 1 shl 20)).also { Png.write(it, px, w, h, opaque, 6) }
        repeat(ticks) { out.putNextEntry(ZipEntry("cuadro-%04d.png".format(++n))); png.writeTo(out); out.closeEntry() }
    }
    override fun finish() = out.finish()
    override fun close() = out.close()
}
