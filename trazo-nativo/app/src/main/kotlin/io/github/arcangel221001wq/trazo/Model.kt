package io.github.arcangel221001wq.trazo

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.gl.EglGpu
import io.github.arcangel221001wq.trazo.gl.Gpu
import io.github.arcangel221001wq.trazo.gl.RenderThread
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Las herramientas del anillo de la rueda, mientras no se elijan otras. */
internal val WHEEL_TOOLS = listOf("pincel", "pluma", "lapiz", "rotulador", "aero", "borrador", "dedo", "cubeta", "gotero", "vertices")

/**
 * El estado de la app que ve la interfaz (Compose) y el puente con el motor, que vive en el hilo de dibujo. Todo lo de aquí se usa
 * desde el hilo principal; al motor se le manda con [RenderThread.post] y lo que espera al disco va en [onDisk].
 *
 * Está repartido en piezas: abrir, guardar y salir ([Documents]); los pinceles propios (MyBrushes.kt); los paneles, la selección,
 * transformar y los ajustes ([Studio]); las formas ([ShapeTool]); y lo que hace el lápiz con cada herramienta (PenTools.kt).
 *
 * [before]: el modelo anterior todavía está guardando (se cerró la app y se volvió a abrir enseguida): nada toca el disco hasta que
 * termine.
 */
class AppModel(val ctx: Context, gl: Gpu = EglGpu(), disk: Disk = Disk(), before: Future<*>? = null) : RenderThread.Host {
    val main = Handler(Looper.getMainLooper())
    internal val prefs = Prefs(ctx)
    /** Los pinceles propios se leen antes que todo lo demás: el pincel elegido puede ser uno de ellos. */
    val brushLib = BrushLib(ctx, disk)
    val rt = RenderThread(ctx, gl, this)
    val store = Store(ctx, rt, disk)
    internal val docs = Documents(this)
    val shapes = ShapeTool(this)
    var dp = ctx.resources.displayMetrics.density
    /** El motor (lo crea el hilo de dibujo). Desde aquí solo se leen valores publicados, como screenM. */
    @Volatile var eng: Engine? = null
        private set

    fun pref(k: String, d: String) = prefs[k, d]
    fun prefF(k: String, d: Float) = prefs[k, d]
    fun prefB(k: String, d: Boolean) = prefs[k, d]
    fun prefI(k: String, d: Int) = prefs[k, d]
    fun setPref(k: String, v: Any) { prefs[k] = v }
    /** Una lista guardada como JSON, o null si no está o no se entiende. */
    private fun prefList(k: String): List<Any>? = pref(k, "").takeIf { it.isNotEmpty() }?.let { s ->
        runCatching { val a = JSONArray(s); List(a.length()) { a.get(it) } }.getOrNull()
    }

    // ---------- lo que se ve ----------

    var screen by mutableStateOf(Screen.GALLERY)
    /** El dibujo abierto. No cambia al mover la vista (ver [viewZoom]). */
    var doc by mutableStateOf<DocInfo?>(null)
    val thumbs = mutableStateMapOf<Int, ImageBitmap>()
    var docThumb by mutableStateOf<ImageBitmap?>(null)
    /** La vista (zoom, giro, volteo) va aparte de [doc]: así mover la vista no vuelve a armar los paneles en cada cuadro. */
    var viewZoom by mutableFloatStateOf(1f)
    var viewRot by mutableFloatStateOf(0f)
    var viewFlip by mutableStateOf(false)
    var zoomText by mutableStateOf("")
    /** Cambia cada vez que el motor publica su estado (también al mover la vista). */
    var stateTick by mutableLongStateOf(0L)
    /** Todo lo del dibujo abierto está en el disco. */
    var saved by mutableStateOf(true)
    /** Lo que tapan las barras y los paneles fijos en cada borde del lienzo (izquierda, arriba, derecha, abajo), en px. */
    var insets = FloatArray(4)
        private set

    val gallery = mutableStateListOf<DrawingMeta>()
    /** La galería ya se leyó del disco: antes no se sabe si está vacía. */
    var galleryRead by mutableStateOf(false)
    val galleryThumbs = mutableStateMapOf<String, ImageBitmap>()
    /** Dibujo de la galería con el que se trabaja (renombrar, borrar). */
    var galleryTarget by mutableStateOf<DrawingMeta?>(null)

