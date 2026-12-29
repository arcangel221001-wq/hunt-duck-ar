package com.doppel.tableta.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.doppel.tableta.net.Connection
import com.doppel.tableta.net.ScreenFormat
import com.doppel.tableta.net.ScreenFrameMsg
import com.doppel.tableta.net.ScreenStatus
import com.doppel.tableta.net.ScreenTile
import com.doppel.tableta.net.Wire
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * La pantalla de la PC en la tableta.
 *
 * - El hilo de red entrega los mosaicos de cada cuadro; varios hilos los
 *   decodifican en paralelo mientras siguen llegando los demás.
 * - El hilo de dibujo aplica los cuadros completos, en orden, sobre una
 *   cuadrícula de bitmaps: solo se vuelven a subir a la GPU los mosaicos que
 *   cambiaron, y un mosaico completo se cambia por el nuevo sin copiarlo.
 * - En cuanto el cuadro está en pantalla se avisa a la PC (acuse), que nunca
 *   tiene más de dos cuadros en camino: no se acumula retraso.
 */
class ScreenMirror(threads: Int = defaultThreads()) : Connection.ScreenSink {

    interface Callbacks {
        /** El cuadro [frame] ya se mostró: avisar a la PC. */
        fun ack(frame: Int)

        /** Hay algo nuevo que dibujar. */
        fun redraw()

        /** La PC dice por qué no llega su pantalla, o que ya volvió (SCREEN_OK). */
        fun status(code: Int, message: String)

        /** Algo llegó mal: conviene pedir la imagen completa otra vez. */
        fun resync()
    }

    @Volatile var callbacks: Callbacks? = null

    /** Un pedazo listo para aplicar: un color sólido o un bitmap decodificado. */
    private class Patch(val x: Int, val y: Int, val w: Int, val h: Int, val color: Int, val bitmap: Bitmap?)

    private class Pending(val format: ScreenFormat, val frame: ScreenFrameMsg, val tiles: List<Future<Patch?>>) {
        fun ready() = tiles.all { it.isDone }
    }

