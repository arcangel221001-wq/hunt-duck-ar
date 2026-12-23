package io.github.arcangel221001wq.trazo

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.input.motionprediction.MotionEventPredictor
import io.github.arcangel221001wq.trazo.engine.PenPoint
import kotlin.math.hypot

/**
 * El lienzo: una SurfaceView (se compone directo en la pantalla, sin pasar por la interfaz) con su propio hilo de
 * OpenGL. Aquí llega el S Pen con todas sus muestras intermedias y la predicción del sistema, y los dedos
 * (mover, girar, zoom y gestos de toque con varios dedos), con rechazo de la palma.
 */
@SuppressLint("ViewConstructor")
class CanvasView(ctx: Context, private val m: AppModel) : SurfaceView(ctx), SurfaceHolder.Callback {
    /** Predicción del trazo (si el sistema no la da, se dibuja sin ella). */
    private val predictor: MotionEventPredictor? = runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    private val main = Handler(Looper.getMainLooper())
    private val dp = resources.displayMetrics.density
    /** Muestras del lápiz por segundo (para el indicador de rendimiento). */
    private val rate = RateMeter()

    /** Puntero que dibuja (lápiz, ratón o dedo) y qué está haciendo. */
    private var penId = -1
    private var pen: PenHandler? = null
    private var penIsFinger = false
    private var penT0 = 0L
    private var penX0 = 0f
    private var penY0 = 0f
    private var penMoved = false

    /** Dedos que navegan. */
    private val fingers = LinkedHashMap<Int, FloatArray>()
    private val ignored = HashSet<Int>()
    private var pinching = false
    private var panning = false
    private var lastPanX = 0f
    private var lastPanY = 0f

    /** Gestos: mantener un dedo (cuentagotas), mantener dos (deshacer seguido), frotar o bajar con tres. */
    private var holdRun: Runnable? = null
    private var fingerPick: PenHandler? = null
    private var fingerPickId = -1
    private var undoRun: Runnable? = null
    private var undoing = false
    private var three = false
    private var threeX0 = 0f
    private var threeY0 = 0f
    private var scrubX = 0f
    private var scrubDir = 0
    private var scrubTurns = 0
    private var scrubT0 = 0L
    private var threeDone = false
    private var pinchT0 = 0L
    private var pinchD0 = 0f
    private var pinchMin = 1f

