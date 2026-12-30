package io.github.arcangel221001wq.trazo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.arcangel221001wq.trazo.engine.*
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * El estudio: paneles, selección, transformar, ajustes, relleno arrastrando el color, guías y preferencias. Vive junto al [AppModel]
 * (hilo principal) y le manda el trabajo al motor.
 */
class Studio(private val m: AppModel) {
    // ---------- paneles flotantes ----------

    private var popState by mutableStateOf<String?>(null)
    /** Panel abierto: brushes, layers, colors, actions, adjust, o null. Un panel fijo no se abre aparte: se despliega. */
    var pop: String?
        get() = popState
        set(v) { if (v != null && v in pinned) { fold(v, false); popState = null } else popState = v }
    /** El botón de un panel: lo abre o lo cierra (si está fijo, lo pliega o lo despliega). */
    fun toggle(p: String) {
        if (p in pinned) { popState = null; fold(p, p !in folded); return }
        pop = if (pop == p) null else p
    }

    // ---------- paneles fijos ----------

    /** Los paneles que se pueden dejar siempre a la vista. */
    val pinnable = listOf("brushes", "colors", "layers")
    /** Los paneles fijos: quedan a un costado mientras se dibuja (en este orden). */
    val pinned = mutableStateListOf<String>().apply { addAll(m.pref("pins", "").split(',').filter { it in pinnable }.distinct()) }
    /** Los paneles fijos plegados (solo se ve su título). */
    val folded = mutableStateListOf<String>().apply { addAll(m.pref("pinsF", "").split(',').filter { it in pinned }.distinct()) }

    fun pin(p: String, on: Boolean) {
        if (p !in pinnable) return
        if (on) { if (p !in pinned) pinned.add(p); folded.remove(p); if (popState == p) popState = null }
        else { pinned.remove(p); folded.remove(p) }
        savePins()
    }

    fun fold(p: String, on: Boolean) {
        if (p !in pinned) return
        if (on) { if (p !in folded) folded.add(p) } else folded.remove(p)
        savePins()
    }

    private fun savePins() { m.setPref("pins", pinned.joinToString(",")); m.setPref("pinsF", folded.joinToString(",")) }

    /** Los paneles fijos que se movieron o se cambiaron de tamaño; los demás van en la columna del costado. */
    val places = mutableStateMapOf<String, PanelPlace>().apply { putAll(PanelPlace.decodeAll(m.pref("panPl", "")).filterKeys { it in pinnable }) }
    /** El orden en que se tapan los paneles fijos: el último tocado queda encima. */
    val zOrder = mutableStateListOf<String>()
    /** El tamaño del lienzo en la pantalla, en dp (para acomodar los paneles). */
    var areaW by mutableFloatStateOf(0f)
    var areaH by mutableFloatStateOf(0f)
    /** El alto que queda para las barras y los paneles: sin la línea de tiempo de una animación, que va abajo de todo. */
    val roomH get() = areaH - m.film.height

    /** Deja el panel [p] en ese lugar y con ese tamaño (dp). Sigue del costado del que quedó más cerca. */
    fun place(p: String, x: Float, y: Float, w: Float, h: Float) {
        if (p !in pinnable || areaW <= 0f) return
        places[p] = PanelPlace.at(x, y, w, h, areaW)
        savePlaces()
    }

    /** Todos los paneles fijos vuelven a la columna del costado. */
    fun resetPlaces() { places.clear(); savePlaces() }

    fun raise(p: String) { if (zOrder.lastOrNull() != p) { zOrder.remove(p); zOrder.add(p) } }

    /** Un panel abierto que se arrastró de su título: queda fijo donde se soltó. */
    fun tearOff(p: String, x: Float, y: Float, w: Float, h: Float) { place(p, x, y, w, h); pin(p, true); raise(p) }

    private fun savePlaces() = m.setPref("panPl", PanelPlace.encodeAll(places))

    // ---------- la pantalla y el dibujo ----------

    private val view get() = m.eng?.screenM ?: Affine.I
    /** Un punto de la pantalla (px del lienzo) en el dibujo, con la vista del último cuadro. */
    fun toDoc(x: Float, y: Float): P2 { val i = view.inverse(); return P2(i.mapX(x, y).toDouble(), i.mapY(x, y).toDouble()) }
    /** Al revés. */
    fun toScreen(p: P2): Pair<Float, Float> { val a = view; val x = p.x.toFloat(); val y = p.y.toFloat(); return a.mapX(x, y) to a.mapY(x, y) }

