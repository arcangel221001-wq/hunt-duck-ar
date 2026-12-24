package io.github.arcangel221001wq.trazo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import io.github.arcangel221001wq.trazo.engine.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Ajustes de un pincel en JSON (los mismos nombres en las preferencias, en pinceles.json y en los .trazopincel). */
object BrushJson {
    fun toJson(b: BrushSettings): JSONObject {
        val o = JSONObject()
        o.put("size", b.size.toDouble()); o.put("op", b.opacity.toDouble()); o.put("hard", b.hardness.toDouble()); o.put("flow", b.flow.toDouble())
        o.put("smooth", b.smoothing.toDouble()); o.put("pS", b.pressureSize); o.put("pO", b.pressureOpacity); o.put("min", b.minSize.toDouble())
        o.put("sp", b.spacing.toDouble()); o.put("jit", b.jitter.toDouble())
        o.put("gr", b.grain.toDouble()); o.put("grS", b.grainScale.toDouble()); o.put("rnd", b.roundness.toDouble()); o.put("ang", b.angle.toDouble())
        o.put("tip", b.tip); o.put("fol", b.follow); o.put("rj", b.rotJitter.toDouble()); o.put("sc", b.scatter.toDouble())
        o.put("sj", b.sizeJitter.toDouble()); o.put("n", b.count); o.put("ti", b.taperIn.toDouble()); o.put("to", b.taperOut.toDouble())
        if (b.grainImg.isNotEmpty()) o.put("gi", b.grainImg)
        return o
    }

    fun fromJson(o: JSONObject, d: BrushSettings): BrushSettings {
        fun f(k: String, v: Float) = o.optDouble(k, v.toDouble()).toFloat().let { if (it.isNaN()) v else it }
        return clamp(BrushSettings(f("size", d.size), f("op", d.opacity), f("hard", d.hardness), f("flow", d.flow), f("smooth", d.smoothing),
            o.optBoolean("pS", d.pressureSize), o.optBoolean("pO", d.pressureOpacity), f("min", d.minSize), f("sp", d.spacing), f("jit", d.jitter),
            f("gr", d.grain), f("grS", d.grainScale), f("rnd", d.roundness), f("ang", d.angle),
            o.optString("tip", d.tip), o.optBoolean("fol", d.follow), f("rj", d.rotJitter), f("sc", d.scatter), f("sj", d.sizeJitter),
            o.optInt("n", d.count), f("ti", d.taperIn), f("to", d.taperOut), o.optString("gi", d.grainImg)))
    }

    /** Todos los valores dentro de sus rangos (también los que llegan de un archivo): los mismos del motor. */
    fun clamp(b: BrushSettings): BrushSettings = BrushJsonLimits.clamp(b)

    fun kindName(k: BrushKind) = when (k) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; else -> "paint" }
    fun kindOf(s: String) = when (s) { "erase" -> BrushKind.ERASE; "smudge" -> BrushKind.SMUDGE; else -> BrushKind.PAINT }
}

/**
 * Un pincel propio: id («c_…»), nombre, qué hace y su grupo en la biblioteca ("" = «Mis pinceles»; si no, el de los
 * pinceles importados juntos, p. ej. de un .abr). Sus ajustes viven, como los demás, en [AppModel.brush].
 */
data class MyBrush(val id: String, val name: String, val kind: BrushKind, val group: String = "")

/**
 * Los pinceles que crea o importa la persona: se guardan en files/pinceles.json; sus puntas, en files/puntas/<clave>.png
 * (un alfa: negro con transparencia), y los granos propios (las texturas de los pinceles de Photoshop), en
 * files/granos/<clave>.png (lo claro en el alfa). Las imágenes se leen del disco cuando hacen falta: pueden ser cientos.
 * Se registran en el motor con [Brushes.setCustom].
 * La lista se usa desde el hilo principal; las imágenes ([tip], [grain], [writeTip]…) desde cualquiera. Lo que escribe en el disco
 * lanza una excepción si no se pudo.
 */
