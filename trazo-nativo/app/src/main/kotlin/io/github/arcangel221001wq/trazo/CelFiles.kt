package io.github.arcangel221001wq.trazo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import io.github.arcangel221001wq.trazo.engine.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Las imágenes de los cuadros de una animación que no se están viendo: cada una en su archivo (PNG; las de un video, JPG), que no se
 * escribe nunca encima. Nacen en una carpeta aparte y, al guardar el dibujo, pasan a la suya ([CelFile.into]).
 *
 * Se escriben y se leen en sus propios hilos, no en el del disco: ese espera al de dibujo, y el de dibujo puede tener que esperar a
 * estos.
 */
internal class CelFiles(ctx: Context, private val disk: Disk) : Boxes {
    private val root = File(ctx.filesDir, "cuadros")
    private val here = File(root, "$RUN-${stores.incrementAndGet()}")
    /** Memoria para los píxeles que esperan a que se los escriba y, aparte, para los que se leen por adelantado. */
    private val most = (Runtime.getRuntime().maxMemory() / 6).coerceIn(24L shl 20, 128L shl 20)
    private val waiting = AtomicLong()
    private val names = AtomicInteger()
    /** Las que alguien puede necesitar todavía (también para deshacer), por el nombre de su archivo. */
    private val alive = ConcurrentHashMap<String, WeakReference<CelFile>>()

    private fun pool(name: String) = ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, name).also { it.priority = Thread.NORM_PRIORITY - 1; it.isDaemon = true }
    }.also { it.allowCoreThreadTimeOut(true) }
    private val writers = pool("trazo-cuadros")
    private val readers = pool("trazo-leer")

    init {
        // lo que quedó de otra vez que la app se cerró de golpe (lo guardado está en las carpetas de los dibujos)
        root.listFiles()?.forEach { if (!it.name.startsWith(RUN)) it.deleteRecursively() }
    }

    /** Un archivo que todavía no existe, para una imagen nueva. */
    fun fresh(ext: String): File {
        if (!here.isDirectory && !here.mkdirs()) throw IOException("no se pudo crear $here")
        return File(here, "C${System.currentTimeMillis().toString(36)}-${names.incrementAndGet().toString(36)}.$ext")
    }

    override fun put(px: ByteBuffer, w: Int, h: Int): Box {
        val b = CelFile(w, h, fresh("png"), px)
        alive[b.name] = WeakReference(b)
        val n = w * h * 4L
        val job = FutureTask<Unit> { try { b.save() } finally { waiting.addAndGet(-n) } }
        b.job = job
        // si se juntan demasiadas, se escribe aquí mismo: quien llama espera, y la memoria no se llena
        if (waiting.addAndGet(n) > most) job.run() else writers.execute(job)
        return b
    }

    /** Guarda en un archivo una foto (un cuadro de un video) y la suelta. Espera a que esté en el disco. */
    fun photo(bm: Bitmap): CelFile {
        val w = bm.width; val h = bm.height
        // primero en memoria: si el disco falla, Android no diría por qué
        val o = ByteArrayOutputStream(1 shl 18)
        try { if (!bm.compress(Bitmap.CompressFormat.JPEG, PHOTO, o)) throw IOException("no se pudo comprimir") } finally { bm.recycle() }
        val f = fresh("jpg")
        disk.create(f) { o.writeTo(it) }
        return adopt(f, w, h)
    }

    /** Lo que queda libre en la tableta. */
    val free: Long get() = root.apply { mkdirs() }.usableSpace

    /** Una imagen que al final no se va a usar. */
    fun drop(b: Box) { (b as? CelFile)?.let { alive.remove(it.name); File(here, it.name).delete() } }

    /** Una imagen de [w] × [h] que ya está entera en el disco. */
    fun adopt(f: File, w: Int, h: Int): CelFile = CelFile(w, h, f, null).also { alive[f.name] = WeakReference(it) }

    /** Alguien puede necesitar el archivo [name], aunque el dibujo guardado ya no lo nombre. */
    fun uses(name: String): Boolean {
        val r = alive[name] ?: return false
        if (r.get() != null) return true
        alive.remove(name, r)
        return false
    }

    /** Se cerró el dibujo: nada de lo que quedó hace falta (lo guardado está en su carpeta). */
    fun clear() {
        synchronized(soon) { soon.clear() }
        synchronized(ready) { ready.clear() }
        alive.values.forEach { it.get()?.gone = true }
        alive.clear()
        here.listFiles()?.forEach { it.delete() }
    }

    // ---------- por adelantado ----------

    /** Las que se van a leer pronto, en orden, y las que ya están leídas y nadie usó. */
    private val soon = ArrayDeque<CelFile>()
    private val ready = LinkedHashSet<CelFile>()

    override fun expect(l: List<Box>) {
        val n = synchronized(soon) { soon.clear(); l.forEach { if (it is CelFile && !it.near) soon.add(it) }; soon.size }
        repeat(min(n, 2)) { readers.execute(::fetch) }
    }

    private fun fetch() {
        while (true) {
            val b = synchronized(soon) { soon.removeFirstOrNull() } ?: return
            if (b.near) continue
            try { b.fetch() } catch (t: Throwable) { Log.w("Trazo", "leer ${b.name}", t); continue }
            synchronized(ready) {
                if (!b.near) return@synchronized
                ready.add(b)
                var n = ready.sumOf { it.w * it.h * 4L }
                val i = ready.iterator()
                while (n > most && i.hasNext()) { val o = i.next(); if (o === b) break; n -= o.w * o.h * 4L; o.letGo(); i.remove() }
            }
        }
    }

    /** Una imagen en su archivo. */
    inner class CelFile(override val w: Int, override val h: Int, private var file: File, @Volatile private var px: ByteBuffer?) : Box {
        val name: String = file.name
        val jpeg = name.endsWith(".jpg")
        /** Se está escribiendo (o no se pudo). null: ya está en el disco. */
        @Volatile internal var job: FutureTask<Unit>? = null
        @Volatile internal var gone = false

        override val near get() = px != null

        override fun read(): ByteBuffer? {
            val p = px ?: return decode()
            // ya está en el disco, y desde ahora en la GPU: la memoria no la necesita
            if (job == null) { letGo(); synchronized(ready) { ready.remove(this) } }
            return p.duplicate().order(ByteOrder.nativeOrder()).also { it.rewind() }
        }

        private fun open() = synchronized(this) { FileInputStream(file) }

        private fun decode(): ByteBuffer? = try {
            val o = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false }
            val bm = open().use { BitmapFactory.decodeStream(BufferedInputStream(it, 1 shl 16), null, o) }
            if (bm == null || bm.width != w || bm.height != h) null else Images.pixels(bm, w, h).also { bm.recycle() }
        } catch (x: IOException) { Log.w("Trazo", "leer $name", x); null }

        internal fun fetch() { if (px == null) px = decode() }
        internal fun letGo() { if (job == null) px = null }

        /** La escribe en el disco. */
        internal fun save() {
            val p = px ?: return
            if (gone) return
            disk.create(file) { Png.write(it, p, w, h) }
            job = null
            px = null
            if (gone) file.delete()
        }

        /** Espera a que esté en el disco. Si no se había podido escribir, se intenta otra vez, y si no se puede, lanza por qué. */
        private fun written() {
            val j = job ?: return
            try { j.get() } catch (x: ExecutionException) { save() }
        }

        /** La lleva a la carpeta [dir], donde queda. Devuelve true si no estaba ahí. */
        fun into(dir: File): Boolean {
            written()
            synchronized(this) {
                if (file.parentFile == dir) return false
                val to = File(dir, name)
                Files.move(file.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
                file = to
                return true
            }
        }

        /** Copia el archivo tal cual. */
        fun copyTo(out: OutputStream) { written(); open().use { it.copyTo(out, 1 shl 16) } }
    }

    private companion object {
        /** Esta vez que se abrió la app: puede haber dos [Store] a la vez, si se cierra y se abre enseguida. */
        val RUN = UUID.randomUUID().toString().take(8)
        val stores = AtomicInteger()
        /** La calidad de los cuadros de un video: es una guía para dibujar encima. */
        const val PHOTO = 88
    }
}

