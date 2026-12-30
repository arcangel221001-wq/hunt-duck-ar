package io.github.arcangel221001wq.trazo

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import io.github.arcangel221001wq.trazo.engine.*
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Lo que entra y sale de la app: proyectos .trazo, PSD e imágenes. Como en [Store], todo se llama desde el hilo del disco y lanza
 * una excepción si algo sale mal.
 */

/** Donde se copian los archivos que se importan (se borran apenas se leen). */
internal val Store.importDir get() = File(ctx.cacheDir, "importar")

// ---------- entrar ----------

/**
 * Lee un .trazo (de esta app o de la versión completa) y lo abre como dibujo nuevo. Devuelve los nombres de las capas que no se
 * pudieron leer enteras.
 */
fun Store.importTrazo(input: InputStream): List<String> {
    val f = try { input.use { ImportFiles.copyTo(it, importDir) } }
        catch (x: IOException) { throw Problem("No se pudo leer el proyecto completo: prueba a elegirlo otra vez", x) }
        ?: throw Problem("No hay espacio en la tableta para abrir ese proyecto")
    try { return readTrazo(f, trazoHead(f)).damaged } finally { f.delete() }
}

/** Los datos de un .trazo, sin sus capas. */
internal fun trazoHead(f: File): JSONObject =
    try { TrazoFile.head(f) } catch (x: Exception) { throw Problem(NOT_A_PROJECT, x) } ?: throw Problem(NOT_A_PROJECT)

/** Cómo se leyó un .trazo: las capas cuya imagen o máscara no se pudo leer (quedan vacías) y si hubo que achicarlo. */
internal class FromFile(val damaged: List<String>, val reduced: Boolean)

/**
 * Lee el .trazo [f] y lo deja abierto, como dibujo nuevo y sin guardar. Se lee por partes, capa por capa, desde un archivo de la
 * tableta: el tamaño y la cantidad de capas no tienen tope.
 */
internal fun Store.readTrazo(f: File, head: JSONObject): FromFile {
    val w0 = head.optInt("w", 2048).coerceAtLeast(1); val h0 = head.optInt("h", 2048).coerceAtLeast(1)
    // si es más grande que lo que se puede abrir, se achica entero (los dos lados por igual)
    val k = min(1f, rt.get { it.maxSide }.toFloat() / max(w0, h0))
    val w = max(1, (w0 * k).roundToInt()); val h = max(1, (h0 * k).roundToInt())
    val damaged = LinkedHashSet<String>()
    val anim = head.optJSONObject("anim")
    val strip = AnimJson.strip(anim)
    // las pistas de la animación: cuál es la capa de cada una y lo que tiene en los otros cuadros
    val tracks = HashMap<Int, Pair<Int, String>>()
    val cels = HashMap<Int, HashMap<Int, Cel>>()
    loading {
        rt.get { e ->
            e.beginDoc(w, h, head.optDouble("dpi", 72.0).toFloat(), Store.parseHex(head.optString("paper"), 0xFFFFFF), head.optBoolean("paperOn", true),
                head.optString("name", "Sin título").take(60), newId())
            strip?.let { e.loadFrames(it.holds, anim!!.optInt("cur"), it.fps, it.loop) }
        }
        try {
            TrazoFile.read(f, cel@{ o ->
                if (strip == null) return@cel
                val t = o.optInt("t", -1)
                val c = readCel(o)
                if (c == null) { damaged += tracks[t]?.second ?: "Animación"; return@cel }
                val placed = if (k == 1f) c else Cel(c.box, c.place.scaled(w.toFloat() / w0, h.toFloat() / h0))
                for (i in AnimJson.frames(o)) cels.getOrPut(t) { HashMap() }[i] = placed
            }) { o ->
                // cada imagen se lee y pasa a la GPU antes de leer la siguiente
                fun pixels(url: String?) = TrazoFile.decodeDataUrl(url, w, h)?.let { bm -> Images.pixels(bm, w, h).also { bm.recycle() } }
                val name = o.optString("name", "Capa").take(60)
                val px = pixels(o.optString("png"))
                if (px == null) damaged += name
                val m = o.optJSONObject("mask")
                val mask = m?.let { pixels(it.optString("png")) }
                if (m != null && mask == null && !m.isNull("png")) damaged += name
                val (source, extra) = Web.split(o)
                val ll = LoadedLayer(name, o.optDouble("op", 1.0).toFloat(), o.optBoolean("vis", true), Blend.of(o.optString("blend")), o.optBoolean("lock"),
                    o.optBoolean("clip"), px, if (m != null) mask ?: Images.solid(w, h) else null, m?.optBoolean("on", true) ?: true,
                    // achicado, el texto y la escena 3D ya no coinciden con sus medidas
                    extra, o.optBoolean("locked"), source.takeIf { k == 1f }, if (strip != null && o.has("track")) emptyMap() else null, o.optBoolean("video"))
                val id = rt.get { e -> e.appendLayer(ll); e.doc.layers.last().id }
                if (ll.cels != null) tracks[o.optInt("track")] = id to name
            }
        } catch (x: IOException) { throw Problem(NOT_A_PROJECT, x) } catch (x: IllegalStateException) { throw Problem(NOT_A_PROJECT, x) }
        rt.get { e ->
            for ((t, m) in cels) tracks[t]?.let { e.loadCels(it.first, m) }
            e.finishDoc(head.optInt("cur", 0))
        }
    }
    return FromFile(damaged.toList(), k < 1f)
}