class BrushLib(private val ctx: Context, private val disk: Disk = Disk()) {
    val list = mutableStateListOf<MyBrush>()
    /** Ajustes guardados al arrancar (la app los pasa a su mapa de pinceles). */
    val loaded = HashMap<String, BrushSettings>()
    private val file = File(ctx.filesDir, "pinceles.json")
    private val tipDir = File(ctx.filesDir, "puntas")
    private val grainDir = File(ctx.filesDir, "granos")
    /** Las puntas y granos guardados (claves «img:…»). Hilo principal. */
    private val tipKeys = HashSet<String>()
    private val grainKeys = HashSet<String>()
    /** Las imágenes leídas hace poco, por clave (hasta unos MB: no se guardan todas en memoria). */
    private val tipCache = object : LruCache<String, Pair<Int, ByteArray>>(24 shl 20) {
        override fun sizeOf(key: String, value: Pair<Int, ByteArray>) = value.second.size
    }
    private val grainCache = object : LruCache<String, Abr.Gray>(16 shl 20) {
        override fun sizeOf(key: String, value: Abr.Gray) = value.px.size
    }
    /** Cambia cuando cambian las puntas guardadas (para la interfaz). */
    var tipVersion by mutableIntStateOf(0)
        private set
    /**
     * Al arrancar se leyó toda la lista. Si no, queda una copia del archivo como estaba, y no se borra ninguna imagen que parezca
     * sobrar: puede ser de un pincel que no se leyó.
     */
    var whole = true
        private set

    init {
        read()
        tipDir.list()?.forEach { if (it.endsWith(".png")) tipKeys += "img:" + it.removeSuffix(".png") }
        grainDir.list()?.forEach { if (it.endsWith(".png")) grainKeys += "img:" + it.removeSuffix(".png") }
        register()
    }

    private fun read() {
        val files = listOf(file, File(file.path + Disk.TMP)).filter { it.exists() }
        if (files.isEmpty()) return
        val all = files.firstNotNullOfOrNull { f -> runCatching { JSONObject(f.readText()).optJSONArray("brushes") ?: JSONArray() }.getOrNull() }
        if (all == null) whole = false
        else for (i in 0 until all.length()) runCatching { readOne(all.getJSONObject(i)) }.onFailure { Log.e("Trazo", "pincel $i", it); whole = false }
        if (!whole) runCatching { files[0].copyTo(File(file.path + ".roto"), overwrite = true) }
    }

    private fun readOne(o: JSONObject) {
        val id = o.getString("id")
        if (!id.startsWith("c_") || Brushes.all.any { it.id == id } || list.any { it.id == id }) return
        val s = BrushJson.fromJson(o.optJSONObject("s") ?: JSONObject(), BASE)
        list.add(MyBrush(id, o.optString("name", "Mi pincel").take(60), BrushJson.kindOf(o.optString("kind")), o.optString("group", "").trim().take(40)))
        loaded[id] = s
    }

    fun isMine(id: String) = list.any { it.id == id }
    fun get(id: String) = list.firstOrNull { it.id == id }

    /** Pasa la lista al motor (nombre y tipo; los ajustes van aparte). */
    fun register() { Brushes.setCustom(list.map { BrushDef(it.id, it.name, it.kind, loaded[it.id] ?: BASE) }) }

    /** Un id nuevo que no usa nadie. */
    fun newId(): String = newIds(1)[0]

    /** [n] ids nuevos que no usa nadie. */
    fun newIds(n: Int): List<String> {
        val used = list.mapTo(HashSet()) { it.id }
        var t = System.currentTimeMillis()
        return List(n) { while ("c_$t" in used) t++; "c_$t".also { used += it; t++ } }
    }

    /** Un nombre que no se repite («Mi pincel 2»…). */
    fun freeName(base: String): String {
        val b = base.trim().ifEmpty { "Mi pincel" }.take(54)
        if (list.none { it.name == b }) return b
        var n = 2
        while (list.any { it.name == "$b $n" }) n++
        return "$b $n"
    }

