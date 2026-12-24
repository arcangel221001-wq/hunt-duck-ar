package io.github.arcangel221001wq.trazo

import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.arcangel221001wq.trazo.ui.Actions
import io.github.arcangel221001wq.trazo.ui.App
import io.github.arcangel221001wq.trazo.ui.warmWheel
import io.github.arcangel221001wq.trazo.engine.selectNone

/**
 * La única pantalla, con las dos versiones de Trazo: la versión tablet (la nativa, en Compose, con su estado y el hilo de
 * dibujo en [AppModel], que sobrevive si Android recrea la actividad) y la versión completa ([FullStudio], la de la web,
 * en una WebView encima). Se pasa de una a otra sin salir de la app, y la última que se usó es la que abre al volver.
 * Aquí están además las cosas del sistema: elegir archivos, compartir y pantalla completa.
 */
class MainActivity : ComponentActivity(), Actions, FullStudio.Host {
    private lateinit var m: AppModel
    private var asLayer = false

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onImage(uri, asLayer) }
    private val pickProject = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) openFile(uri, From.GALLERY) }
    private val createProject = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) onSaveProject(uri) }
    private val createPsd = registerForActivityResult(ActivityResultContracts.CreateDocument("image/vnd.adobe.photoshop")) { uri -> if (uri != null) onSavePsd(uri) }
    private val pickTip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onTip(uri, tipFor, false) }
    private val pickBrushFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) openFile(uri, From.BRUSHES) }
    private var tipFor = ""

    private var photoUri: Uri? = null
    private val takePic = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = photoUri; if (ok && u != null) onImage(u, true) }

    // ---------- la versión completa ----------
    /** La versión completa (se crea la primera vez que se abre). */
    internal var studio: FullStudio? = null
        private set
    /** La versión tablet: la vista de Compose. */
    private var nativeView: View? = null
    private var webPick: ((Array<Uri>?) -> Unit)? = null
    private val pickWebOne = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> val f = webPick; webPick = null; f?.invoke(u?.let { arrayOf(it) }) }
    private val pickWebMany = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l ->
        val f = webPick; webPick = null; f?.invoke(l.takeIf { it.isNotEmpty() }?.toTypedArray())
    }
    /** Atrás en la versión completa: lo decide la página; en su inicio, la app pasa a segundo plano (como la de antes). */
    private val webBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { val st = studio; if (st == null) moveTaskToBack(true) else st.back { moveTaskToBack(true) } }
    }
    internal val isFull get() = studio?.root?.visibility == View.VISIBLE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        m = Holder.model ?: AppModel(applicationContext).also { Holder.model = it }
        m.dp = resources.displayMetrics.density
        io.github.arcangel221001wq.trazo.ui.Th.light = m.studio.lightUi
        photoUri = savedInstanceState?.getString("photo")?.let { Uri.parse(it) }
        warmWheel()
        applyFullscreen(m.fullscreen)
        applyHwAccel(m.hwAccel)
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(displays, Handler(mainLooper))
        setContent {
            // atrás: cierra la rueda o la forma en edición, o vuelve a la galería
            BackHandler(enabled = m.screen == Screen.CANVAS || m.wheelAt != null) {
                when {
                    m.wheelAt != null -> m.wheelAt = null
                    m.shapes.geo != null -> m.shapes.commit()
                    else -> m.goHome()
                }
            }
            App(m, this)
        }
        nativeView = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        onBackPressedDispatcher.addCallback(this, webBack)
        // se abre en la versión que se usó la última vez
        if (m.pref("modo", "tablet") == "completa") showFull(null)
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        photoUri?.let { outState.putString("photo", it.toString()) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /**
     * Una imagen compartida desde otra app se abre como dibujo nuevo; un pincel (.trazopincel o .abr), en la biblioteca.
     * En la versión completa, lo abre ella (salvo los .trazopincel, que son de la versión tablet).
     */
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val uri = when (i.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") (i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> null
        } ?: return
        if (isFull) { toFull(uri); return }
        if (i.action == Intent.ACTION_SEND && i.type?.startsWith("image/") == true) onImage(uri, false) else openFile(uri, From.OUTSIDE)
    }

    /** Un archivo de otra app, para la versión completa: se copia a la tableta y la página lo abre. */
    private fun toFull(uri: Uri) {
        m.store.io.execute {
            val name = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "archivo"
            val head = runCatching { contentResolver.openInputStream(uri)?.use { ImportFiles.head(it) } }.getOrNull()
            val brush = head != null && ImportFiles.kind(head, name) == FileKind.ZIP &&
                runCatching { contentResolver.openInputStream(uri)?.use { m.brushLib.readBrushFile(it) } }.getOrNull() != null
            if (brush) { m.main.post { showTablet(null); openFile(uri, From.OUTSIDE) }; return@execute }
            val f = try { contentResolver.openInputStream(uri)?.use { ImportFiles.copyTo(it, java.io.File(cacheDir, "llevar")) } } catch (e: Exception) { null }
            m.main.post { if (f == null) say("No se pudo abrir «$name»") else studio?.receive(f, name) }
        }
    }

    // ---------- versión tablet y versión completa ----------

    /** Muestra la versión completa; [carry] es un archivo (y su nombre) que se le pasa al abrirse. */
    private fun showFull(carry: Pair<java.io.File, String>?) {
        val st = studio ?: try {
            FullStudio(this, this).also {
                studio = it
                findViewById<ViewGroup>(android.R.id.content).addView(it.root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        } catch (e: Exception) {
            // sin WebView en el sistema (o actualizándose): se sigue en la versión tablet
            android.util.Log.e("Trazo", "versión completa", e)
            carry?.first?.delete()
            m.setPref("modo", "tablet")
            m.tell("No se pudo abrir la versión completa", "La versión completa usa «Android System WebView». Actualízalo (o actívalo) " +
                "en Play Store y vuelve a intentarlo. Mientras, sigues en la versión tablet.")
            return
        }
        nativeView?.visibility = View.GONE
        st.show()
        // el atrás de la página va primero
        webBack.remove(); onBackPressedDispatcher.addCallback(this, webBack); webBack.isEnabled = true
        m.setPref("modo", "completa")
        applyFullscreen(st.immersive)
        androidx.core.view.ViewCompat.requestApplyInsets(st.root)
        if (carry != null) st.receive(carry.first, carry.second)
    }

    /** Vuelve a la versión tablet; con [project] (un .trazo que llega de la versión completa), lo abre como dibujo. */
    override fun showTablet(project: java.io.File?) {
        studio?.hide()
        webBack.isEnabled = false
        nativeView?.visibility = View.VISIBLE
        m.setPref("modo", "tablet")
        applyFullscreen(m.fullscreen)
        nativeView?.requestFocus()
        if (project == null) return
        // se abre como dibujo nuevo y la copia que dejó la versión completa se borra
        val input = runCatching { java.io.FileInputStream(project) }.getOrNull()
        if (input == null) { m.say("No se pudo abrir el dibujo"); return }
        m.importDoc("Abriendo el dibujo…") { done ->
            m.store.importTrazo(input, m.rt) { err -> project.delete(); project.parentFile?.delete(); done(err) }
        }
    }

    /** Pasa a la versión completa; con [carry], el dibujo abierto pasa con ella (como .trazo). */
    override fun openFull(carry: Boolean) {
        val d = m.doc
        if (!carry || d == null || m.screen != Screen.CANVAS) { if (m.screen == Screen.CANVAS) m.goHome(); showFull(null); return }
        m.shapes.commit()
        m.busy = "Pasando el dibujo a la versión completa…"
        val dir = java.io.File(cacheDir, "llevar").also { it.mkdirs() }
        val f = java.io.File(dir, "dibujo-${System.nanoTime()}.trazo")
        val out = runCatching { java.io.FileOutputStream(f) }.getOrNull()
        if (out == null) { m.busy = null; m.say("No hay espacio para pasar el dibujo"); return }
        m.store.exportTrazo(m.rt, out) { ok ->
            m.main.post {
                m.busy = null
                if (!ok) { f.delete(); m.say("No se pudo pasar el dibujo a la versión completa"); return@post }
                m.goHome()
                showFull(f to Store.safeName(d.name) + ".trazo")
            }
        }
    }

    override fun webImmersive(on: Boolean) = applyFullscreen(on)

    override fun pickForWeb(mimes: Array<String>, multiple: Boolean, done: (Array<Uri>?) -> Unit) {
        webPick?.invoke(null)
        webPick = done
        try { if (multiple) pickWebMany.launch(mimes) else pickWebOne.launch(mimes) }
        catch (e: Exception) { webPick = null; done(null); say("No hay un selector de archivos disponible") }
    }

    override fun openOutside(uri: Uri) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }.onFailure { say("No hay una app para abrir ese enlace") }
    }

    /** Un aviso corto: en la versión completa, encima de la página (los de la versión tablet quedan detrás). */
    override fun say(msg: String) { if (isFull) Toast.makeText(this, msg, Toast.LENGTH_LONG).show() else m.say(msg) }

    override fun onPause() {
        super.onPause()
        studio?.pause()
    }

    override fun onResume() {
        super.onResume()
        studio?.resume()
    }

    /** Con poca memoria, la versión completa que no se está usando se cierra (al volver se abre otra vez). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val st = studio ?: return
        if (!isFull && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            st.destroy(); (st.root.parent as? ViewGroup)?.removeView(st.root); studio = null
        }
    }

    override fun onStop() {
        super.onStop()
        m.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        studio?.destroy()
        getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displays)
        if (isFinishing) { m.close(); Holder.model = null }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && (if (isFull) studio?.immersive == true else m.fullscreen)) applyFullscreen(true)
        if (hasFocus) applyHwAccel(m.hwAccel)
    }

    // ---------- aceleración por hardware ----------

    private fun shownDisplay(): Display? =
        (if (Build.VERSION.SDK_INT >= 30) runCatching { display }.getOrNull() else null) ?: @Suppress("DEPRECATION") windowManager.defaultDisplay

    /** La pantalla cambió de frecuencia (Android la baja y la sube sola): el tiempo que tiene cada cuadro. */
    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) {
            val d = shownDisplay() ?: return
            if (d.displayId != id) return
            m.refreshHz = d.refreshRate
        }
    }

    /**
     * Con el modo encendido, la ventana pide el modo de la pantalla con más cuadros por segundo (p. ej., 120 Hz) y la
     * superficie del lienzo vota por esa frecuencia; apagado, decide el sistema.
     */
    override fun applyHwAccel(on: Boolean) {
        val d = shownDisplay() ?: return
        val cur = d.mode
        val now = Refresh.Mode(cur.modeId, cur.physicalWidth, cur.physicalHeight, cur.refreshRate)
        val best = Refresh.best(now, d.supportedModes.map { Refresh.Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) })
        m.maxHz = maxOf(best.hz, cur.refreshRate)
        val want = if (on) best.id else 0
        val lp = window.attributes
        if (lp.preferredDisplayModeId != want) { lp.preferredDisplayModeId = want; window.attributes = lp }
        m.rt.setFrameRate(if (on) best.hz else 0f)
        m.refreshHz = d.refreshRate
        // el tiempo que tiene cada cuadro: el de la frecuencia pedida (mientras se dibuja, la pantalla va a esa)
        m.rt.setRefresh(if (on) best.hz else d.refreshRate)
    }

    // ---------- Actions ----------

    override fun openImage(asLayer: Boolean) {
        this.asLayer = asLayer
        launch { pickImage.launch(arrayOf("image/*")) }
    }

    override fun openProject() = launch { pickProject.launch(arrayOf("*/*")) }

    override fun saveProject() {
        if (m.doc == null) return
        launch { createProject.launch(Store.safeName(m.doc?.name ?: "Trazo") + ".trazo") }
    }

    override fun shareImage() {
        val d = m.doc ?: return
        m.busy = "Preparando la imagen…"
        m.store.imageForShare(m.rt, d.name) { f ->
            m.main.post {
                m.busy = null
                if (f == null) { m.say("No se pudo preparar la imagen"); return@post }
                runCatching {
                    val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(send, "Compartir imagen"))
                }.onFailure { m.say("No hay apps para compartir") }
            }
        }
    }

    override fun exportImage(jpg: Boolean) {
        val d = m.doc ?: return
        m.busy = "Exportando…"
        m.store.exportToGallery(m.rt, d.name, jpg) { uri ->
            m.main.post { m.busy = null; m.say(if (uri != null) "Imagen guardada en Imágenes/Trazo" else "No se pudo exportar la imagen") }
        }
    }

    override fun exportPsd() {
        val d = m.doc ?: return
        launch { createPsd.launch(Store.safeName(d.name) + ".psd") }
    }

    /** Foto con la cámara: se coloca como capa nueva (lista para mover y escalar). */
    override fun takePhoto() {
        if (m.doc == null) return
        val dir = java.io.File(cacheDir, "camera").also { it.mkdirs(); it.listFiles()?.forEach { f -> f.delete() } }
        val f = java.io.File(dir, "foto-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        photoUri = uri
        launch { takePic.launch(uri) }
    }

    override fun importTip(brushId: String, invert: Boolean) {
        val last = m.tipUri
        if (invert && last != null) { onTip(last, brushId, !m.tipInverted); return }
        tipFor = brushId
        launch { pickTip.launch(arrayOf("image/*")) }
    }

    override fun importBrush() = launch { pickBrushFile.launch(arrayOf("*/*")) }

    override fun shareBrush(id: String) {
        m.busy = "Preparando el pincel…"
        m.exportBrush(id) { f ->
            m.busy = null
            if (f == null) { m.say("No se pudo preparar el pincel"); return@exportBrush }
            runCatching {
                val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(send, "Compartir pincel"))
            }.onFailure { m.say("No hay apps para compartir") }
        }
    }

    override fun applyFullscreen(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else c.show(WindowInsetsCompat.Type.systemBars())
    }

    // ---------- archivos ----------

    private fun launch(f: () -> Unit) {
        try { f() } catch (e: Exception) { m.say("No hay un selector de archivos disponible") }
    }

    private fun onImage(uri: Uri, asLayer: Boolean) {
        val input = runCatching { contentResolver.openInputStream(uri) }.getOrNull()
        if (input == null) { m.say("No se pudo abrir esa imagen"); return }
        if (asLayer && m.doc != null && m.screen == Screen.CANVAS) {
            m.shapes.commit()
            m.busy = "Colocando la imagen…"
            if (m.studio.hasSel) m.rt.post { it.selectNone() }
            m.store.placeImage(input, m.rt) { err -> m.main.post { m.busy = null; if (err != null) m.say(err) else m.transformNew() } }
        } else {
            val name = displayName(uri)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imagen"
            m.importDoc("Abriendo la imagen…") { done -> m.store.importImage(input, name, m.rt, done) }
        }
    }

    /** Una imagen como punta del pincel [id] (en el hilo de archivos: se lee, se recorta y se lleva a 256 px). */
    private fun onTip(uri: Uri, id: String, invert: Boolean) {
        if (id.isEmpty()) return
        m.busy = "Preparando la punta…"
        m.store.io.execute {
            val res = runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / sample > 2800) sample *= 2
                val bm = contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return@runCatching null
                TipImport.fromBitmap(bm, invert).also { bm.recycle() }
            }.getOrNull()
            m.main.post {
                m.busy = null
                if (res == null) { m.say("No se pudo usar esa imagen como punta"); return@post }
                m.tipUri = uri; m.tipInverted = invert
                m.setTipImage(id, res.first, res.second)
            }
        }
    }

    /** De dónde llega un archivo: el botón de importar pinceles, el «Importar» de la galería u otra app. */
    private enum class From { BRUSHES, GALLERY, OUTSIDE }

    /**
     * Abre un archivo por lo que es, no por el botón con que se eligió: pinceles de Photoshop (.abr, o un .zip que los
     * traiga) a su grupo de la biblioteca, un .trazopincel a «Mis pinceles», un proyecto .trazo y las imágenes como
     * dibujo. Si no se puede, un aviso dice qué es el archivo y qué hacer.
     */
    private fun openFile(uri: Uri, from: From) {
        m.busy = "Abriendo el archivo…"
        m.store.io.execute {
            val name = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "el archivo"
            fun then(f: () -> Unit) = m.main.post { m.busy = null; f() }
            fun tell(title: String, text: String) = then { m.tell(title, text) }
            val head = runCatching { contentResolver.openInputStream(uri)?.use { ImportFiles.head(it) } }.getOrNull()
            if (head == null) {
                tell("No se pudo abrir el archivo", "Trazo no pudo leer «$name». Prueba a elegirlo otra vez; si está en la nube, " +
                    "descárgalo primero a la tableta.")
                return@execute
            }
            val dir = java.io.File(cacheDir, "importar")
            when (ImportFiles.kind(head, name)) {
                FileKind.ABR -> {
                    val f = try {
                        contentResolver.openInputStream(uri)?.use { ImportFiles.copyTo(it, dir) }
                    } catch (x: Exception) {
                        tell("No se pudo leer el archivo", "Trazo no pudo leer «$name» completo. Prueba a elegirlo otra vez; si está " +
                            "en la nube, descárgalo primero a la tableta.")
                        return@execute
                    }
                    if (f == null) tell("No hay espacio", "No hay espacio libre en la tableta para importar «$name». Libera espacio " +
                        "y vuelve a intentarlo.")
                    else then { m.importAbr(listOf(f to name)) }
                }
                FileKind.ZIP -> {
                    // un .trazopincel, o un paquete con pinceles de Photoshop (quizás en carpetas o en otro .zip)
                    val b = runCatching { contentResolver.openInputStream(uri)?.use { m.brushLib.readBrushFile(it) } }.getOrNull()
                    if (b != null) { then { m.importBrush(b) }; return@execute }
                    val z = runCatching { ImportFiles.scanZip({ contentResolver.openInputStream(uri) }, dir) }.getOrNull()
                    when {
                        z != null && z.abrs.isNotEmpty() -> then {
                            m.importAbr(z.abrs)
                            if (z.full) m.say("No hubo espacio para todos los .abr de «$name»: se importaron ${z.abrs.size}")
                        }
                        z == null -> tell("No se pudo abrir el archivo", "Trazo no pudo leer «$name».")
                        z.full -> tell("No se pudo copiar el archivo", "No hay espacio en la tableta para sacar los pinceles de «$name».")
                        z.otherApp -> tell("Pinceles de otra app", "«$name» trae pinceles de otra app de dibujo (.brush o .brushset), que " +
                            "Trazo no puede leer. Trazo importa pinceles de Photoshop (.abr) y de Trazo (.trazopincel).")
                        z.archives -> tell("Hay otro comprimido adentro", "«$name» trae los pinceles dentro de otro archivo comprimido " +
                            "(.rar o .7z). Descomprímelo con una app de archivos y abre el .abr que trae.")
                        z.presets -> tell("No trae pinceles .abr", "«$name» trae ajustes de herramientas de Photoshop (.tpl), no " +
                            "pinceles. Los pinceles de Photoshop vienen en archivos .abr.")
                        z.damaged -> tell("El .zip está dañado", "«$name» está dañado o no terminó de descargarse. Prueba a " +
                            "descargarlo otra vez.")
                        else -> tell("No trae pinceles", "«$name» no trae pinceles de Photoshop (.abr) ni de Trazo (.trazopincel).")
                    }
                }
                FileKind.PROJECT -> then { onProject(uri) }
                FileKind.IMAGE -> if (from == From.BRUSHES) {
                    tell("Es una imagen", "«$name» es una imagen, no un pincel. Para usarla como punta de un pincel, abre el editor " +
                        "de pinceles (toca dos veces un pincel tuyo) → Forma → Importar imagen. Para dibujar sobre ella, ábrela " +
                        "con «Importar» en la galería.")
                } else then { onImage(uri, false) }
                FileKind.ARCHIVE -> tell("Archivo comprimido", "«$name» está comprimido en un formato que Trazo no abre (.rar, .7z " +
                    "o .gz). Descomprímelo con una app de archivos y abre el .abr que trae. Los .zip sí se abren directo.")
                FileKind.PSD -> tell("Es un dibujo de Photoshop", "«$name» es un dibujo (.psd), no un archivo de pinceles. Los " +
                    "pinceles de Photoshop vienen en archivos .abr.")
                FileKind.ADOBE -> tell("No es un archivo de pinceles", "«$name» es de Photoshop, pero no trae pinceles (puede ser " +
                    "de texturas, degradados o ajustes de herramientas). Los pinceles de Photoshop vienen en archivos .abr.")
                FileKind.UNKNOWN -> tell("Trazo no reconoce este archivo", "«$name» no es un archivo que Trazo pueda abrir. Trazo " +
                    "importa pinceles de Photoshop (.abr, o un .zip que los traiga), pinceles de Trazo (.trazopincel), dibujos de " +
                    "Trazo (.trazo) e imágenes.")
            }
        }
    }

    private fun onProject(uri: Uri) {
        val input = runCatching { contentResolver.openInputStream(uri) }.getOrNull()
        if (input == null) { m.say("No se pudo abrir ese archivo"); return }
        m.importDoc("Abriendo el proyecto…") { done -> m.store.importTrazo(input, m.rt, done) }
    }

    private fun onSaveProject(uri: Uri) {
        val out = runCatching { contentResolver.openOutputStream(uri, "wt") }.getOrNull()
        if (out == null) { m.say("No se pudo guardar ahí"); return }
        m.busy = "Guardando el proyecto…"
        m.store.exportTrazo(m.rt, out) { ok -> m.main.post { m.busy = null; m.say(if (ok) "Proyecto guardado" else "No se pudo guardar el proyecto") } }
    }

    private fun onSavePsd(uri: Uri) {
        val out = runCatching { contentResolver.openOutputStream(uri, "wt") }.getOrNull()
        if (out == null) { m.say("No se pudo guardar ahí"); return }
        m.busy = "Exportando el PSD…"
        m.store.exportPsd(m.rt, out) { ok -> m.main.post { m.busy = null; m.say(if (ok) "PSD guardado, con sus capas" else "No se pudo exportar el PSD") } }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /** El modelo sobrevive a la recreación de la actividad, mientras viva el proceso (y las pruebas lo pueden mirar). */
    internal object Holder { var model: AppModel? = null }

}