/** Lo de un cuadro que está en un .trazo: su imagen pasa tal cual a un archivo. null si no se puede leer. */
private fun Store.readCel(o: JSONObject): Cel? {
    val url = o.optString("png")
    val s = TrazoFile.openDataUrl(url) ?: return null
    val f = cels.fresh(if (url.startsWith("data:image/jpeg")) "jpg" else "png")
    try { s.use { i -> disk.create(f) { i.copyTo(it, 1 shl 16) } } }
    // el texto no es base64
    catch (x: IllegalArgumentException) { return null } catch (x: IOException) { if (noSpace(x)) throw x; return null }
    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, b)
    val p = if (b.outWidth in 1..Store.MAX_IMAGE && b.outHeight in 1..Store.MAX_IMAGE) AnimJson.place(o, b.outWidth, b.outHeight) else null
    if (p == null) { f.delete(); return null }
    return Cel(cels.adopt(f, b.outWidth, b.outHeight), p, Web.split(o).first)
}

private const val NOT_A_PROJECT = "Ese archivo no es un proyecto de Trazo válido"

/** Abre una imagen como dibujo nuevo (hasta 4096 px por lado: si es más grande, se achica). */
fun Store.importImage(input: InputStream, name: String) {
    val side = rt.get { it.maxSide }
    val bm = readImage(input, side)
    val k = min(1f, side.toFloat() / max(bm.width, bm.height))
    val w = max(1, (bm.width * k).roundToInt()); val h = max(1, (bm.height * k).roundToInt())
    val px = Images.pixels(bm, w, h)
    bm.recycle()
    loading {
        rt.get { e ->
            e.beginDoc(w, h, 72f, 0xFFFFFF, true, name.take(60), newId())
            e.appendLayer(LoadedLayer("Imagen", 1f, true, Blend.NORMAL, false, false, px))
            e.finishDoc(0)
        }
    }
}

/** Coloca una imagen como capa nueva, encajada en el lienzo. */
fun Store.placeImage(input: InputStream) {
    val (w, h) = canvasSize()
    val bm = readImage(input, max(w, h))
    val px = Images.pixels(bm, w, h, fit = true)
    bm.recycle()
    addLayer(w, h, "Imagen", px)
}

/** Pone una imagen del tamaño del lienzo como capa nueva (el texto). */
fun Store.placeBitmap(bm: Bitmap, name: String) {
    val (w, h) = canvasSize()
    val px = Images.pixels(bm, w, h)
    bm.recycle()
    addLayer(w, h, name, px)
}

private fun Store.readImage(input: InputStream, side: Int): Bitmap =
    try { Images.read(input, importDir, side) } catch (x: IOException) { throw Problem("No se pudo abrir esa imagen", x) }

