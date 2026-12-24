package io.github.arcangel221001wq.trazo

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * La versión completa de Trazo (la de fotos, 3D, texto, filtros y selecciones) dentro de la misma app: una WebView con la
 * página que viene en la app (sin conexión) y el puente «TrazoAndroid» que esa página usa para guardar en Imágenes o
 * Descargas, compartir, pasar a pantalla completa y volver a la versión tablet (con o sin el dibujo abierto).
 *
 * [host] es la actividad: muestra cada versión, elige archivos y abre en la versión tablet lo que llega de aquí.
 */
class FullStudio(private val ctx: Context, private val host: Host) {
    interface Host {
        /** Pantalla completa (la pide la página con su botón). */
        fun webImmersive(on: Boolean)
        /** Vuelve a la versión tablet; con [project] (un .trazo), lo abre allá. */
        fun showTablet(project: File?)
        /** El selector de archivos del sistema, para un `<input type=file>` de la página. */
        fun pickForWeb(mimes: Array<String>, multiple: Boolean, done: (Array<Uri>?) -> Unit)
        /** Abre un enlace fuera de la app (en el navegador). */
        fun openOutside(uri: Uri)
        fun say(msg: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val prefs = ctx.getSharedPreferences("trazo", Context.MODE_PRIVATE)
    /** Lo que se ve: la página, apartada de las barras del sistema (salvo en pantalla completa) y del teclado. */
    val root: FrameLayout = FrameLayout(ctx).apply {
        setBackgroundColor(BG)
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }
    var web: WebView? = null
        private set
    /** La página terminó de cargar: ya se le pueden pasar archivos. */
    private var ready = false
    private val pending = ArrayList<Pair<String, String>>()
    /** Pantalla completa pedida por la página. */
    var immersive = prefs.getBoolean("web.imm", false)
        private set
    private val transfers = ConcurrentHashMap<String, Transfer>()
    private val dir get() = File(ctx.cacheDir, "web").also { it.mkdirs() }

    private class Transfer(val file: File, val out: OutputStream, val name: String, val type: String, val mode: String)

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() {
        ready = false
        if ((ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) runCatching { WebView.setWebContentsDebuggingEnabled(true) }
        val w = WebView(ctx)
        w.setBackgroundColor(BG)
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = true
            textZoom = 100
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            setSupportMultipleWindows(false)
        }
        w.addJavascriptInterface(Bridge(), "TrazoAndroid")
        w.webViewClient = client
        w.webChromeClient = chrome
        root.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = w
        // si se estaba dibujando, se vuelve directo a ese dibujo
        w.loadUrl(START + if (prefs.getBoolean("web.enEditor", false)) "?reanudar=1" else "")
    }

    /** Se muestra: la página sigue donde estaba. */
    fun show() {
        root.visibility = View.VISIBLE
        web?.onResume()
        web?.requestFocus()
    }

    /** Se oculta (se pasó a la versión tablet): se guarda lo que falte y se pausa. */
    fun hide() {
        flush()
        web?.onPause()
        root.visibility = View.GONE
    }

    /** Guarda lo que falte (al salir de la app o pasar a la otra versión). */
    fun flush() { web?.evaluateJavascript("window.trazoFlush&&trazoFlush()", null) }

    fun pause() { if (root.visibility == View.VISIBLE) { flush(); web?.onPause() } }
    fun resume() { if (root.visibility == View.VISIBLE) web?.onResume() }

    /** Atrás: la página cierra lo que tenga abierto o vuelve a su inicio; si ya no hay adónde volver, [otherwise]. */
    fun back(otherwise: () -> Unit) {
        val w = web ?: return otherwise()
        w.evaluateJavascript("!!(window.trazoBack&&trazoBack())") { r -> if (r != "true") otherwise() }
    }

    /** Pasa un archivo a la página (un dibujo de la versión tablet, pinceles o una imagen): ella decide qué es. */
    fun receive(file: File, name: String) {
        val id = UUID.randomUUID().toString().take(12)
        val d = File(File(ctx.cacheDir, "llevar"), id).also { it.mkdirs() }
        val dst = File(d, safeName(name))
        if (!file.renameTo(dst)) { file.copyTo(dst, true); file.delete() }
        val url = BASE + "llevar/" + id + "/" + Uri.encode(dst.name)
        if (ready) deliver(url, name) else pending += url to name
    }

    private fun deliver(url: String, name: String) {
        web?.evaluateJavascript("window.trazoRecibir&&trazoRecibir(${JSONObject.quote(url)},${JSONObject.quote(name)})", null)
    }

    fun destroy() {
        flush()
        web?.let { root.removeView(it); it.destroy() }
        web = null
        for (t in transfers.values) { runCatching { t.out.close() }; t.file.delete() }
        transfers.clear()
    }

    // ---------- la página ----------

    private val client = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = serve(request.url)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (u.host == HOST) return false
            if (u.scheme == "http" || u.scheme == "https" || u.scheme == "mailto") host.openOutside(u)
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (view !== web) return
            ready = true
            val p = pending.toList(); pending.clear()
            for ((u, n) in p) deliver(u, n)
        }

