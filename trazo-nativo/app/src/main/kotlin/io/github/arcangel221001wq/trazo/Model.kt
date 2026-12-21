package io.github.arcangel221001wq.trazo

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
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
import io.github.arcangel221001wq.trazo.engine.BrushKind
import io.github.arcangel221001wq.trazo.engine.BrushSettings
import io.github.arcangel221001wq.trazo.engine.Brushes
import io.github.arcangel221001wq.trazo.engine.DocInfo
import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.EngineListener
import io.github.arcangel221001wq.trazo.engine.Fill
import io.github.arcangel221001wq.trazo.engine.PenPoint
import io.github.arcangel221001wq.trazo.engine.Thumb
import io.github.arcangel221001wq.trazo.engine.selectCommit
import io.github.arcangel221001wq.trazo.gl.RenderThread
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.hypot

/** Una herramienta de la barra: id (el mismo de la versión web), nombre e ícono. */
class ToolDef(val id: String, val name: String, val icon: String)

object Tools {
    val all = listOf(
        ToolDef("pincel", "Pincel", "brush"), ToolDef("pluma", "Pluma G", "nib"), ToolDef("lapiz", "Lápiz", "pencil"),
        ToolDef("rotulador", "Rotulador", "marker"), ToolDef("aero", "Aerógrafo", "air"), ToolDef("borrador", "Borrador", "eraser"),
        ToolDef("dedo", "Dedo", "smudge"), ToolDef("cubeta", "Bote de pintura", "bucket"), ToolDef("gotero", "Cuentagotas", "picker"),
        ToolDef("vertices", "Vértices", "vtx"), ToolDef("frect", "Rectángulo", "frect"), ToolDef("fell", "Elipse", "fell"),
        ToolDef("flinea", "Línea", "fline"), ToolDef("fpoli", "Polígono", "fpoli"),
        ToolDef("mano", "Mano", "hand"), ToolDef("rotvista", "Rotar vista", "rotview"), ToolDef("zoom", "Zoom", "zoom"),
    )
    private val byId = all.associateBy { it.id }
    fun def(id: String) = byId[id] ?: all[1]
    val shapes = setOf("frect", "fell", "flinea", "fpoli")
}

enum class Screen { GALLERY, CANVAS }

/**
 * El estado de la app que ve la interfaz (Compose) y el puente con el motor, que vive en el hilo de dibujo.
 * Todo lo que cambia aquí se hace en el hilo principal; al motor se le manda con rt.post.
 */
class AppModel(val ctx: Context) : EngineListener {
    val main = Handler(Looper.getMainLooper())
    private val prefs = ctx.getSharedPreferences("trazo", Context.MODE_PRIVATE)
    val store = Store(ctx)
    fun pref(k: String, d: String) = prefs.getString(k, d) ?: d
    fun prefF(k: String, d: Float) = prefs.getFloat(k, d)
    fun prefB(k: String, d: Boolean) = prefs.getBoolean(k, d)
    fun prefI(k: String, d: Int) = prefs.getInt(k, d)
    val rt = RenderThread(this, { e -> onEngine(e) }) { msg -> main.post { glError = msg } }
    val shapes = ShapeTool(this)
    var dp = ctx.resources.displayMetrics.density
    /** El motor (lo crea el hilo de dibujo). Desde aquí solo se leen valores publicados, como screenM. */
    @Volatile var eng: Engine? = null
        private set

