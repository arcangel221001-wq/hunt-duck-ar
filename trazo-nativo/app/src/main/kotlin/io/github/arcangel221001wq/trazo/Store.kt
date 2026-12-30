package io.github.arcangel221001wq.trazo

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.gl.RenderThread
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Un dibujo de la galería. [frames]: cuántos cuadros tiene, si es una animación (si no, 0). */
data class DrawingMeta(val id: String, val name: String, val w: Int, val h: Int, val updated: Long, val thumb: File?, val frames: Int = 0)

/**
 * Los dibujos en la memoria de la app: una carpeta por dibujo con doc.json, los píxeles de cada capa (RGBA premultiplicado y
 * comprimido) y una miniatura. En una animación, las capas que cambian tienen una imagen por cuadro ([CelFiles]).
 *
 * Los archivos de las capas nunca se escriben encima: una capa que cambió va a un archivo nuevo, y recién cuando todos están
 * enteros en el disco se reemplaza doc.json, que dice cuáles valen. Así, si algo falla o la app se cierra a la mitad, el dibujo
 * queda como en el guardado anterior.
 *
 * Las funciones esperan al disco y a la GPU: se llaman desde el hilo del disco ([io]) y, si algo sale mal, lanzan una excepción.
 */
class Store(internal val ctx: Context, internal val rt: RenderThread, internal val disk: Disk = Disk()) {
    val root = File(ctx.filesDir, "drawings").also { it.mkdirs() }
    /** Quién escribe los videos (las pruebas ponen otro). */
    internal var video: (File, Int, Int, Int) -> FilmFile = ::Mp4
    /** Los cuadros de la animación abierta. */
    internal val cels = CelFiles(ctx, disk)

