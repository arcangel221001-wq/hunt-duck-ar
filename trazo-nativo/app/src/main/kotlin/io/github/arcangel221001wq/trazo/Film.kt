package io.github.arcangel221001wq.trazo

import android.app.ActivityManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import io.github.arcangel221001wq.trazo.engine.*

/**
 * La animación del dibujo abierto. Los cuadros son del motor; aquí está lo que la interfaz muestra de ellos (las miniaturas, cómo va la
 * reproducción, la línea de tiempo) y lo que se les puede hacer.
 */
class Film(private val m: AppModel) {
    /** Los cuadros, el que se ve y la velocidad. null: el dibujo no es una animación. */
    val anim: Anim? get() = m.doc?.anim
    /** Cómo va la reproducción. null: está detenida. */
    var playing by mutableStateOf<Playing?>(null)
        private set
    /** El lugar del cuadro que se ve, también mientras se reproduce. */
    val at: Int get() = playing?.at ?: anim?.at ?: 0

    // ---------- la línea de tiempo ----------

    /** Achicada: sin las miniaturas, para dejarle más lugar al lienzo. */
    var low by m.prefs.state("filmLow", false)
    /** Cuánto más grande es la letra de Android. */
    var font by mutableFloatStateOf(m.ctx.resources.configuration.fontScale)
    /** Lo que ocupa de alto, abajo, en dp (0: no se ve). */
    val height: Float get() = if (anim == null || m.studio.hideUi) 0f else if (low) LOW else HIGH + LABEL * font

    /** La miniatura de un cuadro, y de qué contenido es. */
    class Shot(val version: Long, val img: ImageBitmap)
    /** Las miniaturas por cuadro. No están todas: solo las que se vieron hace poco. */
    val shots = mutableStateMapOf<Int, Shot>()
    /** En qué orden llegaron: la primera es la que hace más que no cambia ni se pide. */
    private val order = LinkedHashSet<Int>()
    private var watched: List<Int> = emptyList()
    /** Cambia con cada dibujo que se abre: lo que se pidió para el anterior no vale. */
    var epoch by mutableIntStateOf(0)
        private set

    /** Los cuadros que se ven en la tira: el motor manda sus miniaturas, y las vuelve a mandar cuando cambian. */
    fun watch(ids: List<Int>) {
        watched = ids
        for (id in ids) if (order.remove(id)) order.add(id)
        val have = HashMap<Int, Long>()
        for (id in ids) shots[id]?.let { have[id] = it.version }
        m.engine { it.watchFrames(ids, have) }
    }

    internal fun shot(t: Thumb, img: ImageBitmap) {
        shots[t.id] = Shot(t.version, img)
        order.remove(t.id); order.add(t.id)
        while (order.size > KEEP) { val old = order.firstOrNull { it !in watched } ?: return; order.remove(old); shots.remove(old) }
    }

    internal fun plays(p: Playing?) { playing = p }

    /** Se cerró el dibujo. */
    internal fun forget() { playing = null; shots.clear(); order.clear(); watched = emptyList(); epoch++ }

    // ---------- reproducir ----------

    fun play() = m.act { it.play() }
    fun pause() = m.engine { it.pause() }
    fun toggle() { if (playing != null) pause() else play() }

    // ---------- pasar de un cuadro a otro ----------

    private val goQ = Latest<Int>(m) { e, i -> e.showFrame(i) }
    /** Muestra el cuadro del lugar [i]. */
    fun go(i: Int) { m.shapes.commit(); goQ.set(i) }
    /** El siguiente ([d] = 1) o el anterior (−1). Después del último viene el primero. */
    fun step(d: Int) = m.act { e ->
        e.pause()
        e.doc.anim?.let { a -> e.showFrame(Math.floorMod(a.at + d, a.frames.size)) }
    }

    // ---------- cambiar los cuadros ----------

    /** Hace algo con el cuadro [id], si todavía está (recibe su lugar). */
    private fun frame(id: Int, f: (Engine, Int) -> Unit) = m.act { e -> e.pause(); val i = e.doc.anim?.indexOf(id) ?: -1; if (i >= 0) f(e, i) }

    fun add() = m.act { it.addFrame() }
    fun duplicate() = m.act { it.duplicateFrame() }
    fun delete(id: Int) = frame(id) { e, i -> e.deleteFrame(i) }
    /** Lleva el cuadro [id] al lugar [to]. */
    fun move(id: Int, to: Int) = frame(id) { e, i -> e.moveFrame(i, to.coerceIn(e.doc.anim!!.frames.indices)) }
    fun hold(id: Int, n: Int) = frame(id) { e, i -> e.holdFrame(i, n) }
    fun speed(fps: Int, loop: Loop) = m.act { it.setSpeed(fps, loop) }

    // ---------- empezar y terminar ----------