    var toast by mutableStateOf<String?>(null)
    private var toastAt = 0L
    /** Un aviso con título y explicación (p. ej. por qué no se pudo importar un archivo y qué hacer). */
    class Notice(val title: String, val text: String)
    var notice by mutableStateOf<Notice?>(null)
    /** Qué se está haciendo (tapa la pantalla mientras dura). */
    var busy by mutableStateOf<String?>(null)
    /** Cómo se cancela lo que se está haciendo (null: no se puede). */
    var busyStop by mutableStateOf<(() -> Unit)?>(null)
    var dialog by mutableStateOf<String?>(null)
    /** Capa a renombrar (diálogo). */
    var renameLayerId by mutableIntStateOf(-1)
    /** Por qué no se pudo guardar al salir (diálogo «unsaved»). */
    var unsaved by mutableStateOf("")
    var wheelAt by mutableStateOf<Pair<Float, Float>?>(null)
    @Volatile private var stage = 0x17181B
    /** Pantalla completa, en las dos versiones («web.imm» era la de la versión completa, cuando cada una tenía la suya). */
    var fullscreen by prefs.state("full", prefs["web.imm", false])
    /** No hay OpenGL: por qué. */
    var glError by mutableStateOf<String?>(null)
    var gpu by mutableStateOf<GpuInfo?>(null)
    /** Lo más que puede medir un lienzo en esta tableta, en px por lado. */
    val maxSide get() = minOf(Engine.MAX_DOC, gpu?.maxTex ?: Engine.MAX_DOC)

    // ---------- lápiz y dedos ----------

    /** Qué hace el dedo: auto (dibuja hasta que se usa el S Pen), draw o move. */
    var finger by prefs.state("finger", "auto")
    var penSeenNow by prefs.state("penSeen", false)
    var palmReject by prefs.state("palm", true)
    /** Lo que hace el botón del lápiz (la clave de una de las [PenActions]). */
    var penButton by prefs.state("penBtn", "pick")
        private set
    /** Lo que se eligió para él, o null si nunca se eligió nada. */
    val penButtonChosen: String? get() = pref("penBtn", "").ifEmpty { null }
    fun choosePenButton(id: String) {
        penButton = id
        // también si es lo mismo que hacía sin elegirlo: ahora se eligió
        setPref("penBtn", id)
    }
    /** El botón, tal como lo manda la tableta. */
    val penKey = PenButton()
    var gamma by prefs.state("gamma", 1f)
    var quickShapes by prefs.state("qs", true)
    /** Hay un lápiz (o un dedo que dibuja) apoyado: para guardar se espera a que termine. */
    var penDown = false

    // ---------- herramientas ----------

    /** Herramienta activa: paint, smudge, erase (cada una con su pincel), select, transform, adjust, liquify, pick, cubeta, las formas, mano… */
    var tool by mutableStateOf(Tools.atStart(prefs["tool", "paint"]))
    /** Herramienta a la que se vuelve después del cuentagotas. */
    private var beforePick = "paint"
    /** Pincel de cada herramienta (pintar, difuminar, borrar): cualquiera de la biblioteca. */
    var paintId by prefs.state("pid", prefs["tool", ""].takeIf { Brushes.isBrush(it) && Brushes.def(it).kind == BrushKind.PAINT } ?: "pluma")
    var smudgeId by prefs.state("sid", "dedo")
    var eraseId by prefs.state("eid", "borrador")
    /** El último pincel elegido para pintar (Vértices pinta con él). */
    val lastBrush get() = paintId
    /** Los ajustes de cada pincel. */
    val brush = mutableStateMapOf<String, BrushSettings>()
    var color by prefs.state("color", 0x24242A)
        private set
    var bgColor by prefs.state("bg", 0xFFFFFF)
        private set
    val recent = mutableStateListOf<Int>()

    /** Opciones del bote de pintura. */
    var fillTol by prefs.state("fTol", 25)
    var fillAll by prefs.state("fAll", true)
    var fillCont by prefs.state("fCont", true)
    /** Opciones de formas. */
    var shFill by prefs.state("shFill", false)
    var shWidth by prefs.state("shW", 8f)
    var shSides by prefs.state("shSides", 6)
    /** Extremos de las formas abiertas en punta (si no, redondos). */
    var shPointed by prefs.state("shPt", false)
    /** Vértices: los nuevos pasan en curva (si no, hacen punta). */
    var vtxCurve by prefs.state("vtxCv", false)
    /** Rueda de color: tamaño (%, o 0 mientras no se elija uno, ver wheelPercent), herramientas del anillo y modo. */
    var wheelSize by prefs.state("cwS", 0)
    val wheelTools = mutableStateListOf<String>()
    var wheelMode by prefs.state("cwm", "sw")

