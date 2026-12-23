package io.github.arcangel221001wq.trazo

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import io.github.arcangel221001wq.trazo.engine.Abr
import io.github.arcangel221001wq.trazo.engine.AbrConvert
import io.github.arcangel221001wq.trazo.engine.BrushKind
import io.github.arcangel221001wq.trazo.engine.BrushSettings
import io.github.arcangel221001wq.trazo.engine.Brushes
import io.github.arcangel221001wq.trazo.engine.DocInfo
import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.EngineListener
import io.github.arcangel221001wq.trazo.engine.Fill
import io.github.arcangel221001wq.trazo.engine.PenPoint
import io.github.arcangel221001wq.trazo.engine.TexFmt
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
    /** Pinceles propios (se cargan antes que todo lo demás: el pincel elegido puede ser uno de ellos). */
    val brushLib = BrushLib(ctx)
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

    // ---------- aceleración por hardware ----------
    /**
     * Modo de aceleración por hardware: la pantalla a su frecuencia más alta, el procesador al ritmo de la pantalla y
     * las lecturas de la GPU (guardar, miniaturas) sin esperarla.
     */
    var hwAccel by mutableStateOf(prefs.getBoolean("hwAcc", false))
        private set
    /** El indicador de rendimiento sobre el lienzo (Hz, cuadros por segundo, milisegundos por cuadro, lápiz). */
    var showPerf by mutableStateOf(prefs.getBoolean("perf", false))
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
    var gpu by mutableStateOf<GpuInfo?>(null)
    /** La vista (zoom, giro, volteo) va aparte de [doc]: así mover la vista no vuelve a armar los paneles en cada cuadro. */
    var viewZoom by mutableFloatStateOf(1f)
    var viewRot by mutableFloatStateOf(0f)
    var viewFlip by mutableStateOf(false)
    private val perfSink: (Perf) -> Unit = { p -> main.post { perf = p; perfAt = SystemClock.uptimeMillis() } }
    /** Opciones del bote de pintura. */
    var fillTol by mutableIntStateOf(prefs.getInt("fTol", 25))
    var fillAll by mutableStateOf(prefs.getBoolean("fAll", true))
    var fillCont by mutableStateOf(prefs.getBoolean("fCont", true))
    /** Opciones de formas. */
    var shFill by mutableStateOf(prefs.getBoolean("shFill", false))
    var shWidth by mutableFloatStateOf(prefs.getFloat("shW", 8f))
    var shSides by mutableIntStateOf(prefs.getInt("shSides", 6))
    /** Extremos de las formas abiertas en punta (si no, redondos). */
    var shPointed by mutableStateOf(prefs.getBoolean("shPt", false))
    /** Vértices: los nuevos pasan en curva (si no, hacen punta). */
    var vtxCurve by mutableStateOf(prefs.getBoolean("vtxCv", false))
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
        for (c in brushLib.list) brush[c.id] = brushLib.loaded[c.id]?.copy() ?: BrushLib.BASE.copy()
        // puntas y texturas que ya no usa ningún pincel (p. ej. de una importación que no terminó), y sus copias
        brushLib.dropUnused(imagesInUse(), store.io)
        store.io.execute { java.io.File(ctx.cacheDir, "importar").listFiles()?.forEach { it.delete() } }
        // un pincel propio que ya no existe: de vuelta a los de siempre
        if (!Brushes.isBrush(paintId)) paintId = "pluma"
        if (!Brushes.isBrush(smudgeId)) smudgeId = "dedo"
        if (!Brushes.isBrush(eraseId)) eraseId = "borrador"
        if (!Brushes.isBrush(lastBrush)) lastBrush = "pluma"
        prefs.getString("recent", null)?.let { s -> runCatching { val a = JSONArray(s); for (i in 0 until minOf(a.length(), 24)) recent.add(a.getInt(i)) } }
        val wt = prefs.getString("cwT", null)
        if (wt != null) runCatching { val a = JSONArray(wt); for (i in 0 until a.length()) wheelTools.add(a.getString(i)) }
        else wheelTools.addAll(listOf("pincel", "pluma", "lapiz", "rotulador", "aero", "borrador", "dedo", "cubeta", "gotero", "vertices"))
        rt.ctx = ctx
        rt.onBoost = { ok -> main.post { hintOn = ok } }
        if (showPerf) rt.onPerf = perfSink
        rt.start()
        rt.setBoost(hwAccel)
        refreshGallery()
    }

    /** Enciende o apaga el modo de aceleración por hardware (la actividad pone la frecuencia de la pantalla). */
    fun useHwAccel(on: Boolean) {
        hwAccel = on; setPref("hwAcc", on)
        rt.setBoost(on)
        if (!on) hintOn = null
    }

    fun useShowPerf(on: Boolean) {
        showPerf = on; setPref("perf", on)
        rt.onPerf = if (on) perfSink else null
        if (!on) { perf = null; penRate = 0 }
        else rt.post { it.redraw() }
    }

    /** Muestras por segundo del lápiz (las cuenta el lienzo mientras se ve el indicador). */
    fun penRateNow(rate: Int) { penRate = rate; penRateAt = SystemClock.uptimeMillis() }

    private fun onEngine(e: Engine) {
        eng = e
        val gi = GpuInfo(e.g.renderer, e.g.version, e.g.maxTex, e.g.maskFmt == TexFmt.R16F)
        main.post { gpu = gi }
        e.tool = brushId(); e.color = color; e.gamma = gamma; e.workspace = 0x17181B
        e.symmetry = studio.sym; e.guide = studio.guide
        for ((k, v) in brush) e.brushes[k] = v.copy()
        // las puntas y texturas propias se leen del disco cuando se pinta con ellas (pueden ser cientos)
        e.tipSource = { k -> brushLib.tip(k) }
        e.grainSource = { k -> brushLib.grain(k) }
        e.overlay = { ov -> shapes.drawOverlay(e, ov) }
    }

    // ---------- avisos del motor (hilo de dibujo) ----------
    override fun onState(s: DocInfo) {
        main.post {
            val old = doc
            val first = old?.id != s.id
            // si solo se movió la vista, «doc» queda igual: los paneles y las capas no se vuelven a armar en cada cuadro
            if (old == null || old != s.copy(zoom = old.zoom, rotation = old.rotation, flipped = old.flipped)) doc = s
            viewZoom = s.zoom; viewRot = s.rotation; viewFlip = s.flipped
            stateTick++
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

    /** Un aviso con título y explicación (p. ej. por qué no se pudo importar un archivo y qué hacer). */
    class Notice(val title: String, val text: String)
    var notice by mutableStateOf<Notice?>(null)

    fun tell(title: String, text: String) {
        notice = Notice(title, text)
        dialog = "notice"
    }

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
        BrushJson.clamp(b)
        if (b == brush[id]) return
        brush[id] = b
        val c = b.copy()
        rt.post { it.brushes[id] = c; it.redraw() }
        saveBrush(id, b)
        shapes.refresh()
    }

    fun resetBrush(id: String) {
        if (brushLib.isMine(id)) return
        val d = Brushes.def(id).defaults.copy(); brush[id] = d; rt.post { it.brushes[id] = d.copy(); it.redraw() }; saveBrush(id, d)
        shapes.refresh()
    }

    private fun saveBrush(id: String, b: BrushSettings) {
        if (brushLib.isMine(id)) { saveMine(); return }
        prefs.edit().putString("br.$id", BrushJson.toJson(b).toString()).apply()
    }

    private fun loadBrush(id: String, d: BrushSettings): BrushSettings {
        val s = prefs.getString("br.$id", null) ?: return d.copy()
        return runCatching { BrushJson.fromJson(JSONObject(s), d) }.getOrElse { d.copy() }
    }

    // ---------- pinceles propios ----------

    /** El pincel que se está editando en el editor de pinceles. */
    var editBrush by mutableStateOf<String?>(null)
    /** Al cancelar «Eliminar», se vuelve al editor (si se abrió desde ahí). */
    var brushDelBack = false
    /** La última imagen elegida como punta (para «Invertir») y si se usó al revés. */
    var tipUri by mutableStateOf<android.net.Uri?>(null)
    var tipInverted by mutableStateOf(false)
    /** La punta que salió de [tipUri]: «Invertir» solo se ofrece en el pincel que la usa. */
    var tipKey by mutableStateOf<String?>(null)

    /** Guarda la lista de pinceles propios (en el hilo de archivos, con los ajustes de ahora). */
    private fun saveMine() {
        val snap = brushLib.list.map { it to (brush[it.id] ?: BrushLib.BASE).copy() }
        store.io.execute { runCatching { brushLib.save(snap) } }
    }

    private fun addMine(name: String, kind: BrushKind, s: BrushSettings, select: Boolean): String {
        val id = brushLib.newId()
        val b = MyBrush(id, brushLib.freeName(name), kind)
        val st = BrushJson.clamp(s.copy())
        brushLib.add(b, st)
        brush[id] = st
        val c = st.copy()
        rt.post { it.brushes[id] = c }
        saveMine()
        if (select) pickBrush(toolFor(kind), id)
        return id
    }

    private fun toolFor(k: BrushKind) = when (k) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; else -> "paint" }

    /** «Crear pincel»: uno redondo y sencillo, para la herramienta de ahora, y se abre el editor. */
    fun createBrush() {
        val k = when (tool) { "erase" -> BrushKind.ERASE; "smudge" -> BrushKind.SMUDGE; else -> BrushKind.PAINT }
        val id = addMine("Mi pincel", k, BrushLib.BASE, true)
        openEditor(id)
    }

    /** Una copia propia del pincel [id] (queda elegida); devuelve su id. */
    fun duplicateBrush(id: String): String {
        val d = Brushes.def(id)
        val nid = addMine("Copia de ${d.name}", d.kind, brush[id] ?: d.defaults, true)
        if (editBrush == id) editBrush = nid
        say("Pincel duplicado: ${Brushes.def(nid).name}")
        return nid
    }

    fun renameBrush(id: String, name: String) {
        if (!brushLib.isMine(id)) return
        brushLib.rename(id, name.trim().ifEmpty { "Mi pincel" })
        saveMine()
    }

    fun setBrushKind(id: String, k: BrushKind) {
        if (!brushLib.isMine(id) || brushLib.get(id)?.kind == k) return
        brushLib.setKind(id, k)
        saveMine()
        shapes.refresh()
    }

    fun deleteBrush(id: String) {
        if (!brushLib.isMine(id)) return
        val name = Brushes.def(id).name
        if (editBrush == id) { editBrush = null; if (dialog == "brush") dialog = null }
        brushLib.remove(id)
        brush.remove(id)
        if (paintId == id) { paintId = "pluma"; setPref("pid", paintId) }
        if (eraseId == id) { eraseId = "borrador"; setPref("eid", eraseId) }
        if (smudgeId == id) { smudgeId = "dedo"; setPref("sid", smudgeId) }
        if (lastBrush == id) { lastBrush = "pluma"; setPref("lastBrush", lastBrush) }
        val gone = brushLib.dropUnused(imagesInUse(), store.io)
        val cur = brushId()
        rt.post { e -> e.brushes.remove(id); gone.forEach { e.dropTip(it); e.dropGrain(it) }; e.tool = cur; e.redraw() }
        saveMine()
        shapes.refresh()
        say("Pincel «$name» eliminado")
    }

    fun openEditor(id: String) { editBrush = id; dialog = "brush" }

    /** Una imagen como punta del pincel [id] (si es de fábrica, se crea una copia propia con esa punta). */
    fun setTipImage(id: String, n: Int, a: ByteArray) {
        val key = brushLib.addTip(n, a)
        rt.post { it.setTipImage(key, n, a) }
        val target = if (brushLib.isMine(id)) id else {
            val d = Brushes.def(id)
            addMine("Copia de ${d.name}", d.kind, brush[id] ?: d.defaults, true).also { editBrush = it }
        }
        setBrush(target) { it.tip = key }
        tipKey = key
        dropUnusedImages()
    }

    /** Las imágenes propias (puntas y granos «img:…») que usa algún pincel. */
    private fun imagesInUse(): Set<String> {
        val s = HashSet<String>()
        for (b in brush.values) { if (b.tip.startsWith("img:")) s += b.tip; if (b.grainImg.startsWith("img:")) s += b.grainImg }
        return s
    }

    /** Borra las imágenes propias que ya no usa nadie (también del motor). */
    private fun dropUnusedImages() {
        val gone = brushLib.dropUnused(imagesInUse(), store.io)
        if (gone.isNotEmpty()) rt.post { e -> gone.forEach { e.dropTip(it); e.dropGrain(it) } }
    }

    /** Un pincel leído de un .trazopincel: queda en «Mis pinceles» y elegido. */
    fun importBrush(b: BrushLib.Imported) {
        val s = b.s.copy()
        b.tip?.let { (n, a) -> val key = brushLib.addTip(n, a); rt.post { it.setTipImage(key, n, a) }; s.tip = key }
        val g = b.grain
        if (g != null) {
            // el grano se puede usar enseguida; el archivo se escribe en el hilo de archivos
            var key = "img:g${System.currentTimeMillis().toString(36)}"
            while (brushLib.hasGrain(key)) key += "x"
            brushLib.cacheGrain(key, g)
            brushLib.addKeys(emptyList(), listOf(key))
            store.io.execute { brushLib.writeGrain(key, g) }
            s.grainImg = key
        } else s.grainImg = ""
        val id = addMine(b.name, b.kind, s, true)
        say("Pincel «${Brushes.def(id).name}» importado")
    }

    // ---------- grupos y pinceles de Photoshop ----------

    /** El grupo que muestra la biblioteca: «m» (Mis pinceles), «i:<nombre>» (importado) o «f:<nombre>» (de fábrica). */
    var libGroup by mutableStateOf<String?>(null)
    /** El grupo importado que se va a renombrar o eliminar. */
    var groupTarget by mutableStateOf<String?>(null)
    /** Lo que pasó en la última importación de pinceles de Photoshop (para el aviso). */
    var abrReport by mutableStateOf<AbrReport?>(null)

    /**
     * Resultado de importar pinceles de Photoshop: los grupos nuevos (nombre y cantidad), los pinceles que no se pudieron
     * usar, los archivos que no se pudieron leer y lo que quedó aproximado (qué y en cuántos pinceles).
     */
    class AbrReport(val groups: List<Pair<String, Int>>, val brushes: Int, val skipped: Int, val failed: List<String>,
                    val approx: List<Pair<String, Int>>)

    /** Un pincel convertido, con sus imágenes ya guardadas. */
    private class Imp(val src: Int, val name: String, val group: String, val kind: BrushKind, val s: BrushSettings,
                      val approx: Set<String>, val tip: String?, val grain: String?)

    /**
     * Importa pinceles de Photoshop: [files] son .abr ya copiados a la app (se borran al terminar), cada uno con el nombre
     * que traía. Se leen y convierten de a uno en el hilo de archivos (el avance, en [busy]); las puntas y texturas se
     * guardan en el disco, y los pinceles quedan en la biblioteca, un grupo por carpeta de Photoshop (o por archivo).
     */
    fun importAbr(files: List<Pair<java.io.File, String>>, done: (() -> Unit)? = null) {
        if (files.isEmpty()) { done?.invoke(); return }
        busy = "Importando pinceles…"
        store.io.execute {
            val made = ArrayList<Imp>()
            val failed = ArrayList<String>()
            var skipped = 0
            val stamp = System.currentTimeMillis().toString(36)
            var seq = 0
            for ((fi, pair) in files.withIndex()) {
                val (f, name) = pair
                try {
                    val buf = java.io.RandomAccessFile(f, "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) }
                    val abr = Abr.read(buf)
                    val tipKey = HashMap<String, String>()
                    val grainKey = HashMap<String, String>()
                    var shown = 0L
                    // (los que se saltan aquí adentro se suman a «skipped» mientras corre: lo de «stream», después)
                    val lost = AbrConvert.stream(abr, name, { i, t ->
                        val now = SystemClock.uptimeMillis()
                        if (now - shown > 120) {
                            shown = now
                            val msg = "Importando pinceles… ${i + 1} de $t" + if (files.size > 1) " · archivo ${fi + 1} de ${files.size}" else ""
                            main.post { if (busy != null) busy = msg }
                        }
                    }) { b ->
                        // cada imagen se guarda una vez; los pinceles que la repiten usan la misma clave
                        // (si no se puede guardar, p. ej. sin espacio, ese archivo queda como no leído)
                        val tk = b.tipId?.let { id ->
                            b.tip?.let { g ->
                                "img:a${stamp}_${seq++}".also { k ->
                                    if (!brushLib.writeTip(k, g.w, g.px)) throw java.io.IOException("no se pudo guardar la punta")
                                    tipKey[id] = k
                                }
                            } ?: tipKey[id]
                        }
                        val gk = b.grainId?.let { id ->
                            b.grain?.let { g ->
                                "img:g${stamp}_${seq++}".also { k ->
                                    if (!brushLib.writeGrain(k, g)) throw java.io.IOException("no se pudo guardar la textura")
                                    grainKey[id] = k
                                }
                            } ?: grainKey[id]
                        }
                        val s = b.settings.copy()
                        if (b.tipId != null) { if (tk == null) { skipped++; return@stream }; s.tip = tk }
                        s.grainImg = gk ?: ""
                        made += Imp(fi, b.name, b.group, b.kind, s, b.approx, tk, gk)
                    }
                    skipped += lost
                } catch (x: Abr.Bad) {
                    failed += name
                } catch (x: Exception) {
                    failed += name
                } catch (x: OutOfMemoryError) {
                    failed += name
                } finally {
                    f.delete()
                }
            }
            main.post { busy = null; addImported(made, skipped, failed); done?.invoke() }
        }
    }

    private fun addImported(made: List<Imp>, skipped: Int, failed: List<String>) {
        // las imágenes ya están en el disco: se anotan (si sobra alguna, la limpieza la borra)
        brushLib.addKeys(made.mapNotNull { it.tip }.distinct(), made.mapNotNull { it.grain }.distinct())
        if (made.isEmpty()) {
            dropUnusedImages()
            if (failed.isNotEmpty()) tell("No se pudieron leer los pinceles", "«${failed.joinToString("», «")}» parece un archivo de " +
                "pinceles de Photoshop, pero no se pudo leer: puede estar dañado o incompleto (por ejemplo, si no terminó de " +
                "descargarse). Prueba a descargarlo otra vez.")
            else if (skipped > 0) tell("No hay pinceles para usar", "Ese archivo de Photoshop trae pinceles que Trazo no puede " +
                "usar: les falta la imagen de su punta o están dañados.")
            else tell("No trae pinceles", "Ese archivo de Photoshop no trae ningún pincel. Puede que esté incompleto (por ejemplo, " +
                "si no terminó de descargarse): prueba a descargarlo otra vez.")
            return
        }
        // un grupo nuevo por cada carpeta de cada archivo, sin repetir nombres de la biblioteca
        val taken = brushLib.groups().map { it.first }.toMutableSet()
        val names = HashMap<Pair<Int, String>, String>()
        val ids = brushLib.newIds(made.size)
        val items = made.mapIndexed { i, it ->
            val g = names.getOrPut(it.src to it.group) { brushLib.freeGroup(it.group, taken).also { n -> taken += n } }
            MyBrush(ids[i], it.name.take(60), it.kind, g) to BrushJson.clamp(it.s.copy())
        }
        brushLib.addAll(items)
        for ((b, s) in items) brush[b.id] = s.copy()
        val forEngine = items.map { (b, s) -> b.id to s.copy() }
        rt.post { e -> for ((id, s) in forEngine) e.brushes[id] = s }
        saveMine()
        // queda elegido el primero que pinta, y la biblioteca muestra su grupo
        val first = (items.firstOrNull { it.first.kind == BrushKind.PAINT } ?: items.first()).first
        pickBrush(toolFor(first.kind), first.id)
        libGroup = "i:${first.group}"
        val approx = HashMap<String, Int>()
        for (it in made) for (a in it.approx) approx[a] = (approx[a] ?: 0) + 1
        abrReport = AbrReport(items.groupBy { it.first.group }.map { (g, l) -> g to l.size }, items.size, skipped, failed,
            approx.entries.sortedByDescending { it.value }.map { it.key to it.value })
        dialog = "abrDone"
        shapes.refresh()
    }

    fun renameGroup(old: String, name: String) {
        val n = name.trim().take(40)
        if (n.isEmpty() || n == old) return
        val nn = brushLib.freeGroup(n, brushLib.groups().map { it.first }.toSet() - old)
        brushLib.renameGroup(old, nn)
        if (libGroup == "i:$old") libGroup = "i:$nn"
        saveMine()
    }

    /** Borra el grupo importado [name] con todos sus pinceles. */
    fun deleteGroup(name: String) {
        val ids = brushLib.removeGroup(name)
        if (ids.isEmpty()) return
        val set = ids.toSet()
        if (editBrush in set) { editBrush = null; if (dialog == "brush") dialog = null }
        for (id in ids) brush.remove(id)
        if (paintId in set) { paintId = "pluma"; setPref("pid", paintId) }
        if (eraseId in set) { eraseId = "borrador"; setPref("eid", eraseId) }
        if (smudgeId in set) { smudgeId = "dedo"; setPref("sid", smudgeId) }
        if (lastBrush in set) { lastBrush = "pluma"; setPref("lastBrush", lastBrush) }
        val gone = brushLib.dropUnused(imagesInUse(), store.io)
        val cur = brushId()
        rt.post { e -> ids.forEach { e.brushes.remove(it) }; gone.forEach { e.dropTip(it); e.dropGrain(it) }; e.tool = cur; e.redraw() }
        if (libGroup == "i:$name") libGroup = null
        saveMine()
        shapes.refresh()
        say("Grupo «$name» eliminado (${ids.size} ${if (ids.size == 1) "pincel" else "pinceles"})")
    }

    /** Arma el .trazopincel del pincel [id] (en el hilo de archivos) y lo entrega a [done]. */
    fun exportBrush(id: String, done: (java.io.File?) -> Unit) {
        val d = Brushes.def(id)
        val s = (brush[id] ?: d.defaults).copy()
        val mine = brushLib.get(id)
        store.io.execute {
            val f = runCatching {
                val dir = java.io.File(ctx.cacheDir, "pinceles").also { it.mkdirs(); it.listFiles()?.forEach { x -> x.delete() } }
                val out = java.io.File(dir, Store.safeName(d.name) + ".trazopincel")
                brushLib.export(mine, d.name, d.kind, s, out)
                out
            }.getOrNull()
            main.post { done(f) }
        }
    }

    // ---------- muestras de pinceles ----------

    /** Una muestra hecha con el motor y los ajustes con que se hizo. */
    class Sample(val key: String, val img: ImageBitmap)
    /** Muestras por pincel, tamaño y color («id|w|h|rgb»). */
    val samples = mutableStateMapOf<String, Sample>()
    private val sampling = HashMap<String, String>()
    private val sampleAgain = HashSet<String>()

    private fun sampleKey(id: String): String {
        val b = brush[id] ?: Brushes.def(id).defaults
        return "${b.hashCode()}|${Brushes.def(id).kind}|${b}"
    }

    /**
     * Pide la muestra del pincel [id] con sus ajustes de ahora. Mientras se hace, se sigue viendo la anterior; si los
     * ajustes cambian mientras tanto, se hace otra con los últimos.
     */
    fun sample(id: String, w: Int, h: Int, rgb: Int) {
        if (w < 8 || h < 8 || !Brushes.isBrush(id)) return
        val pre = "$id|$w|$h|$rgb"
        val key = sampleKey(id)
        if (samples[pre]?.key == key) return
        if (pre in sampling) { sampleAgain.add(pre); return }
        sampling[pre] = key
        val s = (brush[id] ?: Brushes.def(id).defaults).copy()
        val kind = Brushes.def(id).kind
        rt.post { e ->
            // si falla, se deja de esperar (queda el dibujo aproximado) y se puede volver a pedir
            val ib = try {
                val px = e.brushSample(s, kind, w, h, rgb, boost = true)
                val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                px.position(0); bm.copyPixelsFromBuffer(px)
                bm.asImageBitmap()
            } catch (t: Throwable) { android.util.Log.e("Trazo", "muestra del pincel", t); null }
            main.post {
                sampling.remove(pre)
                if (ib != null) samples[pre] = Sample(key, ib)
                if (sampleAgain.remove(pre) && ib != null) sample(id, w, h, rgb)
            }
        }
    }

    /**
     * La zona de prueba del editor: los trazos [strokes] (px de la zona) con el pincel [id]. [done] llega siempre, en el
     * hilo principal: con la imagen o, si no se pudo dibujar, con null.
     */
    fun padSample(id: String, w: Int, h: Int, rgb: Int, strokes: List<List<PenPoint>>, done: (ImageBitmap?) -> Unit) {
        if (w < 8 || h < 8 || !Brushes.isBrush(id) || rt.failed != null) { main.post { done(null) }; return }
        val s = (brush[id] ?: Brushes.def(id).defaults).copy()
        val kind = Brushes.def(id).kind
        val st = strokes.map { it.toList() }
        rt.post { e ->
            val ib = try {
                val px = e.brushSample(s, kind, w, h, rgb, st.ifEmpty { null }, seed = 5L)
                val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                px.position(0); bm.copyPixelsFromBuffer(px)
                bm.asImageBitmap()
            } catch (t: Throwable) { android.util.Log.e("Trazo", "zona de prueba", t); null }
            main.post { done(ib) }
        }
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
        store.save(rt, hwAccel) { ok ->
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
