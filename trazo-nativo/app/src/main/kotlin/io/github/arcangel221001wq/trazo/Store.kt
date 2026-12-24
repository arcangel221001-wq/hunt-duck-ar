package io.github.arcangel221001wq.trazo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import io.github.arcangel221001wq.trazo.engine.Blend
import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.Layer
import io.github.arcangel221001wq.trazo.engine.LoadedLayer
import io.github.arcangel221001wq.trazo.engine.PendingRead
import io.github.arcangel221001wq.trazo.engine.Psd
import io.github.arcangel221001wq.trazo.engine.PsdLayer
import io.github.arcangel221001wq.trazo.engine.Thumb
import io.github.arcangel221001wq.trazo.engine.View
import io.github.arcangel221001wq.trazo.gl.RenderThread
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/** Un dibujo de la galería. */
data class DrawingMeta(val id: String, val name: String, val w: Int, val h: Int, val updated: Long, val thumb: File?)

/**
 * Guarda los dibujos en la memoria de la app: una carpeta por dibujo con doc.json, cada capa comprimida
 * (RGBA premultiplicado, rápido de leer y escribir) y una miniatura. Solo se escriben las capas que cambiaron.
 * También abre y guarda proyectos .trazo de la versión web, y exporta imágenes.
 */
class Store(private val ctx: Context) {
    val root = File(ctx.filesDir, "drawings").also { it.mkdirs() }
    /** Un solo hilo de disco: los guardados no se pisan. */
    val io = Executors.newSingleThreadExecutor { r -> Thread(r, "trazo-io").also { it.priority = Thread.NORM_PRIORITY - 1 } }

    fun newId(): String = System.currentTimeMillis().toString(36) + UUID.randomUUID().toString().take(6)

    fun list(): List<DrawingMeta> = (root.listFiles() ?: emptyArray()).mapNotNull { d ->
        try {
            val j = JSONObject(File(d, "doc.json").readText())
            DrawingMeta(d.name, j.optString("name", "Sin título"), j.optInt("w"), j.optInt("h"), j.optLong("updated"),
                File(d, "thumb.png").takeIf { it.exists() })
        } catch (e: Exception) { null }
    }.sortedByDescending { it.updated }

    fun delete(id: String) { File(root, id).deleteRecursively() }

    fun rename(id: String, name: String) {
        val f = File(File(root, id), "doc.json")
        val j = JSONObject(f.readText()); j.put("name", name); j.put("updated", System.currentTimeMillis())
        writeAtomic(f) { it.write(j.toString().toByteArray()) }
    }

    fun duplicate(id: String): String {
        val nid = newId()
        File(root, id).copyRecursively(File(root, nid))
        val f = File(File(root, nid), "doc.json")
        val j = JSONObject(f.readText()); j.put("name", j.optString("name") + " copia"); j.put("updated", System.currentTimeMillis())
        f.writeText(j.toString())
        return nid
    }

    // ---------- guardar ----------

    private class LayerMeta(val id: Int, val name: String, val op: Float, val vis: Boolean, val blend: String, val lock: Boolean,
                            val clip: Boolean, val extra: String?, val hasMask: Boolean, val maskOn: Boolean, val locked: Boolean)

    /**
     * Guarda el documento abierto. Las capas se leen de a una en el hilo de dibujo y se comprimen aquí, así nunca
     * hay más de una capa extra en memoria. Llama [done] en el hilo de disco (true si guardó).
     */
    fun save(rt: RenderThread, fast: Boolean = false, done: (Boolean) -> Unit = {}) {
        io.execute {
            var ok = false
            try { ok = saveNow(rt, fast) } catch (e: Exception) { android.util.Log.e("Trazo", "guardar", e) }
            done(ok)
        }
    }

    /**
     * Aceleración por hardware: lee de la GPU sin frenar el dibujo. [start] pide la copia (en el hilo de dibujo);
     * mientras la GPU copia, el hilo de dibujo sigue con sus cuadros, y [use] lee los píxeles aquí, en el hilo de disco.
     * false si no se pudo (entonces se lee como siempre).
     */
    private fun gpuRead(rt: RenderThread, start: (Engine) -> PendingRead?, use: (ByteBuffer) -> Unit): Boolean {
        val r = onGl(rt, start) ?: return false
        try {
            waitRead(rt, r)
            val px = onGl(rt) { r.map() } ?: return false
            use(px)
            return true
        } finally { onGl(rt) { r.release() } }
    }