    // ---------- estado visible ----------
    var screen by mutableStateOf(Screen.GALLERY)
    var doc by mutableStateOf<DocInfo?>(null)
    val thumbs = mutableStateMapOf<Int, ImageBitmap>()
    var docThumb by mutableStateOf<ImageBitmap?>(null)
    /**
     * Herramienta activa: paint, smudge, erase (cada una con su pincel), select, transform, adjust, pick, cubeta,
     * vertices, las formas, mano…
     */
    var tool by mutableStateOf(migrateTool(prefs.getString("tool", "paint") ?: "paint"))
    /** Pincel de cada herramienta (pintar, difuminar, borrar): cualquiera de la biblioteca. */
    var paintId by mutableStateOf(prefs.getString("pid", null) ?: prefs.getString("tool", "pluma")?.takeIf { Brushes.isBrush(it) && Brushes.def(it).kind == BrushKind.PAINT } ?: "pluma")
    var smudgeId by mutableStateOf(prefs.getString("sid", "dedo") ?: "dedo")
    var eraseId by mutableStateOf(prefs.getString("eid", "borrador") ?: "borrador")
    /** Herramienta a la que se vuelve después del cuentagotas. */
    private var beforePick = "paint"
    /** El último pincel elegido (Vértices pinta con él). */
    var lastBrush = prefs.getString("lastBrush", "pluma") ?: "pluma"
        private set
    var color by mutableIntStateOf(prefs.getInt("color", 0x24242A))
    var bgColor by mutableIntStateOf(prefs.getInt("bg", 0xFFFFFF))
    val brush = mutableStateMapOf<String, BrushSettings>()
    val recent = mutableStateListOf<Int>()
    var toast by mutableStateOf<String?>(null)
    private var toastAt = 0L
    var panel by mutableStateOf(true)
    /** Pestaña del panel lateral: "layers" o "brushes". */
    var sideTab by mutableStateOf("layers")
    /** Capa a renombrar (diálogo). */
    var renameLayerId by mutableIntStateOf(-1)
    /** Dibujo de la galería con el que se trabaja (renombrar, borrar). */
    var galleryTarget by mutableStateOf<DrawingMeta?>(null)
    val galleryThumbs = mutableStateMapOf<String, ImageBitmap>()
    var fullscreen by mutableStateOf(prefs.getBoolean("full", false))
    /** El selector de color del panel, abierto o plegado (así caben más capas). */
    var colorOpen by mutableStateOf(prefs.getBoolean("colOpen", true))
    var menu by mutableStateOf<String?>(null)
    var dialog by mutableStateOf<String?>(null)
    var wheelAt by mutableStateOf<Pair<Float, Float>?>(null)
    var finger by mutableStateOf(prefs.getString("finger", "auto") ?: "auto")
    var penSeenNow by mutableStateOf(prefs.getBoolean("penSeen", false))
    var palmReject by mutableStateOf(prefs.getBoolean("palm", true))
    var penButton by mutableStateOf(prefs.getString("penBtn", "pick") ?: "pick")
    var gamma by mutableFloatStateOf(prefs.getFloat("gamma", 1f))
    var symmetry by mutableStateOf(false)
    var quickShapes by mutableStateOf(prefs.getBoolean("qs", true))
    val gallery = mutableStateListOf<DrawingMeta>()
    var busy by mutableStateOf<String?>(null)
    var saved by mutableStateOf(true)
    var zoomText by mutableStateOf("")
    var glError by mutableStateOf<String?>(null)
    /** Opciones del bote de pintura. */
    var fillTol by mutableIntStateOf(prefs.getInt("fTol", 25))
    var fillAll by mutableStateOf(prefs.getBoolean("fAll", true))
    var fillCont by mutableStateOf(prefs.getBoolean("fCont", true))
    /** Opciones de formas. */
    var shFill by mutableStateOf(prefs.getBoolean("shFill", false))
    var shWidth by mutableFloatStateOf(prefs.getFloat("shW", 8f))
    var shSides by mutableIntStateOf(prefs.getInt("shSides", 6))
    /** Rueda de color: tamaño (%) y herramientas del anillo. */
    var wheelSize by mutableIntStateOf(prefs.getInt("cwS", 100))
    val wheelTools = mutableStateListOf<String>()
    var wheelMode by mutableStateOf(prefs.getString("cwm", "sw") ?: "sw")
    /** Selección, transformar, ajustes, guías y preferencias nuevas. */
    val studio = Studio(this)
    /** Versión que cambia con cada cuadro de estado (para animaciones de la interfaz). */
    var stateTick by mutableLongStateOf(0L)

    init {
        for (b in Brushes.all) brush[b.id] = loadBrush(b.id, b.defaults)
        prefs.getString("recent", null)?.let { s -> runCatching { val a = JSONArray(s); for (i in 0 until minOf(a.length(), 24)) recent.add(a.getInt(i)) } }
        val wt = prefs.getString("cwT", null)
        if (wt != null) runCatching { val a = JSONArray(wt); for (i in 0 until a.length()) wheelTools.add(a.getString(i)) }
        else wheelTools.addAll(listOf("pincel", "pluma", "lapiz", "rotulador", "aero", "borrador", "dedo", "cubeta", "gotero", "vertices"))
        rt.start()
        refreshGallery()
    }