    fun add(b: MyBrush, s: BrushSettings) { list.add(0, b); loaded[b.id] = s.copy(); register() }

    /** Varios pinceles de una vez (los de un .abr), al final de la lista y en su orden. */
    fun addAll(items: List<Pair<MyBrush, BrushSettings>>) {
        list.addAll(items.map { it.first })
        for ((b, s) in items) loaded[b.id] = s.copy()
        register()
    }

    // ---------- grupos ----------

    /** Los grupos de pinceles importados, en el orden en que llegaron, con sus pinceles («Mis pinceles» no está). */
    fun groups(): List<Pair<String, List<String>>> {
        val m = LinkedHashMap<String, ArrayList<String>>()
        for (b in list) if (b.group.isNotEmpty()) m.getOrPut(b.group) { ArrayList() } += b.id
        return m.map { it.key to it.value }
    }

    /** Un nombre de grupo que no está en [taken] («Tintas 2»…). */
    fun freeGroup(base: String, taken: Set<String>): String {
        val b = base.trim().take(40).ifEmpty { "Pinceles importados" }
        if (b !in taken && b != MINE) return b
        var n = 2
        while ("$b $n" in taken || "$b $n" == MINE) n++
        return "$b $n"
    }

    fun renameGroup(old: String, new: String) {
        for (i in list.indices) if (list[i].group == old) list[i] = list[i].copy(group = new)
    }

    /** Quita los pinceles del grupo [name] y devuelve sus ids. */
    fun removeGroup(name: String): List<String> {
        val ids = list.filter { it.group == name }.map { it.id }
        if (ids.isEmpty()) return ids
        val set = ids.toSet()
        list.removeAll { it.id in set }
        for (id in ids) loaded.remove(id)
        register()
        return ids
    }
    fun rename(id: String, name: String) { val i = list.indexOfFirst { it.id == id }; if (i < 0) return; list[i] = list[i].copy(name = name.take(60)); register() }
    fun setKind(id: String, k: BrushKind) { val i = list.indexOfFirst { it.id == id }; if (i < 0) return; list[i] = list[i].copy(kind = k); register() }
    fun remove(id: String) { list.removeAll { it.id == id }; loaded.remove(id); register() }

    /** Escribe pinceles.json con los ajustes de ahora ([settings]: id → ajustes). Se llama desde el hilo de archivos. */
    fun save(snapshot: List<Pair<MyBrush, BrushSettings>>) {
        val a = JSONArray()
        for ((b, s) in snapshot) a.put(JSONObject().put("id", b.id).put("name", b.name).put("kind", BrushJson.kindName(b.kind))
            .apply { if (b.group.isNotEmpty()) put("group", b.group) }.put("s", BrushJson.toJson(s)))
        val text = JSONObject().put("v", 1).put("brushes", a).toString()
        disk.replace(file) { it.write(text.toByteArray()) }
    }

    // ---------- puntas y granos ----------

    private fun fileOf(dir: File, key: String) = File(dir, key.removePrefix("img:").replace(Regex("[^A-Za-z0-9_]"), "_") + ".png")
    private fun tipFile(key: String) = fileOf(tipDir, key)
    private fun grainFile(key: String) = fileOf(grainDir, key)

    /** Una punta guardada: (lado, alfa), o null si no está. Cualquier hilo (el motor la pide al pintar con ella). */
    fun tip(key: String): Pair<Int, ByteArray>? {
        if (!key.startsWith("img:")) return null
        tipCache.get(key)?.let { return it }
        val (w, h, a) = readAlpha(tipFile(key)) ?: return null
        if (w != h) return null
        return (w to a).also { tipCache.put(key, it) }
    }

