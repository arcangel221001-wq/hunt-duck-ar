package io.github.arcangel221001wq.trazo

import android.os.Build
import io.github.arcangel221001wq.trazo.engine.*
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/** Qué es un archivo que llega para importar. */
enum class FileKind { ABR, ZIP, PROJECT, IMAGE, VIDEO, ARCHIVE, PSD, ADOBE, UNKNOWN }

/**
 * Reconocer y desarmar lo que se importa. Todo pasa por aquí (el «Importar» de la galería, el de los pinceles, «Abrir
 * con» y «Compartir»), así un .abr se importa como pinceles aunque se elija desde otro lado.
 */
object ImportFiles {
    /** Los bytes del principio que mira [kind]. */
    const val HEAD = 16

    /** Qué es un archivo por sus primeros bytes ([head]); si no alcanzan, por su nombre. */
    fun kind(head: ByteArray, name: String): FileKind {
        val lower = name.lowercase()
        fun b(i: Int) = if (i in head.indices) head[i].toInt() and 255 else -1
        fun at(i: Int, s: String) = i >= 0 && i + s.length <= head.size && s.indices.all { b(i + it) == (s[it].code and 255) }
        // un .trazo es texto JSON (quizás con BOM y espacios antes)
        var k = if (b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF) 3 else 0
        while (b(k) == 0x20 || b(k) == 0x09 || b(k) == 0x0A || b(k) == 0x0D) k++
        val heif = at(4, "ftyp") && listOf("heic", "heix", "hevc", "mif1", "msf1", "avif", "avis").any { at(8, it) }
        return when {
            Abr.looksLike(head) -> FileKind.ABR
            at(0, "PK\u0003\u0004") || at(0, "PK\u0005\u0006") || at(0, "PK\u0007\u0008") -> FileKind.ZIP
            // .rar, .7z, .gz (p. ej. .tar.gz)
            at(0, "Rar!") || (at(0, "7z") && b(2) == 0xBC && b(3) == 0xAF) || (b(0) == 0x1F && b(1) == 0x8B) -> FileKind.ARCHIVE
            at(0, "8BPS") -> FileKind.PSD
            // otros de Photoshop: texturas (.pat), degradados (.grd), ajustes de herramientas (.tpl)…
            at(0, "8B") -> FileKind.ADOBE
            at(0, "\u0089PNG") || (b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF) || at(0, "GIF8") || (at(0, "RIFF") && at(8, "WEBP")) ||
                heif || at(0, "BM") -> FileKind.IMAGE
            // MP4, MOV y 3GP; WebM y MKV; AVI
            listOf("ftyp", "moov", "mdat", "wide", "free", "skip").any { at(4, it) } || (b(0) == 0x1A && b(1) == 0x45 && b(2) == 0xDF && b(3) == 0xA3) ||
                (at(0, "RIFF") && at(8, "AVI ")) -> FileKind.VIDEO
            b(k) == '{'.code -> FileKind.PROJECT
            lower.endsWith(".abr") -> FileKind.ABR
            lower.endsWith(".trazo") -> FileKind.PROJECT
            VIDEOS.any { lower.endsWith(it) } -> FileKind.VIDEO
            else -> FileKind.UNKNOWN
        }
    }

    private val VIDEOS = listOf(".mp4", ".m4v", ".mov", ".3gp", ".webm", ".mkv", ".avi", ".ts", ".mts", ".m2ts", ".mpg", ".mpeg")

    /** Hasta [n] bytes del principio de [input]. */
    fun head(input: InputStream, n: Int = HEAD): ByteArray {
        val b = ByteArray(n)
        var k = 0
        while (k < n) { val r = input.read(b, k, n - k); if (r < 0) break; k += r }
        return b.copyOf(k)
    }