    private fun onEngine(e: Engine) {
        eng = e
        e.tool = brushId(); e.color = color; e.gamma = gamma; e.workspace = 0x17181B
        e.symmetry = studio.sym; e.guide = studio.guide
        for ((k, v) in brush) e.brushes[k] = v.copy()
        e.overlay = { ov -> shapes.drawOverlay(e, ov) }
    }

    // ---------- avisos del motor (hilo de dibujo) ----------
    override fun onState(s: DocInfo) {
        main.post {
            val first = doc?.id != s.id
            doc = s; stateTick++
            studio.hasSel = s.hasSel
            zoomText = "${(s.zoom * 100).toInt()} %"
            if (!first && saved) { saved = false }
            scheduleSave()
            if (first) { thumbs.clear() }
        }
    }

    override fun onThumb(t: Thumb) {
        val bm = Bitmap.createBitmap(t.w, t.h, Bitmap.Config.ARGB_8888)
        t.px.position(0); bm.copyPixelsFromBuffer(t.px)
        val ib = bm.asImageBitmap()
        main.post { if (t.id == -1) docThumb = ib else thumbs[t.id] = ib }
    }

    override fun onToast(msg: String) { main.post { say(msg) } }

    fun say(msg: String) {
        toast = msg
        val at = ++toastAt
        main.postDelayed({ if (toastAt == at) toast = null }, 2600)
    }