    /** Espera a que la GPU termine de copiar [r], mirando cada poco (cada vistazo es un instante en el hilo de dibujo). */
    private fun waitRead(rt: RenderThread, r: PendingRead) {
        val t0 = System.nanoTime()
        while (onGl(rt) { r.ready() } == false && System.nanoTime() - t0 < 4_000_000_000L) Thread.sleep(2)
    }

    private fun <T> onGl(rt: RenderThread, f: (Engine) -> T): T? {
        var out: T? = null
        val l = CountDownLatch(1)
        rt.run { e -> try { out = f(e) } finally { l.countDown() } }
        l.await(20, TimeUnit.SECONDS)
        return out
    }

    private fun saveNow(rt: RenderThread, fast: Boolean): Boolean {
        // 1) qué hay que guardar (rápido, en el hilo de dibujo)
        class Snap(val id: String, val json: JSONObject, val layers: List<LayerMeta>, val todo: List<Int>, val masks: List<Int>, val w: Int, val h: Int)
        val snap = onGl(rt) { e ->
            val d = e.doc
            if (d.id.isEmpty()) return@onGl null
            val ls = d.layers.map { LayerMeta(it.id, it.name, it.opacity, it.visible, it.blend.key, it.lockAlpha, it.clip, it.extra, it.mask != null, it.maskOn, it.locked) }
            val todo = d.layers.filter { it.version != it.savedVersion }.map { it.id }
            val masks = d.layers.filter { it.mask != null && !it.maskSaved }.map { it.id }
            val j = JSONObject()
            j.put("app", "trazo"); j.put("native", 1); j.put("v", 2)
            j.put("name", d.name); j.put("w", d.w); j.put("h", d.h); j.put("dpi", d.dpi.toDouble())
            j.put("paper", hex(d.paper)); j.put("paperOn", d.paperOn); j.put("cur", d.cur)
            j.put("created", d.created); j.put("updated", System.currentTimeMillis())
            // la vista con que se deja (para abrirlo igual)
            val v = e.view.saved()
            j.put("view", JSONObject().put("s", v.s.toDouble()).put("r", v.r.toDouble()).put("f", v.f.toDouble())
                .put("cx", v.cx.toDouble()).put("cy", v.cy.toDouble()).put("fit", v.fitted))
            Snap(d.id, j, ls, todo, masks, d.w, d.h)
        } ?: return false
        val dir = File(root, snap.id).also { it.mkdirs() }
        // 2) capas que cambiaron, de a una
        for (lid in snap.todo) {
            val f = File(dir, "L$lid.bin")
            if (fast && gpuRead(rt, { e -> e.doc.layer(lid)?.let { l -> val v = l.version; e.readLayerAsync(l).also { l.savedVersion = v } } }) { px ->
                    writeAtomic(f) { writePixels(it, px) }
                }) continue
            val px = onGl(rt) { e ->
                val l = e.doc.layer(lid) ?: return@onGl null
                val v = l.version
                val b = e.readLayer(l)
                l.savedVersion = v
                b
            } ?: continue
            writeAtomic(f) { writePixels(it, px) }
        }
        for (lid in snap.masks) {
            val f = File(dir, "M$lid.bin")
            if (fast && gpuRead(rt, { e -> e.doc.layer(lid)?.let { l -> l.mask?.readAsync()?.also { l.maskSaved = true } } }) { px ->
                    writeAtomic(f) { writePixels(it, px) }
                }) continue
            val px = onGl(rt) { e -> val l = e.doc.layer(lid) ?: return@onGl null; l.maskSaved = true; l.mask?.read() } ?: continue
            writeAtomic(f) { writePixels(it, px) }
        }
        // 3) miniatura
        var thumb: Thumb? = null
        if (fast) onGl(rt) { e -> e.docThumbRead(360) }?.let { r ->
            waitRead(rt, r)
            thumb = onGl(rt) { r.take()?.let { px -> Thumb(-1, 0L, r.w, r.h, px) } }
        }
        (thumb ?: onGl(rt) { e -> e.docThumb(360) })?.let { t ->
            val bm = Bitmap.createBitmap(t.w, t.h, Bitmap.Config.ARGB_8888)
            t.px.position(0); bm.copyPixelsFromBuffer(t.px)
            writeAtomic(File(dir, "thumb.png")) { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bm.recycle()
        }
        // 4) doc.json al final (así siempre apunta a archivos completos)
        val arr = JSONArray()
        for (l in snap.layers) {
            val o = JSONObject()
            o.put("id", l.id); o.put("name", l.name); o.put("op", l.op.toDouble()); o.put("vis", l.vis); o.put("blend", l.blend)
            o.put("lock", l.lock); o.put("clip", l.clip); o.put("file", "L${l.id}.bin")
            if (l.locked) o.put("locked", true)
            if (l.hasMask) o.put("mask", JSONObject().put("on", l.maskOn).put("file", "M${l.id}.bin"))
            if (l.extra != null) o.put("extra", l.extra)
            arr.put(o)
        }
        snap.json.put("layers", arr)
        writeAtomic(File(dir, "doc.json")) { it.write(snap.json.toString().toByteArray()) }
        // archivos de capas borradas
        val keep = snap.layers.flatMap { listOf("L${it.id}.bin", "M${it.id}.bin") }.toSet() + setOf("doc.json", "thumb.png")
        dir.listFiles()?.forEach { if (it.name !in keep && !it.name.endsWith(".tmp")) it.delete() }
        return true
    }

    private fun writePixels(out: OutputStream, px: ByteBuffer) {
        val def = Deflater(1)
        val z = DeflaterOutputStream(out, def, 1 shl 16)
        val chunk = ByteArray(1 shl 16)
        px.position(0)
        while (px.hasRemaining()) {
            val n = minOf(chunk.size, px.remaining())
            px.get(chunk, 0, n); z.write(chunk, 0, n)
        }
        z.finish(); def.end()
    }

    private fun readPixels(f: File, w: Int, h: Int): ByteBuffer? {
        if (!f.exists()) return null
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        InflaterInputStream(BufferedInputStream(FileInputStream(f), 1 shl 16)).use { z ->
            val chunk = ByteArray(1 shl 16)
            while (buf.hasRemaining()) {
                val n = z.read(chunk, 0, minOf(chunk.size, buf.remaining()))
                if (n < 0) break
                buf.put(chunk, 0, n)
            }
        }
        buf.position(0)
        return buf
    }

    private fun writeAtomic(f: File, w: (OutputStream) -> Unit) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        BufferedOutputStream(FileOutputStream(tmp), 1 shl 16).use { w(it) }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    // ---------- abrir ----------

    /** Abre un dibujo de la galería (capa por capa). [done] en el hilo de disco. */
    fun open(id: String, rt: RenderThread, done: (Boolean) -> Unit) {
        io.execute {
            var ok = false
            try {
                val dir = File(root, id)
                val j = JSONObject(File(dir, "doc.json").readText())
                val w = j.getInt("w"); val h = j.getInt("h")
                onGl(rt) { e ->
                    e.beginDoc(w, h, j.optDouble("dpi", 72.0).toFloat(), parseHex(j.optString("paper"), 0xFFFFFF), j.optBoolean("paperOn", true),
                        j.optString("name", "Sin título"), id, j.optLong("created", System.currentTimeMillis()))
                }
                val arr = j.optJSONArray("layers") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val px = readPixels(File(dir, o.optString("file")), w, h)
                    val m = o.optJSONObject("mask")
                    val mpx = m?.let { readPixels(File(dir, it.optString("file")), w, h) }
                    val ll = LoadedLayer(o.optString("name", "Capa"), o.optDouble("op", 1.0).toFloat(), o.optBoolean("vis", true),
                        Blend.of(o.optString("blend")), o.optBoolean("lock"), o.optBoolean("clip"), px, mpx, m?.optBoolean("on", true) ?: true,
                        if (o.has("extra")) o.getString("extra") else null, o.optBoolean("locked"))
                    onGl(rt) { e -> e.appendLayer(ll, saved = px != null) }
                }
                val v = j.optJSONObject("view")?.let { o ->
                    View.Saved(o.optDouble("s", 1.0).toFloat(), o.optDouble("r", 0.0).toFloat(), o.optDouble("f", 1.0).toFloat(),
                        o.optDouble("cx", w / 2.0).toFloat(), o.optDouble("cy", h / 2.0).toFloat(), o.optBoolean("fit", true))
                }
                onGl(rt) { e -> e.finishDoc(j.optInt("cur", 0)); v?.let { e.restoreView(it) } }
                ok = true
            } catch (e: Exception) { android.util.Log.e("Trazo", "abrir", e) }
            done(ok)
        }
    }

