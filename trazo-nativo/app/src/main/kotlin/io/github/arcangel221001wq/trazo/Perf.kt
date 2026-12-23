package io.github.arcangel221001wq.trazo

/** La GPU: nombre, versión de OpenGL ES, textura más grande y si la máscara del trazo usa media precisión. */
data class GpuInfo(val renderer: String, val version: String, val maxTex: Int, val halfFloat: Boolean)

/** Una medida del indicador de rendimiento: cuadros por segundo mientras hay movimiento y tiempo de cada cuadro. */
data class Perf(val fps: Float, val avgMs: Float, val maxMs: Float)

/**
 * Mide los cuadros del hilo de dibujo. Los cuadros se dibujan solo cuando algo cambia, así que los cuadros por
 * segundo salen del tiempo entre cuadros seguidos (más de 100 ms entre dos es una pausa, no un cuadro lento).
 */
class FrameMeter(private val windowNs: Long = 500_000_000L) {
    private var last = 0L
    private var start = 0L
    private var n = 0
    private var work = 0L
    private var workMax = 0L
    private var gaps = 0L
    private var nGaps = 0

    /** Un cuadro con hora de pantalla [frameNs] que tardó [workNs] en hacerse. Cada medio segundo da una medida. */
    fun frame(frameNs: Long, workNs: Long): Perf? {
        val d = frameNs - last
        if (last != 0L && d in 1..100_000_000L) { gaps += d; nGaps++ }
        last = frameNs
        n++; work += workNs; if (workNs > workMax) workMax = workNs
        if (start == 0L) start = frameNs
        if (frameNs - start < windowNs) return null
        val out = Perf(if (nGaps > 0) 1e9f * nGaps / gaps else 0f, work / n / 1e6f, workMax / 1e6f)
        start = frameNs; n = 0; work = 0L; workMax = 0L; gaps = 0L; nGaps = 0
        return out
    }
}

/** Cuenta las muestras que manda el lápiz (con las intermedias) para saber cuántas llegan por segundo. */
class RateMeter(private val windowMs: Long = 500L) {
    private var start = -1L
    private var count = 0
    private var lastAt = -1L

    /** Llegaron [samples] muestras; la última con hora [t] (ms). Cada medio segundo da muestras por segundo. */
    fun add(samples: Int, t: Long): Int? {
        // una pausa larga (lápiz levantado) empieza otra medida; se cuenta lo que llega después de la primera
        if (start < 0 || t - lastAt > 200L) { start = t; lastAt = t; count = 0; return null }
        lastAt = t
        count += samples
        val span = t - start
        if (span < windowMs) return null
        val rate = (count * 1000L / span).toInt()
        start = t; count = 0
        return rate
    }
}

/** Modos de la pantalla: elegir el de más cuadros por segundo. */
object Refresh {
    data class Mode(val id: Int, val w: Int, val h: Int, val hz: Float)

    /** El modo con más cuadros por segundo de la misma resolución que [current] (cambiar de resolución parpadea). */
    fun best(current: Mode, all: List<Mode>): Mode =
        all.filter { it.w == current.w && it.h == current.h }.maxByOrNull { it.hz }?.takeIf { it.hz > current.hz + .5f } ?: current

    /** Texto corto: «120 Hz». */
    fun label(hz: Float) = "${kotlin.math.round(hz).toInt()} Hz"
}
