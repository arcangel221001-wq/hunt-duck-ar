package io.github.arcangel221001wq.trazo

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
 * La única pantalla. El estado (y el hilo de dibujo con el documento abierto) vive en [AppModel], que sobrevive si
 * Android recrea la actividad. Aquí solo están las cosas del sistema: elegir archivos, compartir y pantalla completa.
 */
class MainActivity : ComponentActivity(), Actions {
    private lateinit var m: AppModel
    private var asLayer = false

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onImage(uri, asLayer) }
    private val pickProject = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onProject(uri) }
    private val createProject = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) onSaveProject(uri) }
    private val createPsd = registerForActivityResult(ActivityResultContracts.CreateDocument("image/vnd.adobe.photoshop")) { uri -> if (uri != null) onSavePsd(uri) }
    private val pickTip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onTip(uri, tipFor, false) }
    private val pickBrushFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onBrushFile(uri) }
    private var tipFor = ""

    private var photoUri: Uri? = null
    private val takePic = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = photoUri; if (ok && u != null) onImage(u, true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        m = Holder.model ?: AppModel(applicationContext).also { Holder.model = it }
        m.dp = resources.displayMetrics.density
        io.github.arcangel221001wq.trazo.ui.Th.light = m.studio.lightUi
        photoUri = savedInstanceState?.getString("photo")?.let { Uri.parse(it) }
        warmWheel()
        applyFullscreen(m.fullscreen)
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

    /** Una imagen compartida desde otra app se abre como dibujo nuevo; un .trazopincel se agrega a «Mis pinceles». */
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_VIEW) { i.data?.let { onBrushFile(it) }; return }
        if (i.action != Intent.ACTION_SEND) return
        val uri = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") (i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
        if (uri == null) return
        if (i.type?.startsWith("image/") == true) onImage(uri, false) else onBrushFile(uri)
    }

    override fun onStop() {
        super.onStop()
        m.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) { m.close(); Holder.model = null }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && m.fullscreen) applyFullscreen(true)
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

    /** Un .trazopincel queda en «Mis pinceles»; si llega un proyecto .trazo por el mismo camino, se abre. */
    private fun onBrushFile(uri: Uri) {
        m.store.io.execute {
            val b = runCatching { contentResolver.openInputStream(uri)?.use { m.brushLib.readBrushFile(it) } }.getOrNull()
            val project = b == null && displayName(uri)?.lowercase()?.endsWith(".trazo") == true
            m.main.post {
                when {
                    b != null -> m.importBrush(b)
                    project -> onProject(uri)
                    else -> m.say("Ese archivo no es un pincel de Trazo")
                }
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

    /** El modelo sobrevive a la recreación de la actividad (mientras viva el proceso). */
    private object Holder { var model: AppModel? = null }
}