    // ---------- proyectos .trazo (los mismos de la versión completa) ----------

    /**
     * Lee un .trazo (de esta app o de la versión completa) y lo abre como dibujo nuevo. Se lee por partes, capa por capa,
     * desde una copia en la tableta: el tamaño del archivo y la cantidad de capas no tienen tope.
     */
    fun importTrazo(input: InputStream, rt: RenderThread, done: (String?) -> Unit) {
        io.execute {
            var err: String? = null
            var tmp: File? = null
            try {
                tmp = try { input.use { ImportFiles.copyTo(it, File(ctx.cacheDir, "importar")) } }
                    catch (x: IOException) { err = "No se pudo leer el proyecto completo: prueba a elegirlo otra vez"; throw x }
                if (tmp == null) { err = "No hay espacio en la tableta para abrir ese proyecto"; throw IOException("copia") }
                val head = TrazoFile.head(tmp) ?: throw IllegalArgumentException("formato")
                val w = head.optInt("w", 2048).coerceIn(16, Engine.MAX_DOC); val h = head.optInt("h", 2048).coerceIn(16, Engine.MAX_DOC)
                val id = newId()
                onGl(rt) { e ->
                    e.beginDoc(w, h, head.optDouble("dpi", 72.0).toFloat(), parseHex(head.optString("paper"), 0xFFFFFF), head.optBoolean("paperOn", true),
                        head.optString("name", "Sin título").take(60), id, System.currentTimeMillis())
                }
                // capa por capa: cada imagen se lee y pasa a la GPU antes de leer la siguiente
                TrazoFile.layers(tmp) { o ->
                    val px = dataUrlPixels(o.optString("png"), w, h)
                    val m = o.optJSONObject("mask")
                    val mpx = m?.let { dataUrlPixels(it.optString("png"), w, h) ?: solid(w, h) }
                    val extra = JSONObject()
                    for (k in listOf("text", "fx", "d3", "em")) if (o.has(k) && !o.isNull(k)) extra.put(k, o.get(k))
                    val ll = LoadedLayer(o.optString("name", "Capa").take(40), o.optDouble("op", 1.0).toFloat(), o.optBoolean("vis", true),
                        Blend.of(o.optString("blend")), o.optBoolean("lock"), o.optBoolean("clip"), px, mpx, m?.optBoolean("on", true) ?: true,
                        if (extra.length() > 0) extra.toString() else null)
                    onGl(rt) { e -> e.appendLayer(ll, saved = false) }
                }
                onGl(rt) { e -> e.finishDoc(head.optInt("cur", 0)) }
            } catch (e: Throwable) {
                android.util.Log.e("Trazo", "importar", e)
                if (err == null) err = if (e is OutOfMemoryError) "No hay memoria suficiente para abrir ese proyecto" else "Ese archivo no es un proyecto de Trazo válido"
            } finally {
                tmp?.delete()
            }
            done(err)
        }
    }