private fun Store.canvasSize() = rt.get { e -> check(e.ready) { "no hay un dibujo abierto" }; e.doc.w to e.doc.h }
/** Los píxeles ([w] × [h], lo que medía el lienzo al empezar a leer) pasan a una capa nueva. */
private fun Store.addLayer(w: Int, h: Int, name: String, px: ByteBuffer) = rt.get { e ->
    if (!e.ready || e.doc.w != w || e.doc.h != h) throw Problem("El lienzo cambió mientras se leía la imagen: vuelve a ponerla")
    // después se mueve con «Transformar», que toma solo lo seleccionado
    e.selectNone()
    e.addImageLayer(name, px)
}

// ---------- salir ----------

/** Una capa para exportar: cuál es y cómo estaba al empezar. [cels]: lo que tiene en cada cuadro (por su lugar), si es animada. */
private class Out(val id: Int, val info: LayerInfo, val hasMask: Boolean, val json: JSONObject, val cels: Map<Int, Cel>?)

/** Lo que se exporta es un dibujo entero en un momento: si cambia la lista de capas mientras se leen, se para. */
private class Sheet(e: Engine) {
    val doc = e.also { check(it.ready) { "no hay un dibujo abierto" } }.doc
    private val epoch = doc.epoch
    val w = doc.w; val h = doc.h; val dpi = doc.dpi; val paper = doc.paper.takeIf { doc.paperOn }
    val anim = doc.anim
    val head = Store.headOf(doc).also { h -> anim?.let { a -> h.put("anim", AnimJson.strip(a).put("cur", a.at)) } }
    val layers = doc.layers.zip(e.info().layers).map { (l, i) ->
        Out(l.id, i, l.mask != null, layerJson(l), e.celsOf(l)?.let { m -> anim!!.frames.withIndex().mapNotNull { (n, f) -> m[f.id]?.let { n to it } }.toMap() })
    }

    fun layer(e: Engine, o: Out): Layer {
        if (e.doc !== doc || doc.epoch != epoch) throw Problem("El dibujo cambió mientras se exportaba: vuelve a intentarlo")
        return doc.layer(o.id) ?: throw IllegalStateException("falta la capa ${o.id}")
    }

    /** Lo que tenía una capa (en una animación, en el cuadro que se veía al empezar). */
    fun pixels(e: Engine, o: Out): ByteBuffer { val l = layer(e, o); return if (o.cels == null) l.tex.read() else e.readCel(o.cels[anim!!.at]) }

    /** Lo de los otros cuadros, cada imagen una vez aunque esté en varios. */
    fun cels(): Sequence<TrazoFile.Cel>? = if (anim == null) null else layers.asSequence().filter { it.cels != null }.flatMap { o ->
        o.cels!!.entries.filter { it.key != anim.at }.groupBy({ it.value }, { it.key }).asSequence().map { (c, at) ->
            val b = c.box as CelFiles.CelFile
            TrazoFile.Cel(JSONObject().put("t", o.id).also { j -> AnimJson.cel(at, c, b.w, b.h).let { x -> for (k in x.keys()) j.put(k, x.get(k)) } },
                if (b.jpeg) "image/jpeg" else "image/png", b::copyTo)
        }
    }

    /** Los datos de una capa como los escribe la versión completa. */
    private fun layerJson(l: Layer): JSONObject {
        val o = JSONObject().put("id", l.id).put("name", l.name).put("a", JSONObject.NULL).put("op", l.opacity.toDouble()).put("vis", l.visible)
            .put("blend", l.blend.key).put("lock", l.lockAlpha).put("clip", l.clip)
            .put("em", false).put("text", JSONObject.NULL).put("fx", JSONObject.NULL).put("d3", JSONObject.NULL)
        if (l.locked) o.put("locked", true)
        if (l.animated) o.put("track", l.id)
        if (l.video) o.put("video", true)
        Web.join(l.source, l.extra)?.let { x -> for (k in x.keys()) o.put(k, x.get(k)) }
        return o.put("mask", if (l.mask != null) JSONObject().put("a", JSONObject.NULL).put("on", l.maskOn) else JSONObject.NULL)
    }
}

/**
 * Arma un archivo en la caché con [make] y, cuando está entero, lo copia a [out]: si algo falla, en el lugar elegido no queda uno a
 * medias (ni se pierde el que había).
 */
private fun Store.deliver(name: String, out: () -> OutputStream, make: (File) -> Unit) {
    val f = File(ctx.cacheDir, name)
    try {
        make(f)
        out().use { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) } }
    } finally { f.delete() }
}