/** Cómo va la animación en doc.json y en un .trazo. */
internal object AnimJson {
    /** Los cuadros (cuánto dura cada uno), la velocidad y qué pasa al final. */
    fun strip(a: Anim): JSONObject = JSONObject().put("fps", a.fps).put("loop", a.loop.key)
        .put("frames", JSONArray(a.frames.map { JSONObject().put("hold", it.hold) }))

    class Strip(val holds: List<Int>, val fps: Int, val loop: Loop)

    /** null: no es una animación. */
    fun strip(o: JSONObject?): Strip? {
        val f = o?.optJSONArray("frames")?.takeIf { it.length() > 0 } ?: return null
        return Strip(List(min(f.length(), Anim.MAX_FRAMES)) { f.optJSONObject(it)?.optInt("hold", 1) ?: 1 }, o.optInt("fps", 12), Loop.of(o.optString("loop")))
    }

    /** El mismo número, escrito lo más corto posible (12.3 y no 12.300000190734863). */
    private fun n(v: Float) = v.toString().toDouble()

    /** Los datos de [c]: en qué cuadros está ([at], sus lugares), dónde va y de dónde salen sus píxeles. [iw] × [ih]: lo que mide su imagen. */
    fun cel(at: List<Int>, c: Cel, iw: Int, ih: Int): JSONObject {
        val p = c.place
        val o = JSONObject().put("f", JSONArray(at)).put("x", n(p.x)).put("y", n(p.y)).put("w", n(p.w)).put("h", n(p.h))
        if (p.sx != 0f || p.sy != 0f || p.sw != iw.toFloat() || p.sh != ih.toFloat()) o.put("sx", n(p.sx)).put("sy", n(p.sy)).put("sw", n(p.sw)).put("sh", n(p.sh))
        if (p.fx) o.put("fx", true)
        if (p.fy) o.put("fy", true)
        Web.join(c.source, null)?.let { s -> for (k in s.keys()) o.put(k, s.get(k)) }
        return o
    }

    /** Los lugares de la tira donde está lo que dice [o]. */
    fun frames(o: JSONObject): List<Int> {
        val a = o.optJSONArray("f") ?: return listOfNotNull(o.optInt("f", -1).takeIf { it >= 0 })
        return List(a.length()) { a.optInt(it, -1) }.filter { it >= 0 }
    }

    /** Dónde va en el lienzo una imagen de [iw] × [ih]. null: no tiene sentido. */
    fun place(o: JSONObject, iw: Int, ih: Int): Place? {
        fun f(k: String, d: Double) = o.optDouble(k, d).toFloat()
        val p = Place(f("x", 0.0), f("y", 0.0), f("w", iw.toDouble()), f("h", ih.toDouble()),
            f("sx", 0.0), f("sy", 0.0), f("sw", iw.toDouble()), f("sh", ih.toDouble()), o.optBoolean("fx"), o.optBoolean("fy"))
        return p.takeIf { it.fits(iw, ih) }
    }
}
