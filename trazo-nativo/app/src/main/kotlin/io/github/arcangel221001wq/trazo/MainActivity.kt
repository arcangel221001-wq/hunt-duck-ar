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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        m = Holder.model ?: AppModel(applicationContext).also { Holder.model = it }
        m.dp = resources.displayMetrics.density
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Una imagen compartida desde otra app se abre como dibujo nuevo. */
    private fun handleIntent(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND || i.type?.startsWith("image/") != true) return
        val uri = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") (i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
        if (uri != null) onImage(uri, false)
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
            m.store.placeImage(input, m.rt) { err -> m.main.post { m.busy = null; if (err != null) m.say(err) } }
        } else {
            val name = displayName(uri)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imagen"
            m.importDoc("Abriendo la imagen…") { done -> m.store.importImage(input, name, m.rt, done) }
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

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /** El modelo sobrevive a la recreación de la actividad (mientras viva el proceso). */
    private object Holder { var model: AppModel? = null }
}
