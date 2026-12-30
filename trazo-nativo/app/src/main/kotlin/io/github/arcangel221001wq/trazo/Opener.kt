package io.github.arcangel221001wq.trazo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.InputStream

/** De dónde llega un archivo: el botón de importar pinceles, el «Importar» de la galería u otra app. */
internal enum class From { BRUSHES, GALLERY, OUTSIDE }

/**
 * Abre lo que llega de afuera: lo que se elige en el selector de archivos, lo que comparte o abre otra app y las fotos de la cámara.
 * Se llama desde el hilo principal; los archivos se leen en el del disco (los de la nube pueden tardar).
 */
internal class Opener(private val ctx: Context, private val m: AppModel) {
    private val dir get() = m.store.importDir

    private fun input(uri: Uri, failed: String = "No se pudo abrir ese archivo"): InputStream =
        try { ctx.contentResolver.openInputStream(uri) ?: throw IOException("nada en $uri") } catch (x: Exception) { throw Problem(failed, x) }

    /** El nombre del archivo que dice quien lo tiene. */
    private fun given(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun name(uri: Uri): String =
        given(uri) ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "el archivo"

    /** Qué es, por su contenido o su nombre; si no alcanza, lo que dice quien lo tiene. */
    private fun kind(uri: Uri, head: ByteArray, name: String): FileKind {
        val k = ImportFiles.kind(head, name)
        return if (k == FileKind.UNKNOWN && runCatching { ctx.contentResolver.getType(uri) }.getOrNull()?.startsWith("video/") == true) FileKind.VIDEO else k
    }

    // ---------- imágenes y proyectos ----------

    /** Una imagen: en una capa nueva del dibujo abierto (lista para mover y escalar) o como dibujo nuevo, que se llama [title] (o como el archivo). */
    fun image(uri: Uri, asLayer: Boolean, title: String? = null) {
        if (asLayer && m.docs.here) m.place("Colocando la imagen…", NO_IMAGE) { m.store.placeImage(input(uri, NO_IMAGE)) }
        else m.importDoc("Abriendo la imagen…") {
            val name = title ?: given(uri)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imagen"
            m.store.importImage(input(uri, NO_IMAGE), name)
            emptyList()
        }
    }

    /** Un video, para dibujar encima: primero se elige qué parte. [into]: en el dibujo abierto; si no, en uno nuevo. */
    fun video(uri: Uri, into: Boolean) {
        m.busy = "Abriendo el video…"
        m.onDisk({
            val v = m.film.opener(uri)
            // si el dibujo se estaba abriendo, ya terminó: el hilo del disco va en orden
            val doc = try { if (into) m.rt.get { e -> if (e.ready) e.info() else null } else null } catch (t: Throwable) { v.close(); throw t }
            Triple(v, given(uri)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Animación", doc)
        }) { r ->
            m.busy = null
            r.onSuccess { (v, name, doc) -> m.film.offer(v, name, doc) }
                .onFailure { m.tell("No se pudo abrir el video", explain(it, "Algo falló al leerlo. Prueba a elegirlo otra vez; si está en la nube, descárgalo primero a la tableta.")) }
        }
    }

    private fun project(uri: Uri) = m.importDoc("Abriendo el proyecto…") { m.store.importTrazo(input(uri)) }

    /** Una imagen como punta del pincel [id] (se recorta y se lleva a 256 px); con [invert], al revés. */
    fun tip(uri: Uri, id: String, invert: Boolean) {
        if (id.isEmpty()) return
        m.busy = "Preparando la punta…"
        m.onDisk({
            val bm = Images.read(input(uri, NO_TIP), dir, 1400)
            try { TipImport.fromBitmap(bm, invert) ?: throw Problem(NO_TIP) } finally { bm.recycle() }
        }) { r ->
            m.busy = null
            r.onSuccess { (n, a) -> m.tipUri = uri; m.tipInverted = invert; m.setTipImage(id, n, a) }.onFailure { m.say(explain(it, NO_TIP)) }
        }
    }

    // ---------- cualquier archivo ----------

    /**
     * Abre un archivo por lo que es, no por el botón con que se eligió: pinceles de Photoshop (.abr, o un .zip que los traiga) a su
     * grupo de la biblioteca, un .trazopincel a «Mis pinceles», un proyecto .trazo y las imágenes como dibujo. Si no se puede, un
     * aviso dice qué es el archivo y qué hacer.
     */
    fun any(uri: Uri, from: From) {
        m.busy = "Abriendo el archivo…"
        m.onDisk({ look(uri, from) }) { r ->
            m.busy = null
            r.onSuccess { it() }.onFailure { m.tell("No se pudo abrir el archivo", explain(it, "Algo falló al leerlo. Prueba a elegirlo otra vez.")) }
        }
    }

    private fun tell(title: String, text: String): () -> Unit = { m.tell(title, text) }

    /** Mira qué es (en el hilo del disco) y devuelve lo que sigue (en el principal). */
    private fun look(uri: Uri, from: From): () -> Unit {
        val name = name(uri)
        val unread = "Prueba a elegirlo otra vez; si está en la nube, descárgalo primero a la tableta."
        val head = runCatching { input(uri).use { ImportFiles.head(it) } }.getOrNull()
            ?: return tell("No se pudo abrir el archivo", "Trazo no pudo leer «$name». $unread")
        return when (kind(uri, head, name)) {
            FileKind.ABR -> {
                val f = try { input(uri).use { ImportFiles.copyTo(it, dir) } } catch (x: Exception) {
                    return tell("No se pudo leer el archivo", "Trazo no pudo leer «$name» completo. $unread")
                }
                if (f == null) tell("No hay espacio", "No hay espacio libre en la tableta para importar «$name». Libera espacio y vuelve a intentarlo.")
                else ({ m.importAbr(listOf(f to name)) })
            }
            FileKind.ZIP -> zip(uri, name)
            FileKind.PROJECT -> ({ project(uri) })
            FileKind.IMAGE -> if (from != From.BRUSHES) ({ image(uri, false) }) else tell("Es una imagen", "«$name» es una imagen, no un " +
                "pincel. Para usarla como punta de un pincel, abre el editor de pinceles (toca dos veces un pincel tuyo) → Forma → " +
                "Importar imagen. Para dibujar sobre ella, ábrela con «Importar» en la galería.")
            FileKind.VIDEO -> if (from != From.BRUSHES) ({ video(uri, false) }) else tell("Es un video", "«$name» es un video, no un pincel. Para " +
                "dibujar sobre él, ábrelo con «Importar» en la galería.")
            FileKind.ARCHIVE -> tell("Archivo comprimido", "«$name» está comprimido en un formato que Trazo no abre (.rar, .7z o .gz). " +
                "Descomprímelo con una app de archivos y abre el .abr que trae. Los .zip sí se abren directo.")
            FileKind.PSD -> tell("Es un dibujo de Photoshop", "«$name» es un dibujo (.psd), no un archivo de pinceles. Los pinceles de " +
                "Photoshop vienen en archivos .abr.")
            FileKind.ADOBE -> tell("No es un archivo de pinceles", "«$name» es de Photoshop, pero no trae pinceles (puede ser de texturas, " +
                "degradados o ajustes de herramientas). Los pinceles de Photoshop vienen en archivos .abr.")
            FileKind.UNKNOWN -> tell("Trazo no reconoce este archivo", "«$name» no es un archivo que Trazo pueda abrir. Trazo importa " +
                "pinceles de Photoshop (.abr, o un .zip que los traiga), pinceles de Trazo (.trazopincel), dibujos de Trazo (.trazo), " +
                "imágenes y videos.")
        }
    }

    /** Un .trazopincel, o un paquete con pinceles de Photoshop (quizás en carpetas o en otro .zip). */
    private fun zip(uri: Uri, name: String): () -> Unit {
        val b = try { brushIn(uri) } catch (x: Problem) { return tell("No se pudo abrir el pincel", x.message.orEmpty()) }
        if (b != null) return { m.importBrush(b) }
        val z = runCatching { ImportFiles.scanZip({ ctx.contentResolver.openInputStream(uri) }, dir) }.getOrNull()
        return when {
            z == null -> tell("No se pudo abrir el archivo", "Trazo no pudo leer «$name».")
            z.abrs.isNotEmpty() -> ({
                m.importAbr(z.abrs)
                if (z.full) m.say("No hubo espacio para todos los .abr de «$name»: se importaron ${z.abrs.size}")
                else if (z.damaged) m.say("«$name» está dañado o incompleto: se importó lo que se pudo leer")
            })
            z.full -> tell("No se pudo copiar el archivo", "No hay espacio en la tableta para sacar los pinceles de «$name».")
            z.otherApp -> tell("Pinceles de otra app", "«$name» trae pinceles de otra app de dibujo (.brush o .brushset), que Trazo no " +
                "puede leer. Trazo importa pinceles de Photoshop (.abr) y de Trazo (.trazopincel).")
            z.archives -> tell("Hay otro comprimido adentro", "«$name» trae los pinceles dentro de otro archivo comprimido (.rar o .7z). " +
                "Descomprímelo con una app de archivos y abre el .abr que trae.")
            z.presets -> tell("No trae pinceles .abr", "«$name» trae ajustes de herramientas de Photoshop (.tpl), no pinceles. Los " +
                "pinceles de Photoshop vienen en archivos .abr.")
            z.damaged -> tell("El .zip está dañado", "«$name» está dañado o no terminó de descargarse. Prueba a descargarlo otra vez.")
            else -> tell("No trae pinceles", "«$name» no trae pinceles de Photoshop (.abr) ni de Trazo (.trazopincel).")
        }
    }

    /** El pincel que trae un .trazopincel; null si no es uno. Un [Problem] (no hay espacio) sigue de largo. */
    private fun brushIn(uri: Uri): BrushLib.Imported? =
        try { input(uri).use { m.brushLib.readBrushFile(it) } } catch (x: IOException) { null } catch (x: IllegalArgumentException) { null }

    // ---------- para la versión completa ----------

    /**
     * Prepara un archivo para la versión completa (en el hilo del disco): una copia en la tableta y su nombre. null si es algo de la
     * versión tablet: un .trazopincel o un video.
     */
    fun forFull(uri: Uri): Pair<File, String>? {
        val name = name(uri)
        val failed = "No se pudo abrir «$name»"
        val head = input(uri, failed).use { ImportFiles.head(it) }
        val kind = kind(uri, head, name)
        if (kind == FileKind.VIDEO || kind == FileKind.ZIP && brushIn(uri) != null) return null
        val f = input(uri, failed).use { ImportFiles.copyTo(it, File(ctx.cacheDir, "llevar")) } ?: throw Problem("No hay espacio en la tableta para abrir «$name»")
        return f to name
    }

    private companion object {
        const val NO_IMAGE = "No se pudo abrir esa imagen"
        const val NO_TIP = "No se pudo usar esa imagen como punta"
    }
}