    // ---------- pinceles propios (ver MyBrushes.kt) ----------

    /** El pincel que se está editando en el editor de pinceles. */
    var editBrush by mutableStateOf<String?>(null)
    /** Al cancelar «Eliminar», se vuelve al editor (si se abrió desde ahí). */
    var brushDelBack = false
    /** La última imagen elegida como punta (para «Invertir») y si se usó al revés. */
    var tipUri by mutableStateOf<Uri?>(null)
    var tipInverted by mutableStateOf(false)
    /** La punta que salió de [tipUri]: «Invertir» solo se ofrece en el pincel que la usa. */
    var tipKey by mutableStateOf<String?>(null)
    /** El grupo que muestra la biblioteca: «m» (Mis pinceles), «i:<nombre>» (importado) o «f:<nombre>» (de fábrica). */
    var libGroup by mutableStateOf<String?>(null)
    /** El grupo importado que se va a renombrar o eliminar. */
    var groupTarget by mutableStateOf<String?>(null)
    /** Lo que pasó en la última importación de pinceles de Photoshop (para el aviso). */
    var abrReport by mutableStateOf<AbrReport?>(null)
    internal val brushFile = BrushFile(this)
    internal val sampler = Samples(this)

    /**
     * Resultado de importar pinceles de Photoshop: los grupos nuevos (nombre y cantidad), los pinceles que no se pudieron usar, los
     * archivos que no se pudieron leer y lo que quedó aproximado (qué y en cuántos pinceles).
     */
    class AbrReport(val groups: List<Pair<String, Int>>, val brushes: Int, val skipped: Int, val failed: List<String>, val approx: List<Pair<String, Int>>)

    /** Una muestra de un pincel hecha con el motor, y los ajustes con que se hizo ([key]). */
    class Sample(val key: String, val img: ImageBitmap)
    /** Muestras por pincel, tamaño y color («id|w|h|rgb»). */
    val samples: Map<String, Sample> get() = sampler.ready

    // ---------- rendimiento ----------

    /**
     * Modo de aceleración por hardware: la pantalla a su frecuencia más alta, el procesador al ritmo de la pantalla y las lecturas
     * de la GPU (guardar, miniaturas) sin esperarla.
     */
    var hwAccel by prefs.state("hwAcc", false)
        private set
    /** El indicador de rendimiento sobre el lienzo (Hz, cuadros por segundo, milisegundos por cuadro, lápiz). */
    var showPerf by prefs.state("perf", false)
        private set
    var perf by mutableStateOf<Perf?>(null)
    var perfAt by mutableLongStateOf(0L)
    /** Muestras por segundo que manda el lápiz (0: todavía no se midió). */
    var penRate by mutableIntStateOf(0)
    var penRateAt by mutableLongStateOf(0L)
    /** La frecuencia de la pantalla ahora, y la más alta que da. */
    var refreshHz by mutableFloatStateOf(60f)
    var maxHz by mutableFloatStateOf(60f)
    /** La sesión de rendimiento del sistema quedó andando (null: no se pidió todavía). */
    var hintOn by mutableStateOf<Boolean?>(null)
    private val perfSink: (Perf) -> Unit = { p -> main.post { perf = p; perfAt = SystemClock.uptimeMillis() } }

    /** Paneles, selección, transformar, ajustes, guías y preferencias. */
    val studio = Studio(this)
    /** La animación: la línea de tiempo, reproducir y el papel cebolla. */
    val film = Film(this)

    init {
        before?.let { f -> store.io.execute { runCatching { f.get(20, TimeUnit.SECONDS) } } }
        for (b in Brushes.all) brush[b.id] = loadBrush(b.id, b.defaults)
        for (c in brushLib.list) brush[c.id] = (brushLib.loaded[c.id] ?: BrushLib.BASE).copy()
        cleanBrushes()
        setPref("pid", paintId)
        store.io.execute { store.importDir.listFiles()?.forEach { it.delete() } }
        prefList("recent")?.filterIsInstance<Int>()?.take(24)?.let(recent::addAll)
        wheelTools.addAll(prefList("cwT")?.filterIsInstance<String>() ?: WHEEL_TOOLS)
        if (showPerf) rt.onPerf = perfSink
        rt.start()
        rt.setBoost(hwAccel)
        sendAll()
        refreshGallery()
    }