    /** Un solo hilo de disco: los guardados no se pisan. (Si pasa un rato sin nada que hacer, el hilo se va.) */
    val io: ExecutorService = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "trazo-io").also { it.priority = Thread.NORM_PRIORITY - 1 }
    }.also { it.allowCoreThreadTimeOut(true) }

    // ---------- la galería ----------

    fun newId(): String = System.currentTimeMillis().toString(36) + UUID.randomUUID().toString().take(6)

    /** La carpeta de un dibujo (nunca la de todos: borrar «nada» no puede borrar la galería). */
    private fun dir(id: String): File {
        require(id.isNotEmpty() && id != "." && id != ".." && '/' !in id) { "id «$id»" }
        return File(root, id)
    }

    /** El doc.json de una carpeta; si no se puede leer, el que quedó a medio reemplazar. null si no hay ninguno que sirva. */
    private fun readDoc(dir: File): JSONObject? =
        listOf(DOC, DOC + Disk.TMP).firstNotNullOfOrNull { n -> File(dir, n).takeIf { it.exists() }?.let { f -> runCatching { JSONObject(f.readText()) }.getOrNull() } }

    private fun writeDoc(dir: File, j: JSONObject) = disk.replace(File(dir, DOC)) { it.write(j.toString().toByteArray()) }

    /** Los archivos de capas que nombra un doc.json. */
    private fun filesOf(j: JSONObject): Set<String> {
        val out = HashSet<String>()
        fun add(o: JSONObject?) { o?.optString("file")?.takeIf { it.isNotEmpty() }?.let(out::add) }
        val a = j.optJSONArray("layers") ?: return out
        for (i in 0 until a.length()) {
            val l = a.optJSONObject(i) ?: continue
            add(l); add(l.optJSONObject("mask"))
            l.optJSONArray("cels")?.let { c -> for (k in 0 until c.length()) add(c.optJSONObject(k)) }
        }
        return out
    }

    /** Borra de la carpeta de un dibujo lo que su doc.json ([j]) no nombra, menos lo que todavía haga falta. */
    private fun tidy(dir: File, j: JSONObject, needed: (String) -> Boolean = { false }) {
        // (si se cortó al reemplazar doc.json, el bueno puede ser el otro)
        val keep = filesOf(j) + DOC + (DOC + Disk.TMP) + THUMB
        dir.listFiles()?.forEach { if (it.name !in keep && !needed(it.name)) it.delete() }
    }

    fun list(): List<DrawingMeta> = (root.listFiles() ?: if (root.exists()) throw IOException("no se pudo leer $root") else emptyArray()).mapNotNull { d ->
        val j = readDoc(d) ?: return@mapNotNull null
        DrawingMeta(d.name, j.optString("name", "Sin título"), j.optInt("w"), j.optInt("h"), j.optLong("updated"), File(d, THUMB).takeIf { it.exists() },
            AnimJson.strip(j.optJSONObject("anim"))?.holds?.size ?: 0)
    }.sortedByDescending { it.updated }

    fun delete(id: String) {
        // sin doc.json ya no es un dibujo: si no se pudiera borrar algo más, no queda uno a medias en la galería
        File(dir(id), DOC).delete()
        if (!dir(id).deleteRecursively()) throw IOException("no se pudo borrar todo de $id")
    }

    fun rename(id: String, name: String) {
        val j = readDoc(dir(id)) ?: throw IOException("no se pudo leer $id")
        writeDoc(dir(id), j.put("name", name).put("updated", System.currentTimeMillis()))
    }

    /** Devuelve el id de la copia. */
    fun duplicate(id: String): String {
        val from = dir(id)
        val j = readDoc(from) ?: throw IOException("no se pudo leer $id")
        val copy = newId()
        val to = dir(copy)
        try {
            if (!to.mkdirs()) throw IOException("no se pudo crear $to")
            for (n in filesOf(j) + THUMB) File(from, n).takeIf { it.exists() }?.copyTo(File(to, n))
            writeDoc(to, unlinked(j).put("name", j.optString("name", "Sin título") + " copia").put("updated", System.currentTimeMillis()))
        } catch (t: Throwable) { to.deleteRecursively(); throw t }
        return copy
    }

    // ---------- el dibujo abierto ----------

    /** Un archivo con los píxeles de una capa, y la versión de la capa que tiene. */
    private class Stored(val file: String, val version: Long)
    private class LayerFiles(var px: Stored? = null, var mask: Stored? = null)
    /** Lo que ya está en el disco del documento abierto, por capa. Solo lo toca el hilo del disco. */
    private class OnDisk(val doc: Doc) {
        val layers = HashMap<Int, LayerFiles>()
        /** Las marcas del dibujo, si ya pasó de una versión a la otra, y qué tenía en la última ([contentSum]; "": otra cosa). */
        var pass: Pass? = null
        var passSum = ""
        /** Recién llegado de la otra versión, sin guardar todavía: el dibujo ([Snapshot.content]) tal como llegó. */
        var arrived: String? = null
    }
    private var opened: OnDisk? = null

    /** La lista de capas cambió mientras se leían: lo leído no va con lo que falta leer. */
    private class Changed : Exception() { override fun fillInStackTrace() = this }

    /** El documento en un momento (se arma en el hilo de dibujo, en un instante). */
    private class Snapshot(e: Engine) {
        /** [cels]: lo que tiene en cada cuadro (por su lugar), si es animada. */
        class L(val id: Int, val version: Long, val source: String?, val maskVersion: Long?, val json: JSONObject, val cels: List<Pair<Int, Cel>>?)
        val doc = e.doc
        private val epoch = doc.epoch
        val json: JSONObject = headOf(doc).put("native", 1).put("view", e.view.saved().let { v ->
            // la vista con que se deja (para abrirlo igual)
            JSONObject().put("s", v.s.toDouble()).put("r", v.r.toDouble()).put("f", v.f.toDouble())
                .put("cx", v.cx.toDouble()).put("cy", v.cy.toDouble()).put("fit", v.fitted)
        })
        private val anim = doc.anim?.also { json.put("anim", AnimJson.strip(it)).put(FRAME, it.at) }
        val layers = doc.layers.map { l ->
            val cels = e.celsOf(l)?.let { m -> anim!!.frames.mapIndexedNotNull { i, f -> m[f.id]?.let { i to it } } }
            val j = JSONObject().put("id", l.id).put("name", l.name).put("op", l.opacity.toDouble()).put("vis", l.visible).put("blend", l.blend.key)
                .put("lock", l.lockAlpha).put("clip", l.clip)
            if (l.locked) j.put("locked", true)
            if (l.video) j.put("video", true)
            if (l.mask != null) j.put("mask", JSONObject().put("on", l.maskOn))
            val now = e.look(l)
            // en una animada, de dónde salen los píxeles va con cada cuadro
            Web.join(now.source.takeIf { cels == null }, l.extra)?.let { j.put("extra", it.toString()) }
            L(l.id, now.version, now.source, if (l.mask != null) l.maskVersion else null, j, cels)
        }
        /** Dos momentos con el mismo texto tienen el mismo dibujo (la vista, y cuál de los cuadros se está viendo, no cuentan). */
        val content = listOf(doc.name, doc.dpi, doc.paper, doc.paperOn, doc.cur, json.opt("anim")).toString() +
            layers.map { l -> listOf(l.cels?.map { (i, c) -> "$i:${c.version}" } ?: l.version, l.maskVersion, l.json) }
        fun check(e: Engine) { if (e.doc !== doc || doc.epoch != epoch) throw Changed() }
    }

    /**
     * Guarda el documento abierto, si hay uno, como se ve: también lo que se está transformando, ajustando o licuando. Las capas se
     * leen de la GPU de a una y solo las que cambiaron; con [gentle], sin frenar el dibujo mientras la GPU las copia (aceleración
     * por hardware).
     */
    fun save(gentle: Boolean = false) { saved(gentle) }

    /** Guarda y devuelve lo que se guardó (null si no hay un documento abierto). */
    private fun saved(gentle: Boolean): Snapshot? {
        repeat(5) {
            val s = rt.get { e -> if (e.ready && e.doc.id.isNotEmpty()) Snapshot(e) else null } ?: return null
            // lo que se alcanzó a escribir sirve para el intento siguiente
            try { write(s, gentle); return s } catch (_: Changed) { Log.i("Trazo", "el dibujo cambió mientras se guardaba: se empieza otra vez") }
        }
        throw IOException("el dibujo no deja de cambiar")
    }

    /**
     * Guarda el documento abierto y lo cierra, con lo que estuviera a medias ya aplicado. Si se siguió dibujando mientras se
     * guardaba, se guarda otra vez: nada de lo que se vio en el lienzo se pierde al salir.
     */
    fun saveAndClose(gentle: Boolean = false) {
        repeat(20) {
            rt.get { it.finishPending() }
            val s = saved(gentle)
            if (rt.get { e -> (s == null || e.doc !== s.doc || !e.ready || Snapshot(e).content == s.content).also { if (it) e.closeDoc() } }) {
                forget()
                // los cuadros que solo hacían falta para deshacer
                if (s != null) runCatching { tidy(dir(s.doc.id), s.json) }
                return
            }
        }
        throw IOException("el dibujo no deja de cambiar")
    }

    private fun write(s: Snapshot, gentle: Boolean) {
        val dir = dir(s.doc.id)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no se pudo crear $dir")
        val on = opened?.takeIf { it.doc === s.doc } ?: OnDisk(s.doc).also { opened = it }
        // 1) las capas que cambiaron, en archivos nuevos
        var moved = false
        for (l in s.layers) {
            val f = on.layers.getOrPut(l.id) { LayerFiles() }
            if (l.cels != null) {
                f.px = null
                // el mismo contenido puede estar en varios cuadros: va una sola vez
                l.json.put("cels", JSONArray(l.cels.groupBy({ it.second }, { it.first }).map { (c, at) ->
                    val b = c.box as CelFiles.CelFile
                    if (b.into(dir)) moved = true
                    AnimJson.cel(at, c, b.w, b.h).put("file", b.name).put("iw", b.w).put("ih", b.h)
                }))
            } else if (f.px?.version != l.version) f.px = store(dir, "L${l.id}", s, l.id, gentle) { e, x ->
                // el texto o la escena 3D se anotaron para otros píxeles
                e.look(x).also { if (it.source != l.source) throw Changed() }.let { it.tex to it.version }
            }
            if (l.maskVersion != null && f.mask?.version != l.maskVersion)
                f.mask = store(dir, "M${l.id}", s, l.id, gentle) { _, x -> (x.mask ?: throw Changed()) to x.maskVersion }
            f.px?.let { l.json.put("file", it.file) }
            if (l.maskVersion != null) l.json.getJSONObject("mask").put("file", f.mask!!.file)
        }
        if (moved) disk.syncFolder(dir)
        val thumb = runCatching { thumb(s, gentle) }.getOrNull()
        // 2) doc.json, que desde ahora nombra a los nuevos
        s.json.put("updated", System.currentTimeMillis()).put("layers", JSONArray(s.layers.map { it.json }))
        if (on.arrived != null) on.passSum = if (on.arrived == s.content) contentSum(s.json) else ""
        on.pass?.let { s.json.put(Pass.KEY, it.toString()).put(Pass.SUM, on.passSum) }
        writeDoc(dir, s.json)
        on.arrived = null
        // 3) ya está guardado: lo que sigue puede fallar sin que se pierda nada
        if (thumb != null) runCatching { disk.replace(File(dir, THUMB)) { thumb.compress(Bitmap.CompressFormat.PNG, 100, it) }; thumb.recycle() }
        tidy(dir, s.json, cels::uses)
        // las capas que ya no están (se borraron) también perdieron sus archivos: si vuelven al deshacer, se escriben otra vez
        val ids = s.layers.associateBy { it.id }
        on.layers.keys.retainAll(ids.keys)
        for ((id, f) in on.layers) if (ids[id]?.maskVersion == null) f.mask = null
    }

    /** Escribe en un archivo nuevo los píxeles que elige [pick] de la capa [id]. */
    private fun store(dir: File, name: String, s: Snapshot, id: Int, gentle: Boolean, pick: (Engine, Layer) -> Pair<Tex, Long>): Stored {
        var n = System.currentTimeMillis()
        while (File(dir, "$name-${n.toString(36)}.bin").exists()) n++
        val f = File(dir, "$name-${n.toString(36)}.bin")
        val version = read(gentle, { e -> s.check(e); pick(e, e.doc.layer(id) ?: throw Changed()) }) { disk.createPixels(f, it) }
        return Stored(f.name, version)
    }

    /**
     * Lee de la GPU la textura que elige [pick] y le da sus píxeles a [use]. Con [gentle] la copia la hace la GPU por su cuenta
     * mientras el hilo de dibujo sigue con sus cuadros.
     */
    private fun <T> read(gentle: Boolean, pick: (Engine) -> Pair<Tex, T>, use: (ByteBuffer) -> Unit): T {
        if (gentle) {
            val (r, x) = rt.get { e -> val (t, x) = pick(e); t.readAsync() to x }
            try { if (arrives(r)) rt.get { r.map() }?.let { use(it); return x } } finally { runCatching { rt.get { r.release() } } }
        }
        val (px, x) = rt.get { e -> val (t, x) = pick(e); t.read() to x }
        use(px)
        return x
    }

    /** Espera a que la GPU termine de copiar, mirando cada poco. */
    private fun arrives(r: PendingRead): Boolean {
        val end = System.nanoTime() + 4_000_000_000L
        while (!rt.get { r.ready() }) { if (System.nanoTime() > end) return false; Thread.sleep(2) }
        return true
    }

    private fun thumb(s: Snapshot, gentle: Boolean): Bitmap? {
        if (gentle) {
            val r = rt.get { e -> s.check(e); e.docThumbRead(THUMB_SIDE) }
            try { if (arrives(r)) rt.get { r.take() }?.let { return Images.bitmap(it, r.w, r.h) } } finally { runCatching { rt.get { r.release() } } }
        }
        val t = rt.get { e -> s.check(e); e.docThumb(THUMB_SIDE) }
        return Images.bitmap(t.px, t.w, t.h)
    }

    // ---------- abrir ----------

    /** Empieza un dibujo nuevo, en blanco. [animated]: ya es una animación. */
    fun create(w: Int, h: Int, dpi: Float, paper: Int, name: String, animated: Boolean = false) {
        val id = newId()
        loading { rt.get { e -> e.newDoc(w, h, dpi, paper, name, id, animated) } }
    }

    /**
     * Abre un dibujo de la galería, capa por capa. Devuelve los nombres de las capas que no se pudieron leer enteras (se abren
     * con lo que se alcanzó a leer).
     */
    fun open(id: String): List<String> {
        val dir = dir(id)
        val j = readDoc(dir) ?: throw Problem("Los datos de ese dibujo están dañados: no se pudo abrir")
        val w = j.optInt("w"); val h = j.optInt("h")
        if (w !in 1..Engine.MAX_DOC || h !in 1..Engine.MAX_DOC) throw Problem("Los datos de ese dibujo están dañados: no se pudo abrir")
        val side = rt.get { it.maxSide }
        if (maxOf(w, h) > side) throw Problem("Ese dibujo mide $w × $h px, y la GPU de esta tableta llega a $side px por lado")
        val damaged = ArrayList<String>()
        val strip = AnimJson.strip(j.optJSONObject("anim"))
        // lo de un dibujo que no se llegó a cerrar bien
        forget()
        runCatching { tidy(dir, j) }
        loading {
            val doc = rt.get { e ->
                e.beginDoc(w, h, j.optDouble("dpi", 72.0).toFloat(), parseHex(j.optString("paper"), 0xFFFFFF), j.optBoolean("paperOn", true),
                    j.optString("name", "Sin título"), id, j.optLong("created", System.currentTimeMillis()))
                strip?.let { e.loadFrames(it.holds, j.optInt(FRAME), it.fps, it.loop) }
                e.doc
            }
            val on = OnDisk(doc)
            val arr = j.optJSONArray("layers") ?: JSONArray()
            // los mismos búferes para todas las capas: un dibujo grande no llena la memoria
            val px = Images.buffer(w, h)
            val mpx by lazy { Images.buffer(w, h) }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val m = o.optJSONObject("mask")
                val f = LayerFiles()
                var whole = true
                /** Lee el archivo que nombra [from]. Uno dañado se sigue nombrando (no se borra) mientras no cambie esa capa. */
                fun load(from: JSONObject, to: ByteBuffer): Stored? {
                    val file = File(dir, from.optString("file"))
                    if (!file.isFile) { whole = false; return null }
                    if (!disk.readPixels(file, to)) whole = false
                    return Stored(file.name, 0L)
                }
                val frames = o.optJSONArray("cels")?.takeIf { strip != null }?.let { a -> celsIn(dir, a) { whole = false } }
                if (frames == null) f.px = load(o, px)
                if (m != null) f.mask = load(m, mpx)
                val (source, extra) = Web.split(o.optString("extra").takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() })
                val name = o.optString("name", "Capa")
                val ll = LoadedLayer(name, o.optDouble("op", 1.0).toFloat(), o.optBoolean("vis", true), Blend.of(o.optString("blend")), o.optBoolean("lock"),
                    o.optBoolean("clip"), px.takeIf { f.px != null }, if (m == null) null else if (f.mask != null) mpx else Images.solid(w, h),
                    m?.optBoolean("on", true) ?: true, extra, o.optBoolean("locked"), source, frames, o.optBoolean("video"))
                val l = rt.get { e -> e.appendLayer(ll); e.doc.layers.last().let { Triple(it.id, it.version, it.maskVersion) } }
                on.layers[l.first] = LayerFiles(f.px?.let { Stored(it.file, l.second) }, f.mask?.let { Stored(it.file, l.third) })
                if (!whole) damaged += name
            }
            val v = viewOf(j)
            rt.get { e -> e.finishDoc(j.optInt("cur", 0)); if (v != null) e.restoreView(v) }
            passOf(id, j)?.let { on.pass = it; on.passSum = j.optString(Pass.SUM) }
            opened = on
        }
        return damaged
    }

    /** Lo que tiene una capa animada en cada cuadro, sin leer las imágenes todavía. Las que falten se dicen en [lost]. */
    private fun celsIn(dir: File, a: JSONArray, lost: () -> Unit): Map<Int, Cel> {
        val out = HashMap<Int, Cel>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val f = File(dir, o.optString("file")); val iw = o.optInt("iw"); val ih = o.optInt("ih")
            val p = if (iw in 1..MAX_IMAGE && ih in 1..MAX_IMAGE) AnimJson.place(o, iw, ih) else null
            if (p == null || !f.isFile) { lost(); continue }
            val c = Cel(cels.adopt(f, iw, ih), p, Web.split(o).first)
            for (k in AnimJson.frames(o)) out[k] = c
        }
        return out
    }

    /** La vista con que se dejó el dibujo. */
    private fun viewOf(j: JSONObject): View.Saved? = j.optJSONObject("view")?.let { o ->
        View.Saved(o.optDouble("s", 1.0).toFloat(), o.optDouble("r", 0.0).toFloat(), o.optDouble("f", 1.0).toFloat(),
            o.optDouble("cx", j.optInt("w") / 2.0).toFloat(), o.optDouble("cy", j.optInt("h") / 2.0).toFloat(), o.optBoolean("fit", true))
    }

    /** Abrir algo: si falla a la mitad, se cierra lo que se alcanzó a abrir (no queda un dibujo incompleto en el lienzo). */
    internal fun <T> loading(f: () -> T): T =
        try { f() } catch (t: Throwable) { runCatching { rt.get { it.closeDoc() } }; throw t }

    /** Cierra el documento abierto (al volver a la galería: la GPU queda libre y nada lo puede volver a guardar). */
    fun close() { rt.get { it.closeDoc() }; forget() }

    /** Ya no hay ningún documento abierto. */
    private fun forget() { opened = null; cels.clear() }

    // ---------- el mismo dibujo en las dos versiones (ver [Pass]) ----------

    /** Las marcas del dibujo [id], si ya pasó de una versión a la otra ([j]: su doc.json). */
    private fun passOf(id: String, j: JSONObject): Pass? = Pass.of(j.optString(Pass.KEY))?.takeIf { it.id == id }
    /** Un dibujo aparte: no es el mismo que está en la otra versión. */
    private fun unlinked(j: JSONObject) = j.apply { remove(Pass.KEY); remove(Pass.SUM) }

    /** El dibujo abierto, listo para pasar. [same]: no cambió desde la última vez. */
    internal class Ready(val pass: Pass?, val same: Boolean, internal val content: String)

    /**
     * Guarda el dibujo abierto y le pone su marca para pasar a la otra versión: una nueva, si cambió desde la última vez. Lo que
     * estuviera a medias se aplica antes: a la otra versión pasan las capas como son.
     */
    internal fun mark(gentle: Boolean = false): Ready {
        rt.get { it.finishPending() }
        val s = saved(gentle)
        val on = opened
        check(s != null && on != null) { "no hay un dibujo abierto" }
        val sum = contentSum(s.json)
        val old = on.pass
        if (old != null && on.passSum == sum) return Ready(old, true, s.content)
        val now = old?.next(newId()) ?: Pass.first(s.doc.id, newId()) ?: return Ready(null, false, s.content)
        writeDoc(dir(s.doc.id), s.json.put(Pass.KEY, now.toString()).put(Pass.SUM, sum))
        on.pass = now; on.passSum = sum
        return Ready(now, false, s.content)
    }

    /** El dibujo abierto sigue como cuando se marcó. */
    internal fun still(r: Ready) = rt.get { e -> e.ready && Snapshot(e).content == r.content }

    /** ¿Está en la galería el dibujo [id], con todo lo de la marca [mark]? (Solo lee: se puede preguntar desde cualquier hilo.) */
    internal fun has(id: String, mark: String): Boolean =
        runCatching { readDoc(dir(id))?.let { passOf(id, it) }?.marks?.contains(mark) }.getOrNull() == true

    /**
     * Cómo quedó un dibujo recién abierto: las capas que no se pudieron leer, si todavía no está en el disco y, si hubo que apartar al
     * que ya estaba, cómo se llama ahora ese.
     */
    internal class Entry(val damaged: List<String>, val fresh: Boolean, val apart: String? = null)

    /**
     * Abre un dibujo que llega de la versión completa: [f], un .trazo con sus marcas. Si es uno de la galería, sigue siendo ese (se
     * reemplaza al guardar, no antes). Si el de aquí también cambió por su lado, los dos se conservan.
     */
    internal fun arrive(f: File): Entry {
        val head = trazoHead(f)
        val p = Pass.of(head.optString(Pass.KEY)) ?: return Entry(readTrazo(f, head).damaged, true)
        val there = dir(p.id).exists()
        val old = if (there) readDoc(dir(p.id)) else null
        val here = old?.let { passOf(p.id, it) }
        // el de aquí es el mismo, o se siguió dibujando desde él
        if (here != null && p.last in here.marks) return Entry(open(p.id), false)
        val t = readTrazo(f, head)
        // si no se pudo leer entero, queda como un dibujo aparte: no reemplaza a ninguno
        if (t.damaged.isNotEmpty() || t.reduced) return Entry(t.damaged, true)
        val before = here != null && here.last in p.marks && old.optString(Pass.SUM) == contentSum(old)
        return loading {
            val apart = if (there && !before) setApart(p.id) else null
            opened = rt.get { e ->
                val d = e.doc
                d.id = p.id
                d.created = (old ?: head).optLong("created", d.created)
                // se vuelve al mismo lugar del lienzo
                if (old != null && old.optInt("w") == d.w && old.optInt("h") == d.h) viewOf(old)?.let(e::restoreView)
                e.publish()
                OnDisk(d).also { it.pass = p; it.arrived = Snapshot(e).content }
            }
            Entry(emptyList(), true, apart)
        }
    }

    /** El dibujo [id] de la galería le deja su lugar al que llega y sigue como uno aparte. Devuelve cómo se llama ahora. */
    private fun setApart(id: String): String? {
        val own = newId()
        if (!dir(id).renameTo(dir(own))) throw IOException("no se pudo mover $id")
        val j = readDoc(dir(own)) ?: return null
        val old = j.optString("name", "Sin título")
        val name = old.removeSuffix(APART).take(60 - APART.length) + APART
        // (si no se pudiera escribir, queda con su nombre de antes: ya es otro dibujo, porque su carpeta es otra)
        return try { writeDoc(dir(own), unlinked(j).put("name", name)); name } catch (e: IOException) { Log.w("Trazo", "apartar $id", e); old }
    }

    companion object {
        private const val DOC = "doc.json"
        private const val THUMB = "thumb.png"
        private const val THUMB_SIDE = 360
        private const val APART = " (tablet)"
        /** (doc.json) Cuál de los cuadros se estaba viendo. */
        internal const val FRAME = "frame"
        /** Lo más que puede medir la imagen de un cuadro, por lado. */
        internal const val MAX_IMAGE = 8192

        /** Los datos del documento que van igual en doc.json y en un .trazo. */
        internal fun headOf(d: Doc): JSONObject = JSONObject().put("app", "trazo").put("v", 2).put("name", d.name).put("w", d.w).put("h", d.h)
            .put("dpi", d.dpi.toDouble()).put("paper", hex(d.paper)).put("paperOn", d.paperOn).put("cur", d.cur)
            .put("created", d.created).put("updated", System.currentTimeMillis())

        fun hex(c: Int) = "#%06x".format(java.util.Locale.ROOT, c and 0xFFFFFF)
        fun parseHex(s: String?, d: Int): Int =
            if (s != null && Regex("^#[0-9a-fA-F]{6}$").matches(s)) s.substring(1).toInt(16) else d
        fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), "_").trim().ifEmpty { "Trazo" }.take(60)
    }
}

