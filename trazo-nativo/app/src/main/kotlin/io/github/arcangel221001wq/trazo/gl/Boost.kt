package io.github.arcangel221001wq.trazo.gl

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.util.Log
import android.view.Surface
import androidx.annotation.RequiresApi

/**
 * Lo que el modo de aceleración por hardware le pide al sistema para el hilo de dibujo: una sesión de rendimiento (Android 12+) y
 * los cuadros por segundo de la superficie del lienzo (Android 11+). Se usa solo desde ese hilo.
 */
internal class Boost(private val ctx: Context, private val tid: Int) {
    private var on = false
    private var hz = 60f
    private var session: Session? = null

    private var want = 0f
    private var surface: Surface? = null
    /** La superficie a la que ya se le pidió una frecuencia (con el modo apagado no se le pide nada). */
    private var asked: Surface? = null

    /** Enciende o apaga la sesión de rendimiento. Contesta si quedó andando, o null si no se pidió. */
    fun set(on: Boolean): Boolean? {
        this.on = on
        if (!on) { close(); return null }
        val t = target()
        session?.target(t) ?: run { session = if (Build.VERSION.SDK_INT >= 31) runCatching { HintSession.create(ctx, tid, t) }.getOrNull() else null }
        return session != null
    }

    /** La frecuencia de la pantalla: dice cuánto tiempo tiene cada cuadro. */
    fun refresh(rate: Float) {
        if (!(rate > 1f) || rate == hz) return
        hz = rate
        session?.target(target())
    }

    private fun target() = (1_000_000_000.0 / hz.coerceIn(24f, 240f)).toLong()

    /** Cuánto tardó un cuadro: el sistema sube el ritmo del procesador antes de que se pierda uno. */
    fun report(ns: Long) { session?.report(ns) }

    /** Cuántos cuadros por segundo pedirle a la superficie del lienzo (0: los que elija el sistema). */
    fun frameRate(rate: Float) { want = rate; vote() }
    fun surface(s: Surface?) { surface = s; if (s == null) asked = null else vote() }

    private fun vote() {
        val s = surface ?: return
        if (Build.VERSION.SDK_INT < 30 || !s.isValid) return
        // nunca se le pidió nada: no hay nada que quitar
        if (want <= 0f && asked !== s) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) s.setFrameRate(want, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
            else s.setFrameRate(want, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }.onFailure { Log.w("Trazo", "setFrameRate", it) }
        asked = if (want > 0f) s else null
    }

    fun close() { session?.close(); session = null }

    /** Lo que se usa de la sesión (así la clase de Android 12 solo se carga donde existe). */
    private interface Session {
        fun report(ns: Long)
        fun target(ns: Long)
        fun close()
    }

    @RequiresApi(31)
    private class HintSession(private val s: PerformanceHintManager.Session) : Session {
        override fun report(ns: Long) { if (ns > 0) runCatching { s.reportActualWorkDuration(ns) } }
        override fun target(ns: Long) { runCatching { s.updateTargetWorkDuration(ns) } }
        override fun close() { runCatching { s.close() } }

        companion object {
            fun create(c: Context, tid: Int, target: Long): Session? =
                c.getSystemService(PerformanceHintManager::class.java)?.createHintSession(intArrayOf(tid), target)?.let { HintSession(it) }
        }
    }
}
