package com.doppel.tableta.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.TypedValue
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.core.graphics.withTranslation
import com.doppel.tableta.input.FingerView
import com.doppel.tableta.screen.ScreenMirror
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lo que se dibuja en la tableta. Lo escribe el hilo principal y lo lee el
 * hilo de dibujo; todo es pequeño y se copia bajo un candado corto.
 */
class InkState {
    private val lock = Any()
    private val cap = 2048
    private val xs = FloatArray(cap)
    private val ys = FloatArray(cap)
    private val ws = FloatArray(cap)
    private val ts = LongArray(cap)
    private val starts = BooleanArray(cap)
    private var head = 0
    private var count = 0
    private var newStroke = true

    @Volatile var penX = 0f
    @Volatile var penY = 0f
    @Volatile var penInRange = false
    @Volatile var penContact = false
    @Volatile var penEraser = false
    @Volatile var fingers: List<FingerView> = emptyList()
    @Volatile var gestureText: String? = null
    @Volatile var gestureAtMs = 0L
    @Volatile var status: String = ""
    @Volatile var statusColor: Int = Color.WHITE
    @Volatile var statusAtMs = 0L
    @Volatile var statusSticky = false
    @Volatile var areaLabel: String = ""
    @Volatile var area = RectF()
    @Volatile var menuButton: RectF? = null
    @Volatile var showInk = true
    @Volatile var showCursor = true
    @Volatile var showTouches = false
    /** Cuánto dura la estela de tinta en la tableta. */
    @Volatile var inkFadeMs = 1200L
    /** La pantalla de la PC, que se dibuja debajo de todo (null: no se muestra). */
    @Volatile var mirror: ScreenMirror? = null

    fun addPoint(x: Float, y: Float, width: Float) {
        synchronized(lock) {
            xs[head] = x
            ys[head] = y
            ws[head] = width
            ts[head] = SystemClock.uptimeMillis()
            starts[head] = newStroke
            newStroke = false
            head = (head + 1) % cap
            if (count < cap) count++
        }
    }

    fun endStroke() {
        synchronized(lock) { newStroke = true }
    }

    fun clearInk() {
        synchronized(lock) {
            count = 0
            newStroke = true
        }
    }

    fun gesture(text: String) {
        gestureText = text
        gestureAtMs = SystemClock.uptimeMillis()
    }

    fun setStatus(text: String, color: Int, sticky: Boolean) {
        status = text
        statusColor = color
        statusSticky = sticky
        statusAtMs = SystemClock.uptimeMillis()
    }

    /** Copia los puntos aún visibles (más nuevos que [sinceMs]) en orden. */
    fun copyRecent(sinceMs: Long, out: Points): Int {
        synchronized(lock) {
            out.n = 0
            var i = (head - count + cap) % cap
            for (k in 0 until count) {
                if (ts[i] >= sinceMs) {
                    out.ensure(out.n + 1)
                    out.x[out.n] = xs[i]
                    out.y[out.n] = ys[i]
                    out.w[out.n] = ws[i]
                    out.t[out.n] = ts[i]
                    out.s[out.n] = starts[i]
                    out.n++
                }
                i = (i + 1) % cap
            }
            return out.n
        }
    }

    class Points {
        var n = 0
        var x = FloatArray(256)
        var y = FloatArray(256)
        var w = FloatArray(256)
        var t = LongArray(256)
        var s = BooleanArray(256)
        fun ensure(size: Int) {
            if (size <= x.size) return
            val c = maxOf(size, x.size * 2)
            x = x.copyOf(c)
            y = y.copyOf(c)
            w = w.copyOf(c)
            t = t.copyOf(c)
            s = s.copyOf(c)
        }
    }
}

/**
 * Superficie de dibujo con hilo propio sincronizado con la pantalla
 * (Choreographer): dibuja a la frecuencia del panel (60/90/120 Hz) y solo
 * cuando algo cambió, sin tocar el hilo que recibe el lápiz.
 */
