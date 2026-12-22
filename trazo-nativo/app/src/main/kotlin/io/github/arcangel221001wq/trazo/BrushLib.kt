package io.github.arcangel221001wq.trazo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateListOf
import io.github.arcangel221001wq.trazo.engine.BrushDef
import io.github.arcangel221001wq.trazo.engine.BrushKind
import io.github.arcangel221001wq.trazo.engine.BrushSettings
import io.github.arcangel221001wq.trazo.engine.Brushes
import io.github.arcangel221001wq.trazo.engine.Tips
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
        return o
    }

    fun fromJson(o: JSONObject, d: BrushSettings): BrushSettings {
        fun f(k: String, v: Float) = o.optDouble(k, v.toDouble()).toFloat().let { if (it.isNaN()) v else it }
        return clamp(BrushSettings(f("size", d.size), f("op", d.opacity), f("hard", d.hardness), f("flow", d.flow), f("smooth", d.smoothing),
            o.optBoolean("pS", d.pressureSize), o.optBoolean("pO", d.pressureOpacity), f("min", d.minSize), f("sp", d.spacing), f("jit", d.jitter),
            f("gr", d.grain), f("grS", d.grainScale), f("rnd", d.roundness), f("ang", d.angle),
            o.optString("tip", d.tip), o.optBoolean("fol", d.follow), f("rj", d.rotJitter), f("sc", d.scatter), f("sj", d.sizeJitter),
            o.optInt("n", d.count), f("ti", d.taperIn), f("to", d.taperOut)))
    }

    /** Todos los valores dentro de sus rangos (también los que llegan de un archivo). */
    fun clamp(b: BrushSettings): BrushSettings {
        b.size = b.size.coerceIn(1f, 500f); b.opacity = b.opacity.coerceIn(0f, 1f); b.hardness = b.hardness.coerceIn(0f, 1f)
        b.flow = b.flow.coerceIn(.01f, 1f); b.smoothing = b.smoothing.coerceIn(0f, 100f); b.spacing = b.spacing.coerceIn(.01f, 2f)
        b.minSize = b.minSize.coerceIn(0f, 1f); b.jitter = b.jitter.coerceIn(0f, 1f); b.grain = b.grain.coerceIn(0f, 1f)
        b.grainScale = b.grainScale.coerceIn(.2f, 8f); b.roundness = b.roundness.coerceIn(.05f, 1f); b.angle = b.angle.coerceIn(-360f, 360f)
        b.rotJitter = b.rotJitter.coerceIn(0f, 1f); b.scatter = b.scatter.coerceIn(0f, 1f); b.sizeJitter = b.sizeJitter.coerceIn(0f, 1f)
        b.count = b.count.coerceIn(1, 8); b.taperIn = b.taperIn.coerceIn(0f, 1f); b.taperOut = b.taperOut.coerceIn(0f, 1f)
        if (b.tip.length > 40) b.tip = ""
        return b
    }

    fun kindName(k: BrushKind) = when (k) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; else -> "paint" }
    fun kindOf(s: String) = when (s) { "erase" -> BrushKind.ERASE; "smudge" -> BrushKind.SMUDGE; else -> BrushKind.PAINT }
}

/** Un pincel propio: id («c_…»), nombre y qué hace. Sus ajustes viven, como los demás, en [AppModel.brush]. */
data class MyBrush(val id: String, val name: String, val kind: BrushKind)

/**
 * Los pinceles que crea la persona: se guardan en files/pinceles.json, y las puntas que importa, en files/puntas/<id>.png
 * (un alfa: negro con transparencia). Se registran en el motor con [Brushes.setCustom].
 * Todo se usa desde el hilo principal; los archivos se escriben en el hilo de archivos.
 */
class BrushLib(private val ctx: Context) {
    val list = mutableStateListOf<MyBrush>()
    /** Ajustes guardados al arrancar (la app los pasa a su mapa de pinceles). */
    val loaded = HashMap<String, BrushSettings>()
    /** Puntas importadas: clave «img:…» → (lado, alfa). */
    val tips = LinkedHashMap<String, Pair<Int, ByteArray>>()
    private val file = File(ctx.filesDir, "pinceles.json")
    private val tipDir = File(ctx.filesDir, "puntas")