    // ---------- herramientas y color ----------
    private fun migrateTool(t: String): String = when {
        Brushes.isBrush(t) -> when (Brushes.def(t).kind) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; else -> "paint" }
        t == "gotero" -> "paint"
        t in setOf("select", "transform", "adjust", "pick") -> "paint"
        else -> t
    }

    /** El pincel de la herramienta [t]. */
    fun brushId(t: String = tool): String = when (t) { "smudge" -> smudgeId; "erase" -> eraseId; else -> paintId }
    fun kindOf(t: String): BrushKind = when (t) { "smudge" -> BrushKind.SMUDGE; "erase" -> BrushKind.ERASE; else -> BrushKind.PAINT }
    fun lastPaintTool() = "paint"
    /** La herramienta [id] (o el pincel [id]) está activa (para la rueda). */
    fun isActive(id: String) = tool == id || (Brushes.isBrush(id) && tool in setOf("paint", "smudge", "erase") && brushId() == id)

    /** Elige el pincel [id] para la herramienta [t] (paint, smudge o erase) y la activa. */
    fun pickBrush(t: String, id: String) {
        when (t) { "smudge" -> { smudgeId = id; setPref("sid", id) }; "erase" -> { eraseId = id; setPref("eid", id) }; else -> { paintId = id; setPref("pid", id); lastBrush = id; setPref("lastBrush", id) } }
        if (tool != t) selectTool(t) else rt.post { it.tool = id; it.redraw() }
        shapes.refresh()
    }

    fun selectTool(t0: String, keepAdjust: Boolean = false) {
        var t = t0
        if (Brushes.isBrush(t)) {
            val k = Brushes.def(t).kind
            t = when (k) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; else -> "paint" }
            when (t) { "erase" -> { eraseId = t0; setPref("eid", t0) }; "smudge" -> { smudgeId = t0; setPref("sid", t0) }; else -> { paintId = t0; setPref("pid", t0) } }
        }
        if (t == "gotero") t = "pick"
        val prev = tool
        if (prev == t) { rt.post { it.tool = brushId(); it.redraw() }; return }
        shapes.commit()
        if (prev == "transform") studio.transformFinish(true)
        if (prev == "adjust" && !keepAdjust) studio.adjustFinish(true)
        if (prev == "select") { if (studio.selPts.size >= 3) studio.closePolygon(); studio.selPts.clear(); studio.selRect = null; rt.post { e -> e.selectCommit() } }
        if (t == "pick") beforePick = if (prev == "pick") beforePick else prev
        tool = t
        if (t != "pick" && t != "transform" && t != "adjust") prefs.edit().putString("tool", t).apply()
        if (t == "paint") { lastBrush = paintId; setPref("lastBrush", paintId) }
        val bid = brushId(t)
        rt.post { it.tool = bid; it.redraw() }
        if (t == "transform") studio.transformStart()
    }

    /** Transformar lo recién colocado (si ya se estaba transformando, se aplica y empieza de nuevo). */
    fun transformNew() {
        if (tool == "transform") { studio.transformFinish(true); studio.transformStart() } else selectTool("transform")
    }

    /** Después del cuentagotas, de vuelta a la herramienta de antes. */
    fun endPick() { if (tool == "pick") selectTool(beforePick.takeIf { it != "pick" } ?: "paint") }

    fun setColor(c: Int, recentToo: Boolean = false) {
        color = c and 0xFFFFFF
        prefs.edit().putInt("color", color).apply()
        rt.post { it.color = color }
        if (recentToo) addRecent(color)
        shapes.recolor()
    }

    fun setBg(c: Int) { bgColor = c and 0xFFFFFF; prefs.edit().putInt("bg", bgColor).apply() }
    fun swapColors() { val f = color; setColor(bgColor); setBg(f) }

    fun addRecent(c: Int) {
        recent.remove(c); recent.add(0, c)
        while (recent.size > 24) recent.removeAt(recent.size - 1)
        prefs.edit().putString("recent", JSONArray(recent.toList()).toString()).apply()
    }

    /** Ajustes del pincel [id] (o del activo). */
    fun brushOf(id: String = brushId()): BrushSettings? = brush[id]

    fun setBrush(id: String, f: (BrushSettings) -> Unit) {
        val b = brush[id]?.copy() ?: return
        f(b)
        b.size = b.size.coerceIn(1f, 500f); b.opacity = b.opacity.coerceIn(0f, 1f); b.hardness = b.hardness.coerceIn(0f, 1f)
        b.flow = b.flow.coerceIn(.01f, 1f); b.smoothing = b.smoothing.coerceIn(0f, 100f); b.spacing = b.spacing.coerceIn(.01f, 2f)
        brush[id] = b
        val c = b.copy()
        rt.post { it.brushes[id] = c; it.redraw() }
        saveBrush(id, b)
        shapes.refresh()
    }

    fun resetBrush(id: String) { val d = Brushes.def(id).defaults.copy(); brush[id] = d; rt.post { it.brushes[id] = d.copy() }; saveBrush(id, d) }

    private fun saveBrush(id: String, b: BrushSettings) {
        val o = JSONObject()
        o.put("size", b.size.toDouble()); o.put("op", b.opacity.toDouble()); o.put("hard", b.hardness.toDouble()); o.put("flow", b.flow.toDouble())
        o.put("smooth", b.smoothing.toDouble()); o.put("pS", b.pressureSize); o.put("pO", b.pressureOpacity); o.put("min", b.minSize.toDouble())
        o.put("sp", b.spacing.toDouble()); o.put("jit", b.jitter.toDouble())
        o.put("gr", b.grain.toDouble()); o.put("grS", b.grainScale.toDouble()); o.put("rnd", b.roundness.toDouble()); o.put("ang", b.angle.toDouble())
        prefs.edit().putString("br.$id", o.toString()).apply()
    }

    private fun loadBrush(id: String, d: BrushSettings): BrushSettings {
        val s = prefs.getString("br.$id", null) ?: return d.copy()
        return runCatching {
            val o = JSONObject(s)
            BrushSettings(o.optDouble("size", d.size.toDouble()).toFloat(), o.optDouble("op", d.opacity.toDouble()).toFloat(),
                o.optDouble("hard", d.hardness.toDouble()).toFloat(), o.optDouble("flow", d.flow.toDouble()).toFloat(),
                o.optDouble("smooth", d.smoothing.toDouble()).toFloat(), o.optBoolean("pS", d.pressureSize), o.optBoolean("pO", d.pressureOpacity),
                o.optDouble("min", d.minSize.toDouble()).toFloat(), o.optDouble("sp", d.spacing.toDouble()).toFloat(), o.optDouble("jit", d.jitter.toDouble()).toFloat(),
                o.optDouble("gr", d.grain.toDouble()).toFloat(), o.optDouble("grS", d.grainScale.toDouble()).toFloat(),
                o.optDouble("rnd", d.roundness.toDouble()).toFloat(), o.optDouble("ang", d.angle.toDouble()).toFloat())
        }.getOrElse { d.copy() }
    }

    fun setPref(k: String, v: Any) {
        val ed = prefs.edit()
        when (v) { is Boolean -> ed.putBoolean(k, v); is Int -> ed.putInt(k, v); is Float -> ed.putFloat(k, v); is String -> ed.putString(k, v) }
        ed.apply()
    }

    fun changeGamma(g: Float) { gamma = g; setPref("gamma", g); rt.post { it.gamma = g } }
    fun saveWheelTools() = setPref("cwT", JSONArray(wheelTools.toList()).toString())

    // ---------- entrada ----------
    fun penSeen() { if (!penSeenNow) { penSeenNow = true; setPref("penSeen", true); if (finger == "auto") say("S Pen detectado: con el dedo ahora mueves, giras y haces zoom") } }
    fun fingerDraws() = finger == "draw" || (finger == "auto" && !penSeenNow)
    fun closePopups() { if (menu != null) main.post { menu = null } }

    fun fingerTap(n: Int, x: Float, y: Float) {
        if (screen != Screen.CANVAS || wheelAt != null) return
        when (n) {
            2 -> undo()
            3 -> redo()
            else -> if (studio.fourFinger == "full") studio.hideUi = !studio.hideUi else openWheel(x, y)
        }
    }

    fun openWheel(x: Float, y: Float) { shapes.commit(); wheelAt = x to y }

    /** Qué hace el lápiz ahora. */
    fun penHandler(eraser: Boolean, button: Boolean, x: Float, y: Float): PenHandler? {
        if (button && penButton == "pick") return PickHandler(this, temporary = true)
        if (studio.adjustingDrop()) return null
        if (!eraser) shapes.editHandler(x, y)?.let { return it }
        if (eraser) return BrushHandler(this, eraseId, BrushKind.ERASE)
        val t = tool
        return when (t) {
            "paint", "smudge", "erase" -> BrushHandler(this, brushId(t), kindOf(t))
            "pick" -> PickHandler(this, temporary = false)
            "select" -> SelectHandler(this)
            "transform" -> TransformHandler(this)
            "adjust" -> AdjustHandler(this)
            "cubeta" -> FillHandler(this)
            "mano" -> PanHandler(this)
            "rotvista" -> RotateHandler(this)
            "zoom" -> ZoomHandler(this)
            else -> if (t == "vertices" || t in Tools.shapes) shapes.handler(t) else null
        }
    }

    fun changeSymmetry(on: Boolean) { symmetry = on; studio.setSymmetry(if (on) io.github.arcangel221001wq.trazo.engine.Symmetry(1) else io.github.arcangel221001wq.trazo.engine.Symmetry.OFF) }

    /** Para cambios en las capas y el documento: primero se aplica la forma pendiente. */
    fun act(f: (Engine) -> Unit) { shapes.commit(); rt.post(f) }

    /** Miniatura de un dibujo de la galería (se lee del disco una vez). */
    fun loadGalleryThumb(d: DrawingMeta) {
        val key = d.id + ":" + d.updated
        if (galleryThumbs.containsKey(key) || d.thumb == null) return
        store.io.execute {
            val bm = runCatching { android.graphics.BitmapFactory.decodeFile(d.thumb.path) }.getOrNull() ?: return@execute
            val ib = bm.asImageBitmap()
            main.post { galleryThumbs[key] = ib }
        }
    }

    // ---------- historial y capas ----------
    fun undo() { if (shapes.undo()) return; rt.post { it.undo() } }
    fun redo() { if (shapes.geo != null) return; rt.post { it.redo() } }
    fun engine(f: (Engine) -> Unit) = rt.post(f)

    // ---------- documentos ----------
    fun refreshGallery() {
        store.io.execute {
            val l = store.list()
            main.post { gallery.clear(); gallery.addAll(l) }
        }
    }

    fun newDrawing(w: Int, h: Int, dpi: Float, paper: Int, name: String) {
        val id = store.newId()
        saveNowThen {
            rt.post { it.newDoc(w, h, dpi, paper, name, id); it.view.fit(w, h) }
            main.post { thumbs.clear(); docThumb = null; screen = Screen.CANVAS; saved = false; scheduleSave(800) }
        }
    }

    fun openDrawing(id: String) {
        busy = "Abriendo…"
        saveNowThen {
            store.open(id, rt) { ok ->
                main.post {
                    busy = null
                    if (ok) { thumbs.clear(); screen = Screen.CANVAS; saved = true } else say("No se pudo abrir el dibujo")
                }
            }
        }
    }

    /**
     * Abre un dibujo nuevo que viene de fuera (una imagen o un .trazo): primero guarda el actual. [run] importa y
     * avisa con un error o null.
     */
    fun importDoc(label: String, run: (done: (String?) -> Unit) -> Unit) {
        shapes.commit()
        busy = label
        saveNowThen {
            run { err ->
                main.post {
                    busy = null
                    if (err != null) say(err)
                    else { thumbs.clear(); docThumb = null; screen = Screen.CANVAS; saved = false; scheduleSave(800) }
                }
            }
        }
    }

    fun goHome() {
        shapes.commit()
        saveNowThen { main.post { screen = Screen.GALLERY; refreshGallery() } }
    }

    private var saveSeq = 0
    private val saveRun = Runnable { saveNow() }

    /** Guardado automático: un rato después del último cambio. */
    fun scheduleSave(delay: Long = 2500) {
        if (screen != Screen.CANVAS) return
        main.removeCallbacks(saveRun)
        main.postDelayed(saveRun, delay)
    }

    fun saveNow(then: (() -> Unit)? = null) {
        main.removeCallbacks(saveRun)
        val seq = ++saveSeq
        store.save(rt) { ok ->
            main.post { if (seq == saveSeq && ok) saved = true; then?.invoke() }
        }
    }

    /** Guarda (si hay un dibujo abierto) y después sigue. */
    private fun saveNowThen(next: () -> Unit) {
        if (doc == null || screen != Screen.CANVAS) { next(); return }
        saveNow { store.io.execute(next) }
    }

    fun onStop() { if (screen == Screen.CANVAS) { shapes.commit(); saveNow { refreshGallery() } } }

    /** Se cierra la app: después de lo que falte guardar (el hilo de disco va en orden), se suelta la GPU. */
    fun close() { main.removeCallbacks(saveRun); store.io.execute { rt.shutdown() } }
}