        /** La página se cerró (por falta de memoria, casi siempre): se vuelve a abrir, con lo último que guardó. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            Log.w("Trazo", "la versión completa se cerró (crash=${detail?.didCrash()})")
            root.removeView(view)
            runCatching { view.destroy() }
            if (view === web) {
                web = null
                create()
                if (root.visibility == View.VISIBLE) host.say("El lienzo se reinició. Se recuperó lo último guardado.")
            }
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            val accept = params.acceptTypes.orEmpty().flatMap { it.split(',') }
            host.pickForWeb(mimesFor(accept), params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) { callback.onReceiveValue(it) }
            return true
        }
    }

    /** Lo que pide la página a su propia dirección: la página misma (de la app) y los archivos que se le pasan. */
    fun serve(u: Uri): WebResourceResponse? {
        if (u.scheme != "https" || u.host != HOST) return null
        val path = u.path.orEmpty()
        return try {
            when {
                path == "/" || path == "/web/" || path == "/web/index.html" || path == "/assets/index.html" ->
                    WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ctx.assets.open("web/index.html"))
                path.startsWith("/llevar/") -> {
                    val base = File(ctx.cacheDir, "llevar").canonicalFile
                    val f = File(base, path.removePrefix("/llevar/")).canonicalFile
                    if (!f.path.startsWith(base.path + File.separator) || !f.isFile) missing()
                    else WebResourceResponse("application/octet-stream", null, 200, "OK",
                        mapOf("Content-Length" to f.length().toString(), "Cache-Control" to "no-store"), FileInputStream(f))
                }
                else -> missing()
            }
        } catch (e: Exception) {
            Log.w("Trazo", "no se pudo servir $path", e)
            missing()
        }
    }

