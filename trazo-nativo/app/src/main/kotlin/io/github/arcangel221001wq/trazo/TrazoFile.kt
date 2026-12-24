package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Base64InputStream
import android.util.Base64OutputStream
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.nio.ByteBuffer

/**
 * El formato .trazo (el mismo de la versión completa): un JSON con los datos del dibujo y sus capas, cada una con su
 * imagen como «data:image/png;base64,…». Se lee y se escribe por partes, capa por capa: un proyecto puede pesar lo que
 * sea sin tener que caber entero en la memoria.
 */
internal object TrazoFile {
    private fun reader(f: File) = JsonReader(InputStreamReader(BufferedInputStream(FileInputStream(f), 1 shl 16), Charsets.UTF_8))

    /**
     * Los datos del dibujo (todo menos las capas, y sin objetos ni listas). null si no es un .trazo: le falta «app»:
     * «trazo» o la lista de capas. Las capas no se leen: se saltan.
     */
    fun head(f: File): JSONObject? {
        val head = JSONObject()
        var hasLayers = false
        reader(f).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                val k = r.nextName()
                when {
                    k == "layers" -> { hasLayers = r.peek() == JsonToken.BEGIN_ARRAY; r.skipValue() }
                    r.peek() == JsonToken.BEGIN_OBJECT || r.peek() == JsonToken.BEGIN_ARRAY -> r.skipValue()
                    else -> head.put(k, readJson(r))
                }
            }
        }
        return head.takeIf { it.optString("app") == "trazo" && hasLayers }
    }

    /** Cada capa del archivo, de a una y en orden (lo que no es un objeto se salta). */
    fun layers(f: File, each: (JSONObject) -> Unit) {
        reader(f).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "layers") { r.skipValue(); continue }
                r.beginArray()
                while (r.hasNext()) (readJson(r) as? JSONObject)?.let(each)
                r.endArray()
            }
        }
    }

    /** Un valor JSON como los de org.json (JSONObject, JSONArray, String, número, Boolean o NULL). */
    fun readJson(r: JsonReader): Any = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val o = JSONObject(); r.beginObject()
            while (r.hasNext()) { val k = r.nextName(); o.put(k, readJson(r)) }
            r.endObject(); o
        }
        JsonToken.BEGIN_ARRAY -> {
            val a = JSONArray(); r.beginArray()
            while (r.hasNext()) a.put(readJson(r))
            r.endArray(); a
        }
        JsonToken.STRING -> r.nextString()
        JsonToken.NUMBER -> { val t = r.nextString(); t.toLongOrNull() ?: t.toDoubleOrNull() ?: 0 }
        JsonToken.BOOLEAN -> r.nextBoolean()
        else -> { r.skipValue(); JSONObject.NULL }
    }

    /** Una capa para escribir: sus datos (con «mask» si tiene máscara), su imagen y la de su máscara. */
    class Layer(val json: JSONObject, val px: ByteBuffer, val mask: ByteBuffer?)

    /**
     * Escribe un .trazo en [out] (y lo cierra): [head] (los datos del dibujo) y [count] capas de [w]×[h], que [layer] va
     * dando de a una (null: esa ya no está). Cada imagen va directo al archivo, sin armar el texto en la memoria.
     */
    fun write(out: OutputStream, head: JSONObject, count: Int, w: Int, h: Int, layer: (Int) -> Layer?) {
        BufferedOutputStream(out, 1 shl 16).use { o ->
            fun raw(t: String) = o.write(t.toByteArray(Charsets.UTF_8))
            // un objeto JSON sin su «}» final, para seguir agregándole campos
            fun open(x: JSONObject) = raw(x.toString().removeSuffix("}") + if (x.length() > 0) "," else "")
            open(JSONObject(head.toString()).apply { remove("layers") }); raw("\"layers\":[")
            var first = true
            for (i in 0 until count) {
                val l = layer(i) ?: continue
                val j = JSONObject(l.json.toString())
                val mask = j.optJSONObject("mask")
                j.remove("mask"); j.remove("png")
                if (!first) raw(",")
                first = false
                open(j)
                raw("\"png\":\""); writePngDataUrl(o, l.px, w, h); raw("\"")
                if (mask == null) raw(",\"mask\":null")
                else {
                    mask.remove("png")
                    raw(",\"mask\":"); open(mask)
                    val mp = l.mask
                    if (mp != null) { raw("\"png\":\""); writePngDataUrl(o, mp, w, h); raw("\"}") }
                    else raw("\"png\":null}")
                }
                raw("}")
            }
            raw("]}")
        }
    }

    /** La imagen como «data:image/png;base64,…», escrita directo en [o]. */
    fun writePngDataUrl(o: OutputStream, px: ByteBuffer, w: Int, h: Int) {
        val bm = Images.bitmap(px, w, h)
        o.write("data:image/png;base64,".toByteArray())
        // el base64 se cierra (escribe su final) sin cerrar el archivo
        val keep = object : FilterOutputStream(o) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() = flush()
        }
        val ok = Base64OutputStream(keep, Base64.NO_WRAP).use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bm.recycle()
        if (!ok) throw IOException("no se pudo escribir la imagen de una capa")
    }

    /**
     * La imagen de un «data:image/…;base64,…». Se decodifica directo del texto (sin copiarlo) y, si es mucho más grande
     * que [w]×[h], se achica al leerla (queda de al menos ese tamaño). null si no es una imagen.
     */
    fun decodeDataUrl(url: String?, w: Int, h: Int): Bitmap? {
        if (url == null || !url.startsWith("data:image/")) return null
        val comma = url.indexOf(',')
        if (comma < 0 || !url.substring(0, comma).endsWith(";base64")) return null
        fun stream() = Base64InputStream(TextBytes(url, comma + 1), Base64.DEFAULT)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream().use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
        return stream().use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false; inSampleSize = sample })
        }
    }

    /** Los caracteres de un texto (ASCII, como el base64) leídos como bytes, sin copiar el texto. */
    private class TextBytes(private val s: String, private var i: Int) : InputStream() {
        override fun read(): Int = if (i < s.length) s[i++].code and 255 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (i >= s.length) return -1
            val n = minOf(len, s.length - i)
            for (k in 0 until n) b[off + k] = s[i + k].code.toByte()
            i += n
            return n
        }
        override fun available() = s.length - i
    }
}
