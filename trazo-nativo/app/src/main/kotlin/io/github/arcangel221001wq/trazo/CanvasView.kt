package io.github.arcangel221001wq.trazo

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.input.motionprediction.MotionEventPredictor
import io.github.arcangel221001wq.trazo.engine.*
import kotlin.math.abs
import kotlin.math.hypot

/**
 * El lienzo: una SurfaceView (se compone directo en la pantalla, sin pasar por la interfaz) con su propio hilo de OpenGL. Aquí llega
 * el S Pen con todas sus muestras intermedias y la predicción del sistema, y los dedos (mover, girar, zoom y gestos de toque con
 * varios dedos), con rechazo de la palma.
 */
@SuppressLint("ViewConstructor")
class CanvasView(ctx: Context, private val m: AppModel) : SurfaceView(ctx), SurfaceHolder.Callback2 {
    /** Predicción del trazo (si el sistema no la da, se dibuja sin ella). */
    private val predictor: MotionEventPredictor? = runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    private val main get() = m.main
    private val dp = resources.displayMetrics.density
    /** Muestras del lápiz por segundo (para el indicador de rendimiento). */
    private val rate = RateMeter()

    /** El que dibuja (lápiz, ratón o dedo), qué está haciendo, dónde empezó y dónde está. */
    private var penId = -1
    private var pen: PenHandler? = null
    private var penIsFinger = false
    private var penT0 = 0L
    private var penX0 = 0f
    private var penY0 = 0f
    private var penX = 0f
    private var penY = 0f
    private var penMoved = false

    /** Un dedo que navega: dónde se apoyó y dónde está. */
    private class Finger(val x0: Float, val y0: Float) { var x = x0; var y = y0 }
    private val fingers = LinkedHashMap<Int, Finger>()
    /** Los que no cuentan (la palma, y los que ya estaban al apoyar el lápiz). */
    private val ignored = HashSet<Int>()
    private var pinching = false
    private var panning = false
    private var lastPanX = 0f
    private var lastPanY = 0f
    private var pinchT0 = 0L
    private var pinchD0 = 0f
    private var pinchMin = 1f

    /** Mantener un dedo: cuentagotas. */
    private var fingerPick: PenHandler? = null
    private var fingerPickId = -1
    /** Mantener dos dedos: deshacer seguido. */
    private var undoing = false
    /** Tres dedos: frotar o bajar. */
    private var three = false
    private var threeX0 = 0f
    private var threeY0 = 0f
    private var scrubX = 0f
    private var scrubDir = 0
    private var scrubTurns = 0
    private var scrubT0 = 0L
    private var threeDone = false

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

    // ---------- la ventana ----------