    // ---------- selección ----------

    /** auto, free, rect, ellipse */
    var selKind by m.prefs.state("selK", "free")
        private set
    /** Cómo se junta lo nuevo: REPLACE, ADD, SUBTRACT. */
    var selOp by mutableStateOf(SelMode.REPLACE)
    var selThreshold by mutableFloatStateOf(m.prefF("selT", 22f))
    var feather by mutableFloatStateOf(0f)
    var featherOpen by mutableStateOf(false)
    /** Los puntos del lazo, o de los vértices que se van tocando (px del dibujo: si se mueve la vista, se mueven con él). */
    val selPts = mutableStateListOf<P2>()
    /** El rectángulo o la elipse que se está arrastrando (px del lienzo: x0, y0, x1, y1). */
    var selRect by mutableStateOf<FloatArray?>(null)
    var hasSel by mutableStateOf(false)

    @JvmName("applySelKind") fun setSelKind(k: String) { selKind = k; selPts.clear(); selRect = null }

    /** Cierra la selección a mano alzada o por vértices. */
    fun closePolygon() {
        val pts = selPts.toList(); val op = selOp
        selPts.clear()
        if (pts.size >= 3) m.engine { it.selectPolygon(pts, op, "Selección a mano alzada") }
    }

    /** Termina la selección que se estaba haciendo: lo que falte cerrar se cierra. */
    fun finishSelection() { closePolygon(); selRect = null; m.engine { it.selectCommit() } }

    /** Selecciona el rectángulo (o la elipse) entre dos puntos de la pantalla; con la vista girada, queda girado en el dibujo. */
    fun selectBox(x0: Float, y0: Float, x1: Float, y1: Float, ellipse: Boolean) {
        val op = selOp
        val pts = if (!ellipse) listOf(toDoc(x0, y0), toDoc(x1, y0), toDoc(x1, y1), toDoc(x0, y1)) else {
            val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2; val rx = abs(x1 - x0) / 2; val ry = abs(y1 - y0) / 2
            List(120) { val a = it * 2 * PI / 120; toDoc(cx + rx * cos(a).toFloat(), cy + ry * sin(a).toFloat()) }
        }
        m.engine { it.selectPolygon(pts, op, if (ellipse) "Selección elíptica" else "Selección rectangular") }
    }

    private class Auto(val x: Float, val y: Float, val threshold: Float, val op: SelMode)
    private val autoQ = Latest<Auto>(m) { e, a -> e.selectAuto(e.view.toDocX(a.x, a.y), e.view.toDocY(a.x, a.y), a.threshold, a.op, false) }

    /** Selección automática desde un punto de la pantalla. Con [final] = false se sigue ajustando el umbral. */
    fun selectAutoAt(sx: Float, sy: Float, threshold: Float, final: Boolean) {
        val op = selOp
        if (!final) { autoQ.set(Auto(sx, sy, threshold, op)); return }
        m.setPref("selT", threshold)
        m.engine { e -> e.selectAuto(e.view.toDocX(sx, sy), e.view.toDocY(sx, sy), threshold, op, true) }
    }

    private val featherQ = Latest<Float>(m) { e, r -> e.selectFeather(r, false) }
    fun featherTo(v: Float, final: Boolean) { feather = v; if (final) m.act { it.selectFeather(v, true) } else featherQ.set(v) }

    fun deselect() { selPts.clear(); m.act { it.selectNone() } }
    fun invertSel() = m.act { it.selectInvert() }
    fun selAll() = m.act { it.selectAll() }
    fun fillSel() { val c = m.color; m.act { it.fillLayer(c) }; m.addRecent(c) }
    fun copyPaste() = m.act { it.duplicateSelection() }
    fun copy(merged: Boolean = false) = m.act { it.copySelection(merged) }
    fun cut() = m.act { it.cutSelection() }
    fun paste() = m.act { it.paste() }
    /** En la capa activa y no en una nueva: para llevar algo de un cuadro a otro. */
    fun pasteInto() = m.act { it.pasteInto() }
    fun cutPaste() = m.act { it.cutAndPaste() }

    // ---------- transformar, ajustes y licuar: lo que está en curso ----------