    /** Toque con varios dedos (deshacer, rehacer, rueda). */
    private var tapN = 0
    private var tapT0 = 0L
    private var tapBad = false
    private var tapCx = 0f
    private var tapCy = 0f

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun surfaceCreated(h: SurfaceHolder) {}
    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) = m.rt.setSurface(h.surface, w, hh)
    override fun surfaceDestroyed(h: SurfaceHolder) = m.rt.dropSurface()

    private fun isPen(e: MotionEvent, i: Int): Boolean {
        val t = e.getToolType(i)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER || t == MotionEvent.TOOL_TYPE_MOUSE
    }

    private fun pressure(e: MotionEvent, i: Int, h: Int = -1): Float {
        val t = e.getToolType(i)
        if (t != MotionEvent.TOOL_TYPE_STYLUS && t != MotionEvent.TOOL_TYPE_ERASER) return 1f
        val p = if (h < 0) e.getPressure(i) else e.getHistoricalPressure(i, h)
        return p.coerceIn(.01f, 1f)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> move(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                up(e, e.actionIndex, (e.flags and MotionEvent.FLAG_CANCELED) != 0)
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        return true
    }

    private fun down(e: MotionEvent, i: Int) {
        val id = e.getPointerId(i)
        val x = e.getX(i); val y = e.getY(i)
        m.closePopups()
        if (isPen(e, i)) {
            if (penId != -1) return
            if (e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS) m.penSeen()
            // el lápiz manda: se acaba lo que hacían los dedos
            endFingers()
            requestUnbufferedDispatch(e)
            val eraser = e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER
            val button = (e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY)) != 0
            startPen(id, x, y, pressure(e, i), e.eventTime, finger = false, eraser = eraser, button = button)
            predictor?.record(e)
            return
        }
        // dedo
        if (penId != -1 && !penIsFinger) { ignored.add(id); m.shapes.fingerTouch(); return }
        if (m.palmReject && e.getTouchMajor(i) > 42f * dp) { ignored.add(id); tapBad = true; return }
        fingers[id] = floatArrayOf(x, y, x, y)
        val now = SystemClock.uptimeMillis()
        if (fingers.size == 1) { tapN = 1; tapT0 = now; tapBad = false; tapCx = x; tapCy = y; three = false; threeDone = false; undoing = false }
        else if (fingers.size > tapN) {
            tapN = fingers.size
            tapCx = fingers.values.map { it[0] }.average().toFloat(); tapCy = fingers.values.map { it[1] }.average().toFloat()
        }
        cancelHold()
        if (fingerPick != null) { fingerPick?.up(x, y, e.eventTime); fingerPick = null; fingerPickId = -1 }
        if (fingers.size == 1 && m.fingerDraws()) {
            startPen(id, x, y, 1f, e.eventTime, finger = true, eraser = false, button = false)
            return
        }
        if (fingers.size == 1 && m.studio.holdPick && m.wheelAt == null) armHoldPick()
        if (fingers.size == 2) armUndo()
        if (fingers.size >= 3) {
            // tres dedos: frotar borra la capa y bajar abre copiar y pegar (la vista no se mueve)
            if (!three) {
                three = true
                undoRun?.let { main.removeCallbacks(it) }; undoRun = null
                if (penIsFinger && penId != -1) { pen?.cancel(); penId = -1; pen = null; penIsFinger = false }
                pinching = false; panning = false
                val c = centroid(); threeX0 = c[0]; threeY0 = c[1]; scrubX = c[0]; scrubDir = 0; scrubTurns = 0; scrubT0 = now
            }
            return
        }
        if (three) return
        if (fingers.size >= 2) {
            // un segundo dedo: se deja de dibujar con el primero (si recién empezó, el trazo no cuenta)
            if (penIsFinger && penId != -1) {
                val recent = SystemClock.uptimeMillis() - penT0 < 350 || !penMoved
                if (recent) pen?.cancel() else pen?.up(penX0, penY0, e.eventTime)
                penId = -1; pen = null; penIsFinger = false
            }
            panning = false
            if (!pinching) startPinch()
        } else if (!m.fingerDraws()) {
            panning = true; lastPanX = x; lastPanY = y
        }
    }

    private fun startPen(id: Int, x: Float, y: Float, p: Float, t: Long, finger: Boolean, eraser: Boolean, button: Boolean) {
        val h = m.penHandler(eraser, button, x, y) ?: return
        penId = id; pen = h; penIsFinger = finger
        penT0 = SystemClock.uptimeMillis(); penX0 = x; penY0 = y; penMoved = false
        h.down(x, y, p, t)
    }

    private fun move(e: MotionEvent) {
        // lápiz (o dedo que dibuja): todas las muestras intermedias
        if (penId != -1) {
            val i = e.findPointerIndex(penId)
            val h = pen
            if (i >= 0 && h != null) {
                val n = e.historySize
                val pts = ArrayList<PenPoint>(n + 1)
                for (k in 0 until n) pts.add(PenPoint(e.getHistoricalX(i, k), e.getHistoricalY(i, k), pressure(e, i, k), e.getHistoricalEventTime(k)))
                pts.add(PenPoint(e.getX(i), e.getY(i), pressure(e, i), e.eventTime))
                if (m.showPerf && !penIsFinger) rate.add(n + 1, e.eventTime)?.let { r -> m.penRateNow(r) }
                if (!penMoved && hypot(e.getX(i) - penX0, e.getY(i) - penY0) > 6 * dp) penMoved = true
                var pred: List<PenPoint>? = null
                if (!penIsFinger) {
                    predictor?.record(e)
                    val pe = predictor?.predict()
                    if (pe != null) {
                        val j = pe.findPointerIndex(penId).let { if (it < 0) 0 else it }
                        val l = ArrayList<PenPoint>()
                        for (k in 0 until pe.historySize) l.add(PenPoint(pe.getHistoricalX(j, k), pe.getHistoricalY(j, k), pe.getHistoricalPressure(j, k).coerceIn(.01f, 1f), pe.getHistoricalEventTime(k)))
                        l.add(PenPoint(pe.getX(j), pe.getY(j), pe.getPressure(j).coerceIn(.01f, 1f), pe.eventTime))
                        pe.recycle()
                        pred = l
                    }
                }
                h.move(pts, pred)
            }
        }
        // dedos
        var moved = false
        for ((id, f) in fingers) {
            val i = e.findPointerIndex(id)
            if (i < 0) continue
            f[2] = e.getX(i); f[3] = e.getY(i)
            if (hypot(f[2] - f[0], f[3] - f[1]) > 10 * dp) moved = true
        }
        if (moved) { tapBad = true; cancelHold(); undoRun?.let { main.removeCallbacks(it) }; undoRun = null }
        fingerPick?.let { h ->
            val f = fingers[fingerPickId] ?: return
            h.move(listOf(PenPoint(f[2], f[3], 1f, e.eventTime)), null)
            return
        }
        if (three) { if (fingers.size >= 3) threeFingers(); return }
        if (pinching && fingers.size >= 2) {
            val (a, b) = fingers.values.take(2)
            val x1 = a[2]; val y1 = a[3]; val x2 = b[2]; val y2 = b[3]
            pinchMin = minOf(pinchMin, hypot(x2 - x1, y2 - y1) / pinchD0)
            m.rt.post { it.view.pinchMove(x1, y1, x2, y2); it.viewChanged() }
        } else if (panning && fingers.size == 1) {
            val f = fingers.values.first()
            val dx = f[2] - lastPanX; val dy = f[3] - lastPanY
            lastPanX = f[2]; lastPanY = f[3]
            if (dx != 0f || dy != 0f) m.rt.post { it.view.pan(dx, dy); it.viewChanged() }
        }
    }

    private fun startPinch() {
        val (a, b) = fingers.values.take(2)
        val x1 = a[2]; val y1 = a[3]; val x2 = b[2]; val y2 = b[3]
        pinching = true
        pinchT0 = SystemClock.uptimeMillis(); pinchD0 = hypot(x2 - x1, y2 - y1).coerceAtLeast(1f); pinchMin = 1f
        m.rt.post { it.view.pinchBegin(x1, y1, x2, y2) }
    }

    private fun up(e: MotionEvent, i: Int, canceled: Boolean) {
        val id = e.getPointerId(i)
        if (ignored.remove(id)) return
        if (id == penId) {
            val h = pen
            penId = -1; pen = null
            if (canceled) h?.cancel() else h?.up(e.getX(i), e.getY(i), e.eventTime)
            if (penIsFinger) { fingers.remove(id); penIsFinger = false; if (fingers.isEmpty()) endTap(e.eventTime) }
            return
        }
        if (id == fingerPickId) {
            fingerPick?.up(e.getX(i), e.getY(i), e.eventTime); fingerPick = null; fingerPickId = -1
            fingers.remove(id); tapN = 0
            return
        }
        if (fingers.remove(id) != null) {
            cancelHold()
            if (fingers.size < 2) { undoRun?.let { main.removeCallbacks(it) }; undoRun = null }
            if (fingers.size < 2 && pinching) {
                pinching = false
                // pellizco rápido hacia adentro: el lienzo entero en la pantalla
                if (SystemClock.uptimeMillis() - pinchT0 < 320 && pinchMin < .72f) {
                    tapBad = true
                    m.rt.post { it.view.fit(it.doc.w, it.doc.h); it.viewChanged() }
                }
            }
            if (three) { if (fingers.isEmpty()) { three = false; endTap(e.eventTime) }; return }
            if (fingers.size == 1 && !m.fingerDraws()) {
                val f = fingers.values.first(); panning = true; lastPanX = f[2]; lastPanY = f[3]
            } else if (fingers.isEmpty()) panning = false
            if (fingers.isEmpty()) endTap(e.eventTime)
        }
    }

    private fun centroid(): FloatArray {
        var x = 0f; var y = 0f
        for (f in fingers.values) { x += f[2]; y += f[3] }
        return floatArrayOf(x / fingers.size, y / fingers.size)
    }

    /** Mantener un dedo quieto: cuentagotas con la lupa (se suelta y vuelve la herramienta). */
    private fun armHoldPick() {
        val r = Runnable {
            holdRun = null
            if (fingers.size != 1 || tapBad || penId != -1 || fingerPick != null) return@Runnable
            val (fid, f) = fingers.entries.first()
            panning = false; tapBad = true
            val h = PickHandler(m, temporary = true)
            fingerPick = h; fingerPickId = fid
            h.down(f[2], f[3], 1f, SystemClock.uptimeMillis())
        }
        holdRun = r
        main.postDelayed(r, 480)
    }

    private fun cancelHold() { holdRun?.let { main.removeCallbacks(it) }; holdRun = null }

    /** Mantener dos dedos quietos: deshace seguido hasta soltar. */
    private fun armUndo() {
        undoRun?.let { main.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                if (fingers.size != 2 || three || (tapBad && !undoing)) { undoRun = null; return }
                undoing = true; tapBad = true
                m.undo()
                main.postDelayed(this, 140)
            }
        }
        undoRun = r
        main.postDelayed(r, 600)
    }

    /** Tres dedos: frotar de lado a lado borra la capa; deslizar hacia abajo abre copiar y pegar. */
    private fun threeFingers() {
        if (threeDone) return
        val c = centroid()
        val dx = c[0] - scrubX
        if (kotlin.math.abs(dx) > 28 * dp) {
            val dir = if (dx > 0) 1 else -1
            if (scrubDir != 0 && dir != scrubDir) scrubTurns++
            scrubDir = dir; scrubX = c[0]
        }
        val now = SystemClock.uptimeMillis()
        if (scrubTurns >= 3 && now - scrubT0 < 2000) {
            threeDone = true; tapBad = true
            main.post { m.act { it.clearLayer() }; m.say("Capa borrada (deshacer para recuperarla)") }
            return
        }
        if (c[1] - threeY0 > 70 * dp && kotlin.math.abs(c[0] - threeX0) < 60 * dp && scrubTurns == 0) {
            threeDone = true; tapBad = true
            main.post { m.studio.pop = "clip" }
        }
    }

    private fun endTap(t: Long) {
        val dt = SystemClock.uptimeMillis() - tapT0
        val n = tapN
        tapN = 0
        if (tapBad || n < 2 || dt > 400) return
        val cx = tapCx; val cy = tapCy
        main.post { m.fingerTap(n, cx, cy) }
    }

    private fun endFingers() {
        cancelHold(); undoRun?.let { main.removeCallbacks(it) }; undoRun = null
        fingerPick?.cancel(); fingerPick = null; fingerPickId = -1; three = false
        if (penIsFinger && penId != -1) { pen?.cancel(); penId = -1; pen = null; penIsFinger = false }
        for (id in fingers.keys) ignored.add(id)
        fingers.clear(); pinching = false; panning = false; tapN = 0
    }

    private fun cancelAll() {
        cancelHold(); undoRun?.let { main.removeCallbacks(it) }; undoRun = null
        fingerPick?.cancel(); fingerPick = null; fingerPickId = -1; three = false
        pen?.cancel(); pen = null; penId = -1; penIsFinger = false
        fingers.clear(); ignored.clear(); pinching = false; panning = false; tapN = 0
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS && e.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) return super.onGenericMotionEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> { val x = e.x; val y = e.y; m.rt.post { it.hover(x, y) } }
            MotionEvent.ACTION_HOVER_EXIT -> m.rt.post { it.hoverEnd() }
            MotionEvent.ACTION_SCROLL -> {
                val k = if (e.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0) 1.15f else 1 / 1.15f
                val x = e.x; val y = e.y
                m.rt.post { it.view.zoomAt(x, y, k); it.viewChanged() }
            }
        }
        return true
    }
}

/** Lo que hace el lápiz según la herramienta (pincel, cuentagotas, bote, formas…). Coordenadas de pantalla. */
interface PenHandler {
    fun down(x: Float, y: Float, p: Float, t: Long)
    fun move(pts: List<PenPoint>, pred: List<PenPoint>?)
    fun up(x: Float, y: Float, t: Long)
    fun cancel()
}
