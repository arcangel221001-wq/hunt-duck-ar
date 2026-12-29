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
 * La versión completa de Trazo (la de fotos, 3D, texto, filtros y selecciones) dentro de la misma app: una WebView con la página que
 * viene en la app (sin conexión) y el puente «TrazoAndroid» que esa página usa para guardar en Imágenes o Descargas, compartir, pasar
 * a pantalla completa y volver a la versión tablet (con o sin el dibujo abierto).
 *
 * [host] es la actividad: muestra cada versión, elige archivos y abre en la versión tablet lo que llega de aquí.
 */
class FullStudio(private val ctx: Context, private val host: Host) {
    interface Host {
        /** Pantalla completa (la pide la página con su botón): es la misma en las dos versiones. */
        fun webImmersive(on: Boolean)
        /** El color con el que se venía dibujando en la página, al salir de ella: la versión tablet sigue con el mismo. */
        fun webColor(rgb: Int) {}
        /** Lo que se eligió para el botón del lápiz ([PenActions]), o null si nada: también es lo mismo en las dos. */
        val penButton: String? get() = null
        /** Se eligió otra cosa en la página. */
        fun webPenButton(id: String) {}
        /** Vuelve a la versión tablet; con [project] (un .trazo), lo abre allá. */
        fun showTablet(project: File?)
        /** ¿La versión tablet tiene el dibujo [id], con todo lo de la marca [mark]? (Se llama desde el hilo del puente. Ver [Pass].) */
        fun hasDrawing(id: String, mark: String): Boolean = false
        /** Vuelve a la versión tablet, al dibujo [id], que ya tiene. */
        fun showDrawing(id: String) {}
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
            // en pantalla completa, lo que el sistema abre encima (la cortina de avisos, un menú suyo) hace volver las barras: la página no se mueve
            if (!immersive || v.hasWindowFocus()) {
                val b = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            }
            WindowInsetsCompat.CONSUMED
        }
    }
    /** La página. null si se cerró sola mientras no se veía: se vuelve a abrir al mostrarla. */
    var web: WebView? = null
        private set
    /** La página terminó de cargar: ya se le pueden pasar archivos. */
    private var ready = false
    private val pending = ArrayList<Pair<String, String>>()
    /** La app está en segundo plano. */
    private var paused = false
    private val visible get() = root.visibility == View.VISIBLE
    /** Si está en pantalla completa (la recuerda la actividad, que también lo cambia desde la versión tablet). */
    var immersive = false

    // ---------- la página: abrir, mostrar y cerrar ----------

    /**
     * Cuántas veces seguidas se abrió la página sin que llegara a durar un rato: si se cierra apenas vuelve al dibujo (porque no
     * entra en la memoria), no hay que volver a abrirlo sin parar. Se recuerda, porque puede cerrarse la app entera.
     */
    private var tries: Int
        get() = prefs.getInt("web.intentos", 0)
        set(v) { if (v != tries) prefs.edit().putInt("web.intentos", v).apply() }
    private val lasted = Runnable { tries = 0 }
    /** La página anda bien (o se dejó de usar sin problemas). */
    private fun allGood() { main.removeCallbacks(lasted); tries = 0 }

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
        // si se estaba dibujando, se vuelve directo a ese dibujo (salvo que las últimas veces la página se haya cerrado al abrirlo)
        val n = tries
        val back = prefs.getBoolean("web.enEditor", false)
        tries = n + 1
        main.removeCallbacks(lasted); main.postDelayed(lasted, 20_000)
        w.loadUrl(START + if (back && n < 2) "?reanudar=1" else "")
        if (back && n >= 2) host.say("No se pudo volver a abrir el dibujo: quizás no alcanza la memoria. Sigue guardado en el inicio.")
    }

    /** Se muestra: la página sigue donde estaba. */
    fun show() {
        root.visibility = View.VISIBLE
        paused = false
        if (web == null) create()
        web?.onResume()
        web?.requestFocus()
    }

    /** El color que falta decirle a la página. */
    private var color: Int? = null

    /**
     * Lo que es igual en las dos versiones, al mostrar esta: la pantalla completa, lo que hace el botón del lápiz y, si se viene de la otra, el
     * color [rgb] con el que se dibujaba. Al abrir la app, o si la página se cierra y se vuelve a abrir, ella recuerda el suyo.
     */
    fun enter(rgb: Int?) { color = rgb; if (ready) greet() }

    private fun greet() {
        val hex = color?.let { "#%06x".format(it and 0xFFFFFF) }.orEmpty()
        color = null
        web?.evaluateJavascript("window.trazoEntrar&&trazoEntrar('$hex',$immersive,'${host.penButton.orEmpty()}')", null)
    }

    /**
     * El botón del lápiz se apretó o se soltó sin tocar la pantalla, y si con eso se completó un clic (ver [PenButton.air]): el navegador no se
     * lo cuenta a la página, que sabrá si le sirve. ([x], [y]): dónde está la punta, en la ventana.
     */
    fun penButton(on: Boolean, click: Boolean, x: Float, y: Float) {
        val w = web ?: return
        if (!ready) return
        val at = IntArray(2).also(w::getLocationInWindow)
        w.evaluateJavascript("window.trazoLapiz&&trazoLapiz($on,$click,${x - at[0]},${y - at[1]})", null)
    }

    /** Se oculta (se pasó a la versión tablet): se guarda lo que falte y se pausa. */
    fun hide() {
        flush()
        allGood()
        web?.onPause()
        root.visibility = View.GONE
    }

    /** Guarda lo que falte (al salir de la app o pasar a la otra versión). */
    fun flush() { web?.evaluateJavascript("window.trazoFlush&&trazoFlush()", null) }

    fun pause() {
        paused = true
        if (!visible) return
        flush()
        allGood()
        web?.onPause()
    }

    fun resume() {
        paused = false
        if (!visible) return
        if (web == null) create()
        web?.onResume()
    }

    /** Atrás: la página cierra lo que tenga abierto o vuelve a su inicio; si ya no hay adónde volver, [otherwise]. */
    fun back(otherwise: () -> Unit) {
        val w = web ?: return otherwise()
        w.evaluateJavascript("!!(window.trazoBack&&trazoBack())") { r -> if (r != "true") otherwise() }
    }

    fun destroy() {
        allGood()
        web?.let { root.removeView(it); it.destroy() }
        web = null
        dropTransfers()
    }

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
            greet()
            val p = pending.toList(); pending.clear()
            for ((u, n) in p) deliver(u, n)
        }

        /** La página se cerró sola (casi siempre, por falta de memoria): se vuelve a abrir, con lo último que guardó. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            Log.w("Trazo", "la versión completa se cerró (crash=${detail?.didCrash()})")
            root.removeView(view)
            runCatching { view.destroy() }
            if (view === web) gone()
            return true
        }
    }

    private fun gone() {
        web = null
        ready = false
        main.removeCallbacks(lasted)
        dropTransfers()
        when {
            // no se está usando: se abre al volver
            paused || !visible -> tries = 0
            tries < 3 -> {
                val drawing = tries < 2
                create()
                if (drawing) host.say("El lienzo se reinició. Se recuperó lo último guardado.")
            }
            // ni siquiera el inicio dura abierto
            else -> {
                tries = 0
                host.showTablet(null)
                host.say("La versión completa se cierra sola: puede faltar memoria. Cierra otras apps y vuelve a intentarlo.")
            }
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            val accept = params.acceptTypes.orEmpty().flatMap { it.split(',') }
            host.pickForWeb(mimesFor(accept), params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) { callback.onReceiveValue(it) }
            return true
        }
    }

    // ---------- pasarle archivos ----------

    /**
     * ¿La página tiene abierto el dibujo [p], con todo lo de su última marca? Si es así, lo deja a la vista y no hace falta pasarlo.
     * [then] llega siempre.
     */
    internal fun follow(p: Pass, then: (Boolean) -> Unit) {
        val w = web
        if (w == null || !ready) return then(false)
        var told = false
        fun tell(yes: Boolean) { if (!told) { told = true; then(yes) } }
        w.evaluateJavascript("!!(window.trazoSeguir&&trazoSeguir(${JSONObject.quote(p.id)},${JSONObject.quote(p.last)}))") { r -> tell(r == "true") }
        // una página que se está cerrando no contesta: se le pasa el dibujo, como si no lo tuviera
        main.postDelayed({ tell(false) }, 1500)
    }

    /** Donde quedan los archivos que se le pasan, cada uno en su carpeta, hasta que los lee. */
    private val inbox get() = File(ctx.cacheDir, "llevar")

    /** Pasa un archivo a la página (un dibujo de la versión tablet, pinceles o una imagen): ella decide qué es. */
    fun receive(file: File, name: String) {
        val id = shortId()
        val dst = File(File(inbox, id).also { it.mkdirs() }, safeName(name))
        try {
            if (!file.renameTo(dst)) { file.copyTo(dst, true); file.delete() }
        } catch (e: Exception) {
            Log.w("Trazo", "pasar a la versión completa", e)
            file.delete(); dst.parentFile?.deleteRecursively()
            host.say("No se pudo abrir «$name»")
            return
        }
        val url = BASE + "llevar/" + id + "/" + Uri.encode(dst.name)
        if (ready) deliver(url, name) else pending += url to name
    }

    private fun deliver(url: String, name: String) {
        web?.evaluateJavascript("window.trazoRecibir&&trazoRecibir(${JSONObject.quote(url)},${JSONObject.quote(name)})", null)
    }

    /** El archivo de [inbox] que dice la dirección [u], si existe (nunca uno de otra carpeta). */
    private fun inboxFile(u: Uri): File? {
        val path = u.path.orEmpty()
        if (u.host != HOST || !path.startsWith("/llevar/")) return null
        val base = inbox.canonicalFile
        val f = File(base, path.removePrefix("/llevar/")).canonicalFile
        return f.takeIf { it.path.startsWith(base.path + File.separator) && it.isFile }
    }

    /** Lo que pide la página a su propia dirección: la página misma y sus letras (de la app) y los archivos que se le pasan. */
    fun serve(u: Uri): WebResourceResponse? {
        if (u.scheme != "https" || u.host != HOST) return null
        val path = u.path.orEmpty()
        return try {
            when {
                path in PAGE -> WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ctx.assets.open("web/index.html"))
                FONT.matches(path) -> {
                    val css = path.endsWith(".css")
                    WebResourceResponse(if (css) "text/css" else "font/woff2", if (css) "utf-8" else null, 200, "OK",
                        mapOf("Cache-Control" to "max-age=86400"), ctx.assets.open(path.drop(1)))
                }
                else -> inboxFile(u)?.let { f ->
                    WebResourceResponse("application/octet-stream", null, 200, "OK",
                        mapOf("Content-Length" to f.length().toString(), "Cache-Control" to "no-store"), FileInputStream(f))
                } ?: missing()
            }
        } catch (e: Exception) {
            Log.w("Trazo", "no se pudo servir ${u.path}", e)
            missing()
        }
    }

    private fun missing() = WebResourceResponse("text/plain", "utf-8", 404, "No encontrado", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    // ---------- el puente (lo llama la página, desde otro hilo) ----------

    private class Transfer(val file: File, val out: OutputStream, val name: String, val type: String, val mode: String)
    private val transfers = ConcurrentHashMap<String, Transfer>()
    private val outbox get() = File(ctx.cacheDir, "web")

    private fun drop(t: Transfer) { runCatching { t.out.close() }; t.file.delete(); t.file.parentFile?.delete() }
    private fun dropTransfers() { for (k in transfers.keys.toList()) transfers.remove(k)?.let(::drop) }

    /** No cambies los nombres de estos métodos: la página los llama así (y R8 los conserva, ver proguard-rules.pro). */
    inner class Bridge {
        @JavascriptInterface fun version(): String =
            runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

        @JavascriptInterface fun setImmersive(on: Boolean) { main.post { immersive = on; if (visible) host.webImmersive(on) } }

        /** El color con el que se está dibujando («#rrggbb»), al pasar a la otra versión. */
        @JavascriptInterface fun color(hex: String?) {
            val rgb = hex?.takeIf(HEX::matches)?.drop(1)?.toInt(16) ?: return
            main.post { host.webColor(rgb) }
        }

        /** Lo que se eligió para el botón del lápiz (la clave de una de las [PenActions]). */
        @JavascriptInterface fun boton(id: String?) { if (id != null && PenActions.known(id)) main.post { host.webPenButton(id) } }

        /** Si se está dibujando (para volver directo al dibujo si Android cierra la app). */
        @JavascriptInterface fun setEditor(on: Boolean) { prefs.edit().putBoolean("web.enEditor", on).apply() }

        /** La página ya leyó un archivo que se le pasó ([receive]): se borra de la tableta. */
        @JavascriptInterface fun soltar(url: String?) {
            val f = inboxFile(Uri.parse(url ?: return)) ?: return
            f.delete()
            // su carpeta (no se borra si no está vacía)
            if (f.parentFile != inbox.canonicalFile) f.parentFile?.delete()
        }

        /** Pasa a la otra versión, sin llevar nada. */
        @JavascriptInterface fun modo(m: String?) { if (m == "tablet") main.post { host.showTablet(null) } }

        /** Vuelve al dibujo [id] en la versión tablet, si allá está con la marca [mark] (sin cambios, no hace falta pasarlo otra vez). */
        @JavascriptInterface fun volver(id: String?, mark: String?): Boolean {
            if (id == null || mark == null || !host.hasDrawing(id, mark)) return false
            main.post { host.showDrawing(id) }
            return true
        }

        /** Un archivo que la página entrega por partes: [mode] «save» (a Imágenes o Descargas), «share» o «tablet». */
        @JavascriptInterface fun begin(fn: String?, type: String?, mode: String?): String = try {
            cleanOld()
            val name = safeName(fn ?: "archivo")
            val f = File(File(outbox, shortId()).also { it.mkdirs() }, name)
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

        /** «ok», o cómo quedó guardado, o «error…». */
        @JavascriptInterface fun end(id: String?): String {
            val t = transfers.remove(id ?: return "error") ?: return "error"
            return try {
                t.out.close()
                when (t.mode) {
                    "share" -> { main.post { share(t) }; "ok" }
                    "tablet" -> { main.post { host.showTablet(t.file) }; "ok" }
                    else -> try { save(t) } finally { drop(t) }
                }
            } catch (e: Exception) { Log.w("Trazo", "end", e); drop(t); "error: no se pudo guardar el archivo" }
        }

        @JavascriptInterface fun abort(id: String?) { transfers.remove(id ?: return)?.let(::drop) }
    }

    /** A Imágenes › Trazo (las imágenes) o Descargas › Trazo (lo demás). */
    private fun save(t: Transfer): String {
        val image = t.type.startsWith("image/")
        val coll = if (image) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val cr = ctx.contentResolver
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, t.name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (image) t.type else plainType(t.name, t.type))
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (image) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS) + "/Trazo")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = cr.insert(coll, cv) ?: throw IllegalStateException("MediaStore")
        try {
            (cr.openOutputStream(uri) ?: throw IllegalStateException("MediaStore")).use { o -> t.file.inputStream().use { it.copyTo(o, 1 shl 16) } }
            cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0); cr.update(uri, cv, null, null)
        } catch (e: Exception) { runCatching { cr.delete(uri, null, null) }; throw e }
        // si ya había uno con ese nombre, Android le agrega un número
        val name = runCatching {
            cr.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: t.name
        return (if (image) "Se guardó en Imágenes › Trazo: " else "Se guardó en Descargas › Trazo: ") + name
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
        for (d in listOf(outbox, inbox)) d.listFiles()?.forEach { if (it.lastModified() < old) it.deleteRecursively() }
    }

    private fun shortId() = UUID.randomUUID().toString().take(12)

    // al final: create() usa todo lo de arriba, que tiene que estar listo
    init { cleanOld(); create() }

    companion object {
        const val HOST = "appassets.androidplatform.net"
        const val BASE = "https://$HOST/"
        const val START = BASE + "web/index.html"
        private val PAGE = setOf("/", "/web/", "/web/index.html", "/assets/index.html")
        private val HEX = Regex("#[0-9a-fA-F]{6}")
        private val FONT = Regex("/web/fonts/[a-z0-9-]+\\.(css|woff2)")
        /** El fondo de la página (el grafito de Trazo). */
        const val BG = 0xFF232428.toInt()

        /** La WebView más vieja con la que la página funciona: a las anteriores les faltan cosas que usa toda la interfaz. */
        const val OLDEST = 88
        /** A qué versión de Chrome equivale la WebView del sistema (null si no lo dice). Lanza una excepción si no hay WebView. */
        fun chrome(ctx: Context): Int? = Regex("Chrome/(\\d+)").find(WebSettings.getDefaultUserAgent(ctx))?.groupValues?.get(1)?.toIntOrNull()

        /** Un nombre de archivo sin carpetas ni caracteres raros, que entre en el disco sin perder la extensión. */
        fun safeName(n: String): String {
            var s = n.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), " ").trim()
            if (s.isEmpty() || s.all { it == '.' }) return "archivo"
            if (s.length > 120) s = s.take(100) + s.takeLast(20)
            // el disco cuenta bytes (hasta 255), no letras
            while (s.toByteArray().size > 200) s = s.removeRange(s.length / 2, s.length / 2 + 1)
            return s
        }

        /**
         * Los tipos para el selector de archivos, según lo que acepta el `<input>` de la página. Si alguno no tiene tipo conocido
         * (.abr, .trazo), se pide cualquier archivo: si no, esos no se podrían elegir.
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

/**
 * El tipo con el que se guarda [name]: el que este Android conoce para su terminación, siempre que sea [type] (si se da), o uno general.
 * Con otro, Android le agrega al nombre la terminación que cree que falta («dibujo.trazo.json») o, si se repite, pone el número después
 * de la que tiene («dibujo.psd (1)»).
 */
fun plainType(name: String, type: String? = null): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())?.takeIf { type == null || it == type }
        ?: "application/octet-stream"
