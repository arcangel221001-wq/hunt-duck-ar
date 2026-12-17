package io.github.arcangel221001wq.trazo

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/**
 * Lo que la página puede pedirle a Android, como window.TrazoAndroid.
 * WebView llama a estos métodos desde un hilo propio, y ninguno lanza excepciones
 * hacia la página: un fallo se devuelve como "" , false o un texto que empieza con "error".
 */
class TrazoBridge(private val app: MainActivity, private val salidas: Salidas) {

    @JavascriptInterface
    fun version(): String = BuildConfig.VERSION_NAME

    /** Empieza un archivo; modo "save" (guardar) o "share" (compartir). Devuelve su id o "". */
    @JavascriptInterface
    fun begin(nombre: String?, tipo: String?, modo: String?): String =
        runCatching { salidas.abrir(nombre.orEmpty(), modo.orEmpty()) }.getOrDefault("")

    @JavascriptInterface
    fun chunk(id: String?, base64: String?): Boolean =
        runCatching { salidas.escribir(id.orEmpty(), base64.orEmpty()) }.getOrDefault(false)

    /** Cierra el archivo y lo guarda o lo comparte. Devuelve el mensaje para mostrar. */
    @JavascriptInterface
    fun end(id: String?): String = runCatching {
        val listo = salidas.cerrar(id.orEmpty())
        when {
            listo == null -> app.getString(R.string.error_guardar)
            listo.modo == "share" -> compartir(listo.archivo)
            else -> guardar(listo.archivo)
        }
    }.getOrElse { app.getString(R.string.error_guardar) }

    @JavascriptInterface
    fun abort(id: String?) {
        runCatching { salidas.descartar(id.orEmpty()) }
    }

    @JavascriptInterface
    fun setImmersive(activo: Boolean) {
        app.runOnUiThread { app.inmersivo(activo) }
    }

    /** La página avisa si muestra el lienzo (true) o la pantalla de inicio (false). */
    @JavascriptInterface
    fun setEditor(activo: Boolean) {
        app.enEditor = activo
    }

    /** Copia el archivo a Imágenes/Trazo o Descargas/Trazo con MediaStore (sin pedir permisos). */
    private fun guardar(archivo: File): String {
        val nombre = archivo.name
        val imagen = Archivos.destino(nombre) == Destino.IMAGENES
        val coleccion = if (imagen) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val carpeta = if (imagen) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
        val datos = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nombre)
            put(MediaStore.MediaColumns.MIME_TYPE, Archivos.mime(nombre))
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$carpeta/Trazo")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = app.contentResolver
        var uri: Uri? = null
        try {
            val destino = resolver.insert(coleccion, datos) ?: throw IOException("MediaStore no creó el archivo")
            uri = destino
            val salida = resolver.openOutputStream(destino) ?: throw IOException("Sin acceso a $destino")
            salida.use { out -> archivo.inputStream().use { it.copyTo(out) } }
            resolver.update(destino, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            val final = nombreFinal(destino) ?: nombre
            return app.getString(if (imagen) R.string.guardado_imagen else R.string.guardado_archivo, final)
        } catch (e: Exception) {
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            return app.getString(R.string.error_guardar)
        } finally {
            archivo.parentFile?.deleteRecursively()
        }
    }

    /** Android puede renombrar el archivo si ya existe uno igual: se informa el nombre real. */
    private fun nombreFinal(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    /** Abre el menú de compartir de Android. El archivo queda en caché hasta la próxima limpieza. */
    private fun compartir(archivo: File): String {
        val uri = try {
            FileProvider.getUriForFile(app, app.packageName + ".archivos", archivo)
        } catch (e: IllegalArgumentException) {
            archivo.parentFile?.deleteRecursively()
            return app.getString(R.string.error_compartir)
        }
        val envio = Intent(Intent.ACTION_SEND).apply {
            type = Archivos.mime(archivo.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(archivo.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        app.runOnUiThread {
            try {
                app.startActivity(Intent.createChooser(envio, app.getString(R.string.compartir)))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(app, R.string.sin_app, Toast.LENGTH_SHORT).show()
            }
        }
        return "ok"
    }
}