    /**
     * Copia [input] (sin cerrarlo) a un archivo nuevo en [dir], del tamaño que sea: el único límite es el espacio libre.
     * null si no se puede escribir (sin espacio) o si pasa de [cap] bytes (solo para pruebas); si lo que falla es leer
     * [input] (un archivo cortado o dañado), la IOException sigue de largo.
     */
    fun copyTo(input: InputStream, dir: File, cap: Long = Long.MAX_VALUE): File? {
        val f = runCatching { dir.mkdirs(); File.createTempFile("pinceles", ".abr", dir) }.getOrNull() ?: return null
        var ok = false
        try {
            f.outputStream().use { out ->
                val buf = ByteArray(256 shl 10)
                var total = 0L
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    total += r
                    if (total > cap) return null
                    try { out.write(buf, 0, r) } catch (x: IOException) { return null }
                }
            }
            ok = true
            return f
        } finally {
            if (!ok) f.delete()
        }
    }

    /**
     * Abre un .zip para leerlo de corrido. Desde Android 14 el sistema rechaza los que traen rutas como «../x.abr» o «/x.abr», para
     * proteger a las apps que escriben los archivos donde dice el .zip. Trazo no lo hace: solo mira el final del nombre.
     */
    fun zip(input: InputStream, cs: Charset = Charsets.UTF_8): ZipInputStream {
        if (Build.VERSION.SDK_INT >= 34) runCatching { dalvik.system.ZipPathValidator.clearCallback() }
        return ZipInputStream(input, cs)
    }

    /**
     * Lo que trae un .zip: sus .abr (copiados a [dir], con su nombre) y pistas de lo demás, para explicar por qué no
     * hay pinceles: [otherApp] (pinceles .brush o .brushset de otra app), [archives] (otro comprimido adentro, .rar o
     * .7z), [presets] (ajustes de herramientas .tpl), [full] (no hubo espacio) y [damaged] (el .zip está roto).
     */
    class ZipScan(val abrs: List<Pair<File, String>>, val otherApp: Boolean, val archives: Boolean, val presets: Boolean,
                  val full: Boolean, val damaged: Boolean)

    /**
     * Revisa un .zip (y los .zip que traiga adentro, un nivel) y saca todos sus .abr, sin límite de cantidad ni de tamaño
     * (salvo el espacio libre; [cap] y [maxFiles] son para pruebas). [open] abre el archivo cada vez que hace falta: si
     * los nombres no están en UTF-8 (los .zip hechos en Windows), se lee otra vez con la codificación de Windows. null si
     * no se pudo abrir.
     */
    fun scanZip(open: () -> InputStream?, dir: File, cap: Long = Long.MAX_VALUE, maxFiles: Int = Int.MAX_VALUE): ZipScan? {
        val utf8 = scanOnce(open() ?: return null, Charsets.UTF_8, dir, cap, maxFiles)
        if (!utf8.second) return utf8.first
        utf8.first.abrs.forEach { it.first.delete() }
        val dos = runCatching { Charset.forName("IBM437") }.getOrDefault(Charsets.ISO_8859_1)
        return scanOnce(open() ?: return null, dos, dir, cap, maxFiles).first
    }

    /** Una pasada por el .zip; el segundo valor dice si algún nombre no estaba en [cs]. */
    private fun scanOnce(input: InputStream, cs: Charset, dir: File, cap: Long, maxFiles: Int): Pair<ZipScan, Boolean> {
        val out = ArrayList<Pair<File, String>>()
        var otherApp = false; var archives = false; var presets = false; var full = false; var damaged = false; var badNames = false
        var left = cap
        fun scan(z: ZipInputStream, depth: Int) {
            try {
                while (out.size < maxFiles && !full) {
                    val e = z.nextEntry ?: break
                    val path = e.name.replace('\\', '/')
                    val n = path.substringAfterLast('/')
                    val ln = n.lowercase()
                    // las copias de macOS («__MACOSX/», «._x.abr») no son pinceles
                    if (e.isDirectory || path.startsWith("__MACOSX/") || n.startsWith("._")) continue
                    when {
                        ln.endsWith(".abr") -> {
                            val f = copyTo(z, dir, left)
                            if (f == null) full = true else { left -= f.length(); out += f to n }
                        }
                        // un .zip adentro de otro (no se cierra: cerraría el de afuera)
                        ln.endsWith(".zip") && depth == 0 -> scan(zip(z, cs), 1)
                        ln.endsWith(".brush") || ln.endsWith(".brushset") || ln == "brush.archive" || ln == "brushset.plist" -> otherApp = true
                        ln.endsWith(".rar") || ln.endsWith(".7z") || ln.endsWith(".tar.gz") || ln.endsWith(".tgz") -> archives = true
                        ln.endsWith(".tpl") -> presets = true
                    }
                }
            } catch (x: IllegalArgumentException) {
                // un nombre que no está en esta codificación
                badNames = true
            } catch (x: IOException) {
                // un .zip roto: sirve lo que se alcanzó a sacar
                damaged = true
            }
        }
        try {
            zip(input.buffered(), cs).use { scan(it, 0) }
        } catch (x: IOException) {
            damaged = true
        }
        return ZipScan(out, otherApp, archives, presets, full, damaged) to badNames
    }
}
