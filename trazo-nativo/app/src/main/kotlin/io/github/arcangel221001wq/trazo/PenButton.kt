package io.github.arcangel221001wq.trazo

import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Algo que puede hacer el botón del lápiz. [id]: como se guarda, y como lo llama la página de la versión completa. */
class PenAction(val id: String, val name: String, val icon: String)

object PenActions {
    /** Mientras se tiene apretado, el lápiz hace eso en vez de dibujar. */
    val held = listOf(
        PenAction("pick", "Cuentagotas", "picker"), PenAction("tmp", "Borrar", "eraser"), PenAction("smudge", "Difuminar", "smudge"),
        PenAction("pan", "Mover la vista", "hand"), PenAction("none", "Nada", "pencil"),
    )
    /** Una vez, cada vez que se aprieta: al tocar la pantalla (y ese toque no dibuja), o al soltarlo sin haberla tocado. */
    val once = listOf(
        PenAction("undo", "Deshacer", "undo"), PenAction("redo", "Rehacer", "redo"), PenAction("color", "Rueda de color", "wheel"),
        PenAction("erase", "Pincel o borrador", "brush"), PenAction("swap", "Intercambiar colores", "swap"), PenAction("brushes", "Elegir pincel", "marker"),
        PenAction("side", "Capas", "layers"), PenAction("fit", "Ajustar a la pantalla", "fit"),
    )
    private val all = (held + once).associateBy { it.id }
    /** El menú radial solo está en la versión completa: aquí, en su lugar, se abre la rueda de color. */
    private const val RADIAL = "radial"

    fun known(id: String?) = id == RADIAL || id in all
    fun of(id: String): PenAction = all[if (id == RADIAL) "color" else id] ?: held.first()
}

/**
 * El botón del lápiz tal como lo manda cada tableta, vuelto siempre igual para el resto de la app. Por aquí pasa todo lo que hace el lápiz
 * antes de llegar a ninguna vista.
 *
 * Android dice en cada toque si el botón está apretado. Las Samsung con Android 13 o anterior, además, le cambian el número a la acción (al
 * apoyarlo, 211 en vez de 0…), y las vistas, que no conocen esos números, no se enteran del toque: ni dibujan ni responden. Aquí vuelven a
 * ser los de siempre.
 *
 * El navegador de la versión completa se queda con los toques que traen el botón (los usa para elegir texto) y la página nunca los ve. Por
 * eso a ella le llegan sin el botón y con la tecla Meta, que en una tableta no usa nadie: así sabe que está apretado.
 *
 * Con el lápiz cerca de la pantalla, sin tocarla, el botón también cuenta, al soltarlo: ver [air].
 */
class PenButton {
    /** Está apretado ahora, y cuántas veces se notó que se apretaba (para probarlo en «Ajustes del S Pen»). */
    var on by mutableStateOf(false)
        private set
    var times by mutableIntStateOf(0)
        private set
    /** Seguía apretado la última vez que se supo algo del lápiz. */
    private var held = false
    /** Se apretó en el aire, y desde entonces el lápiz no tocó la pantalla. */
    private var click = false
    private var touching = false
    /** Lo último que se supo del lápiz, y cuándo se soltó el botón. */
    private var lastAt = 0L
    private var freeAt = NEVER

    private fun show(v: Boolean) { if (v && !on) times++; on = v }

    private fun now(down: Boolean, t: Long) {
        if (held && !down) freeAt = t
        held = down
        lastAt = t
    }

    /** Un toque, camino a su ventana: [send] lo entrega. [web]: a la página de la versión completa. */
    fun touch(e: MotionEvent, web: Boolean = false, send: (MotionEvent) -> Boolean): Boolean {
        if (!isPen(e)) return send(e)
        val own = touches(e)
        val action = if (own) PLAIN[e.actionMasked - FIRST] else e.action
        val bits = e.buttonState
        val down = own || (bits and BITS) != 0
        touching = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL
        // el apretón es de este toque: al soltarlo ya no queda nada por hacer
        click = false
        now(down, e.eventTime)
        show(down && touching)
        return give(e, action, if (web) bits and BITS.inv() else if (own && (bits and BITS) == 0) bits or MotionEvent.BUTTON_STYLUS_PRIMARY else bits,
            if (web && down) e.metaState or META else e.metaState, send)
    }

