package io.github.arcangel221001wq.trazo

import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.arcangel221001wq.trazo.ui.Actions
import io.github.arcangel221001wq.trazo.ui.App
import io.github.arcangel221001wq.trazo.ui.StageBox
import io.github.arcangel221001wq.trazo.ui.Th
import io.github.arcangel221001wq.trazo.ui.warmWheel
import java.io.File
import java.io.OutputStream
import java.util.concurrent.Future

/**
 * La única pantalla, con las dos versiones de Trazo: la versión tablet (la nativa, en Compose, con su estado y el hilo de dibujo en
 * [AppModel], que sobrevive si Android recrea la actividad) y la versión completa ([FullStudio], la de la web, en una WebView
 * encima). Se pasa de una a otra sin salir de la app, y la última que se usó es la que abre al volver.
 *
 * Aquí están además las cosas del sistema: elegir archivos (lo que se elige lo abre [Opener]), guardar, compartir, la pantalla
 * completa y la frecuencia de la pantalla.
 */
class MainActivity : ComponentActivity(), Actions, FullStudio.Host {
    private lateinit var m: AppModel
    private lateinit var opener: Opener

    // ---------- los selectores del sistema ----------
    // (mientras se elige, Android puede cerrar la app: para qué se estaba eligiendo se guarda en onSaveInstanceState)