    /**
     * Cada vez que se empieza algo tiene su número: lo que el motor conteste de lo anterior (porque mientras tanto se eligió otra
     * cosa) no cuenta.
     */
    private var seq = 0
    /** El número de lo que el motor tiene en curso (lo escribe el hilo de dibujo). */
    @Volatile private var liveNow = 0

    /** El motor cerró por su cuenta lo que estaba en curso (se hizo otra operación, o falló). Llega en el hilo de dibujo. */
    fun liveClosed() { val n = liveNow; m.main.post { ended(n) } }

    /** Terminó lo que tiene el número [n]: si era lo de ahora, se vuelve a pintar. */
    private fun ended(n: Int) {
        if (n != seq) return
        nothingLive()
        if (m.tool in Tools.live) m.selectTool("paint")
    }

    private fun nothingLive() {
        seq++
        transforming = false; xfQuad = null; xfStart = null; adjKind = null
        liquifying = false; liqReady = false; liqSizing = false
    }

    /** Empieza algo en el motor: [begin] dice si se pudo. */
    private fun startLive(begin: (Engine, Int) -> Boolean) {
        val n = ++seq
        // sin OpenGL no pasa nada (la pantalla ya lo dice)
        m.rt.post(lost = { if (m.rt.failed == null) m.main.post { ended(n) } }) { e ->
            liveNow = n
            if (!e.ready || !begin(e, n)) m.main.post { ended(n) }
        }
    }

    /** Se cerró el dibujo: no queda nada en curso. */
    internal fun forget() {
        nothingLive()
        dropping = false; dropAdjusting = false; dragColorAt = null
        selPts.clear(); selRect = null; hasSel = false; featherOpen = false; loupe = null
        if (m.tool in Tools.live) m.tool = "paint"
    }

    // ---------- transformar ----------

    /** free, uniform, distort */
    var xfMode by m.prefs.state("xfM", "uniform")
        private set
    /** Las 4 esquinas de lo que se está transformando (px del dibujo), o null. */
    var xfQuad by mutableStateOf<FloatArray?>(null)
    private var xfStart: FloatArray? = null
    private var transforming = false
    var xfSmooth by m.prefs.state("xfS", true)
        private set

    /** Las barras de transformar en el lienzo, en px: la del modo (arriba) y la de las acciones (abajo). */
    var modeBar by mutableStateOf(Rect.Zero)
    var actionBar by mutableStateOf(Rect.Zero)
    /** El borde del asa de girar mientras se gira con ella (−1: lo elige [turnSide]). */
    var turning by mutableIntStateOf(-1)

    /**
     * El borde del cuadro [q] por donde sale el asa de girar (0 arriba, 1 derecha, 2 abajo, 3 izquierda): el de arriba, o el primero
     * donde se pueda tocar (lo que llega al borde de arriba del lienzo la dejaría debajo de la barra).
     */
    fun turnSide(q: FloatArray): Int {
        if (turning >= 0) return turning
        return intArrayOf(0, 2, 1, 3).firstOrNull { side ->
            val h = TransformGeom.handles(q, view, m.dp, side)
            uncovered(h[16], h[17], 12 * m.dp)
        } ?: 0
    }

    /** Si se ve entero un círculo de radio [r]: cabe en la pantalla y no lo tapan las barras ni los paneles fijos. */
    private fun uncovered(x: Float, y: Float, r: Float): Boolean {
        if (areaW <= 0f) return true
        val (l, t, right, b) = m.insets
        if (x - r < l || y - r < t || x + r > areaW * m.dp - right || y + r > areaH * m.dp - b) return false
        return hideUi || !modeBar.inflate(r).contains(Offset(x, y)) && !actionBar.inflate(r).contains(Offset(x, y))
    }

    fun transformStart() {
        transforming = true; xfQuad = null; xfStart = null; turning = -1
        val smooth = xfSmooth
        startLive { e, n ->
            e.transformSmooth(smooth)
            val q = e.transformBegin()
            if (q != null) m.main.post { if (n == seq) { xfQuad = q; xfStart = q.copyOf() } }
            q != null
        }
    }

    private val quadQ = Latest<FloatArray>(m) { e, q -> e.transformSet(q) }
    /** Mueve las esquinas. Unas cruzadas (se puede llegar al distorsionar) no se pueden dibujar: queda como estaba. */
    fun setQuad(q: FloatArray) { if (!Homography.convex(q)) return; xfQuad = q; quadQ.set(q.copyOf()) }