/**
 * Los datos de una capa que usa la versión completa y aquí no se tocan. Van separados en dos: de dónde salen sus píxeles (texto y
 * 3D, que dejan de valer si aquí se pinta encima) y todo lo demás (estilos de capa…), que se conserva siempre.
 */
internal object Web {
    private val SOURCE = setOf("text", "d3")
    /** Lo que sí se usa aquí (no va en los datos extra). */
    private val OWN = setOf("id", "name", "a", "op", "vis", "blend", "lock", "clip", "mask", "png", "locked", "file", "extra", "track", "video", "cels")

    /** De una capa (o de sus datos extra) a (origen, resto). */
    fun split(o: JSONObject?): Pair<String?, String?> {
        val s = JSONObject(); val x = JSONObject()
        if (o != null) for (k in o.keys()) if (k !in OWN && !o.isNull(k)) (if (k in SOURCE) s else x).put(k, o.get(k))
        return s.takeIf { it.length() > 0 }?.toString() to x.takeIf { it.length() > 0 }?.toString()
    }

    /** Al revés: todo junto, o null si no hay nada. */
    fun join(source: String?, extra: String?): JSONObject? {
        val out = JSONObject()
        for (t in listOf(source, extra)) {
            val o = t?.let { runCatching { JSONObject(it) }.getOrNull() } ?: continue
            for (k in o.keys()) out.put(k, o.get(k))
        }
        return out.takeIf { it.length() > 0 }
    }
}