    /** Un grano propio guardado, o null si no está. Cualquier hilo. */
    fun grain(key: String): Abr.Gray? {
        if (!key.startsWith("img:")) return null
        grainCache.get(key)?.let { return it }
        val (w, h, a) = readAlpha(grainFile(key)) ?: return null
        return Abr.Gray(w, h, a).also { grainCache.put(key, it) }
    }

    fun hasTip(key: String) = key in tipKeys
    fun hasGrain(key: String) = key in grainKeys
    /** Todas las imágenes guardadas (puntas y granos). */
    fun imageKeys(): Set<String> = tipKeys + grainKeys

    private fun readAlpha(f: File): Triple<Int, Int, ByteArray>? = runCatching {
        if (!f.exists()) return null
        val bm = BitmapFactory.decodeFile(f.path) ?: return null
        val w = bm.width; val h = bm.height
        val px = IntArray(w * h)
        bm.getPixels(px, 0, w, 0, 0, w, h)
        bm.recycle()
        Triple(w, h, ByteArray(w * h) { (px[it] ushr 24).toByte() })
    }.getOrNull()

    /** Un alfa como PNG (negro con transparencia). */
    private fun alphaPng(w: Int, h: Int, a: ByteArray): ByteArray {
        val px = IntArray(w * h) { (a[it].toInt() and 255) shl 24 }
        val bm = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val bo = ByteArrayOutputStream()
        bm.compress(Bitmap.CompressFormat.PNG, 100, bo)
        bm.recycle()
        return bo.toByteArray()
    }

    private fun writeAlpha(f: File, w: Int, h: Int, a: ByteArray) {
        f.parentFile?.mkdirs()
        val png = alphaPng(w, h, a)
        disk.replace(f) { it.write(png) }
    }

    /** Anota una punta nueva y devuelve su clave: ya se puede usar. Falta escribirla con [writeTip]. Hilo principal. */
    fun addTip(n: Int, a: ByteArray): String {
        var k = "img:t${System.currentTimeMillis()}"
        while (k in tipKeys) k += "x"
        tipCache.put(k, n to a)
        addKeys(listOf(k), emptyList())
        return k
    }

    /** Lo mismo con un grano (falta [writeGrain]). */
    fun addGrain(g: Abr.Gray): String {
        var k = "img:g${System.currentTimeMillis().toString(36)}"
        while (k in grainKeys) k += "x"
        grainCache.put(k, g)
        addKeys(emptyList(), listOf(k))
        return k
    }

    /** Escribe la punta [key] (cualquier hilo; si es nueva, después [addKeys] la anota en el hilo principal). */
    fun writeTip(key: String, n: Int, a: ByteArray) { tipCache.put(key, n to a); writeAlpha(tipFile(key), n, n, a) }

    /** Escribe el grano [key] (cualquier hilo; si es nuevo, después [addKeys] lo anota en el hilo principal). */
    fun writeGrain(key: String, g: Abr.Gray) { grainCache.put(key, g); writeAlpha(grainFile(key), g.w, g.h, g.px) }

    /** Anota puntas y granos ya escritos. Hilo principal. */
    fun addKeys(tips: Collection<String>, grains: Collection<String>) {
        tipKeys += tips; grainKeys += grains
        if (tips.isNotEmpty()) tipVersion++
    }

    /** Puntas y granos que ya no usa nadie: sus claves (para soltarlos del motor) y sus archivos, que borra [delete]. */
    class Unused(val keys: List<String>, private val files: List<File>) {
        fun delete() { for (f in files) f.delete() }
    }

    /**
     * Olvida las puntas y granos que ya no usa ningún pincel ([inUse]: las imágenes de todos los ajustes). Los archivos se borran
     * después de guardar la lista de pinceles: si no se pudiera guardar, la de antes todavía los nombra. Hilo principal.
     */
    fun forgetUnused(inUse: Set<String>): Unused {
        val goneT = tipKeys.filter { it !in inUse }
        val goneG = grainKeys.filter { it !in inUse }
        tipKeys.removeAll(goneT.toSet()); grainKeys.removeAll(goneG.toSet())
        for (k in goneT) tipCache.remove(k)
        for (k in goneG) grainCache.remove(k)
        if (goneT.isNotEmpty()) tipVersion++
        return Unused(goneT + goneG, goneT.map { tipFile(it) } + goneG.map { grainFile(it) })
    }