    fun transformFinish(apply: Boolean) {
        if (!transforming && xfQuad == null) return
        seq++
        transforming = false; xfQuad = null; xfStart = null
        m.rt.post { it.transformEnd(apply) }
    }

    @JvmName("applyXfMode") fun setXfMode(k: String) { xfMode = k }
    @JvmName("applyXfSmooth") fun setXfSmooth(on: Boolean) { xfSmooth = on; m.rt.post { it.transformSmooth(on) } }

    fun flipX() { val q = xfQuad ?: return; setQuad(floatArrayOf(q[2], q[3], q[0], q[1], q[6], q[7], q[4], q[5])) }
    fun flipY() { val q = xfQuad ?: return; setQuad(floatArrayOf(q[6], q[7], q[4], q[5], q[2], q[3], q[0], q[1])) }
    fun rotate(deg: Float) { val q = xfQuad ?: return; setQuad(TransformGeom.rotated(q, Math.toRadians(deg.toDouble()).toFloat())) }
    fun resetXf() { xfStart?.let { setQuad(it.copyOf()) } }

    /** Ajustar al lienzo: lo más grande posible sin deformar, centrado. */
    fun fitXf() {
        val q = xfQuad ?: return
        val d = m.doc ?: return
        val w = hypot(q[2] - q[0], q[3] - q[1]); val h = hypot(q[6] - q[0], q[7] - q[1])
        if (w < 1f || h < 1f) return
        val k = minOf(d.w / w, d.h / h)
        val nw = w * k; val nh = h * k
        val x0 = (d.w - nw) / 2; val y0 = (d.h - nh) / 2
        setQuad(floatArrayOf(x0, y0, x0 + nw, y0, x0 + nw, y0 + nh, x0, y0 + nh))
    }

    // ---------- ajustes ----------

    var adjKind by mutableStateOf<AdjKind?>(null)
    var adjAmount by mutableFloatStateOf(0f)
    /** Valores de los ajustes con controles (tono/saturación/brillo, balance, curvas, degradado, ruido…). */
    val hsb = floatArrayOf(0f, 0f, 0f)
    val balance = Array(3) { FloatArray(3) }
    var balanceRange by mutableIntStateOf(1)
    var motionAngle by mutableFloatStateOf(0f)
    var noiseScale by mutableFloatStateOf(2f)
    var curveCh by mutableIntStateOf(3)
    /** Puntos de las curvas por canal (0 R, 1 G, 2 B, 3 general): pares (x, y) 0..1. */
    val curves = Array(4) { mutableListOf(0f to 0f, 1f to 1f) }
    var gradient by mutableIntStateOf(0)
    /** Cambia con cada valor (los de arriba que son listas no avisan solos a la interfaz). */
    var adjTick by mutableIntStateOf(0)

    val sliderKinds = setOf(AdjKind.OPACITY, AdjKind.GAUSSIAN, AdjKind.MOTION, AdjKind.SHARPEN, AdjKind.NOISE, AdjKind.BLOOM,
        AdjKind.CHROMA, AdjKind.HALFTONE, AdjKind.PIXELATE, AdjKind.GRADIENT)

    fun adjustStart(k: AdjKind) {
        pop = null
        if (adjKind != null) adjustFinish(true)
        m.selectTool("adjust")
        adjKind = k
        adjustDefaults(k)
        adjTick++
        val p = params()
        startLive { e, _ -> e.adjustBegin(k).also { if (it) e.adjustSet(p) } }
    }

    private fun adjustDefaults(k: AdjKind) {
        adjAmount = if (k == AdjKind.OPACITY || k == AdjKind.GRADIENT) 1f else 0f
        hsb.fill(0f); balance.forEach { it.fill(0f) }
        for (c in curves) { c.clear(); c.add(0f to 0f); c.add(1f to 1f) }
        noiseScale = 2f; motionAngle = 0f
    }

    /** Los controles, como al empezar, sin salir del ajuste. */
    fun adjustReset() { adjustDefaults(adjKind ?: return); adjustUpdate() }

    private val adjQ = Latest<AdjParams>(m) { e, p -> e.adjustSet(p) }
    fun adjustUpdate() { adjTick++; adjQ.set(params()) }