@SuppressLint("ViewConstructor")
class TabletSurface(context: Context, val ink: InkState) : SurfaceView(context), SurfaceHolder.Callback {
    private var render: RenderThread? = null
    var preferredFps = 0f

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun requestRender() {
        render?.request()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (Build.VERSION.SDK_INT >= 30 && preferredFps > 0f) {
            runCatching { holder.surface.setFrameRate(preferredFps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
        }
        val dm = resources.displayMetrics
        render = RenderThread(holder, SurfacePainter(ink, dm.density, SurfaceTextSizes.of(dm))).also { it.start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        render?.request()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        render?.quitAndWait()
        render = null
    }

    private class RenderThread(
        private val holder: SurfaceHolder,
        private val painter: SurfacePainter,
    ) : HandlerThread("doppel-dibujo", android.os.Process.THREAD_PRIORITY_DISPLAY), Choreographer.FrameCallback {
        private lateinit var handler: Handler
        private var choreographer: Choreographer? = null
        private val pending = AtomicBoolean(false)
        @Volatile private var quitting = false

        override fun onLooperPrepared() {
            handler = Handler(looper)
            choreographer = Choreographer.getInstance()
            request()
        }

        fun request() {
            if (quitting || !::handler.isInitialized) return
            if (pending.compareAndSet(false, true)) handler.post { choreographer?.postFrameCallback(this) }
        }

        fun quitAndWait() {
            quitting = true
            quitSafely()
            runCatching { join(500) }
        }

        override fun doFrame(frameTimeNanos: Long) {
            pending.set(false)
            if (quitting) return
            val animating = draw()
            if (animating) request()
        }

        /** Devuelve true si hay algo animándose (hay que seguir dibujando). */
        private fun draw(): Boolean {
            val c: Canvas = try {
                holder.lockHardwareCanvas()
            } catch (e: Exception) {
                null
            } ?: return false
            val now = SystemClock.uptimeMillis()
            val mirror = painter.ink.mirror
            var shown = ScreenMirror.NONE
            var animating = false
            try {
                shown = painter.background(c, mirror)
                animating = painter.overlay(c, now)
            } finally {
                runCatching { holder.unlockCanvasAndPost(c) }
            }
            // Ya en pantalla: acuse a la PC (que entonces manda el siguiente).
            mirror?.afterDraw(shown)
            return animating
        }
    }
}

/** Tamaños de los textos de la superficie, en píxeles: siguen el tamaño de letra del sistema (sp). */
internal class SurfaceTextSizes(val label: Float, val status: Float, val gesture: Float) {
    companion object {
        fun of(dm: DisplayMetrics): SurfaceTextSizes {
            val sp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, dm) }
            return SurfaceTextSizes(label = sp(13f), status = sp(15f), gesture = sp(34f))
        }
    }
}

/**
 * Lo que pinta cada cuadro de la superficie, en cualquier Canvas: el de la
 * pantalla (hilo de dibujo) o un Bitmap en las pruebas.
 */
internal class SurfacePainter(val ink: InkState, private val density: Float, sizes: SurfaceTextSizes) {
    private val pts = InkState.Points()