    /**
     * Lo que hace el lápiz sin tocar la pantalla. [press] recibe si el botón está apretado, cada vez que cambia, y si con eso se completó un
     * clic: apretarlo y soltarlo en el aire. Si en el medio el lápiz toca la pantalla no hay clic, porque el apretón es de ese toque: así uno
     * nunca hace dos cosas. Los números son el lugar de la punta en la ventana.
     */
    fun air(e: MotionEvent, web: Boolean = false, press: (on: Boolean, click: Boolean, Float, Float) -> Unit = { _, _, _, _ -> }, send: (MotionEvent) -> Boolean): Boolean {
        val a = e.actionMasked
        if (!isPen(e) || a !in AIR) return send(e)
        val bits = e.buttonState
        val down = (bits and BITS) != 0
        val t = e.eventTime
        val lit = on
        var done = false
        // se aleja, o va a tocar, con el botón apretado: todavía no se sabe qué fue. (Si el aviso lo trae suelto, se soltó en el aire)
        if (a == MotionEvent.ACTION_HOVER_EXIT && down) { lastAt = t; show(false) }
        else {
            if (a == MotionEvent.ACTION_HOVER_ENTER) {
                // volvió al aire: ya no toca (si lo que tocaba era un cuadro que se cerró en ese momento, nadie avisó que se levantó)
                touching = false
                // el botón se soltó lejos, quién sabe cuándo: eso no fue un clic. (Si vuelve apretado, es el mismo apretón de antes)
                if (!down && t - lastAt > AWAY) { held = false; click = false }
            }
            // el que se aprieta a mitad de un trazo es de ese trazo; y los que se repiten en nada de tiempo son del contacto, no de la mano
            if (down && !held && !touching && (freeAt == NEVER || t - freeAt > BOUNCE)) click = true
            if (!down) { done = click; click = false }
            now(down, t); show(down)
        }
        if (on != lit || done) press(on, done, e.x, e.y)
        if (!web) return send(e)
        // el navegador tomaría el botón del lápiz por el clic de un ratón
        if (a == MotionEvent.ACTION_BUTTON_PRESS || a == MotionEvent.ACTION_BUTTON_RELEASE) return true
        return give(e, e.action, bits and BITS.inv(), e.metaState, send)
    }

    /** Entrega [e], o una copia con lo que haya que cambiarle. */
    private fun give(e: MotionEvent, action: Int, buttons: Int, meta: Int, send: (MotionEvent) -> Boolean): Boolean {
        if (action == e.action && buttons == e.buttonState && meta == e.metaState) return send(e)
        val c = remake(e, action, buttons, meta)
        return try { send(c) } finally { c.recycle() }
    }

    companion object {
        /** El botón (o cualquiera de los dos, si tiene más de uno); algunas tabletas lo mandan como el derecho de un ratón. */
        const val BITS = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_SECONDARY
        private const val META = KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        /** Las acciones propias de Samsung, con el botón apretado, desde 211: apoyar, levantar, mover y cancelar. */
        private const val FIRST = 211
        private val PLAIN = intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL)
        private val AIR = setOf(MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_EXIT,
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE)
        private const val NEVER = Long.MIN_VALUE
        /** Desde cuánto (ms) sin saber del lápiz se fue de verdad, y cuánto dura, como mucho, un rebote del contacto. */
        private const val AWAY = 400L
        private const val BOUNCE = 60L

        private fun isPen(e: MotionEvent) = e.getToolType(0).let { it == MotionEvent.TOOL_TYPE_STYLUS || it == MotionEvent.TOOL_TYPE_ERASER }

        /** ¿Es un toque con uno de los números de Samsung? Hay tabletas que los mandan como si el lápiz estuviera en el aire. */
        fun touches(e: MotionEvent) = e.actionMasked - FIRST in PLAIN.indices && isPen(e)

        /** Una copia de [e], con todas sus muestras intermedias, con otra acción, otros botones y otras teclas. */
        private fun remake(e: MotionEvent, action: Int, buttons: Int, meta: Int): MotionEvent {
            val n = e.pointerCount
            // se arma con las coordenadas de la pantalla y se lleva a las de la ventana, para que tenga las dos
            val dx = e.rawX - e.x; val dy = e.rawY - e.y
            val props = Array(n) { i -> MotionEvent.PointerProperties().also { e.getPointerProperties(i, it) } }
            fun at(k: Int) = Array(n) { i ->
                MotionEvent.PointerCoords().also { if (k < e.historySize) e.getHistoricalPointerCoords(i, k, it) else e.getPointerCoords(i, it); it.x += dx; it.y += dy }
            }
            fun time(k: Int) = if (k < e.historySize) e.getHistoricalEventTime(k) else e.eventTime
            val c = MotionEvent.obtain(e.downTime, time(0), action, n, props, at(0), meta, buttons, e.xPrecision, e.yPrecision, e.deviceId, e.edgeFlags, e.source, e.flags)
            for (k in 1..e.historySize) c.addBatch(time(k), at(k), meta)
            c.offsetLocation(-dx, -dy)
            return c
        }
    }
}

/** Una ventana aparte (la de un cuadro) recibe sus propios toques: también pasan por [pen]. */
class PenWindow(private val to: Window.Callback, private val pen: PenButton) : Window.Callback by to {
    override fun dispatchTouchEvent(e: MotionEvent) = pen.touch(e) { to.dispatchTouchEvent(it) }
    override fun dispatchGenericMotionEvent(e: MotionEvent) =
        if (PenButton.touches(e)) dispatchTouchEvent(e) else pen.air(e) { to.dispatchGenericMotionEvent(it) }
    // («by» no pasa los métodos que ya traen una respuesta)
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) = to.onProvideKeyboardShortcuts(data, menu, deviceId)
    override fun onPointerCaptureChanged(hasCapture: Boolean) = to.onPointerCaptureChanged(hasCapture)
}