    private val executor: ExecutorService = Executors.newFixedThreadPool(threads.coerceAtLeast(1)) { r ->
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT + android.os.Process.THREAD_PRIORITY_LESS_FAVORABLE) }
            r.run()
        }, "doppel-pantalla").apply { isDaemon = true }
    }

    /** Bitmaps del tamaño de un mosaico para decodificar sin pedir memoria nueva. */
    private val pool = ConcurrentLinkedQueue<Bitmap>()
    private val poolSize = AtomicInteger()
    private val pending = ConcurrentLinkedQueue<Pending>()

    // --- Estado del hilo de red (bajo netLock) ---
    private val netLock = Any()
    private var format: ScreenFormat? = null
    private var tiles = ArrayList<Future<Patch?>>()
    /**
     * La transmisión que hay que mostrar (null: ninguna). Se compara por
     * identidad, no por número: otra PC (o la misma reiniciada) puede repetir
     * números de transmisión.
     */
    @Volatile private var current: ScreenFormat? = null
    @Volatile private var poolTile = DEFAULT_TILE

    // --- Estado del hilo de dibujo ---
    @Volatile private var shown: ScreenFormat? = null
    private var cols = 0
    private var rows = 0
    private var cells: Array<Bitmap?> = emptyArray()
    private val cellCanvas = Canvas()
    private var retiring = ArrayList<Bitmap>()
    private var retired = ArrayList<Bitmap>()
    private var cursorX = 0
    private var cursorY = 0
    private var cursorVisible = false
    @Volatile private var clearRequested = false

    private val src = Rect()
    private val dst = RectF()
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val solidPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    private val arrowFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val arrowEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val arrow = Path()
    private var arrowScale = 0f

    /** Ya hay una imagen de la PC en pantalla. */
    @Volatile var hasImage = false
        private set

    /** Cuadros mostrados (para estadísticas y pruebas). */
    @Volatile var framesShown = 0
        private set

    /** Cómo captura la PC (Wire.METHOD_*), o -1 si todavía no hay imagen. */
    val method: Int get() = shown?.method ?: -1

    // ------------------------------------------------------------------
    // Hilo de red

    override fun onScreenFormat(f: ScreenFormat) {
        synchronized(netLock) {
            format = f
            discard(tiles)
            tiles = ArrayList()
            current = f
            poolTile = f.tile
        }
    }

    override fun onScreenTile(t: ScreenTile) {
        synchronized(netLock) {
            val f = format ?: return
            if (t.stream != f.stream) return
            if (t.x + t.w > f.w || t.y + t.h > f.h) return // fuera de la imagen: se ignora
            tiles += when (t.kind) {
                Wire.TILE_SOLID -> CompletableFuture.completedFuture(Patch(t.x, t.y, t.w, t.h, t.solidColor or OPAQUE, null))
                Wire.TILE_JPEG -> try {
                    executor.submit<Patch?> {
                        val p = decode(t, f.tile)
                        callbacks?.redraw()
                        p
                    }
                } catch (e: RejectedExecutionException) {
                    return
                }
                else -> CompletableFuture.completedFuture(null)
            }
        }
    }

    override fun onScreenFrame(f: ScreenFrameMsg) {
        synchronized(netLock) {
            val fmt = format ?: return
            if (f.stream != fmt.stream) return
            val list = tiles
            tiles = ArrayList()
            if (list.size != f.tiles) {
                discard(list)
                callbacks?.resync()
                return
            }
            pending.add(Pending(fmt, f, list))
        }
        callbacks?.redraw()
    }

    override fun onScreenStatus(s: ScreenStatus) {
        callbacks?.status(s.code, s.message)
    }

    private fun decode(t: ScreenTile, tile: Int): Patch? {
        val reuse = pool.poll()?.also { poolSize.decrementAndGet() }
            ?: runCatching { createBitmap(tile, tile) }.getOrNull()
        val opts = BitmapFactory.Options().apply {
            inMutable = true
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inBitmap = reuse
        }
        val bmp = try {
            BitmapFactory.decodeByteArray(t.payload, t.dataOff, t.dataLen, opts)
        } catch (e: IllegalArgumentException) {
            // No cupo en el bitmap reutilizado: uno nuevo.
            BitmapFactory.decodeByteArray(t.payload, t.dataOff, t.dataLen, BitmapFactory.Options().apply { inMutable = true })
        }
        if (reuse != null && bmp !== reuse) giveBack(reuse)
        if (bmp == null || bmp.width != t.w || bmp.height != t.h) {
            if (bmp != null) giveBack(bmp)
            callbacks?.resync()
            return null
        }
        return Patch(t.x, t.y, t.w, t.h, 0, bmp)
    }

    private fun giveBack(b: Bitmap) {
        val tile = poolTile
        if (!b.isRecycled && b.isMutable && b.allocationByteCount >= tile * tile * 4 && poolSize.get() < MAX_POOL) {
            pool.add(b)
            poolSize.incrementAndGet()
        } else {
            b.recycle()
        }
    }

    private fun discard(list: List<Future<Patch?>>) {
        for (f in list) {
            if (f.isDone) runCatching { f.get()?.bitmap?.let(::giveBack) } else f.cancel(false)
        }
    }

    // ------------------------------------------------------------------
    // Hilo principal

    /** Borra la imagen (al desconectar o al apagar la pantalla de la PC). */
    fun clear() {
        synchronized(netLock) {
            format = null
            discard(tiles)
            tiles = ArrayList()
            current = null
        }
        clearRequested = true
        hasImage = false
        callbacks?.redraw()
    }

    /** Libera los hilos (al cerrar la actividad). */
    fun close() {
        clear()
        executor.shutdownNow()
    }

    // ------------------------------------------------------------------
    // Hilo de dibujo

    /**
     * Aplica los cuadros completos y dibuja la imagen dentro de [area].
     * Devuelve el último cuadro aplicado (para avisar a la PC después de
     * mostrarlo con [afterDraw]) o [NONE].
     */
    fun render(c: Canvas, area: RectF, showCursor: Boolean, density: Float): Int {
        if (clearRequested) clearNow()
        var applied = NONE
        while (true) {
            val p = pending.peek() ?: break
            if (p.format !== current) {
                pending.poll()
                discard(p.tiles) // de una transmisión vieja (o ya borrada)
                continue
            }
            if (!p.ready()) break
            pending.poll()
            if (shown !== p.format) startStream(p.format)
            for (t in p.tiles) {
                val patch = runCatching { t.get() }.getOrNull() ?: continue
                apply(patch)
            }
            cursorX = p.frame.cursorX
            cursorY = p.frame.cursorY
            cursorVisible = p.frame.cursorVisible
            applied = p.frame.frame
            framesShown++
            hasImage = true
        }
        val f = shown ?: return applied
        if (area.width() <= 0f || area.height() <= 0f) return applied
        val sx = area.width() / f.w
        val sy = area.height() / f.h
        for (cy in 0 until rows) {
            for (cx in 0 until cols) {
                val b = cells[cy * cols + cx] ?: continue
                val x0 = cx * f.tile
                val y0 = cy * f.tile
                val x1 = minOf(x0 + f.tile, f.w)
                val y1 = minOf(y0 + f.tile, f.h)
                src.set(0, 0, x1 - x0, y1 - y0)
                // Bordes redondeados a píxeles enteros: sin rendijas entre mosaicos.
                dst.set(
                    (area.left + x0 * sx).roundToInt().toFloat(),
                    (area.top + y0 * sy).roundToInt().toFloat(),
                    (area.left + x1 * sx).roundToInt().toFloat(),
                    (area.top + y1 * sy).roundToInt().toFloat(),
                )
                c.drawBitmap(b, src, dst, tilePaint)
            }
        }
        if (showCursor && cursorVisible && hasImage) {
            val x = area.left + cursorX * sx
            val y = area.top + cursorY * sy
            if (area.contains(x, y)) drawArrow(c, x, y, density)
        }
        return applied
    }

    /** Después de mostrar el cuadro: acuse a la PC y reciclar lo que ya no se usa. */
    fun afterDraw(applied: Int) {
        if (applied != NONE) callbacks?.ack(applied)
        // Lo retirado hace dos cuadros ya no lo usa nadie (ni la GPU).
        for (b in retired) giveBack(b)
        retired.clear()
        val t = retired
        retired = retiring
        retiring = t
    }

    private fun clearNow() {
        clearRequested = false
        // Lo pendiente no se toca aquí: lo de la transmisión borrada ya no es
        // `current` y se descarta al dibujar, y si ya empezó otra (el primer
        // cuadro, con la imagen completa) se tiene que mostrar.
        hasImage = false
        for (i in cells.indices) cells[i]?.let { retiring += it }
        cells = emptyArray()
        cols = 0
        rows = 0
        shown = null
        cursorVisible = false
    }

    private fun startStream(f: ScreenFormat) {
        val old = shown
        shown = f
        if (old != null && old.w == f.w && old.h == f.h && old.tile == f.tile) return
        for (i in cells.indices) cells[i]?.let { retiring += it }
        cols = (f.w + f.tile - 1) / f.tile
        rows = (f.h + f.tile - 1) / f.tile
        cells = arrayOfNulls(cols * rows)
    }

    private fun cell(i: Int, w: Int, h: Int): Bitmap {
        cells[i]?.let { return it }
        val b = createBitmap(w, h)
        b.eraseColor(Color.BLACK)
        cells[i] = b
        return b
    }

    private fun apply(p: Patch) {
        val f = shown ?: return
        val tile = f.tile
        var consumed = false
        val cx0 = p.x / tile
        val cy0 = p.y / tile
        val cx1 = (p.x + p.w - 1) / tile
        val cy1 = (p.y + p.h - 1) / tile
        for (cy in cy0..minOf(cy1, rows - 1)) {
            for (cx in cx0..minOf(cx1, cols - 1)) {
                val i = cy * cols + cx
                val x0 = cx * tile
                val y0 = cy * tile
                val cw = minOf(tile, f.w - x0)
                val ch = minOf(tile, f.h - y0)
                val whole = p.x == x0 && p.y == y0 && p.w == cw && p.h == ch
                val bmp = p.bitmap
                if (bmp == null) {
                    if (whole && cells[i] != null) {
                        cells[i]!!.eraseColor(p.color)
                    } else {
                        val c = cell(i, cw, ch)
                        cellCanvas.setBitmap(c)
                        solidPaint.color = p.color
                        cellCanvas.drawRect(
                            (maxOf(p.x, x0) - x0).toFloat(), (maxOf(p.y, y0) - y0).toFloat(),
                            (minOf(p.x + p.w, x0 + cw) - x0).toFloat(), (minOf(p.y + p.h, y0 + ch) - y0).toFloat(),
                            solidPaint,
                        )
                    }
                } else if (whole && !consumed) {
                    // El mosaico completo: se cambia el bitmap, sin copiar píxeles.
                    cells[i]?.let { retiring += it }
                    cells[i] = bmp
                    consumed = true
                } else {
                    val c = cell(i, cw, ch)
                    cellCanvas.setBitmap(c)
                    val l = maxOf(p.x, x0)
                    val t = maxOf(p.y, y0)
                    val r = minOf(p.x + p.w, x0 + cw)
                    val b = minOf(p.y + p.h, y0 + ch)
                    src.set(l - p.x, t - p.y, r - p.x, b - p.y)
                    dst.set((l - x0).toFloat(), (t - y0).toFloat(), (r - x0).toFloat(), (b - y0).toFloat())
                    cellCanvas.drawBitmap(bmp, src, dst, null)
                }
            }
        }
        cellCanvas.setBitmap(null)
        if (p.bitmap != null && !consumed) retiring += p.bitmap
    }

    /** La flecha del mouse de la PC (cuando el lápiz no está cerca). */
    private fun drawArrow(c: Canvas, x: Float, y: Float, density: Float) {
        val s = 1.1f * density
        if (s != arrowScale) {
            arrowScale = s
            arrow.reset()
            arrow.moveTo(0f, 0f)
            arrow.lineTo(0f, 17f * s)
            arrow.lineTo(4.2f * s, 13f * s)
            arrow.lineTo(7.2f * s, 19.5f * s)
            arrow.lineTo(10f * s, 18.3f * s)
            arrow.lineTo(7.1f * s, 12f * s)
            arrow.lineTo(12.5f * s, 12f * s)
            arrow.close()
            arrowEdge.strokeWidth = 1.4f * s
        }
        c.withTranslation(x, y) {
            drawPath(arrow, arrowFill)
            drawPath(arrow, arrowEdge)
        }
    }

    companion object {
        const val NONE = Int.MIN_VALUE
        private const val OPAQUE = -0x1000000 // 0xFF000000
        private const val MAX_POOL = 48
        private const val DEFAULT_TILE = 256

        fun defaultThreads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
    }
}