    fun adjustFinish(apply: Boolean) {
        if (adjKind == null) return
        seq++
        adjKind = null
        m.rt.post { it.adjustEnd(apply) }
    }

    fun params(): AdjParams = when (adjKind) {
        null -> AdjParams()
        AdjKind.HSB -> AdjParams(a = floatArrayOf(hsb[0] / 360f, hsb[1], hsb[2], 0f))
        AdjKind.BALANCE -> AdjParams(a = balance[0].copyOf(4), b = balance[1].copyOf(4), c = balance[2].copyOf(4))
        AdjKind.CURVES -> AdjParams(lut = curveLut())
        AdjKind.GRADIENT -> AdjParams(adjAmount, lut = Gradients.lut(gradient))
        AdjKind.MOTION -> AdjParams(adjAmount, a = floatArrayOf(motionAngle, 0f, 0f, 0f))
        AdjKind.NOISE -> AdjParams(adjAmount, a = floatArrayOf(noiseScale, 17f, 0f, 0f))
        AdjKind.INVERT -> AdjParams(1f)
        else -> AdjParams(adjAmount)
    }

    // ---------- licuar ----------

    /** El pincel de licuar: qué hace, su tamaño (px del dibujo), su fuerza y para qué lado gira el remolino. */
    var liq by mutableStateOf(LiquifyBrush(LiquifyMode.of(m.pref("liqM", "")), m.prefF("liqS", 200f).coerceIn(Liquifier.MIN_SIZE, Liquifier.MAX_SIZE),
        m.prefF("liqF", .6f).coerceIn(.01f, 1f), m.prefB("liqR", false)))
        private set
    private var liquifying = false
    /** El motor ya está listo para licuar (antes de eso no se muestran las barras). */
    var liqReady by mutableStateOf(false)
    /** Se está eligiendo el tamaño: se ve sobre el lienzo. */
    var liqSizing by mutableStateOf(false)

    fun setLiquify(b: LiquifyBrush) {
        liq = b
        m.setPref("liqM", b.mode.key); m.setPref("liqS", b.size); m.setPref("liqF", b.strength); m.setPref("liqR", b.reverse)
        m.rt.post { it.liquify = b; it.redraw() }
    }

    /** El tamaño, desde un control ([end]: se soltó). */
    fun sizeLiquify(px: Float, end: Boolean) { liqSizing = !end; setLiquify(liq.copy(size = px)) }

    fun liquifyStart() {
        liquifying = true; liqReady = false
        startLive { e, n -> e.liquifyBegin().also { if (it) m.main.post { if (n == seq) liqReady = true } } }
    }

    fun liquifyFinish(apply: Boolean) {
        if (!liquifying) return
        nothingLive()
        m.rt.post { it.liquifyEnd(apply) }
    }

    /** La capa vuelve a como estaba antes de licuar, sin salir (se puede deshacer). */
    fun liquifyReset() = m.engine { it.liquifyReset() }

    // ---------- curvas ----------

    /** Curvas: interpolación monótona entre los puntos de cada canal → tabla de 256. */
    fun curveLut(): ByteArray {
        val out = Adjuster.identityLut()
        for (ch in 0..3) {
            val pts = curves[ch].sortedBy { it.first }
            for (i in 0 until 256) out[i * 4 + ch] = (Curves.eval(pts, i / 255f).coerceIn(0f, 1f) * 255f + .5f).toInt().toByte()
        }
        return out
    }

    // ---------- relleno arrastrando el color ----------

    /** El círculo de color que se arrastra (px de la ventana), o null. */
    var dragColorAt by mutableStateOf<Pair<Float, Float>?>(null)
    var dropThreshold by mutableFloatStateOf(m.prefF("dropT", 30f))
    /** El color está puesto pero no soltado: moverlo a los lados cambia cuánto rellena. */
    var dropAdjusting by mutableStateOf(false)
    private var dropX = 0f
    private var dropY = 0f
    private var dropping = false

    private class Drop(val x: Float, val y: Float, val rgb: Int, val threshold: Float)
    private fun dropOn(e: Engine, d: Drop, final: Boolean) = e.colorDrop(e.view.toDocX(d.x, d.y), e.view.toDocY(d.x, d.y), d.rgb, d.threshold, final)
    private val dropQ = Latest<Drop>(m) { e, d -> dropOn(e, d, false) }
    fun adjustingDrop() = dropAdjusting