    /**
     * Escribe el documento como .trazo (el mismo formato de la versión completa). Se escribe por partes, capa por capa:
     * un dibujo grande no tiene que entrar entero en la memoria.
     */
    fun exportTrazo(rt: RenderThread, out: OutputStream, done: (Boolean) -> Unit) {
        io.execute {
            var ok = false
            try {
                val meta = onGl(rt) { e ->
                    val d = e.doc
                    val j = JSONObject()
                    j.put("v", 2); j.put("name", d.name); j.put("w", d.w); j.put("h", d.h); j.put("dpi", d.dpi.toDouble())
                    j.put("paper", hex(d.paper)); j.put("paperOn", d.paperOn); j.put("cur", d.cur)
                    j.put("created", d.created); j.put("updated", System.currentTimeMillis()); j.put("app", "trazo")
                    Triple(j, d.layers.map { it.id }, d.w to d.h)
                } ?: throw IllegalStateException()
                val (j, ids, wh) = meta
                TrazoFile.write(out, j, ids.size, wh.first, wh.second) { i ->
                    onGl(rt) { e -> e.doc.layer(ids[i])?.let { l -> TrazoFile.Layer(layerJson(l), e.readLayer(l), l.mask?.read()) } }
                }
                ok = true
            } catch (e: Throwable) { android.util.Log.e("Trazo", "exportar .trazo", e) }
            done(ok)
        }
    }