    /** La imagen que se elige va en una capa nueva (si no, como dibujo nuevo). */
    private var asLayer = false
    /** El video que se elige va en el dibujo abierto (si no, en uno nuevo). */
    private var videoInto = false
    /** El pincel para el que se elige la punta. */
    private var tipFor = ""
    /** Dónde deja la foto la cámara. */
    private var photo: Uri? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { opener.image(it, asLayer) } }
    private val pickVideo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { opener.video(it, videoInto) } }
    private val pickProject = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { opener.any(it, From.GALLERY) } }
    private val pickBrushes = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { opener.any(it, From.BRUSHES) } }
    private val pickTip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { opener.tip(it, tipFor, false) } }
    private val takePic = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photo?.let { opener.image(it, true, "Foto") } }
    private val createProject = registerForActivityResult(ActivityResultContracts.CreateDocument(plainType(".trazo"))) { u -> u?.let(::writeProject) }
    private val createPsd = registerForActivityResult(ActivityResultContracts.CreateDocument(plainType(".psd"))) { u -> u?.let(::writePsd) }

    /** Lo que eligió la página de la versión completa. */
    private var webPick: ((Array<Uri>?) -> Unit)? = null
    private fun picked(l: List<Uri>) { val f = webPick; webPick = null; f?.invoke(l.takeIf { it.isNotEmpty() }?.toTypedArray()) }
    private val pickWebOne = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> picked(listOfNotNull(u)) }
    private val pickWebMany = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> picked(l) }

    // ---------- la actividad ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val alive = Holder.model
        m = alive ?: AppModel(applicationContext, before = Holder.closing).also { Holder.model = it; Holder.closing = null }
        opener = Opener(applicationContext, m)
        m.dp = resources.displayMetrics.density
        Th.light = m.studio.lightUi
        savedInstanceState?.let {
            asLayer = it.getBoolean("asLayer")
            videoInto = it.getBoolean("videoInto")
            tipFor = it.getString("tipFor").orEmpty()
            photo = it.getString("photo")?.let(Uri::parse)
        }
        warmWheel()
        applyFullscreen(m.fullscreen)
        applyHwAccel(m.hwAccel)
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(displays, Handler(mainLooper))
        setContent {
            // atrás: cierra lo que esté abierto (la rueda, un panel, la forma, la herramienta en uso) o, si no hay nada, vuelve a la galería
            BackHandler(enabled = !fullShown && (m.screen == Screen.CANVAS || m.wheelAt != null || m.busyStop != null)) {
                when {
                    m.busyStop != null -> m.busyStop?.invoke()
                    // el dibujo está pasando a la otra versión
                    passing -> {}
                    m.wheelAt != null -> m.wheelAt = null
                    m.studio.pop != null -> m.studio.pop = null
                    m.film.playing != null -> m.film.pause()
                    m.shapes.geo != null -> m.shapes.commit()
                    m.tool in Tools.live -> m.selectTool("paint")
                    else -> m.goHome()
                }
            }
            App(m, this)
            // la hora y la batería se leen también sobre la interfaz clara (la versión completa es siempre oscura)
            val light = Th.light && !fullShown
            LaunchedEffect(light) {
                WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
            }
        }
        nativeView = content.getChildAt(0)
        onBackPressedDispatcher.addCallback(this, webBack)
        // se abre en la versión que se usó la última vez
        if (m.pref("modo", "tablet") == "completa") showFull(null, null)
        // (al volver desde «recientes» Android repite el pedido con que se abrió la app: ese archivo ya se importó)
        if (savedInstanceState == null) { if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) handleIntent(intent) }
        // Android cerró la app mientras estaba en segundo plano: se vuelve al dibujo
        else if (alive == null && !isFull) savedInstanceState.getString("dibujo")?.let(m.docs::restore)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("asLayer", asLayer)
        outState.putBoolean("videoInto", videoInto)
        outState.putString("tipFor", tipFor)
        outState.putString("photo", photo?.toString())
        outState.putString("dibujo", m.doc?.id?.takeIf { m.screen == Screen.CANVAS })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        m.dp = resources.displayMetrics.density
    }

    override fun onPause() { super.onPause(); studio?.pause() }
    override fun onResume() { super.onResume(); studio?.resume() }
    override fun onStop() { super.onStop(); m.onStop() }

    override fun onDestroy() {
        super.onDestroy()
        closeStudio()
        getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displays)
        if (isFinishing) { Holder.closing = m.close(); Holder.model = null }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        // las barras del sistema vuelven solas al abrir el teclado o un diálogo
        if (m.fullscreen) applyFullscreen(true)
        studio?.let { ViewCompat.requestApplyInsets(it.root) }
        applyHwAccel(m.hwAccel)
    }

    // ---------- el lápiz y su botón (ver [PenButton]) ----------

    override fun dispatchTouchEvent(e: MotionEvent): Boolean = m.penKey.touch(e, web = isFull) { super.dispatchTouchEvent(it) }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean =
        if (PenButton.touches(e)) dispatchTouchEvent(e) else m.penKey.air(e, web = isFull, ::penAir) { super.dispatchGenericMotionEvent(it) }

    /** El botón cambió sin tocar la pantalla, con la punta en ([x], [y]) de la ventana (ver [PenButton.air]). */
    private fun penAir(on: Boolean, click: Boolean, x: Float, y: Float) {
        if (isFull) studio?.penButton(on, click, x, y)
        else if (click) m.penAir(x - StageBox.x, y - StageBox.y)
    }

    /** Con poca memoria, la versión completa que no se está usando se cierra (al volver se abre otra vez). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // al esconder la app, o si falta memoria mientras se usa (hasta Android 13 avisa antes)
        @Suppress("DEPRECATION") if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) m.film.trim()
        if (!isFull && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) closeStudio()
    }

    /** Lo que otra app comparte con Trazo o abre con ella: en la versión que se esté usando. */
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val uri = runCatching {
            when (i.action) {
                Intent.ACTION_VIEW -> i.data
                Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
                else -> null
            }
        }.getOrNull() ?: return
        when {
            isFull -> toFull(uri)
            i.action == Intent.ACTION_SEND && i.type?.startsWith("image/") == true -> opener.image(uri, false)
            i.action == Intent.ACTION_SEND && i.type?.startsWith("video/") == true -> opener.video(uri, false)
            else -> opener.any(uri, From.OUTSIDE)
        }
    }

    /** Un archivo de otra app para la versión completa: lo abre la página (salvo los .trazopincel y los videos, que son de la versión tablet). */
    private fun toFull(uri: Uri) = m.onDisk({ opener.forFull(uri) }) { r ->
        r.onSuccess { f ->
            if (f != null && isFull) studio?.receive(f.first, f.second)
            else { f?.first?.delete(); if (isFull) showTablet(null); opener.any(uri, From.OUTSIDE) }
        }.onFailure { say(explain(it, "No se pudo abrir el archivo")) }
    }

    // ---------- versión tablet y versión completa ----------

    private val content get() = findViewById<ViewGroup>(android.R.id.content)
    /** La versión tablet: la vista de Compose. */
    private var nativeView: View? = null
    /** La versión completa (se crea la primera vez que se abre). */
    internal var studio: FullStudio? = null
        private set
    internal val isFull get() = studio?.root?.visibility == View.VISIBLE
    /** Lo mismo que [isFull], para la interfaz. */
    override var fullShown by mutableStateOf(false)
        private set

    /** Atrás en la versión completa: lo decide la página; en su inicio, la app pasa a segundo plano. */
    private val webBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { val st = studio; if (st == null) moveTaskToBack(true) else st.back { moveTaskToBack(true) } }
    }

    /** Muestra la versión completa; [carry] es un archivo (y su nombre) que se le pasa al abrirse, y [color], el que se estaba usando. */
    private fun showFull(carry: Pair<File, String>?, color: Int? = m.color) {
        // (Android recreó la actividad mientras se guardaba el dibujo, que queda en la galería)
        if (isDestroyed) { carry?.first?.delete(); return }
        val st = studio ?: openStudio()
        if (st == null) {
            carry?.first?.delete()
            m.setPref("modo", "tablet")
            return
        }
        nativeView?.visibility = View.GONE
        st.show()
        fullShown = true
        webBack.isEnabled = true
        m.setPref("modo", "completa")
        applyFullscreen(m.fullscreen)
        st.enter(color)
        ViewCompat.requestApplyInsets(st.root)
        if (carry != null) st.receive(carry.first, carry.second)
    }

    /** Crea la versión completa. null (y un aviso) si no se puede: se sigue en la versión tablet. */
    private fun openStudio(): FullStudio? {
        if (!canOpenFull()) return null
        return try {
            FullStudio(this, this).also {
                content.addView(it.root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                studio = it
            }
        } catch (e: Exception) { noWebView(e); null }
    }

    /** ¿Se puede abrir la versión completa? false (y un aviso) si la WebView del sistema no está o es muy vieja. */
    private fun canOpenFull(): Boolean {
        // Throwable: una WebView a medio instalar falla al cargar su biblioteca, y eso no es una Exception
        val v = try { FullStudio.chrome(this) } catch (e: Throwable) { noWebView(e); return false }
        if (v == null || v >= FullStudio.OLDEST) return true
        fullFailed("La versión completa necesita «Android System WebView» ${FullStudio.OLDEST} o más nuevo, y esta tableta tiene el $v. Actualízalo")
        return false
    }

    /** No hay WebView en el sistema, o se está actualizando. */
    private fun noWebView(e: Throwable) {
        Log.e("Trazo", "versión completa", e)
        fullFailed("La versión completa usa «Android System WebView». Actualízalo (o actívalo)")
    }

    private fun fullFailed(why: String) =
        m.tell("No se pudo abrir la versión completa", "$why en Play Store y vuelve a intentarlo. Mientras, sigues en la versión tablet.")

    private fun closeStudio() {
        val st = studio ?: return
        studio = null
        st.destroy()
        (st.root.parent as? ViewGroup)?.removeView(st.root)
    }

    /** Vuelve a la versión tablet; con [project] (un .trazo que llega de la versión completa), sigue con ese dibujo. */
    override fun showTablet(project: File?) {
        studio?.hide()
        fullShown = false
        webBack.isEnabled = false
        nativeView?.visibility = View.VISIBLE
        m.setPref("modo", "tablet")
        applyFullscreen(m.fullscreen)
        nativeView?.requestFocus()
        if (project != null) m.docs.arrive(project)
    }

    // si se vuelve sin haber cambiado nada, el dibujo ya está de este lado
    override fun hasDrawing(id: String, mark: String) = m.store.has(id, mark)
    override fun showDrawing(id: String) { showTablet(null); m.openDrawing(id) }

    /** El dibujo abierto está pasando a la versión completa. */
    private var passing = false

    /** Pasa a la versión completa; con [carry], el dibujo abierto pasa con ella. */
    override fun openFull(carry: Boolean) {
        if (passing || m.docs.leaving) return
        // si no se va a poder, mejor saberlo antes de cerrar el dibujo
        if (studio == null && !canOpenFull()) return
        val d = m.doc
        when {
            m.screen != Screen.CANVAS -> showFull(null)
            carry && d != null -> passToFull(Store.safeName(d.name) + ".trazo")
            else -> m.goHome { showFull(null) }
        }
    }

    /**
     * El dibujo abierto sigue en la versión completa: es el mismo en las dos (ver [Pass]). Si no cambió desde la última vez que pasó
     * y la página lo tiene abierto, basta con mostrarla; si no, va como .trazo, que ella abre como [name].
     */
    private fun passToFull(name: String) {
        m.finish()
        passing = true
        m.busy = "Pasando el dibujo a la versión completa…"
        fun failed(t: Throwable) { passing = false; m.busy = null; m.say(explain(t, "No se pudo pasar el dibujo a la versión completa")) }
        fun go(file: File?) { passing = false; m.goHome { m.busy = null; showFull(file?.let { it to name }) } }
        fun send(d: Store.Ready) {
            val f = File(File(cacheDir, "llevar"), "dibujo-${System.nanoTime()}.trazo")
            m.onDisk({ f.parentFile?.mkdirs(); try { m.store.writeTrazo(f, d) } catch (t: Throwable) { f.delete(); throw t } }) { r -> r.fold({ go(f) }, ::failed) }
        }
        val gentle = m.hwAccel
        m.onDisk({ m.store.mark(gentle) }) { r ->
            r.fold({ d ->
                val st = studio
                if (st == null || !d.same || d.pass == null) send(d) else st.follow(d.pass) { open -> if (open) go(null) else send(d) }
            }, ::failed)
        }
    }

    // la pantalla completa, el color y el botón del lápiz son los mismos en las dos versiones
    override fun webImmersive(on: Boolean) { m.fullscreen = on; applyFullscreen(on) }
    override fun webColor(rgb: Int) = m.setColor(rgb)
    override val penButton get() = m.penButtonChosen
    override fun webPenButton(id: String) = m.choosePenButton(id)

    override fun pickForWeb(mimes: Array<String>, multiple: Boolean, done: (Array<Uri>?) -> Unit) {
        picked(emptyList())
        webPick = done
        launch(failed = { picked(emptyList()) }) { if (multiple) pickWebMany.launch(mimes) else pickWebOne.launch(mimes) }
    }

    override fun openOutside(uri: Uri) = launch("No hay una app para abrir ese enlace") { startActivity(Intent(Intent.ACTION_VIEW, uri)) }

    /** Un aviso corto: en la versión completa, encima de la página (los de la versión tablet quedan detrás). */
    override fun say(msg: String) { if (isFull) Toast.makeText(this, msg, Toast.LENGTH_LONG).show() else m.say(msg) }

    // ---------- la pantalla ----------

    override fun applyFullscreen(on: Boolean) {
        studio?.immersive = on
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else c.show(WindowInsetsCompat.Type.systemBars())
        // Android 10, con el tamaño «estable», sigue apartando el lugar de las barras aunque estén ocultas
        if (Build.VERSION.SDK_INT < 30) @Suppress("DEPRECATION") window.decorView.run {
            val stable = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            systemUiVisibility = if (on) systemUiVisibility and stable.inv() else systemUiVisibility or stable
        }
    }

    private fun shownDisplay(): Display? =
        (if (Build.VERSION.SDK_INT >= 30) runCatching { display }.getOrNull() else null) ?: @Suppress("DEPRECATION") windowManager.defaultDisplay

    /** Android baja y sube sola la frecuencia de la pantalla. */
    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) { shownDisplay()?.let { if (it.displayId == id) m.refreshHz = it.refreshRate } }
    }

    /**
     * Con el modo de aceleración encendido, la ventana pide el modo de la pantalla con más cuadros por segundo (p. ej., 120 Hz) y la
     * superficie del lienzo vota por esa frecuencia; apagado, decide el sistema.
     */
    override fun applyHwAccel(on: Boolean) {
        val d = shownDisplay() ?: return
        val cur = d.mode
        val now = Refresh.Mode(cur.modeId, cur.physicalWidth, cur.physicalHeight, cur.refreshRate)
        val best = Refresh.best(now, d.supportedModes.map { Refresh.Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) })
        m.maxHz = maxOf(best.hz, cur.refreshRate)
        m.refreshHz = d.refreshRate
        val want = if (on) best.id else 0
        val lp = window.attributes
        if (lp.preferredDisplayModeId != want) { lp.preferredDisplayModeId = want; window.attributes = lp }
        m.rt.setFrameRate(if (on) best.hz else 0f)
        // el tiempo que tiene cada cuadro: el de la frecuencia pedida (mientras se dibuja, la pantalla va a esa)
        m.rt.setRefresh(if (on) best.hz else d.refreshRate)
    }

    // ---------- elegir ----------

    private fun launch(none: String = "No hay un selector de archivos disponible", failed: () -> Unit = {}, f: () -> Unit) {
        try { f() } catch (e: Exception) { Log.w("Trazo", none, e); failed(); say(none) }
    }

    override fun openImage(asLayer: Boolean) {
        this.asLayer = asLayer
        launch { pickImage.launch(arrayOf("image/*")) }
    }

    override fun openVideo(into: Boolean) {
        videoInto = into
        launch { pickVideo.launch(arrayOf("video/*")) }
    }

    override fun openProject() = launch { pickProject.launch(arrayOf("*/*")) }
    override fun importBrush() = launch { pickBrushes.launch(arrayOf("*/*")) }

    /** Foto con la cámara: en una capa nueva del dibujo abierto (lista para mover y escalar) o, desde la galería, como dibujo nuevo. */
    override fun takePhoto() = launch("No hay una app de cámara") {
        val dir = File(cacheDir, "camera").also { it.mkdirs(); it.listFiles()?.forEach { f -> f.delete() } }
        val uri = uriOf(File(dir, "foto-${System.currentTimeMillis()}.jpg"))
        photo = uri
        takePic.launch(uri)
    }

    override fun importTip(brushId: String, invert: Boolean) {
        val last = m.tipUri
        if (invert && last != null) { opener.tip(last, brushId, !m.tipInverted); return }
        tipFor = brushId
        launch { pickTip.launch(arrayOf("image/*")) }
    }

    // ---------- guardar y compartir ----------

    override fun saveProject() { m.doc?.let { d -> launch { createProject.launch(Store.safeName(d.name) + ".trazo") } } }
    override fun exportPsd() { m.doc?.let { d -> launch { createPsd.launch(Store.safeName(d.name) + ".psd") } } }

    private fun writeProject(uri: Uri) = write(uri, "Guardando el proyecto…", "Proyecto guardado", "No se pudo guardar el proyecto") { m.store.exportTrazo(it) }
    private fun writePsd(uri: Uri) = write(uri, "Exportando el PSD…", "PSD guardado, con sus capas", "No se pudo exportar el PSD") { m.store.exportPsd(it) }

    /** Escribe el dibujo en el archivo que se acaba de elegir. */
    private fun write(uri: Uri, label: String, ok: String, failed: String, run: (() -> OutputStream) -> Unit) = export(label, failed, {
        try {
            run {
                try { contentResolver.openOutputStream(uri, "wt") } catch (x: Exception) { throw Problem("No se pudo guardar ahí: elige otra carpeta", x) }
                    ?: throw Problem("No se pudo guardar ahí: elige otra carpeta")
            }
        } catch (t: Throwable) { dropIfEmpty(uri); throw t }
    }) { m.say(ok) }

    /** El archivo que creó el selector y que quedó vacío no se deja. */
    private fun dropIfEmpty(uri: Uri) = runCatching {
        val size = contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L }
        if (size == 0L) DocumentsContract.deleteDocument(contentResolver, uri)
    }

    /** Aplica lo que esté a medias, hace [job] en el hilo del disco y sigue con [done]. */
    private fun <T> export(label: String, failed: String, job: () -> T, done: (T) -> Unit) {
        m.finish()
        m.busy = label
        m.onDisk(job) { r -> m.busy = null; r.onSuccess(done).onFailure { m.say(explain(it, failed)) } }
    }

    override fun exportImage(jpg: Boolean) {
        val d = m.doc ?: return
        export("Exportando…", "No se pudo exportar la imagen", { m.store.exportToGallery(d.name, jpg) }) { m.say("Imagen guardada en Imágenes › Trazo") }
    }

    override fun shareImage() {
        val d = m.doc ?: return
        export("Preparando la imagen…", "No se pudo preparar la imagen", { m.store.imageForShare(d.name) }) { share(it, "image/png", "Compartir imagen") }
    }

    override fun exportFilm(way: FilmWay, share: Boolean) {
        val d = m.doc ?: return
        m.finish()
        m.film.pause()
        val work = Work(m, "Exportando la animación…")
        m.onDisk({ try { if (share) m.store.filmForShare(d.name, way, work) else m.store.keepFilm(d.name, way, work) } finally { work.last() } }) { r ->
            m.busy = null
            r.onSuccess { to ->
                if (to is File) share(to, way.kind.type, "Compartir animación")
                else m.say((when (way.kind) { FilmKind.VIDEO -> "Video guardado"; FilmKind.GIF -> "GIF guardado"; FilmKind.FRAMES -> "Cuadros guardados" }) + " en ${way.kind.to.label} › Trazo")
            }.onFailure { if (it !is Stopped) m.tell("No se pudo exportar la animación", explain(it, "Algo falló al escribirla. Prueba otra vez, o con un tamaño más chico.")) }
        }
    }

    override fun shareBrush(id: String) {
        m.busy = "Preparando el pincel…"
        m.exportBrush(id) { f ->
            m.busy = null
            if (f == null) m.say("No se pudo preparar el pincel") else share(f, "application/octet-stream", "Compartir pincel")
        }
    }

    private fun uriOf(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", f)

    private fun share(f: File, type: String, title: String) = launch("No hay apps para compartir") {
        val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uriOf(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, title))
    }

    /** El modelo sobrevive a la recreación de la actividad, mientras viva el proceso (y las pruebas lo pueden mirar). */
    internal object Holder {
        var model: AppModel? = null
        /** El anterior, que todavía puede estar guardando. */
        var closing: Future<*>? = null
    }
}