    /** Punta como imagen para la interfaz (blanco sobre transparente). */
    fun tipBitmap(key: String): Bitmap? {
        val (n, a) = tip(key) ?: Tips.make(key)?.let { Tips.N to it } ?: return null
        val px = IntArray(n * n) { ((a[it].toInt() and 255) shl 24) or 0xFFFFFF }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }

    /** Un grano propio como imagen para la interfaz (gris), achicado hasta [max] px. */
    fun grainBitmap(key: String, max: Int = 256): Bitmap? {
        val g = grain(key) ?: return null
        val k = maxOf(1, (maxOf(g.w, g.h) + max - 1) / max)
        val w = maxOf(1, g.w / k); val h = maxOf(1, g.h / k)
        val px = IntArray(w * h) { i ->
            val v = g.px[(i / w * k) * g.w + (i % w) * k].toInt() and 255
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    // ---------- compartir ----------

    /** Un .trazopincel: un zip con pincel.json y, si la punta o el grano son imágenes propias, punta.png y grano.png. */
    fun export(b: MyBrush?, name: String, kind: BrushKind, s: BrushSettings, out: File) {
        ZipOutputStream(out.outputStream()).use { z ->
            val sj = BrushJson.toJson(s)
            val img = tip(s.tip)
            if (img != null) sj.put("tip", "punta.png")
            val gr = grain(s.grainImg)
            if (gr != null) sj.put("gi", "grano.png") else sj.remove("gi")
            val o = JSONObject().put("formato", "trazo-pincel").put("v", 1).put("name", name).put("kind", BrushJson.kindName(kind)).put("s", sj)
            z.putNextEntry(ZipEntry("pincel.json")); z.write(o.toString(2).toByteArray()); z.closeEntry()
            if (img != null) { z.putNextEntry(ZipEntry("punta.png")); z.write(alphaPng(img.first, img.first, img.second)); z.closeEntry() }
            if (gr != null) { z.putNextEntry(ZipEntry("grano.png")); z.write(alphaPng(gr.w, gr.h, gr.px)); z.closeEntry() }
        }
    }

    /** Lo que trae un .trazopincel: nombre, tipo, ajustes, la punta y el grano (si traen imagen). */
    class Imported(val name: String, val kind: BrushKind, val s: BrushSettings, val tip: Pair<Int, ByteArray>?, val grain: Abr.Gray? = null)

    fun readBrushFile(input: InputStream): Imported? {
        var json: JSONObject? = null
        // las imágenes van a archivos temporales: no hay tope de tamaño y no llenan la memoria
        val dir = File(ctx.cacheDir, "importar").also { it.mkdirs() }
        var png: File? = null
        var grainPng: File? = null
        try {
            ZipInputStream(input.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    when (e.name.substringAfterLast('/')) {
                        "pincel.json" -> json = runCatching { JSONObject(z.readBytes().toString(Charsets.UTF_8)) }.getOrNull()
                        "punta.png" -> { png?.delete(); png = ImportFiles.copyTo(z, dir) ?: throw Problem(NO_SPACE) }
                        "grano.png" -> { grainPng?.delete(); grainPng = ImportFiles.copyTo(z, dir) ?: throw Problem(NO_SPACE) }
                    }
                }
            }
            val o = json ?: return null
            if (o.optString("formato") != "trazo-pincel") return null
            val sj = o.optJSONObject("s") ?: return null
            val s = BrushJson.fromJson(sj, BASE)
            var tip: Pair<Int, ByteArray>? = null
            val p = png
            if (s.tip == "punta.png" && p != null) {
                val bm = decodeFit(p, 2048)
                if (bm != null) { tip = TipImport.fromAlpha(bm); bm.recycle() }
            }
            if (s.tip.isNotEmpty() && !Tips.isBuiltin(s.tip) && tip == null) s.tip = ""
            var grain: Abr.Gray? = null
            val gp = grainPng
            if (s.grainImg == "grano.png" && gp != null) {
                val bm = decodeFit(gp, 2048)
                if (bm != null) {
                    val w = bm.width; val h = bm.height
                    if (w >= 2 && h >= 2) {
                        val px = IntArray(w * h)
                        bm.getPixels(px, 0, w, 0, 0, w, h)
                        grain = Abr.Gray(w, h, ByteArray(w * h) { (px[it] ushr 24).toByte() })
                    }
                    bm.recycle()
                }
            }
            if (grain == null) s.grainImg = ""
            return Imported(o.optString("name", "Pincel").ifBlank { "Pincel" }.take(60), BrushJson.kindOf(o.optString("kind")), s, tip, grain)
        } finally {
            png?.delete(); grainPng?.delete()
        }
    }

    /** Una imagen de un archivo, achicada al leerla si pasa de [maxSide] px por lado (así cualquier tamaño se puede abrir). */
    private fun decodeFit(f: File, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
        val bm = runCatching { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull() ?: return null
        val big = max(bm.width, bm.height)
        if (big <= maxSide) return bm
        val r = Bitmap.createScaledBitmap(bm, max(1, bm.width * maxSide / big), max(1, bm.height * maxSide / big), true)
        if (r !== bm) bm.recycle()
        return r
    }

    companion object {
        private const val NO_SPACE = "No hay espacio en la tableta para abrir ese pincel"
        /** El nombre del grupo de los pinceles propios (los que no vienen en un grupo importado). */
        const val MINE = "Mis pinceles"
        /** Un pincel redondo sencillo: el punto de partida de «Crear pincel». */
        val BASE = BrushSettings(24f, 1f, .9f, 1f, 30f, true, false, .25f, .08f)
    }
}

/**
 * Convierte una imagen en una punta: un alfa cuadrado de [Tips.IMPORT] px. Si la imagen tiene transparencia, la forma es
 * lo opaco; si no, lo oscuro sobre fondo claro (o lo claro sobre fondo oscuro, según el borde). [invert] lo da vuelta.
 * Se recorta a la forma, se centra con un margen y se ajusta el contraste para que el fondo quede vacío.
 */
object TipImport {
    fun fromBitmap(src0: Bitmap, invert: Boolean = false): Pair<Int, ByteArray>? {
        var src = src0
        val big = max(src.width, src.height)
        if (big > 1400) src = Bitmap.createScaledBitmap(src0, max(1, src0.width * 1400 / big), max(1, src0.height * 1400 / big), true)
        val w = src.width; val h = src.height
        if (w < 2 || h < 2) return null
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        if (src !== src0) src.recycle()
        var transparent = 0; var opaque = 0
        for (c in px) { val a = c ushr 24; if (a < 250) transparent++; if (a > 5) opaque++ }
        val hasAlpha = transparent > px.size / 100 && opaque > px.size / 200
        val ink = FloatArray(w * h)
        if (hasAlpha) {
            for (i in px.indices) { val a = (px[i] ushr 24) / 255f; ink[i] = if (invert) 1f - a else a }
        } else {
            fun lum(c: Int) = (.299f * ((c shr 16) and 255) + .587f * ((c shr 8) and 255) + .114f * (c and 255)) / 255f
            // el borde dice cuál es el fondo
            var bs = 0f; var bn = 0
            for (x in 0 until w) { bs += lum(px[x]) + lum(px[(h - 1) * w + x]); bn += 2 }
            for (y in 0 until h) { bs += lum(px[y * w]) + lum(px[y * w + w - 1]); bn += 2 }
            val darkInk = (bs / bn > .5f) != invert
            for (i in px.indices) { val l = lum(px[i]); ink[i] = if (darkInk) 1f - l else l }
        }
        // contraste: el fondo (lo del borde) a 0 y lo más fuerte a 1
        var edge = 0f; var en = 0
        for (x in 0 until w) { edge += ink[x] + ink[(h - 1) * w + x]; en += 2 }
        for (y in 0 until h) { edge += ink[y * w] + ink[y * w + w - 1]; en += 2 }
        val lo = (edge / en + .04f).coerceIn(0f, .9f)
        val sorted = ink.copyOf().also { it.sort() }
        val hi = max(sorted[(sorted.size * .995f).toInt().coerceAtMost(sorted.size - 1)], lo + .05f)
        for (i in ink.indices) ink[i] = ((ink[i] - lo) / (hi - lo)).coerceIn(0f, 1f)
        return square(ink, w, h)
    }

    /** Una punta guardada (o de un .trazopincel): el alfa tal cual, llevado a [Tips.IMPORT] px. */
    fun fromAlpha(bm: Bitmap): Pair<Int, ByteArray>? {
        val w = bm.width; val h = bm.height
        if (w < 2 || h < 2 || w > 2048 || h > 2048) return null
        val px = IntArray(w * h)
        bm.getPixels(px, 0, w, 0, 0, w, h)
        val ink = FloatArray(w * h) { (px[it] ushr 24) / 255f }
        return square(ink, w, h, crop = false)
    }

    /** Recorta a la forma, la centra en un cuadrado con margen y la lleva a N × N (promedio al achicar, bilineal al agrandar). */
    private fun square(ink: FloatArray, w: Int, h: Int, crop: Boolean = true): Pair<Int, ByteArray>? {
        var x0 = 0; var y0 = 0; var x1 = w; var y1 = h
        if (crop) {
            x0 = w; y0 = h; x1 = -1; y1 = -1
            for (y in 0 until h) for (x in 0 until w) if (ink[y * w + x] > .02f) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
            if (x1 < 0) return null
            x1++; y1++
        }
        val side = max(x1 - x0, y1 - y0) * (if (crop) 1.08f else 1f)
        val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f
        val sx = cx - side / 2f; val sy = cy - side / 2f
        val n = Tips.IMPORT
        val k = side / n
        val out = ByteArray(n * n)
        fun at(x: Int, y: Int) = if (x < 0 || y < 0 || x >= w || y >= h) 0f else ink[y * w + x]
        for (ty in 0 until n) for (tx in 0 until n) {
            var v: Float
            if (k >= 1f) {
                val fx0 = sx + tx * k; val fy0 = sy + ty * k
                val ix0 = floor(fx0).toInt(); val iy0 = floor(fy0).toInt()
                val ix1 = ceil(fx0 + k).toInt(); val iy1 = ceil(fy0 + k).toInt()
                var acc = 0f; var cnt = 0
                for (yy in iy0 until iy1) for (xx in ix0 until ix1) { acc += at(xx, yy); cnt++ }
                v = if (cnt > 0) acc / cnt else 0f
            } else {
                val fx = sx + (tx + .5f) * k - .5f; val fy = sy + (ty + .5f) * k - .5f
                val ix = floor(fx).toInt(); val iy = floor(fy).toInt(); val ux = fx - ix; val uy = fy - iy
                v = at(ix, iy) * (1 - ux) * (1 - uy) + at(ix + 1, iy) * ux * (1 - uy) + at(ix, iy + 1) * (1 - ux) * uy + at(ix + 1, iy + 1) * ux * uy
            }
            out[ty * n + tx] = (v * 255f + .5f).toInt().coerceIn(0, 255).toByte()
        }
        // el borde de la punta, vacío (la estampa no corta la forma)
        for (i in 0 until n) { out[i] = 0; out[(n - 1) * n + i] = 0; out[i * n] = 0; out[i * n + n - 1] = 0 }
        return n to out
    }
}