// ---------- lo que hace el lápiz con cada herramienta ----------

/** Pinceles, borrador y dedo. Con «formas rápidas», mantener el lápiz quieto al final convierte el trazo en una forma. */
class BrushHandler(private val m: AppModel, private val id: String, private val kind: BrushKind = Brushes.def(id).kind) : PenHandler {
    private val pts = ArrayList<PenPoint>()
    private var lastMove = 0L
    private var holdX = 0f
    private var holdY = 0f
    private val hold = Runnable { m.shapes.fromStroke(id, pts.toList()) }

    override fun down(x: Float, y: Float, p: Float, t: Long) {
        m.shapes.commit()
        pts.clear(); pts.add(PenPoint(x, y, p, t))
        holdX = x; holdY = y
        m.rt.post { it.strokeBegin(x, y, p, t, id, kind) }
        armHold()
    }

    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val last = pts.last()
        // la forma ya está hecha y el lápiz sigue abajo: girar y escalar
        if (m.shapes.ownsStroke) { m.shapes.holdMove(last.x, last.y); return }
        this.pts.addAll(pts)
        if (hypot(last.x - holdX, last.y - holdY) > 4 * m.dp) { holdX = last.x; holdY = last.y; armHold() }
        m.rt.post { e ->
            for (q in pts) e.strokeMove(q.x, q.y, q.p, q.t)
            e.strokePredict(pred)
        }
    }

    private fun armHold() {
        m.main.removeCallbacks(hold)
        if (m.quickShapes && kind != BrushKind.SMUDGE && pts.size >= 1) m.main.postDelayed(hold, 520)
    }

    override fun up(x: Float, y: Float, t: Long) {
        m.main.removeCallbacks(hold)
        if (m.shapes.ownsStroke) { m.shapes.strokeUp(); return }
        m.rt.post { it.strokeEnd() }
        if (kind == BrushKind.PAINT) m.addRecent(m.color)
    }

    override fun cancel() { m.main.removeCallbacks(hold); m.shapes.cancelStroke(); m.rt.post { it.strokeCancel() } }
}