    private fun missing() = WebResourceResponse("text/plain", "utf-8", 404, "No encontrado", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    // ---------- el puente (lo llama la página, desde otro hilo) ----------

    inner class Bridge {
        @JavascriptInterface fun version(): String =
            runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

        @JavascriptInterface fun setImmersive(on: Boolean) {
            prefs.edit().putBoolean("web.imm", on).apply()
            main.post { immersive = on; if (root.visibility == View.VISIBLE) host.webImmersive(on) }
        }

        /** Si se está dibujando (para volver directo al dibujo si Android cierra la app). */
        @JavascriptInterface fun setEditor(on: Boolean) { prefs.edit().putBoolean("web.enEditor", on).apply() }

        /** La página ya leyó un archivo que se le pasó ([receive]): se borra de la tableta. */
        @JavascriptInterface fun soltar(url: String?) {
            val path = Uri.parse(url ?: return).takeIf { it.host == HOST }?.path ?: return
            if (!path.startsWith("/llevar/")) return
            val base = File(ctx.cacheDir, "llevar").canonicalFile
            val f = File(base, path.removePrefix("/llevar/")).canonicalFile
            if (f.path.startsWith(base.path + File.separator) && f.isFile) { f.delete(); f.parentFile?.takeIf { it != base }?.delete() }
        }

        /** Pasa a la otra versión, sin llevar nada. */
        @JavascriptInterface fun modo(m: String?) { if (m == "tablet") main.post { host.showTablet(null) } }

        /** Un archivo que la página entrega por partes: [mode] «save» (a Imágenes o Descargas), «share» o «tablet». */
        @JavascriptInterface fun begin(fn: String?, type: String?, mode: String?): String = try {
            cleanOld()
            val name = safeName(fn ?: "archivo")
            val f = File(File(dir, UUID.randomUUID().toString().take(12)).also { it.mkdirs() }, name)
            val id = UUID.randomUUID().toString()
            transfers[id] = Transfer(f, FileOutputStream(f).buffered(1 shl 16), name, type?.takeIf { '/' in it } ?: "application/octet-stream",
                mode?.takeIf { it == "share" || it == "tablet" } ?: "save")
            id
        } catch (e: Exception) { Log.w("Trazo", "begin", e); "" }

        @JavascriptInterface fun chunk(id: String?, b64: String?): Boolean {
            val t = transfers[id ?: return false] ?: return false
            return try { t.out.write(Base64.decode(b64 ?: "", Base64.DEFAULT)); true }
            catch (e: Exception) { Log.w("Trazo", "chunk", e); abort(id); false }
        }

        @JavascriptInterface fun end(id: String?): String {
            val t = transfers.remove(id ?: return "error") ?: return "error"
            return try {
                t.out.close()
                when (t.mode) {
                    "share" -> { main.post { share(t) }; "ok" }
                    "tablet" -> { main.post { host.showTablet(t.file) }; "ok" }
                    else -> save(t)
                }
            } catch (e: Exception) {
                Log.w("Trazo", "end", e); t.file.delete(); "error: no se pudo guardar el archivo"
            }
        }

        @JavascriptInterface fun abort(id: String?) {
            val t = transfers.remove(id ?: return) ?: return
            runCatching { t.out.close() }
            t.file.delete()
        }
    }

    /** A Imágenes › Trazo (las imágenes) o Descargas › Trazo (lo demás), como la app de antes. */
    private fun save(t: Transfer): String {
        val image = t.type.startsWith("image/")
        val coll = if (image) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val cr = ctx.contentResolver
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, t.name)
            put(MediaStore.MediaColumns.MIME_TYPE, t.type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (image) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS) + "/Trazo")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { cr.insert(coll, cv) }.getOrNull()
        if (uri == null) { t.file.delete(); return "error: no se pudo guardar el archivo" }
        return try {
            (cr.openOutputStream(uri) ?: throw IllegalStateException("sin salida")).use { o -> t.file.inputStream().use { it.copyTo(o, 1 shl 16) } }
            cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0); cr.update(uri, cv, null, null)
            (if (image) "Se guardó en Imágenes › Trazo: " else "Se guardó en Descargas › Trazo: ") + t.name
        } catch (e: Exception) {
            Log.w("Trazo", "guardar", e); runCatching { cr.delete(uri, null, null) }; "error: no se pudo guardar el archivo"
        } finally { t.file.delete() }
    }

    private fun share(t: Transfer) {
        try {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", t.file)
            val send = Intent(Intent.ACTION_SEND).setType(t.type).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(t.name, uri)
            ctx.startActivity(Intent.createChooser(send, "Compartir con…"))
        } catch (e: Exception) { Log.w("Trazo", "compartir", e); host.say("No hay apps para compartir") }
    }

    /** Lo que quedó de otras veces (archivos compartidos o pasados de una versión a la otra) se borra al día. */
    private fun cleanOld() {
        val old = System.currentTimeMillis() - 24L * 3600_000
        for (d in listOf(dir, File(ctx.cacheDir, "llevar"))) d.listFiles()?.forEach { if (it.lastModified() < old) it.deleteRecursively() }
    }

    // al final: create() usa client y chrome, que tienen que estar listos
    init { cleanOld(); create() }

    companion object {
        const val HOST = "appassets.androidplatform.net"
        const val BASE = "https://$HOST/"
        const val START = BASE + "web/index.html"
        /** El fondo de la página (el grafito de Trazo). */
        const val BG = 0xFF232428.toInt()

        /** Un nombre de archivo sin carpetas ni caracteres raros. */
        fun safeName(n: String): String =
            n.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), " ").trim().take(120).ifBlank { "archivo" }

        /**
         * Los tipos para el selector de archivos, según lo que acepta el `<input>` de la página. Si alguno no tiene tipo
         * conocido (.abr, .trazo), se pide cualquier archivo: si no, esos no se podrían elegir.
         */
        fun mimesFor(accept: List<String>): Array<String> {
            val out = LinkedHashSet<String>()
            for (raw in accept) {
                val t = raw.trim().lowercase()
                if (t.isEmpty()) continue
                val m = if (t.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(t.drop(1)) else t.takeIf { '/' in it }
                if (m == null || m == "application/octet-stream") return arrayOf("*/*")
                out += m
            }
            return if (out.isEmpty()) arrayOf("*/*") else out.toTypedArray()
        }
    }
}