    /** Suelta (o sostiene) el color en el punto (px del lienzo); mientras se sostiene, cuenta el primero. */
    fun dropAt(sx: Float, sy: Float, final: Boolean) {
        if (!dropping) { m.shapes.commit(); dropping = true; dropX = sx; dropY = sy }
        val d = Drop(dropX, dropY, m.color, dropThreshold)
        if (!final) { dropQ.set(d); return }
        m.engine { dropOn(it, d, true) }
        dropping = false; dropAdjusting = false
        m.addRecent(d.rgb); m.setPref("dropT", d.threshold)
    }

    fun dropThresholdTo(t: Float) { dropThreshold = t.coerceIn(0f, 100f); if (dropping) dropAt(dropX, dropY, false) }

    /** Se canceló el arrastre: el color no se pone. */
    fun dropCancel() {
        if (dropping) m.engine { it.strokeCancel() }
        dropping = false; dropAdjusting = false; dragColorAt = null
    }

    // ---------- guías y simetría ----------

    var sym by mutableStateOf(Symmetry(m.prefI("symM", 0), m.prefB("symR", false)))
        private set
    var guide by mutableStateOf(Guide(m.prefI("gK", 0), m.prefF("gS", 100f), m.prefI("gC", 0x3B85FF), m.prefF("gO", .45f)))
        private set
    /** La última guía encendida (para el interruptor de Acciones › Lienzo). */
    var lastGuide: Pair<Guide, Symmetry>? = null

    fun setSymmetry(s: Symmetry) {
        sym = s
        m.setPref("symM", s.mode); m.setPref("symR", s.rotational)
        m.rt.post { it.symmetry = s; it.redraw() }
    }
    @JvmName("applyGuide") fun setGuide(g: Guide) {
        guide = g
        m.setPref("gK", g.kind); m.setPref("gS", g.step); m.setPref("gC", g.rgb); m.setPref("gO", g.opacity)
        m.rt.post { it.guide = g; it.redraw() }
    }

    // ---------- preferencias ----------

    var rightHand by m.prefs.state("rightH", false)
    var lightUi by m.prefs.state("light", false)
    /** Tocar con cuatro dedos: "wheel" (la rueda) o "full" (esconder los paneles). */
    var fourFinger by m.prefs.state("four", "wheel")

    /** «Restablecer» de los gestos y la rueda. */
    fun resetGestures() {
        fourFinger = "wheel"; m.wheelSize = 0
        m.wheelTools.clear(); m.wheelTools.addAll(WHEEL_TOOLS); m.saveWheelTools()
        m.say("Gestos y rueda restablecidos")
    }
    var holdPick by m.prefs.state("holdPick", true)
    var hideUi by mutableStateOf(false)
    var sideSize by m.prefs.state("sideS", 150)

    /** Lupa del cuentagotas: punto (px del lienzo) y el color de antes. */
    var loupe by mutableStateOf<Pair<Float, Float>?>(null)
    var loupeOld by mutableIntStateOf(0)

    /** Ángulo (grados) de un arrastre, para el desenfoque de movimiento. */
    fun angleOf(dx: Float, dy: Float) = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
}

/**
 * Manda al motor solo el último valor: si el motor todavía no tomó el anterior, se reemplaza (así arrastrar un control no amontona
 * trabajo en la GPU). Sin un dibujo abierto no hace nada.
 */
internal class Latest<T : Any>(private val m: AppModel, private val run: (Engine, T) -> Unit) {
    private val v = AtomicReference<T?>(null)
    fun set(x: T) {
        if (v.getAndSet(x) != null) return
        m.rt.post(lost = { v.set(null) }) { e -> val last = v.getAndSet(null); if (last != null && e.ready) run(e, last) }
    }
}