/** Cuentagotas: toma el color mientras se arrastra. */
class PickHandler(private val m: AppModel, private val temporary: Boolean) : PenHandler {
    private var got: Int? = null
    private fun pick(x: Float, y: Float) {
        m.studio.loupe = x to y
        m.rt.post { e -> val c = e.pickAt(x, y); if (c != null) m.main.post { got = c; m.setColor(c) } }
    }
    override fun down(x: Float, y: Float, p: Float, t: Long) { m.studio.loupeOld = m.color; pick(x, y) }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) { val q = pts.last(); pick(q.x, q.y) }
    override fun up(x: Float, y: Float, t: Long) {
        m.main.postDelayed({ got?.let { m.addRecent(it) }; m.studio.loupe = null; if (!temporary) m.endPick() }, 60)
    }
    override fun cancel() { m.studio.loupe = null }
}

/** Bote de pintura: rellena al tocar. */
class FillHandler(private val m: AppModel) : PenHandler {
    override fun down(x: Float, y: Float, p: Float, t: Long) {}
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {}
    override fun up(x: Float, y: Float, t: Long) {
        m.shapes.commit()
        val c = m.color; val tol = m.fillTol; val all = m.fillAll; val cont = m.fillCont
        m.rt.post { e -> Fill.at(e, e.view.toDocX(x, y), e.view.toDocY(x, y), c, tol, all, cont) }
        m.addRecent(c)
    }
    override fun cancel() {}
}