    init {
        runCatching {
            if (file.exists()) {
                val a = JSONObject(file.readText()).optJSONArray("brushes") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val id = o.getString("id")
                    if (!id.startsWith("c_") || Brushes.all.any { it.id == id } || list.any { it.id == id }) continue
                    val kind = BrushJson.kindOf(o.optString("kind"))
                    list.add(MyBrush(id, o.optString("name", "Mi pincel").take(60), kind))
                    loaded[id] = BrushJson.fromJson(o.optJSONObject("s") ?: JSONObject(), BASE)
                }
            }
        }
        for (s in loaded.values) if (s.tip.startsWith("img:") && s.tip !in tips) loadTip(s.tip)?.let { tips[s.tip] = it }
        register()
    }

    fun isMine(id: String) = list.any { it.id == id }
    fun get(id: String) = list.firstOrNull { it.id == id }

    /** Pasa la lista al motor (nombre y tipo; los ajustes van aparte). */
    fun register() { Brushes.setCustom(list.map { BrushDef(it.id, it.name, it.kind, loaded[it.id] ?: BASE) }) }

    /** Un id nuevo que no usa nadie. */
    fun newId(): String {
        var t = System.currentTimeMillis()
        while (isMine("c_$t")) t++
        return "c_$t"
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
    fun rename(id: String, name: String) { val i = list.indexOfFirst { it.id == id }; if (i < 0) return; list[i] = list[i].copy(name = name.take(60)); register() }
    fun setKind(id: String, k: BrushKind) { val i = list.indexOfFirst { it.id == id }; if (i < 0) return; list[i] = list[i].copy(kind = k); register() }
    fun remove(id: String) { list.removeAll { it.id == id }; loaded.remove(id); register() }

    /** Escribe pinceles.json con los ajustes de ahora ([settings]: id → ajustes). Se llama desde el hilo de archivos. */
    fun save(snapshot: List<Pair<MyBrush, BrushSettings>>) {
        val a = JSONArray()
        for ((b, s) in snapshot) a.put(JSONObject().put("id", b.id).put("name", b.name).put("kind", BrushJson.kindName(b.kind)).put("s", BrushJson.toJson(s)))
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONObject().put("v", 1).put("brushes", a).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    // ---------- puntas ----------

    private fun tipFile(key: String) = File(tipDir, key.removePrefix("img:").replace(Regex("[^A-Za-z0-9_]"), "_") + ".png")

    private fun loadTip(key: String): Pair<Int, ByteArray>? = runCatching {
        val bm = BitmapFactory.decodeFile(tipFile(key).path) ?: return null
        val n = min(bm.width, bm.height)
        val px = IntArray(n * n)
        bm.getPixels(px, 0, n, 0, 0, n, n)
        bm.recycle()
        n to ByteArray(n * n) { (px[it] ushr 24).toByte() }
    }.getOrNull()

    /** Guarda una punta nueva y devuelve su clave. */
    fun addTip(n: Int, a: ByteArray): String {
        var k = "img:t${System.currentTimeMillis()}"
        while (k in tips) k += "x"
        tips[k] = n to a
        val px = IntArray(n * n) { (a[it].toInt() and 255) shl 24 }
        val bm = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        tipDir.mkdirs()
        runCatching { tipFile(k).outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        bm.recycle()
        return k
    }

    /** Borra las puntas importadas que ya no usa ningún pincel. */
    fun dropUnusedTips(inUse: Set<String>): List<String> {
        val gone = tips.keys.filter { it !in inUse }
        for (k in gone) { tips.remove(k); tipFile(k).delete() }
        return gone
    }

    /** Punta como imagen para la interfaz (blanco sobre transparente). */
    fun tipBitmap(key: String): Bitmap? {
        val (n, a) = tips[key] ?: Tips.make(key)?.let { Tips.N to it } ?: return null
        val px = IntArray(n * n) { ((a[it].toInt() and 255) shl 24) or 0xFFFFFF }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }

    // ---------- compartir ----------

    /** Un .trazopincel: un zip con pincel.json y, si la punta es una imagen propia, punta.png. */
    fun export(b: MyBrush?, name: String, kind: BrushKind, s: BrushSettings, out: File) {
        ZipOutputStream(out.outputStream()).use { z ->
            val sj = BrushJson.toJson(s)
            val img = tips[s.tip]
            if (img != null) sj.put("tip", "punta.png")
            val o = JSONObject().put("formato", "trazo-pincel").put("v", 1).put("name", name).put("kind", BrushJson.kindName(kind)).put("s", sj)
            z.putNextEntry(ZipEntry("pincel.json")); z.write(o.toString(2).toByteArray()); z.closeEntry()
            if (img != null) {
                val (n, a) = img
                val px = IntArray(n * n) { (a[it].toInt() and 255) shl 24 }
                val bm = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
                val bo = ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.PNG, 100, bo); bm.recycle()
                z.putNextEntry(ZipEntry("punta.png")); z.write(bo.toByteArray()); z.closeEntry()
            }
        }
    }

    /** Lo que trae un .trazopincel: nombre, tipo, ajustes y la punta (si trae imagen). */
    class Imported(val name: String, val kind: BrushKind, val s: BrushSettings, val tip: Pair<Int, ByteArray>?)

    fun readBrushFile(input: InputStream): Imported? {
        var json: JSONObject? = null
        var png: ByteArray? = null
        ZipInputStream(input.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                // solo se leen las dos partes del pincel, y con un tope (un archivo raro no llena la memoria)
                when (e.name.substringAfterLast('/')) {
                    "pincel.json" -> json = runCatching { JSONObject(String(readCapped(z, 256L shl 10) ?: return null)) }.getOrNull()
                    "punta.png" -> png = readCapped(z, 8L shl 20) ?: return null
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
            val bm = BitmapFactory.decodeByteArray(p, 0, p.size)
            if (bm != null) { tip = TipImport.fromAlpha(bm); bm.recycle() }
        }
        if (s.tip.isNotEmpty() && !Tips.isBuiltin(s.tip) && tip == null) s.tip = ""
        return Imported(o.optString("name", "Pincel").ifBlank { "Pincel" }.take(60), BrushJson.kindOf(o.optString("kind")), s, tip)
    }

    private fun readCapped(input: InputStream, cap: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 shl 10)
        var n = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            n += r
            if (n > cap) return null
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    companion object {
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