    private val bg = Color.rgb(0x12, 0x12, 0x1A)
    private val outside = Paint().apply { color = Color.rgb(0x0A, 0x0A, 0x10) }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.argb(70, 160, 160, 220)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(160, 200, 200, 230) // 5:1 sobre el fondo
        textSize = sizes.label
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.rgb(0xFF, 0x8A, 0x65)
    }
    private val cursor = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.argb(200, 255, 255, 255)
    }
    /** Contorno oscuro: el cursor se ve sobre un lienzo blanco de la PC. */
    private val cursorEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        color = Color.argb(150, 0, 0, 0)
    }
    private val dotEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val finger = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 30, 30, 44) }
    private val pillText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizes.status
        color = Color.WHITE
    }
    /** El aviso de arriba ya acomodado en líneas; se rehace solo si cambia el texto o el ancho. */
    private var statusLayout: StaticLayout? = null
    private var statusLayoutFor = ""
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizes.gesture
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    // El botón del menú: oscuro con borde y rayas blancas, para que se vea
    // igual sobre el fondo de la app que sobre un lienzo blanco de la PC.
    private val button = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(170, 18, 18, 26) }
    private val buttonEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.argb(110, 255, 255, 255)
    }
    private val buttonIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 255, 255, 255)
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val tmp = RectF()

    /** El fondo: la pantalla de la PC (si hay), lo que queda fuera de la zona activa y su nombre. Devuelve el cuadro mostrado. */
    fun background(c: Canvas, mirror: ScreenMirror?): Int {
        var shown = ScreenMirror.NONE
        c.drawColor(bg)
        val a = ink.area
        if (mirror != null) shown = mirror.render(c, a, ink.showCursor && !ink.penInRange, density)
        val w = c.width.toFloat()
        val h = c.height.toFloat()
        if (a.width() > 0f && (a.left > 0.5f || a.top > 0.5f || a.right < w - 0.5f || a.bottom < h - 0.5f)) {
            c.drawRect(0f, 0f, w, a.top, outside)
            c.drawRect(0f, a.bottom, w, h, outside)
            c.drawRect(0f, a.top, a.left, a.bottom, outside)
            c.drawRect(a.right, a.top, w, a.bottom, outside)
            c.drawRect(a, border)
        }
        if (ink.areaLabel.isNotEmpty() && mirror?.hasImage != true) {
            c.drawText(ink.areaLabel, a.left + 12f * density, a.bottom - 12f * density, label)
        }
        return shown
    }

    /** Lo de encima: el botón del menú, la tinta, el cursor, los dedos y los avisos. Devuelve true si algo se anima. */
    fun overlay(c: Canvas, now: Long): Boolean {
        var animating = false
        val w = c.width.toFloat()
        val h = c.height.toFloat()
        ink.menuButton?.let { r ->
            tmp.set(r)
            tmp.inset(6f * density, 6f * density)
            c.drawRoundRect(tmp, 12f * density, 12f * density, button)
            c.drawRoundRect(tmp, 12f * density, 12f * density, buttonEdge)
            val cx = tmp.centerX()
            val cy = tmp.centerY()
            val hw = tmp.width() * 0.25f
            for (k in -1..1) c.drawLine(cx - hw, cy + k * 6f * density, cx + hw, cy + k * 6f * density, buttonIcon)
        }

        if (ink.showInk) animating = drawInk(c, now) || animating

        if (ink.showCursor && ink.penInRange) {
            if (ink.penContact) {
                c.drawCircle(ink.penX, ink.penY, 3.5f * density, dotEdge)
                c.drawCircle(ink.penX, ink.penY, 2.5f * density, dot)
            } else {
                cursor.color = if (ink.penEraser) Color.argb(220, 255, 120, 120) else Color.argb(220, 255, 255, 255)
                c.drawCircle(ink.penX, ink.penY, 7f * density, cursorEdge)
                c.drawCircle(ink.penX, ink.penY, 7f * density, cursor)
                c.drawCircle(ink.penX, ink.penY, 2.5f * density, dotEdge)
                c.drawCircle(ink.penX, ink.penY, 1.5f * density, dot)
            }
        }

        for (f in ink.fingers) {
            val color = when (f.state) {
                FingerView.SENT -> Color.argb(110, 120, 200, 255)
                FingerView.REJECTED -> Color.argb(if (ink.showTouches) 90 else 0, 255, 80, 80)
                else -> Color.argb(if (ink.showTouches) 70 else 40, 200, 200, 200)
            }
            if (Color.alpha(color) == 0) continue
            finger.color = color
            val r = if (ink.showTouches && f.sizePx > 0f) (f.sizePx / 2f).coerceIn(12f * density, 80f * density) else 22f * density
            c.drawCircle(f.x, f.y, r, finger)
        }

        animating = drawGesture(c, now, w, h) || animating
        animating = drawStatus(c, now, w) || animating
        return animating
    }

    private fun drawInk(c: Canvas, now: Long): Boolean {
        val fade = ink.inkFadeMs.coerceAtLeast(1L)
        val n = ink.copyRecent(now - fade, pts)
        if (n == 0) return false
        for (i in 1 until n) {
            if (pts.s[i]) continue
            val age = now - pts.t[i]
            val alpha = (255 * (1f - age.toFloat() / fade)).toInt().coerceIn(0, 255)
            if (alpha == 0) continue
            stroke.alpha = alpha
            stroke.strokeWidth = pts.w[i] * density
            c.drawLine(pts.x[i - 1], pts.y[i - 1], pts.x[i], pts.y[i], stroke)
        }
        return true
    }

    private fun drawGesture(c: Canvas, now: Long, w: Float, h: Float): Boolean {
        val text = ink.gestureText ?: return false
        val age = now - ink.gestureAtMs
        if (age > GESTURE_MS) return false
        val alpha = (255 * (1f - age.toFloat() / GESTURE_MS)).toInt().coerceIn(0, 255)
        big.alpha = alpha
        pill.alpha = (alpha * 0.8f).toInt()
        val tw = big.measureText(text)
        tmp.set(w / 2 - tw / 2 - 28 * density, h / 2 - 44 * density, w / 2 + tw / 2 + 28 * density, h / 2 + 24 * density)
        c.drawRoundRect(tmp, 20 * density, 20 * density, pill)
        c.drawText(text, w / 2, h / 2, big)
        pill.alpha = 200
        return true
    }

    private fun drawStatus(c: Canvas, now: Long, w: Float): Boolean {
        val text = ink.status
        if (text.isEmpty()) return false
        val age = now - ink.statusAtMs
        val sticky = ink.statusSticky
        if (!sticky && age > STATUS_MS) return false
        val alpha = if (sticky) 255 else (255 * ((STATUS_MS - age).coerceAtMost(600).toFloat() / 600f)).toInt().coerceIn(0, 255)
        val padX = 16 * density
        val padY = 7 * density
        // Un aviso largo se parte en dos líneas y, si no cabe, termina en «…»: nunca se sale de la pantalla.
        val maxText = (w - 2 * (12 * density + padX)).toInt().coerceAtLeast(1)
        val key = "${maxText}|$text"
        if (key != statusLayoutFor) {
            val width = kotlin.math.ceil(pillText.measureText(text)).toInt().coerceIn(1, maxText)
            statusLayout = StaticLayout.Builder.obtain(text, 0, text.length, pillText, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setIncludePad(false)
                .build()
            statusLayoutFor = key
        }
        val layout = statusLayout ?: return false
        var lineW = 0f
        for (i in 0 until layout.lineCount) lineW = maxOf(lineW, layout.getLineWidth(i))
        pill.alpha = (alpha * 0.8f).toInt()
        pillText.color = ink.statusColor
        pillText.alpha = alpha
        val top = 14f * density
        tmp.set(w / 2 - lineW / 2 - padX, top, w / 2 + lineW / 2 + padX, top + layout.height + 2 * padY)
        val radius = minOf(16 * density, tmp.height() / 2)
        c.drawRoundRect(tmp, radius, radius, pill)
        c.withTranslation(w / 2 - layout.width / 2f, top + padY) { layout.draw(this) }
        pill.alpha = 200
        return !sticky
    }

    companion object {
        const val GESTURE_MS = 900L
        const val STATUS_MS = 4000L
    }
}