/** Mano: mueve la vista. */
class PanHandler(private val m: AppModel) : PenHandler {
    private var lx = 0f; private var ly = 0f
    override fun down(x: Float, y: Float, p: Float, t: Long) { lx = x; ly = y }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q = pts.last(); val dx = q.x - lx; val dy = q.y - ly; lx = q.x; ly = q.y
        m.rt.post { it.view.pan(dx, dy); it.viewChanged() }
    }
    override fun up(x: Float, y: Float, t: Long) {}
    override fun cancel() {}
}

/** Rotar vista: arrastrar alrededor del centro (se ajusta cada 15°). */
class RotateHandler(private val m: AppModel) : PenHandler {
    private var a0 = 0f
    private var r0 = 0f
    private var cx = 0f
    private var cy = 0f
    private var docX = 0f
    private var docY = 0f
    override fun down(x: Float, y: Float, p: Float, t: Long) {
        m.rt.post { e ->
            cx = e.view.sw / 2f; cy = e.view.sh / 2f
            docX = e.view.toDocX(cx, cy); docY = e.view.toDocY(cx, cy)
            a0 = atan2(y - cy, x - cx); r0 = e.view.r
        }
    }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q = pts.last()
        m.rt.post { e ->
            var r = r0 + atan2(q.y - cy, q.x - cx) - a0
            val step = (Math.PI / 12).toFloat()
            val snapped = Math.round(r / step) * step
            if (kotlin.math.abs(r - snapped) < .05f) r = snapped
            e.view.r = r; e.view.anchor(docX, docY, cx, cy); e.viewChanged()
        }
    }
    override fun up(x: Float, y: Float, t: Long) {}
    override fun cancel() {}
}

/** Zoom: tocar acerca; arrastrar a la derecha o a la izquierda acerca o aleja. */
class ZoomHandler(private val m: AppModel) : PenHandler {
    private var x0 = 0f; private var y0 = 0f; private var s0 = 1f; private var moved = false
    private var docX = 0f; private var docY = 0f
    override fun down(x: Float, y: Float, p: Float, t: Long) {
        x0 = x; y0 = y; moved = false
        m.rt.post { e -> s0 = e.view.s; docX = e.view.toDocX(x, y); docY = e.view.toDocY(x, y) }
    }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q = pts.last(); val dx = q.x - x0
        if (kotlin.math.abs(dx) > 6 * m.dp) moved = true
        if (!moved) return
        m.rt.post { e -> e.view.s = (s0 * kotlin.math.exp(dx / (150f * m.dp))).coerceIn(.02f, 40f); e.view.anchor(docX, docY, x0, y0); e.viewChanged() }
    }
    override fun up(x: Float, y: Float, t: Long) { if (!moved) m.rt.post { e -> e.view.zoomAt(x, y, 1.5f); e.viewChanged() } }
    override fun cancel() {}
}