/**
 * Escribe el documento como .trazo (el mismo formato de la versión completa). Se escribe por partes, capa por capa: un dibujo
 * grande no tiene que entrar entero en la memoria.
 */
fun Store.exportTrazo(out: () -> OutputStream) = deliver("proyecto.tmp", out) { f -> writeTrazo(f) }

fun Store.writeTrazo(f: File) = write(f, rt.get { Sheet(it) })

/** Lo mismo para pasar a la otra versión: con las marcas de [r], para que allá se sepa qué dibujo es. */
internal fun Store.writeTrazo(f: File, r: Store.Ready) {
    val s = rt.get { Sheet(it) }
    r.pass?.let { s.head.put(Pass.KEY, it.toString()) }
    write(f, s)
    if (!still(r)) throw Problem("El dibujo cambió mientras se pasaba: vuelve a intentarlo")
}

private fun Store.write(f: File, s: Sheet) {
    TrazoFile.write(FileOutputStream(f), s.head, s.layers.size, s.w, s.h, s.cels()) { i ->
        val o = s.layers[i]
        rt.get { e -> TrazoFile.Layer(o.json, s.pixels(e, o), s.layer(e, o).mask?.read()) }
    }
}

/** Exporta el dibujo como PSD con sus capas (y el color de fondo como la capa de abajo). */
fun Store.exportPsd(out: () -> OutputStream) = deliver("psd.tmp", out) { f ->
    val s = rt.get { Sheet(it) }
    val layers = ArrayList<PsdLayer>()
    if (s.paper != null) layers += PsdLayer("Color de fondo", 1f, true, Blend.NORMAL, false, false, solid = s.paper)
    for (o in s.layers) layers += PsdLayer(o.info.name, o.info.opacity, o.info.visible, o.info.blend, o.info.clip, o.info.lockAlpha,
        pixels = { rt.get { e -> s.pixels(e, o) } },
        mask = if (o.hasMask) ({ rt.get { e -> s.layer(e, o).mask?.read() } }) else null, maskOn = o.info.maskOn)
    val channels = File(ctx.cacheDir, "psd-canales.tmp")
    try {
        BufferedOutputStream(FileOutputStream(f), 1 shl 16).use { b -> Psd.write(b, s.w, s.h, s.dpi, layers, { rt.get { it.readComposite(true) } }, channels) }
    } finally { channels.delete() }
}

/** La imagen final (con papel); para JPG, que no tiene transparencia, sobre blanco. */
fun Store.renderImage(jpg: Boolean): Bitmap {
    val (px, w, h) = rt.get { e -> check(e.ready) { "no hay un dibujo abierto" }; Triple(e.readComposite(true), e.doc.w, e.doc.h) }
    val bm = Images.bitmap(px, w, h)
    if (jpg) Canvas(bm).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
    return bm
}

private fun Bitmap.writeTo(out: OutputStream, jpg: Boolean) {
    val ok = compress(if (jpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, if (jpg) 92 else 100, out)
    recycle()
    if (!ok) throw IOException("no se pudo escribir la imagen")
}

/** Guarda la imagen en Imágenes › Trazo. */
fun Store.exportToGallery(name: String, jpg: Boolean): Uri {
    val bm = renderImage(jpg)
    val r = ctx.contentResolver
    val v = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, Store.safeName(name) + if (jpg) ".jpg" else ".png")
        put(MediaStore.Images.Media.MIME_TYPE, if (jpg) "image/jpeg" else "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Trazo")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: throw IOException("MediaStore")
    try {
        (r.openOutputStream(uri) ?: throw IOException("MediaStore")).use { bm.writeTo(it, jpg) }
        r.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    } catch (t: Throwable) { runCatching { r.delete(uri, null, null) }; throw t }
    return uri
}

/** Escribe la imagen en la caché para compartirla. */
fun Store.imageForShare(name: String): File {
    val bm = renderImage(jpg = false)
    val dir = File(ctx.cacheDir, "share")
    dir.deleteRecursively()
    dir.mkdirs()
    return File(dir, Store.safeName(name) + ".png").also { f -> FileOutputStream(f).use { bm.writeTo(it, jpg = false) } }
}
