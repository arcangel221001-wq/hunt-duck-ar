package io.github.arcangel221001wq.trazo

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import java.io.File

/**
 * Una sola pantalla: el estudio de Trazo (la app web de la carpeta assets) en un WebView.
 * Los archivos se sirven desde https://appassets.androidplatform.net, un origen seguro,
 * así que el guardado en el dispositivo (IndexedDB), los workers y las fuentes funcionan igual
 * que en el navegador, sin conexión.
 */
class MainActivity : ComponentActivity() {

    private lateinit var marco: FrameLayout
    private var web: WebView? = null
    private var pendiente: ValueCallback<Array<Uri>>? = null
    private val caidas = ArrayDeque<Long>()

    /** Si la página estaba en el lienzo: al recrear la app, se vuelve a él en vez de a la pantalla de inicio. */
    @Volatile
    internal var enEditor = false

    private val salidas by lazy { Salidas(File(cacheDir, "salida")) }
    private val cargador by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    private val selector = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val callback = pendiente ?: return@registerForActivityResult
        pendiente = null
        callback.onReceiveValue(if (r.resultCode == RESULT_OK) urisDe(r.data) else null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        // El lienzo ocupa la pantalla menos las barras del sistema, el recorte de la cámara y el teclado.
        marco = FrameLayout(this)
        ViewCompat.setOnApplyWindowInsetsListener(marco) { vista, insets ->
            val borde = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            vista.setPadding(borde.left, borde.top, borde.right, borde.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(marco)

        // Lo compartido hace más de una hora ya no hace falta.
        val hace = System.currentTimeMillis() - 3_600_000L
        Thread { salidas.limpiar(hace) }.start()

        enEditor = savedInstanceState?.getBoolean(CLAVE_EDITOR, false) == true
        abrirLienzo()

        // «Atrás» cierra primero menús, diálogos y paneles de la página; si no queda nada
        // abierto, la app pasa al fondo sin cerrarse (se conserva el historial de deshacer).
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = web
                if (w == null) {
                    moveTaskToBack(true)
                    return
                }
                w.evaluateJavascript("!!(window.trazoBack&&trazoBack())") { r ->
                    if (r != "true") moveTaskToBack(true)
                }
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(CLAVE_EDITOR, enEditor)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun abrirLienzo() {
        val w = try {
            WebView(this)
        } catch (e: RuntimeException) {
            // Sin WebView instalado o mientras se actualiza.
            mostrarAviso()
            return
        }
        w.setBackgroundColor(getColor(R.color.fondo))
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            textZoom = 100
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        w.addJavascriptInterface(TrazoBridge(this, salidas), "TrazoAndroid")
        w.webViewClient = Cliente()
        w.webChromeClient = Cromo()
        marco.addView(w, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        web = w
        // Recreada por Android o tras un cierre del lienzo: vuelve a lo que estabas haciendo.
        w.loadUrl(if (enEditor) "$INICIO?reanudar=1" else INICIO)
    }

    private fun mostrarAviso() {
        marco.removeAllViews()
        val margen = (24 * resources.displayMetrics.density).toInt()
        val aviso = TextView(this).apply {
            setText(R.string.sin_lienzo)
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(margen, margen, margen, margen)
        }
        marco.addView(aviso, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** Pantalla completa (lo pide la página con su botón): las barras aparecen al deslizar. */
    internal fun inmersivo(activo: Boolean) {
        val control = WindowCompat.getInsetsController(window, window.decorView)
        if (activo) {
            control.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            control.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            control.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onResume() {
        super.onResume()
        web?.onResume()
    }

    override fun onPause() {
        // Guarda ya lo pendiente: Android puede cerrar la app mientras está en el fondo.
        web?.let {
            it.evaluateJavascript("window.trazoFlush&&trazoFlush()", null)
            it.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        pendiente?.onReceiveValue(null)
        pendiente = null
        web?.let {
            marco.removeView(it)
            it.destroy()
        }
        web = null
        super.onDestroy()
    }

    private fun abrirFuera(uri: Uri) {
        val esquema = uri.scheme ?: return
        if (esquema != "https" && esquema != "http" && esquema != "mailto") return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.sin_app, Toast.LENGTH_SHORT).show()
        }
    }

    private fun urisDe(datos: Intent?): Array<Uri>? {
        if (datos == null) return null
        val clip = datos.clipData
        val uris = if (clip != null && clip.itemCount > 0) {
            (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        } else {
            listOfNotNull(datos.data)
        }
        return uris.takeIf { it.isNotEmpty() }?.toTypedArray()
    }

    private inner class Cliente : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            cargador.shouldInterceptRequest(request.url)

        /** Dentro de la app solo se navega por sus propios archivos; los enlaces se abren en el navegador. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (uri.scheme == "https" && uri.host == WebViewAssetLoader.DEFAULT_DOMAIN) return false
            abrirFuera(uri)
            return true
        }

        /** Si Android cierra el proceso del lienzo (falta de memoria), se abre otro y la página recupera lo guardado. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === web) {
                marco.removeView(view)
                web = null
            }
            view.destroy()
            val ahora = SystemClock.elapsedRealtime()
            caidas.addLast(ahora)
            while (caidas.isNotEmpty() && ahora - caidas.first() > 60_000L) caidas.removeFirst()
            if (caidas.size >= 3) {
                mostrarAviso()
            } else {
                Toast.makeText(this@MainActivity, R.string.reiniciado, Toast.LENGTH_LONG).show()
                abrirLienzo()
            }
            return true
        }
    }

    private inner class Cromo : WebChromeClient() {

        /** <input type="file"> de la página: abre el selector de Android (uno o varios archivos). */
        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            pendiente?.onReceiveValue(null)
            pendiente = callback
            val pedido = Intent(Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(Archivos.tipoSelector(params.acceptTypes))
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            try {
                selector.launch(pedido)
            } catch (e: ActivityNotFoundException) {
                pendiente = null
                callback.onReceiveValue(null)
                Toast.makeText(this@MainActivity, R.string.sin_selector, Toast.LENGTH_SHORT).show()
            }
            return true
        }
    }

    private companion object {
        const val INICIO = "https://" + WebViewAssetLoader.DEFAULT_DOMAIN + "/assets/index.html"
        const val CLAVE_EDITOR = "trazo.enEditor"
    }
}