    /** Le cuenta al motor (nuevo) todo lo que está elegido. */
    private fun sendAll() {
        val id = brushId(); val rgb = color; val g = gamma
        val sym = studio.sym; val guide = studio.guide; val liq = studio.liq; val onion = film.onion
        val all = brush.mapValues { it.value.copy() }
        rt.post { e ->
            e.tool = id; e.color = rgb; e.gamma = g; e.symmetry = sym; e.guide = guide; e.liquify = liq; e.onion = onion
            e.brushes.putAll(all)
        }
        sendInsets()
    }

    /** El color que se ve alrededor del papel: el de la interfaz, oscura o clara. */
    fun paintStage(rgb: Int) { stage = rgb; rt.post { it.workspace = rgb; it.redraw() } }

    private fun sendInsets() { val (l, t, r, b) = insets; rt.post { if (it.view.setInsets(l, t, r, b)) it.viewChanged() } }
    /** Lo que tapan las barras en cada borde del lienzo, en px (para encajar el dibujo en el espacio libre). */
    fun setInsets(l: Float, t: Float, r: Float, b: Float) { insets = floatArrayOf(l, t, r, b); sendInsets() }

    // ---------- avisos del motor (llegan en el hilo de dibujo) ----------

    override fun onEngine(e: Engine) {
        e.workspace = stage
        e.boxes = store.cels
        film.budget(e)
        // las puntas y texturas propias se leen del disco cuando se pinta con ellas (pueden ser cientos)
        e.tipSource = { k -> brushLib.tip(k) }
        e.grainSource = { k -> brushLib.grain(k) }
        e.overlay = { ov -> shapes.drawOverlay(e, ov) }
        eng = e
        val info = GpuInfo(e.g.renderer, e.g.version, e.g.maxTex, e.g.maskFmt == TexFmt.R16F)
        main.post { gpu = info }
    }
    override fun onEngineFailed(why: String) { main.post { glError = why } }
    override fun onEngineError(t: Throwable) { main.post { say(explain(t, "No se pudo completar eso. Tu dibujo quedó como estaba.")) } }
    override fun onGpuLost() { main.post { sendAll(); docs.reopen() } }
    override fun onBoost(on: Boolean) { main.post { hintOn = on } }
    override fun onState(s: DocInfo) { main.post { docs.state(s) } }
    override fun onThumb(t: Thumb) {
        val ib = Images.bitmap(t.px, t.w, t.h).asImageBitmap()
        main.post { if (t.id == -1) docThumb = ib else thumbs[t.id] = ib }
    }
    override fun onFrameThumb(t: Thumb) {
        val ib = Images.bitmap(t.px, t.w, t.h).asImageBitmap()
        main.post { film.shot(t, ib) }
    }
    override fun onPlaying(p: Playing?) { main.post { film.plays(p) } }
    override fun onToast(msg: String) { main.post { say(msg) } }
    override fun onLiveClosed() = studio.liveClosed()

    // ---------- avisos ----------

    fun tell(title: String, text: String) { notice = Notice(title, text); dialog = "notice" }

    fun say(msg: String) {
        toast = msg
        val at = ++toastAt
        main.postDelayed({ if (toastAt == at) toast = null }, 2600)
    }

    // ---------- en segundo plano ----------

    /** Hace [job] en el hilo del disco (de a uno y en orden) y le da el resultado a [done], ya en el hilo principal. */
    internal fun <T> onDisk(job: () -> T, done: (Result<T>) -> Unit) = store.io.execute {
        val r = runCatching(job)
        r.exceptionOrNull()?.let { Log.e("Trazo", "disco", it) }
        main.post { done(r) }
    }

    /** Lo mismo, avisando si falla ([failed], o algo más exacto si se sabe qué pasó). */
    internal fun onDisk(failed: String, job: () -> Unit) = onDisk(job) { r -> r.exceptionOrNull()?.let { say(explain(it, failed)) } }