    // ---------- PSD ----------

    /** Exporta el dibujo como PSD con sus capas (y el color de fondo como la capa de abajo). [done] en el hilo de disco. */
    fun exportPsd(rt: RenderThread, out: OutputStream, done: (Boolean) -> Unit) {
        io.execute {
            var ok = false
            val tmp = File(ctx.cacheDir, "psd.tmp")
            try {
                class L(val id: Int, val name: String, val op: Float, val vis: Boolean, val blend: Blend, val clip: Boolean, val lock: Boolean, val mask: Boolean, val maskOn: Boolean)
                val meta = onGl(rt) { e ->
                    val d = e.doc
                    Triple(Triple(d.w, d.h, d.dpi), d.paper to d.paperOn,
                        d.layers.map { L(it.id, it.name, it.opacity, it.visible, it.blend, it.clip, it.lockAlpha, it.mask != null, it.maskOn) })
                } ?: throw IllegalStateException()
                val (size, paper, ls) = meta
                val layers = ArrayList<PsdLayer>()
                if (paper.second) layers += PsdLayer("Color de fondo", 1f, true, Blend.NORMAL, false, false, solid = paper.first)
                for (l in ls) layers += PsdLayer(l.name, l.op, l.vis, l.blend, l.clip, l.lock,
                    pixels = { onGl(rt) { e -> e.doc.layer(l.id)?.let { e.readLayer(it) } } },
                    mask = if (l.mask) ({ onGl(rt) { e -> e.doc.layer(l.id)?.mask?.read() } }) else null, maskOn = l.maskOn)
                BufferedOutputStream(out, 1 shl 16).use { o ->
                    Psd.write(o, size.first, size.second, size.third, layers, { onGl(rt) { e -> e.readComposite(true) } ?: throw IllegalStateException() }, tmp)
                }
                ok = true
            } catch (e: Exception) { android.util.Log.e("Trazo", "exportar PSD", e) }
            finally { tmp.delete() }
            done(ok)
        }
    }

    private fun layerJson(l: Layer): JSONObject {
        val o = JSONObject()
        o.put("id", l.id); o.put("name", l.name); o.put("a", JSONObject.NULL); o.put("op", l.opacity.toDouble()); o.put("vis", l.visible)
        o.put("blend", l.blend.key); o.put("lock", l.lockAlpha); o.put("clip", l.clip)
        val x = l.extra?.let { runCatching { JSONObject(it) }.getOrNull() }
        o.put("em", x?.optBoolean("em") ?: false)
        for (k in listOf("text", "fx", "d3")) o.put(k, x?.opt(k) ?: JSONObject.NULL)
        o.put("mask", if (l.mask != null) JSONObject().put("a", JSONObject.NULL).put("on", l.maskOn) else JSONObject.NULL)
        return o
    }