    /** Anima el dibujo. Si ya tiene algo, primero hay que elegir qué se anima (el cuadro «animate»). */
    fun begin() = m.act { e -> if (!e.animated) { if (e.blank) { shown(); e.animate() } else m.main.post { m.dialog = "animate" } } }
    fun begin(how: AnimStart) = m.act { shown(); it.animate(how) }
    /** Que se vea la línea de tiempo: recién empezada, es lo que hace falta. */
    private fun shown() { m.main.post { m.studio.hideUi = false; low = false } }

    /** El dibujo deja de ser una animación: queda el cuadro que se ve. */
    fun end() = m.act { it.stopAnimating() }
    /** Al cancelar «Quitar la animación» se vuelve a los ajustes (si se abrió desde ahí). */
    var endBack = false
        private set
    /** Lo mismo, preguntando antes si se dejan de ver otros cuadros. */
    fun askEnd(back: Boolean) { endBack = back; if ((anim?.frames?.size ?: 1) > 1) m.dialog = "animEnd" else { m.dialog = null; end() } }

    /** La capa [id] es igual en todos los cuadros ([on]: con lo que tiene en el que se ve), o cambia de uno a otro. */
    fun still(id: Int, on: Boolean) = m.act { it.setAnimated(id, !on) }

    // ---------- videos ----------

    /** Cómo se abre un video (las pruebas ponen uno pintado). */
    internal var opener: (Uri) -> Video = { FileVideo.open(m.ctx, it, m.store.importDir) }
    /** El video que se está por insertar (en el cuadro «video»). */
    var clip by mutableStateOf<Clip?>(null)
        private set
    /** Abre el cuadro para elegir qué parte de [v] se usa: en el dibujo abierto, [doc], o (null) en uno nuevo que se llama [name]. */
    internal fun offer(v: Video, name: String, doc: DocInfo?) { pause(); clip?.close(); clip = Clip(m, v, name, doc); m.dialog = "video" }
    /** [c] no se puede leer: no hay nada que elegir. */
    internal fun unread(c: Clip) { if (c === clip) { choose(false); m.tell("No se pudo abrir el video", FileVideo.UNREADABLE) } }
    /** Se cerró el cuadro. [go]: con «Insertar». */
    fun choose(go: Boolean) { val c = clip; clip = null; m.dialog = null; if (go) c?.insert() else c?.close() }

    // ---------- papel cebolla ----------

    var onion by mutableStateOf(Onion(m.prefB("onion", true), m.prefI("onionB", 2).coerceIn(0, Onion.MAX), m.prefI("onionA", 1).coerceIn(0, Onion.MAX),
        m.prefF("onionO", .4f).coerceIn(.05f, 1f), m.prefB("onionT", true)))
        private set

    @JvmName("applyOnion") fun setOnion(o: Onion) {
        onion = o
        m.setPref("onion", o.on); m.setPref("onionB", o.before); m.setPref("onionA", o.after); m.setPref("onionO", o.opacity); m.setPref("onionT", o.tint)
        m.rt.post { it.onion = o }
    }

    // ---------- memoria ----------

    /** Cuánta memoria de la GPU se usa para los cuadros, según la que tiene la tableta. */
    internal fun budget(e: Engine) {
        val i = ActivityManager.MemoryInfo()
        m.ctx.getSystemService(ActivityManager::class.java)?.getMemoryInfo(i)
        e.frameMemory((i.totalMem / 32).coerceIn(96 * MB, 384 * MB), (i.totalMem / 16).coerceIn(128 * MB, 768 * MB))
    }
    /** El sistema necesita memoria: lo que está solo para ir más rápido se suelta. */
    fun trim() = m.engine { it.trimMemory() }

    companion object {
        /** Lo que mide de alto la línea de tiempo: achicada, y entera (con [LABEL] para los números, según la letra). */
        const val LOW = 52f
        const val HIGH = 66f
        const val LABEL = 16f
        /** Cuántas miniaturas se guardan. */
        private const val KEEP = 160
        private const val MB = 1L shl 20
    }
}

/**
 * Combina la capa [id] con la de abajo. Si alguna es animada se hace cuadro por cuadro, y puede tardar: mientras tanto se ve cuánto falta y
 * no se puede tocar nada.
 */
fun AppModel.mergeDown(id: Int) = onLayer(id) { e ->
    val job = e.mergeBegin() ?: return@onLayer
    // pocos cuadros: no vale la pena avisar
    if (job.size <= 4) { for (i in 0 until job.size) job.step(i); job.finish(); return@onLayer }
    main.post {
        busy = "Combinando las capas…"
        onDisk({
            for (i in 0 until job.size) {
                rt.get { if (job.valid) job.step(i) }
                if (i % 8 == 7) main.post { if (busy != null) busy = "Combinando las capas… ${(i + 1) * 100 / job.size} %" }
            }
            rt.get { job.finish() }
        }) { r -> busy = null; r.exceptionOrNull()?.let { say(explain(it, "No se pudieron combinar las capas. El dibujo quedó como estaba.")) } }
    }
}