    /** Una orden para el dibujo abierto (si no hay ninguno, nada). */
    fun engine(f: (Engine) -> Unit) = rt.post { if (it.ready) f(it) }
    /** Una orden que cambia el dibujo: primero se aplica la forma pendiente. */
    fun act(f: (Engine) -> Unit) { shapes.commit(); engine(f) }
    /** Lo mismo con la capa [id], que pasa a ser la activa. Si mientras tanto dejó de existir, nada: nunca se hace en otra. */
    fun onLayer(id: Int, f: (Engine) -> Unit = {}) = act { e ->
        val i = e.doc.layers.indexOfFirst { it.id == id }
        if (i >= 0) { if (i != e.doc.cur) e.selectLayer(i); f(e) }
    }
    /** Cambia de lugar la capa [id]: queda en [to] (0: la de más abajo). */
    fun moveLayer(id: Int, to: Int) = act { e ->
        val i = e.doc.layers.indexOfFirst { it.id == id }
        if (i >= 0) e.moveLayer(i, to.coerceIn(0, e.doc.layers.size - 1))
    }

    // ---------- elegir herramienta ----------

    /** El pincel de la herramienta [t]. */
    fun brushId(t: String = tool): String = when (t) { "smudge" -> smudgeId; "erase" -> eraseId; else -> paintId }
    /** La herramienta [id] (o el pincel [id]) está activa (para la rueda). */
    fun isActive(id: String) = tool == id || (Brushes.isBrush(id) && tool in Tools.brushes && brushId() == id)

    private fun choose(t: String, id: String) { when (t) { "smudge" -> smudgeId = id; "erase" -> eraseId = id; else -> paintId = id } }
    /** El pincel de ahora pasa al motor. */
    private fun useBrush() { val id = brushId(); rt.post { it.tool = id; it.redraw() } }

    /** Elige el pincel [id] para la herramienta [t] (paint, smudge o erase) y la activa. */
    fun pickBrush(t: String, id: String) {
        choose(t, id)
        if (tool != t) selectTool(t) else useBrush()
        shapes.refresh()
    }

    /** Activa la herramienta [id] (o la que usa el pincel [id], con ese pincel). Lo que estaba a medias con la otra queda aplicado. */
    fun selectTool(id: String) {
        val t = when {
            id == "gotero" -> "pick"
            Brushes.isBrush(id) -> Tools.of(Brushes.def(id).kind).also { choose(it, id) }
            else -> id
        }
        val prev = tool
        if (t != prev) {
            finishTool()
            // lo que se hacía en vivo ya se aplicó: después del cuentagotas se vuelve a pintar
            if (t == "pick") beforePick = prev.takeIf(Tools::lasting) ?: "paint"
            tool = t
            if (Tools.lasting(t)) setPref("tool", t)
        }
        useBrush()
        if (t != prev) when (t) { "transform" -> studio.transformStart(); "liquify" -> studio.liquifyStart() }
    }

    /** Lo que la herramienta de ahora tuviera a medias queda aplicado. */
    private fun finishTool() {
        shapes.commit()
        when (tool) {
            "transform" -> studio.transformFinish(true)
            "adjust" -> studio.adjustFinish(true)
            "liquify" -> studio.liquifyFinish(true)
            "select" -> studio.finishSelection()
        }
    }

    /** Todo lo que esté a medias queda aplicado (antes de salir, exportar o compartir). */
    fun finish() {
        if (tool in Tools.live) selectTool("paint") else finishTool()
        engine { it.finishPending() }
    }

    /** Transformar lo recién colocado (si ya se estaba transformando, se aplica y empieza de nuevo). */
    fun transformNew() {
        if (tool == "transform") { studio.transformFinish(true); studio.transformStart() } else selectTool("transform")
    }

    /** Después del cuentagotas, de vuelta a la herramienta de antes. */
    fun endPick() { if (tool == "pick") selectTool(beforePick) }

    /** Coloca algo en una capa nueva ([run] lo lee y lo pone, en el hilo del disco) y lo deja listo para moverlo. */
    fun place(label: String, failed: String, run: () -> Unit) {
        shapes.commit()
        busy = label
        onDisk(run) { r ->
            busy = null
            r.exceptionOrNull()?.let { say(explain(it, failed)) } ?: transformNew()
        }
    }

    // ---------- color ----------

    fun setColor(c: Int, recentToo: Boolean = false) {
        val rgb = c and 0xFFFFFF
        color = rgb
        rt.post { it.color = rgb }
        if (recentToo) addRecent(rgb)
        shapes.refresh()
    }

    fun setBg(c: Int) { bgColor = c and 0xFFFFFF }
    fun swapColors() { val f = color; setColor(bgColor); setBg(f) }

    fun addRecent(c: Int) {
        recent.remove(c); recent.add(0, c)
        while (recent.size > 24) recent.removeAt(recent.size - 1)
        setPref("recent", JSONArray(recent.toList()).toString())
    }

    // ---------- ajustes de los pinceles ----------