    override fun surfaceCreated(h: SurfaceHolder) {}
    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) = m.rt.setSurface(h.surface, w, hh)
    override fun surfaceDestroyed(h: SurfaceHolder) = m.rt.dropSurface()
    /** Android espera a que el lienzo esté dibujado para mostrar la ventana (al volver a la app, al girar): así no parpadea en negro. */
    override fun surfaceRedrawNeeded(h: SurfaceHolder) = m.rt.drawNow {}
    override fun surfaceRedrawNeededAsync(h: SurfaceHolder, drawingFinished: Runnable) = m.rt.drawNow { drawingFinished.run() }

    override fun onDetachedFromWindow() { cancelAll(); super.onDetachedFromWindow() }

    // ---------- toques ----------

    private fun isPen(e: MotionEvent, i: Int): Boolean {
        val t = e.getToolType(i)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER || t == MotionEvent.TOOL_TYPE_MOUSE
    }

    /** Solo el lápiz tiene presión: el ratón y los dedos pintan con toda. */
    private fun hasPressure(e: MotionEvent, i: Int) = e.getToolType(i).let { it == MotionEvent.TOOL_TYPE_STYLUS || it == MotionEvent.TOOL_TYPE_ERASER }

    /** Las muestras del puntero [i]: las intermedias y la última. */
    private fun samples(e: MotionEvent, i: Int, pressure: Boolean) = List(e.historySize + 1) { k ->
        fun p(v: Float) = if (pressure) v.coerceIn(.01f, 1f) else 1f
        if (k < e.historySize) PenPoint(e.getHistoricalX(i, k), e.getHistoricalY(i, k), p(e.getHistoricalPressure(i, k)), e.getHistoricalEventTime(k))
        else PenPoint(e.getX(i), e.getY(i), p(e.getPressure(i)), e.eventTime)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> move(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(e, e.actionIndex, (e.flags and MotionEvent.FLAG_CANCELED) != 0)
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        return true
    }

    /** Un contacto así de grande es la palma. Al apoyarse alcanza con menos: un dedo que aprieta crece, pero no tanto. */
    private fun isPalm(e: MotionEvent, i: Int, side: Float) = m.palmReject && e.getTouchMajor(i) > side * dp

    private fun down(e: MotionEvent, i: Int) {
        if (isPen(e, i)) { penDown(e, i); return }
        val id = e.getPointerId(i)
        val x = e.getX(i); val y = e.getY(i)
        val palm = isPalm(e, i, PALM_DOWN)
        // el lápiz manda; un dedo mientras tanto solo sirve para la forma perfecta
        if (penId != -1 && !penIsFinger) { ignored.add(id); if (!palm) m.shapes.fingerTouch(); return }
        if (palm) { ignored.add(id); tapBad = true; return }
        fingers[id] = Finger(x, y)
        val now = SystemClock.uptimeMillis()
        if (fingers.size == 1) { tapN = 1; tapT0 = now; tapBad = false; tapCx = x; tapCy = y; three = false; threeDone = false; undoing = false }
        else if (fingers.size > tapN) {
            tapN = fingers.size
            tapCx = fingers.values.map { it.x0 }.average().toFloat(); tapCy = fingers.values.map { it.y0 }.average().toFloat()
        }
        main.removeCallbacks(holdPick)
        // otro dedo: el cuentagotas termina donde estaba el suyo
        endFingerPick(e.eventTime)
        when {
            fingers.size == 1 -> when {
                m.fingerDraws() -> startPen(id, x, y, 1f, e.eventTime, finger = true, eraser = false, button = false)
                else -> { startPan(x, y); if (m.studio.holdPick && m.wheelAt == null) main.postDelayed(holdPick, 480) }
            }
            fingers.size == 2 && !three -> {
                main.removeCallbacks(undoAgain); main.postDelayed(undoAgain, 600)
                endFingerStroke(e.eventTime)
                panning = false
                if (!pinching) startPinch()
            }
            // tres dedos: frotar borra la capa y bajar abre copiar y pegar (la vista no se mueve)
            fingers.size >= 3 && !three -> {
                three = true
                main.removeCallbacks(undoAgain)
                pinching = false; panning = false
                val c = centroid()
                threeX0 = c.x; threeY0 = c.y; scrubX = c.x; scrubDir = 0; scrubTurns = 0; scrubT0 = now
            }
        }
    }

    private fun penDown(e: MotionEvent, i: Int) {
        if (penId != -1 && !penIsFinger) { ignored.add(e.getPointerId(i)); return }
        val type = e.getToolType(i)
        if (type == MotionEvent.TOOL_TYPE_STYLUS) m.penSeen()
        // el lápiz manda: se acaba lo que hacían los dedos
        endFingers()
        requestUnbufferedDispatch(e)
        val button = (e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY)) != 0
        startPen(e.getPointerId(i), e.getX(i), e.getY(i), if (hasPressure(e, i)) e.getPressure(i).coerceIn(.01f, 1f) else 1f, e.eventTime,
            finger = false, eraser = type == MotionEvent.TOOL_TYPE_ERASER, button = button)
        predictor?.record(e)
    }

    private fun startPen(id: Int, x: Float, y: Float, p: Float, t: Long, finger: Boolean, eraser: Boolean, button: Boolean) {
        val h = m.penHandler(eraser, button, x, y) ?: return
        penId = id; pen = h; penIsFinger = finger
        penT0 = SystemClock.uptimeMillis(); penX0 = x; penY0 = y; penX = x; penY = y; penMoved = false
        m.penDown = true
        h.down(x, y, p, t)
    }

    /** Suelta lo que hacía el que dibuja, y lo devuelve para terminarlo o cancelarlo. */
    private fun takePen(): PenHandler? {
        val h = pen
        penId = -1; pen = null; penIsFinger = false
        m.penDown = false
        return h
    }

    /** Un segundo dedo: se deja de dibujar con el primero (si recién empezó, el trazo no cuenta). */
    private fun endFingerStroke(t: Long) {
        if (!penIsFinger || penId == -1) return
        val fresh = SystemClock.uptimeMillis() - penT0 < 350 || !penMoved
        takePen()?.let { if (fresh) it.cancel() else it.up(penX, penY, t) }
    }

    private fun endFingerPick(t: Long) {
        val h = fingerPick ?: return
        val f = fingers[fingerPickId]
        fingerPick = null; fingerPickId = -1
        if (f != null) h.up(f.x, f.y, t) else h.cancel()
    }

    private fun move(e: MotionEvent) {
        val i = if (penId != -1) e.findPointerIndex(penId) else -1
        if (i >= 0) movePen(e, i)
        var moved = false
        var palm = -1
        for ((id, f) in fingers) {
            val k = e.findPointerIndex(id)
            if (k < 0) continue
            f.x = e.getX(k); f.y = e.getY(k)
            if (hypot(f.x - f.x0, f.y - f.y0) > 10 * dp) moved = true
            if (isPalm(e, k, PALM_MOVE)) palm = id
        }
        if (moved) { tapBad = true; main.removeCallbacks(holdPick); main.removeCallbacks(undoAgain) }
        if (palm >= 0) { dropPalm(palm); return }
        val h = fingerPick
        if (h != null) {
            fingers[fingerPickId]?.let { h.move(listOf(PenPoint(it.x, it.y, 1f, e.eventTime)), null) }
            return
        }
        if (three) { if (fingers.size >= 3) threeFingers(); return }
        if (pinching && fingers.size >= 2) {
            val (a, b) = fingers.values.take(2)
            val x1 = a.x; val y1 = a.y; val x2 = b.x; val y2 = b.y
            pinchMin = minOf(pinchMin, hypot(x2 - x1, y2 - y1) / pinchD0)
            m.rt.post { it.view.pinchMove(x1, y1, x2, y2); it.viewChanged() }
        } else if (panning && fingers.size == 1) {
            val f = fingers.values.first()
            val dx = f.x - lastPanX; val dy = f.y - lastPanY
            lastPanX = f.x; lastPanY = f.y
            if (dx != 0f || dy != 0f) m.rt.post { it.view.pan(dx, dy); it.viewChanged() }
        }
    }

    /** El que dibuja: todas las muestras intermedias, y las que predice el sistema. */
    private fun movePen(e: MotionEvent, i: Int) {
        val h = pen ?: return
        val pressure = hasPressure(e, i)
        val pts = samples(e, i, pressure)
        penX = e.getX(i); penY = e.getY(i)
        if (!penMoved && hypot(penX - penX0, penY - penY0) > 6 * dp) penMoved = true
        if (!penIsFinger && m.showPerf) rate.add(pts.size, e.eventTime)?.let { r -> m.penRateNow(r) }
        h.move(pts, if (penIsFinger) null else predict(e, pressure))
    }

    private fun predict(e: MotionEvent, pressure: Boolean): List<PenPoint>? {
        val p = predictor ?: return null
        p.record(e)
        val ahead = p.predict() ?: return null
        val j = ahead.findPointerIndex(penId)
        val pts = if (j >= 0) samples(ahead, j, pressure) else null
        ahead.recycle()
        return pts
    }

    private fun startPan(x: Float, y: Float) { panning = true; lastPanX = x; lastPanY = y }

    private fun startPinch() {
        val (a, b) = fingers.values.take(2)
        val x1 = a.x; val y1 = a.y; val x2 = b.x; val y2 = b.y
        pinching = true
        pinchT0 = SystemClock.uptimeMillis(); pinchD0 = hypot(x2 - x1, y2 - y1).coerceAtLeast(1f); pinchMin = 1f
        m.rt.post { it.view.pinchBegin(x1, y1, x2, y2) }
    }

    private fun up(e: MotionEvent, i: Int, canceled: Boolean) {
        val id = e.getPointerId(i)
        if (ignored.remove(id)) return
        // el sistema se dio cuenta de que era la palma
        if (canceled) tapBad = true
        if (id == penId) {
            val finger = penIsFinger
            takePen()?.let { if (canceled) it.cancel() else it.up(e.getX(i), e.getY(i), e.eventTime) }
            if (finger) { fingers.remove(id); if (fingers.isEmpty()) endTap() }
            return
        }
        val f = fingers[id] ?: return
        f.x = e.getX(i); f.y = e.getY(i)
        if (id == fingerPickId) {
            if (canceled) cancelFingerPick() else endFingerPick(e.eventTime)
            fingers.remove(id); tapN = 0
            return
        }
        fingers.remove(id)
        fingerGone()
    }

    /** Se levantó un dedo que navegaba: qué pasa con los que quedan. */
    private fun fingerGone() {
        main.removeCallbacks(holdPick)
        if (fingers.size < 2) {
            main.removeCallbacks(undoAgain)
            if (pinching) {
                pinching = false
                // pellizco rápido hacia adentro: el lienzo entero en la pantalla
                if (SystemClock.uptimeMillis() - pinchT0 < 320 && pinchMin < .72f) {
                    tapBad = true
                    m.engine { it.view.fit(it.doc.w, it.doc.h); it.viewChanged() }
                }
            }
        }
        if (fingers.isEmpty()) { three = false; panning = false; endTap() }
        else if (fingers.size == 1 && !three && !m.fingerDraws()) fingers.values.first().let { startPan(it.x, it.y) }
    }

    /** Lo que parecía un dedo era la palma, que se fue apoyando: deja de contar. */
    private fun dropPalm(id: Int) {
        ignored.add(id)
        tapBad = true
        if (id == penId) takePen()?.cancel()
        if (id == fingerPickId) cancelFingerPick()
        fingers.remove(id)
        fingerGone()
    }

    private class At(val x: Float, val y: Float)
    private fun centroid() = At(fingers.values.map { it.x }.average().toFloat(), fingers.values.map { it.y }.average().toFloat())

    // ---------- gestos ----------

    /** Mantener un dedo quieto: cuentagotas con la lupa (se suelta y vuelve la herramienta). */
    private val holdPick = Runnable {
        if (fingers.size != 1 || tapBad || penId != -1 || fingerPick != null) return@Runnable
        val (id, f) = fingers.entries.first()
        panning = false; tapBad = true
        fingerPickId = id
        fingerPick = PickHandler(m, temporary = true).also { it.down(f.x, f.y, 1f, SystemClock.uptimeMillis()) }
    }

    private fun cancelFingerPick() { fingerPick?.cancel(); fingerPick = null; fingerPickId = -1 }

    /** Mantener dos dedos quietos: deshace seguido hasta soltar. */
    private val undoAgain = object : Runnable {
        override fun run() {
            if (fingers.size != 2 || three || (tapBad && !undoing)) return
            undoing = true; tapBad = true
            m.undo()
            main.postDelayed(this, 140)
        }
    }

    /** Tres dedos: frotar de lado a lado borra la capa; deslizar hacia abajo abre copiar y pegar. */
    private fun threeFingers() {
        if (threeDone) return
        val c = centroid()
        val dx = c.x - scrubX
        if (abs(dx) > 28 * dp) {
            val dir = if (dx > 0) 1 else -1
            if (scrubDir != 0 && dir != scrubDir) scrubTurns++
            scrubDir = dir; scrubX = c.x
        }
        if (scrubTurns >= 3 && SystemClock.uptimeMillis() - scrubT0 < 2000) {
            threeDone = true; tapBad = true
            m.act { it.clearLayer() }
            m.say("Capa borrada (deshacer para recuperarla)")
        } else if (c.y - threeY0 > 70 * dp && abs(c.x - threeX0) < 60 * dp && scrubTurns == 0) {
            threeDone = true; tapBad = true
            m.studio.pop = "clip"
        }
    }

    /** Se levantaron todos: si fue un toque corto y quieto con varios dedos, es un gesto. */
    private fun endTap() {
        val n = tapN
        tapN = 0
        if (tapBad || n < 2 || SystemClock.uptimeMillis() - tapT0 > 400) return
        m.fingerTap(n, tapCx, tapCy)
    }

    /** Nada de lo que hacían los dedos sigue. */
    private fun stopFingers() {
        main.removeCallbacks(holdPick); main.removeCallbacks(undoAgain)
        cancelFingerPick()
        three = false; pinching = false; panning = false; tapN = 0
    }

    /** Llegó el lápiz: los dedos que estaban ya no cuentan. */
    private fun endFingers() {
        stopFingers()
        if (penIsFinger) takePen()?.cancel()
        ignored.addAll(fingers.keys)
        fingers.clear()
    }

    private fun cancelAll() {
        stopFingers()
        takePen()?.cancel()
        fingers.clear(); ignored.clear()
    }

    // ---------- el lápiz que flota y la rueda del ratón ----------

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS && e.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) return super.onGenericMotionEvent(e)
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> m.rt.post { it.hover(x, y) }
            MotionEvent.ACTION_HOVER_EXIT -> m.rt.post { it.hoverEnd() }
            MotionEvent.ACTION_SCROLL -> {
                val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (v != 0f) m.rt.post { it.view.zoomAt(x, y, if (v > 0) 1.15f else 1 / 1.15f); it.viewChanged() }
            }
        }
        return true
    }

    private companion object {
        /** Lado (dp) de un contacto que ya se apoya como una palma, y de uno que creció hasta serlo. */
        const val PALM_DOWN = 42f
        const val PALM_MOVE = 96f
    }
}