    /** Gira la foto según su EXIF (las de la cámara suelen venir de costado). */
    private fun oriented(o: Int, bm: Bitmap): Bitmap {
        val mx = android.graphics.Matrix()
        when (o) {
            3 -> mx.postRotate(180f); 6 -> mx.postRotate(90f); 8 -> mx.postRotate(270f)
            2 -> mx.postScale(-1f, 1f); 4 -> mx.postScale(1f, -1f)
            5 -> { mx.postRotate(90f); mx.postScale(-1f, 1f) }; 7 -> { mx.postRotate(270f); mx.postScale(-1f, 1f) }
            else -> return bm
        }
        val r = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, mx, true)
        if (r !== bm) bm.recycle()
        return r
    }

    private fun solid(w: Int, h: Int): ByteBuffer {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until w * h) b.putInt(-1)
        b.position(0); return b
    }

    /** Los píxeles de una imagen «data:image/…;base64,…», llevados a w×h (ver [TrazoFile.decodeDataUrl]). */
    private fun dataUrlPixels(url: String?, w: Int, h: Int): ByteBuffer? {
        val bm = TrazoFile.decodeDataUrl(url, w, h) ?: return null
        return bitmapPixels(bm, w, h).also { bm.recycle() }
    }

    /** Píxeles RGBA premultiplicados de un Bitmap, del tamaño w×h (lo escala si hace falta). */
    fun bitmapPixels(src: Bitmap, w: Int, h: Int, fit: Boolean = false): ByteBuffer {
        var bm = src
        if (bm.width != w || bm.height != h || bm.config != Bitmap.Config.ARGB_8888) {
            val c = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cv = Canvas(c)
            val dst = if (fit) {
                // encaja si es más grande que el lienzo; si es más chica queda de su tamaño, al centro
                val k = minOf(1f, minOf(w.toFloat() / bm.width, h.toFloat() / bm.height))
                val dw = (bm.width * k).toInt(); val dh = (bm.height * k).toInt()
                Rect((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh)
            } else Rect(0, 0, w, h)
            cv.drawBitmap(bm, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            bm = c
        }
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        bm.copyPixelsToBuffer(buf)
        if (bm !== src) bm.recycle()
        buf.position(0)
        return buf
    }

    // ---------- imágenes ----------

    /**
     * Una imagen elegida, copiada a la tableta y leída de ahí: el archivo puede pesar lo que sea. Si mide más de [maxSide] px
     * por lado, se achica al leerla (no hace falta tenerla entera en la memoria). Ya derecha, según su EXIF.
     */
    private fun readImage(input: InputStream, maxSide: Int): Bitmap {
        // si falla leer, la IOException sigue de largo; null es que no hubo espacio para la copia
        val f = input.use { ImportFiles.copyTo(it, File(ctx.cacheDir, "importar")) } ?: throw IOException("copia")
        try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) throw IllegalArgumentException("imagen")
            var sample = 1
            while (o.outWidth / sample > maxSide * 2 || o.outHeight / sample > maxSide * 2) sample *= 2
            val bm = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
                ?: throw IllegalArgumentException("imagen")
            val orientation = runCatching { android.media.ExifInterface(f.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
            return oriented(orientation, bm)
        } finally {
            f.delete()
        }
    }

    /** Abre una imagen como dibujo nuevo (hasta 4096 px por lado: si es más grande, se achica). */
    fun importImage(input: InputStream, name: String, rt: RenderThread, done: (String?) -> Unit) {
        io.execute {
            var err: String? = null
            try {
                val bm = readImage(input, Engine.MAX_DOC)
                val k = minOf(1f, Engine.MAX_DOC.toFloat() / maxOf(bm.width, bm.height))
                val w = maxOf(1, (bm.width * k).toInt()); val h = maxOf(1, (bm.height * k).toInt())
                val px = bitmapPixels(bm, w, h)
                bm.recycle()
                val id = newId()
                onGl(rt) { e ->
                    e.beginDoc(w, h, 72f, 0xFFFFFF, true, name.take(60), id)
                    e.appendLayer(LoadedLayer("Imagen", 1f, true, Blend.NORMAL, false, false, px), saved = false)
                    e.finishDoc(0)
                }
            } catch (e: Throwable) {
                android.util.Log.e("Trazo", "abrir imagen", e)
                err = if (e is IOException && e.message == "copia") "No hay espacio en la tableta para abrir esa imagen" else "No se pudo abrir esa imagen"
            }
            done(err)
        }
    }

    /** Coloca una imagen como capa nueva, encajada en el lienzo. */
    fun placeImage(input: InputStream, rt: RenderThread, done: (String?) -> Unit) {
        io.execute {
            var err: String? = null
            try {
                val wh = onGl(rt) { e -> e.doc.w to e.doc.h } ?: throw IllegalStateException()
                val bm = readImage(input, maxOf(wh.first, wh.second))
                val px = bitmapPixels(bm, wh.first, wh.second, fit = true)
                bm.recycle()
                onGl(rt) { e -> e.addImageLayer("Imagen", px) }
            } catch (e: Throwable) {
                android.util.Log.e("Trazo", "colocar imagen", e)
                err = if (e is IOException && e.message == "copia") "No hay espacio en la tableta para abrir esa imagen" else "No se pudo abrir esa imagen"
            }
            done(err)
        }
    }

    /** Pone un Bitmap del tamaño del dibujo como capa nueva (el texto). */
    fun placeBitmap(bm: Bitmap, name: String, rt: RenderThread, done: (Boolean) -> Unit) {
        io.execute {
            var ok = false
            try {
                val wh = onGl(rt) { e -> e.doc.w to e.doc.h } ?: throw IllegalStateException()
                val px = bitmapPixels(bm, wh.first, wh.second)
                bm.recycle()
                ok = onGl(rt) { e -> e.addImageLayer(name, px); true } == true
            } catch (e: Exception) { android.util.Log.e("Trazo", "colocar", e) }
            done(ok)
        }
    }

    /** La imagen final como PNG o JPG (con papel). */
    fun renderImage(rt: RenderThread, jpg: Boolean, scale: Float = 1f): Bitmap? {
        val r = onGl(rt) { e -> Triple(e.readComposite(true), e.doc.w, e.doc.h) } ?: return null
        val (px, w, h) = r
        var bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        px.position(0); bm.copyPixelsFromBuffer(px)
        if (scale != 1f) {
            val s = Bitmap.createScaledBitmap(bm, maxOf(1, (w * scale).toInt()), maxOf(1, (h * scale).toInt()), true)
            bm.recycle(); bm = s
        }
        if (jpg) {
            val c = Bitmap.createBitmap(bm.width, bm.height, Bitmap.Config.ARGB_8888)
            val cv = Canvas(c); cv.drawColor(Color.WHITE); cv.drawBitmap(bm, 0f, 0f, null)
            bm.recycle(); bm = c
        }
        return bm
    }

    /** Guarda la imagen en Imágenes/Trazo. Devuelve su Uri. */
    fun exportToGallery(rt: RenderThread, name: String, jpg: Boolean, done: (Uri?) -> Unit) {
        io.execute {
            var uri: Uri? = null
            try {
                val bm = renderImage(rt, jpg) ?: throw IllegalStateException()
                val fn = safeName(name) + if (jpg) ".jpg" else ".png"
                val cv = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fn)
                    put(MediaStore.Images.Media.MIME_TYPE, if (jpg) "image/jpeg" else "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Trazo")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val r = ctx.contentResolver
                uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException()
                r.openOutputStream(uri)!!.use { bm.compress(if (jpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, if (jpg) 92 else 100, it) }
                cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0); r.update(uri, cv, null, null)
                bm.recycle()
            } catch (e: Exception) { android.util.Log.e("Trazo", "exportar", e); uri = null }
            done(uri)
        }
    }

    /** Escribe la imagen en la caché para compartirla. */
    fun imageForShare(rt: RenderThread, name: String, done: (File?) -> Unit) {
        io.execute {
            var f: File? = null
            try {
                val bm = renderImage(rt, false) ?: throw IllegalStateException()
                val dir = File(ctx.cacheDir, "share").also { it.mkdirs(); it.listFiles()?.forEach { x -> x.delete() } }
                f = File(dir, safeName(name) + ".png")
                FileOutputStream(f).use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bm.recycle()
            } catch (e: Exception) { android.util.Log.e("Trazo", "compartir", e); f = null }
            done(f)
        }
    }

    companion object {
        fun hex(c: Int) = "#%06x".format(c and 0xFFFFFF)
        fun parseHex(s: String?, d: Int): Int =
            if (s != null && Regex("^#[0-9a-fA-F]{6}$").matches(s)) s.substring(1).toInt(16) else d
        fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|]+"), "_").trim().ifEmpty { "Trazo" }.take(60)
    }
}