    fun setBrush(id: String, f: (BrushSettings) -> Unit) {
        val b = brush[id]?.copy() ?: return
        f(b)
        putBrush(id, BrushJson.clamp(b))
    }

    /** Un pincel de fábrica, como vino. */
    fun resetBrush(id: String) { if (!brushLib.isMine(id)) putBrush(id, Brushes.def(id).defaults.copy()) }

    private fun putBrush(id: String, b: BrushSettings) {
        if (b == brush[id]) return
        brush[id] = b
        val c = b.copy()
        rt.post { it.brushes[id] = c; it.redraw() }
        if (brushLib.isMine(id)) brushFile.soon() else setPref("br.$id", BrushJson.toJson(b).toString())
        shapes.refresh()
    }

    private fun loadBrush(id: String, d: BrushSettings): BrushSettings =
        pref("br.$id", "").takeIf { it.isNotEmpty() }?.let { s -> runCatching { BrushJson.fromJson(JSONObject(s), d) }.getOrNull() } ?: d.copy()

    // ---------- entrada ----------

    fun changeGamma(g: Float) { gamma = g; rt.post { it.gamma = g } }
    fun saveWheelTools() = setPref("cwT", JSONArray(wheelTools.toList()).toString())

    fun penSeen() {
        if (penSeenNow) return
        penSeenNow = true
        if (finger == "auto") say("S Pen detectado: con el dedo ahora mueves, giras y haces zoom")
    }
    fun fingerDraws() = finger == "draw" || (finger == "auto" && !penSeenNow)

    fun fingerTap(n: Int, x: Float, y: Float) {
        if (screen != Screen.CANVAS || wheelAt != null) return
        when (n) {
            1 -> if (film.playing != null) film.pause()
            2 -> undo()
            3 -> redo()
            else -> if (studio.fourFinger == "full") studio.hideUi = !studio.hideUi else openWheel(x, y)
        }
    }

    fun openWheel(x: Float, y: Float) { shapes.commit(); wheelAt = x to y }

    fun undo() { if (!shapes.undo()) engine { it.undo() } }
    fun redo() { if (shapes.geo == null) engine { it.redo() } }

    // ---------- rendimiento ----------

    /** Enciende o apaga el modo de aceleración por hardware (la actividad pone la frecuencia de la pantalla). */
    fun useHwAccel(on: Boolean) {
        hwAccel = on
        rt.setBoost(on)
        if (!on) hintOn = null
    }

    fun useShowPerf(on: Boolean) {
        showPerf = on
        rt.onPerf = if (on) perfSink else null
        if (on) rt.post { it.redraw() } else { perf = null; penRate = 0 }
    }

    /** Muestras por segundo del lápiz (las cuenta el lienzo mientras se ve el indicador). */
    fun penRateNow(rate: Int) { penRate = rate; penRateAt = SystemClock.uptimeMillis() }

    // ---------- dibujos (ver Documents) ----------

    fun refreshGallery() = docs.refresh()
    fun loadGalleryThumb(d: DrawingMeta) = docs.loadThumb(d)
    fun duplicateDrawings(ids: List<String>) = docs.duplicate(ids)
    fun deleteDrawings(ids: List<String>) = docs.delete(ids)
    fun renameDrawing(id: String, name: String) = docs.rename(id, name)
    /** Un dibujo nuevo. [animated]: ya es una animación. */
    fun newDrawing(w: Int, h: Int, dpi: Float, paper: Int, name: String, animated: Boolean = false) = docs.create(w, h, dpi, paper, name, animated)
    fun openDrawing(id: String) = docs.open(id)
    /** Abre algo que viene de fuera como dibujo nuevo. [run] (en el hilo del disco) devuelve los nombres de las capas dañadas. */
    fun importDoc(label: String, run: () -> List<String>) = docs.import(label, run)
    /** Guarda, cierra el dibujo y va a la galería. */
    fun goHome(then: () -> Unit = {}) = docs.goHome(then)
    /** «Salir sin guardar», cuando no se pudo guardar. */
    fun leaveAnyway() = docs.leaveAnyway()
    fun saveNow(then: (Throwable?) -> Unit = {}) = docs.save(then)
    fun onStop() { if (film.playing != null) film.pause(); docs.onStop() }
    /** Se cierra la app: después de lo que falte guardar (el hilo del disco va en orden), se suelta la GPU. Avisa cuando terminó. */
    fun close(): Future<*> = docs.close()
}