/** Interpolación monótona (Fritsch–Carlson) para las curvas. */
object Curves {
    fun eval(p: List<Pair<Float, Float>>, x: Float): Float {
        if (p.isEmpty()) return x
        if (x <= p.first().first) return p.first().second
        if (x >= p.last().first) return p.last().second
        val n = p.size
        val dx = FloatArray(n - 1) { (p[it + 1].first - p[it].first).coerceAtLeast(1e-4f) }
        val d = FloatArray(n - 1) { (p[it + 1].second - p[it].second) / dx[it] }
        val t = FloatArray(n)
        t[0] = d[0]; t[n - 1] = d[n - 2]
        for (i in 1 until n - 1) t[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) / 2f
        for (i in 0 until n - 1) {
            if (d[i] == 0f) { t[i] = 0f; t[i + 1] = 0f; continue }
            val a = t[i] / d[i]; val b = t[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9f) { val k = 3f / kotlin.math.sqrt(s); t[i] = k * a * d[i]; t[i + 1] = k * b * d[i] }
        }
        var k = 0
        while (k < n - 2 && x > p[k + 1].first) k++
        val h = dx[k]; val u = (x - p[k].first) / h
        val h00 = 2 * u * u * u - 3 * u * u + 1; val h10 = u * u * u - 2 * u * u + u
        val h01 = -2 * u * u * u + 3 * u * u; val h11 = u * u * u - u * u
        return h00 * p[k].second + h10 * h * t[k] + h01 * p[k + 1].second + h11 * h * t[k + 1]
    }
}

/** Degradados propios para el mapa de degradado. */
object Gradients {
    val all: List<Pair<String, IntArray>> = listOf(
        "Tinta" to intArrayOf(0x101018, 0xF4EFE6),
        "Atardecer" to intArrayOf(0x1B0B2E, 0x8C1E4A, 0xF26B38, 0xFFE3A3),
        "Océano" to intArrayOf(0x04121F, 0x0E4C6E, 0x3BA7B8, 0xE8FBF7),
        "Bosque" to intArrayOf(0x0D1A0F, 0x2F5D34, 0x9DBE6A, 0xF2F5D8),
        "Sepia" to intArrayOf(0x1E120A, 0x7A5432, 0xE9D2A6),
        "Neón" to intArrayOf(0x0A0420, 0x6B1FD1, 0xFF3FA4, 0xFFF1A8),
        "Hielo" to intArrayOf(0x0B1220, 0x5468A8, 0xBFD6F2, 0xFFFFFF),
        "Fuego" to intArrayOf(0x120400, 0x8A1C00, 0xF26A0A, 0xFFE27A),
    )

    fun lut(i: Int): ByteArray {
        val cs = all[i.coerceIn(0, all.size - 1)].second
        val out = ByteArray(1024)
        for (k in 0 until 256) {
            val x = k / 255f * (cs.size - 1)
            val a = x.toInt().coerceAtMost(cs.size - 2); val u = x - a
            val c0 = cs[a]; val c1 = cs[a + 1]
            for (ch in 0..2) {
                val sh = 16 - ch * 8
                val v = ((c0 shr sh) and 255) * (1 - u) + ((c1 shr sh) and 255) * u
                out[k * 4 + ch] = (v + .5f).toInt().toByte()
            }
            out[k * 4 + 3] = (-1).toByte()
        }
        return out
    }
}

/**
 * Dónde se dejó un panel fijo que se movió o se cambió de tamaño (dp). [edge] es la distancia al costado más cercano
 * ([right]: el derecho), para que siga de ese lado al girar la tableta; [y] se mide desde arriba.
 */
data class PanelPlace(val edge: Float, val right: Boolean, val y: Float, val w: Float, val h: Float) {
    fun x(screenW: Float) = if (right) screenW - edge - w else edge
    fun encode(): String = String.format(java.util.Locale.ROOT, "%.1f,%d,%.1f,%.1f,%.1f", edge, if (right) 1 else 0, y, w, h)

    companion object {
        fun at(x: Float, y: Float, w: Float, h: Float, screenW: Float): PanelPlace {
            val right = x + w / 2f > screenW / 2f
            return PanelPlace(if (right) screenW - x - w else x, right, y, w, h)
        }

        fun decode(s: String): PanelPlace? {
            val f = s.split(',').map { it.trim().toFloatOrNull() ?: return null }
            if (f.size != 5 || f.any { !it.isFinite() } || f[3] <= 0f || f[4] <= 0f) return null
            return PanelPlace(f[0], f[1] != 0f, f[2], f[3], f[4])
        }

        fun decodeAll(s: String): Map<String, PanelPlace> = s.split(';').mapNotNull { e ->
            val i = e.indexOf('=')
            if (i <= 0) null else decode(e.substring(i + 1))?.let { e.substring(0, i) to it }
        }.toMap()

        fun encodeAll(m: Map<String, PanelPlace>): String = m.entries.joinToString(";") { "${it.key}=${it.value.encode()}" }
    }
}
