package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.min

/** Lo que la interfaz muestra de una capa. */
data class LayerInfo(
    val id: Int, val name: String, val opacity: Float, val visible: Boolean, val blend: Blend,
    val lockAlpha: Boolean, val clip: Boolean, val hasMask: Boolean, val maskOn: Boolean, val version: Long,
    val locked: Boolean = false, val reference: Boolean = false, val animated: Boolean = false, val video: Boolean = false,
)

/** Estado del documento para la interfaz (inmutable: se puede pasar a otro hilo). */
data class DocInfo(
    val id: String, val name: String, val w: Int, val h: Int, val dpi: Float, val paper: Int, val paperOn: Boolean,
    val layers: List<LayerInfo>, val cur: Int,
    val canUndo: Boolean, val canRedo: Boolean, val undoLabel: String?, val redoLabel: String?,
    val zoom: Float, val rotation: Float, val flipped: Boolean, val serial: Long,
    val hasSel: Boolean = false, val selVersion: Long = 0L,
    /** Los cuadros, si es una animación. */
    val anim: Anim? = null,
)

/** Avisos del motor a la interfaz. Se llaman en el hilo de dibujo. */
interface EngineListener {
    fun onState(s: DocInfo) {}
    fun onThumb(t: Thumb) {}
    fun onToast(msg: String) {}
    /** El motor cerró por su cuenta el ajuste, la transformación o el licuado que estaba abierto: otra operación necesitaba que terminara. */
    fun onLiveClosed() {}
    /** La miniatura de un cuadro (su número es [Thumb.id]) de los que pidió [Engine.watchFrames]. */
    fun onFrameThumb(t: Thumb) {}
    /** La animación se está reproduciendo, y cómo va. null: ya no. */
    fun onPlaying(p: Playing?) {}
}

/**
 * Una capa leída de un archivo: píxeles RGBA premultiplicados del tamaño del documento. En una animada, [cels] es lo que tiene en cada
 * cuadro (por su lugar en la tira); lo del cuadro que se ve puede venir ahí o en [px].
 */
class LoadedLayer(
    val name: String, val opacity: Float, val visible: Boolean, val blend: Blend, val lockAlpha: Boolean, val clip: Boolean,
    val px: ByteBuffer?, val maskPx: ByteBuffer? = null, val maskOn: Boolean = true, val extra: String? = null, val locked: Boolean = false,
    val source: String? = null, val cels: Map<Int, Cel>? = null, val video: Boolean = false,
)

/**
 * El motor de dibujo: documento, capas, trazos, historial y vista. Todo se llama desde el hilo que tiene el contexto de OpenGL (en
 * Android, el hilo de dibujo; en las pruebas, el de JUnit).
 *
 * Aquí está el estado y lo que comparten todas las operaciones; cada tema tiene su archivo, con funciones de extensión: Painting
 * (trazos, formas, rellenos), LayerOps, Selection, Clipboard, Adjust, Transform, Liquify, CanvasOps, Frames (la animación)…
 *
 * Cómo se hace una operación: [settle] termina lo que esté a medias, se prepara todo lo nuevo, y recién entonces se cambia el
 * documento y se guarda el paso con [record]. Si algo falla antes, no cambió nada.
 */
class Engine(val gl: GL, var listener: EngineListener? = null) {
    val g = Gfx(gl)
    val comp = Compositor(g)
    val hist = History()
    val view = View()
    val sel = Selection(g)
    var doc = Doc(g, 1, 1)
        private set
    /** Hay un documento abierto (no lo hay al empezar, ni mientras se abre otro por partes). */
    var ready = false
        private set

    internal val stroke = StrokeRenderer(g)
    internal val textures = BrushTextures(g) { stroke.uses(it) }
    internal val sampler = BrushSampler(this)
    internal val blurs = Blurs(g)
    internal val adj = Adjuster(this)
    internal val xf = Transformer(this)
    internal val liq = Liquifier(this)
    internal val cels = CelCache(this)
    internal val player = Player(this)
    internal val frameThumbs = FrameThumbs(this)
    private val skin = OnionSkin(this)
    private val painter = ScreenPainter(this)
    private val thumbQueue = ThumbQueue(this)
    private val ctx get() = EditCtx(doc, g)

    // ---------- lo que elige la interfaz ----------

    /** Herramienta activa y ajustes de cada pincel. */
    var tool = "pluma"
    val brushes = HashMap<String, BrushSettings>().apply { Brushes.all.forEach { put(it.id, it.defaults.copy()) } }
    var color = 0x24242A
    /** El pincel de licuar. */
    var liquify = LiquifyBrush()
    /** Simetría de los trazos, y si se ven sus ejes. */
    var symmetry = Symmetry.OFF
    var showSymAxes = true
    /** Guía que se ve sobre el lienzo (cuadrícula, isométrica). */
    var guide = Guide()
    /** Curva de la presión del lápiz. */
    var gamma = 1f
    /** Color de fondo de la zona de trabajo (alrededor del lienzo). */
    var workspace = 0x1B1C1F
    /** Capa de referencia: la selección automática y el relleno con color miran esta capa (−1 = la activa). */
    var refLayerId = -1
    /** Se muestra el borde de la selección (la app lo oculta, p. ej., mientras se dibuja con la selección activa). */
    var selVisible = true
    /** Dibujo extra sobre el lienzo (formas, vértices…), en px de pantalla. */
    var overlay: ((Overlay) -> Unit)? = null
    /** El papel cebolla de las animaciones. */
    var onion = Onion()
        set(v) { field = v; redraw() }
    /** Dónde se guarda lo de los cuadros que no se ven. */
    var boxes: Boxes = MemBoxes()
    /** Memoria de la GPU para tener a mano los cuadros guardados, y para los que se preparan al reproducir. */
    fun frameMemory(near: Long, play: Long) { cels.budget = near; player.budget = play }
    /** La hora (ns) con que se reproduce. */
    internal var clock: () -> Long = System::nanoTime

    // ---------- lo que está a medias ----------

    /** Un ajuste, una transformación o un licuado en curso. */
    internal var live: LiveEdit? = null
        private set
    /** Un color que se está soltando (su trazo pendiente está en [stroke]). */
    internal var drop: Drop? = null
    /** Las propiedades que tenía una capa antes de empezar a mover un control. */
    internal var pendingProps: Pair<Layer, LayerProps>? = null

    internal var clipboard: Clip? = null
    internal var pxCache: PixelCache? = null
    /** Lo último que se guardó de algo en curso (ver [celsOf]). */
    internal var lookCel: Cel? = null

    // lo que se puede volver a hacer va primero; los pasos del historial, al final
    init { g.freeMemory = { player.drop() || cels.drop() || hist.free() } }

    /** La app no se ve, o la tableta necesita memoria: se suelta lo que se puede volver a hacer. */
    fun trimMemory() { player.drop(); cels.clear() }

    val maxSide get() = min(g.maxTex, MAX_DOC)

    fun toast(msg: String) { listener?.onToast(msg) }

    // ---------- documento ----------

    /** Un documento vacío. [animated]: ya es una animación, con un cuadro. */
    fun newDoc(w: Int, h: Int, dpi: Float = 72f, paper: Int = 0xFFFFFF, name: String = "Sin título", id: String = "", animated: Boolean = false) {
        beginDoc(w, h, dpi, paper, true, name, id)
        if (animated) loadFrames(listOf(1), 0, Anim.FPS, Loop.REPEAT)
        finishDoc(0)
    }

    /** Abre un documento ya leído (de la galería, un .trazo o una imagen). */
    fun loadDoc(w: Int, h: Int, layers: List<LoadedLayer>, cur: Int, dpi: Float = 72f, paper: Int = 0xFFFFFF,
                paperOn: Boolean = true, name: String = "Sin título", id: String = "", created: Long = System.currentTimeMillis()) {
        beginDoc(w, h, dpi, paper, paperOn, name, id, created)
        layers.forEach { appendLayer(it) }
        finishDoc(cur)
    }

    /**
     * Abrir por partes (una capa a la vez, para no tenerlas todas en memoria al mismo tiempo): [beginDoc], luego [appendLayer] por
     * cada capa (de abajo hacia arriba) y al final [finishDoc]. Mientras tanto no hay documento abierto ([ready] es false).
     */
    fun beginDoc(w: Int, h: Int, dpi: Float = 72f, paper: Int = 0xFFFFFF, paperOn: Boolean = true, name: String = "Sin título",
                 id: String = "", created: Long = System.currentTimeMillis()) {
        closeDoc()
        doc = Doc(g, w.coerceIn(1, maxSide), h.coerceIn(1, maxSide)).also {
            it.dpi = dpi; it.paper = paper; it.paperOn = paperOn; it.name = name; it.id = id; it.created = created
        }
        canvasSize(doc.w, doc.h)
        redraw()
    }

    /** El dibujo que se está abriendo es una animación: cuánto dura cada cuadro, cuál se ve… Va antes que las capas. */
    fun loadFrames(holds: List<Int>, at: Int, fps: Int, loop: Loop) {
        val n = holds.take(Anim.MAX_FRAMES).ifEmpty { listOf(1) }
        doc.anim = Anim(n.map { doc.newFrame(it.coerceIn(1, Anim.MAX_HOLD)) }, at.coerceIn(n.indices), fps.coerceIn(1, Anim.MAX_FPS), loop)
    }

    /** Lo que tiene en los otros cuadros (por su lugar en la tira) la capa [id], que ya se agregó con lo del que se ve. */
    fun loadCels(id: Int, cels: Map<Int, Cel>) {
        val a = doc.anim ?: return
        doc.layer(id)?.takeIf { it.animated }?.cels = cels.filterKeys { it in a.frames.indices && it != a.at }.mapKeys { a.frames[it.key].id }
    }

    fun appendLayer(ll: LoadedLayer) {
        val frames = doc.anim?.frames
        val m = if (frames == null) null else ll.cels?.filterKeys { it in frames.indices }?.mapKeys { frames[it.key].id }
        val l = doc.newLayer(ll.name)
        try {
            if (m != null) { if (ll.px == null) filled(l, m) else l.cels = m - doc.anim!!.frame.id }
            ll.px?.let { l.tex.write(doc.full, it) }
            ll.maskPx?.let { px -> l.mask = g.tex(doc.w, doc.h); l.mask!!.write(doc.full, px) }
        } catch (e: RuntimeException) { l.release(); throw e }
        l.opacity = if (ll.opacity.isFinite()) ll.opacity.coerceIn(0f, 1f) else 1f
        l.visible = ll.visible; l.blend = ll.blend; l.lockAlpha = ll.lockAlpha; l.clip = ll.clip; l.maskOn = ll.maskOn; l.locked = ll.locked
        if (l.home == null) l.source = ll.source
        l.extra = ll.extra; l.video = ll.video && l.animated
        doc.layers.add(l)
    }

    fun finishDoc(cur: Int) {
        if (doc.layers.isEmpty()) doc.layers.add(animatedLayer("Capa 1"))
        doc.cur = cur.coerceIn(0, doc.layers.size - 1)
        ready = true
        // un dibujo se abre derecho y ajustado (después, la app puede devolverle la vista con que se dejó)
        view.f = 1f
        view.fit(doc.w, doc.h)
        doc.layers.forEach { queueThumb(it.id, 0L) }
        queueThumb(-1, 0L)
        invalidate(); publish()
    }

    /** Cierra el documento: suelta su memoria y todo lo que dependía de él (también si no se pudo terminar de abrir). */
    fun closeDoc() {
        ready = false
        player.stop(); player.clear()
        strokeCancel()
        if (live != null) { closeLive(false); listener?.onLiveClosed() }
        pendingProps = null; pxCache = null; refLayerId = -1
        clipboard?.tex?.release(); clipboard = null
        sel.reset()
        hist.clear()
        thumbQueue.clear(); frameThumbs.clear()
        skin.clear(); cels.clear(); lookCel = null; unread = false
        blurs.release()
        doc.release()
    }

    /** Las texturas que dependen del tamaño del lienzo. */
    private fun canvasSize(w: Int, h: Int) { comp.ensure(w, h); stroke.ensure(w, h); mipDirty = null }

    /** El lienzo pasa a medir [w] × [h]; [swap] pone las texturas de las capas. Si falta memoria, queda como estaba. */
    internal fun resizeDoc(w: Int, h: Int, swap: () -> Unit) {
        try { canvasSize(w, h) } catch (e: RuntimeException) { canvasSize(doc.w, doc.h); invalidate(); throw e }
        swap()
        doc.resizeTo(w, h)
        pxCache = null
        blurs.release()
        view.fit(w, h)
    }

    fun setPaper(rgb: Int, on: Boolean) {
        settle()
        val before = doc.paper to doc.paperOn
        if (before != (rgb to on)) record(perform(PaperEdit(before, rgb to on)))
    }

    /** Está recién empezado: una sola capa, sin nada. */
    val blank get() = doc.layers.size == 1 && doc.curLayer.let { !it.animated && !it.locked && it.mask == null && look(it).tex.let { t -> g.boundsOf(t, Channel.ALPHA) == null } }

    fun setDpi(dpi: Float) { doc.dpi = dpi; publish() }
    fun rename(name: String) { doc.name = name; publish() }

    // ---------- operaciones e historial ----------

    /**
     * Termina lo que esté a medias, antes de una operación que cambia el dibujo: el trazo o la forma pendiente, el ajuste, la
     * transformación o el licuado (se aplican), la selección que se está ajustando (salvo [keepDraft]) y los controles de una capa.
     */
    internal fun settle(keepDraft: Boolean = false) {
        if (playing) pause()
        if (stroke.active) strokeEnd()
        if (live != null) { closeLive(true); listener?.onLiveClosed() }
        if (!keepDraft) { selectCommit(); pxCache = null }
        commitProps()
    }

    /** Termina y aplica lo que esté a medias, sin hacer nada más (antes de salir, exportar…). */
    fun finishPending() { if (ready) settle() }

    internal fun openLive(e: LiveEdit) { live = e; liveFrom = liveSerial; publish() }
    internal fun closeLive(apply: Boolean) { val e = live ?: return; live = null; e.end(apply) }

    /** Cuenta los cambios de lo que está en curso, y por cuál iba al empezar. */
    private var liveSerial = 0L
    private var liveFrom = 0L
    /** Lo que está en curso se ve distinto en [r]. */
    internal fun liveChanged(r: IRect) { liveSerial++; dirtyRect(r) }

    /** Los píxeles de una capa, qué versión son (la misma versión: los mismos píxeles) y de dónde salen (ver [Layer.source]). */
    class Look(val tex: Tex, val version: Long, val source: String?)

    /**
     * La capa [l] como se ve ahora, con el ajuste, la transformación o el licuado que esté en curso. Es lo que se guarda solo: si la
     * app se cierra a mitad de algo, no se pierde.
     */
    fun look(l: Layer): Look {
        val own = live
        if (own?.layer === l) {
            own.refresh()
            // las versiones de las capas son números positivos
            if (liveSerial != liveFrom) return Look(own.shown!!, -liveSerial, null)
        }
        return Look(l.tex, l.version, l.source)
    }

    /** Hace un paso de los que intercambian lo suyo con el documento, y lo devuelve hecho. */
    internal fun <E : Edit> perform(e: E): E {
        try { e.redo(ctx) } catch (x: RuntimeException) { e.discard(false); throw x }
        return e
    }

    /** Hace varios pasos, en orden, que en el historial son uno solo. Si uno falla, se deshacen los anteriores. */
    internal fun together(label: String, steps: List<() -> Edit>): Edit {
        val done = ArrayList<Edit>()
        try { for (s in steps) done.add(s()) } catch (x: RuntimeException) {
            for (e in done.asReversed()) { e.undo(ctx); e.discard(false) }
            throw x
        }
        return CompoundEdit(label, done)
    }

    /** Guarda en el historial un paso ya hecho y pone al día la pantalla y las miniaturas. */
    internal fun record(e: Edit, thumbDelay: Long = 350L) { e.frame = doc.anim?.frame?.id ?: 0; hist.push(e); changed(e, thumbDelay) }

    private fun changed(e: Edit, thumbDelay: Long) {
        val a = e.area
        if (a == null) invalidate() else if (!a.empty) dirtyRect(a)
        val t = e.touched
        if (e !is PixelEdit && t.isNotEmpty()) doc.epoch++
        if (t.isNotEmpty()) t.forEach { queueThumb(it.id, thumbDelay) } else if (a == null) queueThumb(-1, thumbDelay)
        frameThumbs.changed(thumbDelay)
        publish()
    }

    /** Deshace el último paso; mientras se licúa, el último trazo de licuar. */
    fun undo() = travel({ it.undo() }, { hist.last }) { hist.undo(it) }
    fun redo() = travel({ it.redo() }, { hist.next }) { hist.redo(it) }

    private inline fun travel(inside: (LiveEdit) -> Unit, which: () -> Edit?, step: (EditCtx) -> Edit?) {
        if (stroke.active) return
        live?.let { inside(it); return }
        settle()
        // si es de un cuadro de la animación, primero se muestra ese: así se ve qué se deshizo
        val e = which() ?: return
        if (e.framed) doc.anim?.indexOf(e.frame)?.let { if (it >= 0) turnTo(it) }
        changed(step(ctx) ?: return, 150L)
    }

    /**
     * Después de un error a mitad de algo (casi siempre, que la GPU se quedó sin memoria): descarta lo que estaba en curso y deja
     * el motor listo para seguir. Lo que ya estaba en las capas y en el historial no cambia.
     */
    fun recover() {
        g.recover()
        player.stop()
        runCatching { strokeCancel() }
        if (live != null) { runCatching { closeLive(false) }; listener?.onLiveClosed() }
        runCatching { sel.preview(null) }
        blurs.release()
        pxCache = null
        invalidate(); publish()
    }

    // ---------- qué hay que volver a dibujar ----------

    private var dirty: IRect? = null
    private var mipDirty: IRect? = null
    private var stateDirty = true
    /** Hace falta dibujar otro cuadro. */
    var needsFrame = true
        private set
    /** En cuántos ms hay que dibujar otro cuadro aunque no cambie nada: se está reproduciendo, o se mueve el borde de la selección. −1: no. */
    val nextIn: Long get() = if (playing) player.wait else if (sel.has && selVisible) 66L else -1L

    /** Cambió algo que afecta a todo el lienzo. */
    fun invalidate() = dirtyRect(doc.full)
    /** Cambió [r] (px del documento). */
    fun dirtyRect(r: IRect) { dirty = r.union(dirty); needsFrame = true }
    /** Cambió algo de la pantalla que no es el dibujo. */
    fun redraw() { needsFrame = true }
    /** Cambió algo que la interfaz muestra. */
    fun publish() { stateDirty = true; needsFrame = true }
    fun viewChanged() = publish()

    fun info(): DocInfo {
        // con algo en curso solo se puede deshacer lo suyo
        val own = live; val idle = !stroke.active
        return DocInfo(
            doc.id, doc.name, doc.w, doc.h, doc.dpi, doc.paper, doc.paperOn,
            doc.layers.map { LayerInfo(it.id, it.name, it.opacity, it.visible, it.blend, it.lockAlpha, it.clip, it.mask != null, it.maskOn,
                it.version, it.locked, it.id == refLayerId, it.animated, it.video) },
            doc.cur, idle && (own?.canUndo ?: hist.canUndo), idle && (own?.canRedo ?: hist.canRedo), hist.undoLabel, hist.redoLabel,
            view.s, view.r, view.f < 0, hist.serial, sel.has, sel.version, doc.anim,
        )
    }

    // ---------- cuadro ----------

    /** Dónde flota el lápiz (px de pantalla; NaN: en ningún lado). */
    internal var hoverX = Float.NaN
        private set
    internal var hoverY = Float.NaN
        private set
    fun hover(sx: Float, sy: Float) { hoverX = sx; hoverY = sy; redraw() }
    fun hoverEnd() { if (!hoverX.isNaN()) { hoverX = Float.NaN; redraw() } }

    /** La vista con que se dejó el dibujo (se pone cuando se sepa el tamaño de la pantalla). */
    fun restoreView(v: View.Saved) { view.restore(v, doc.w, doc.h); viewChanged() }

    /** Documento → pantalla en el último cuadro (para el hilo principal: tocar nodos de una forma, etc.). */
    @Volatile var screenM: Affine = Affine.I
        private set

    /** Dibuja un cuadro en la pantalla (framebuffer [fbo], normalmente 0), de sw × sh px. */
    fun frame(sw: Int, sh: Int, fbo: Int = 0) {
        needsFrame = false
        if (view.setScreen(sw, sh)) stateDirty = true
        screenM = view.m()
        val shot = player.step()
        if (shot == null) { flushComposite(); updateMips() }
        painter.draw(sw, sh, fbo, shot ?: comp.comp)
        if (playing && player.wait == 0L) needsFrame = true
        if (stateDirty && ready) { stateDirty = false; listener?.onState(info()) }
        thumbs()
    }

    /** De lejos, el lienzo se ve con sus mipmaps: se rehacen solo donde cambió. */
    private fun updateMips() {
        val r = mipDirty ?: return
        if (view.s >= .999f) return
        mipDirty = null
        val c = comp.comp ?: return
        if (r.w * r.h >= doc.w * doc.h / 2) c.updateMips() else g.updateMips(c, r)
    }

    /** Pone al día la composición (el trazo en curso y las zonas que cambiaron). */
    fun flushComposite() {
        if (!ready) return
        if (skin.refresh()) dirty = doc.full
        stroke.render()?.let(::composite)
        live?.refresh()
        val r = dirty?.clip(doc.w, doc.h) ?: return
        dirty = null
        if (r.empty) return
        // con un trazo pendiente, su capa se ve desde «live»: antes hay que ponerlo al día en esa zona
        stroke.syncLive(r)
        composite(r)
    }

    private fun composite(r: IRect) {
        comp.recomposite(doc, r, ghost = skin.ghost) { shown(it) }
        mipDirty = r.union(mipDirty)
    }

    /** Lo que tiene [l], con el trazo o la edición en curso. */
    private fun shown(l: Layer): Tex = (if (l === shownLayer) shownTex else null) ?: l.tex

    /** El dibujo ya compuesto, sin el papel cebolla (que es solo para la pantalla), para leer lo que hay en [r]. */
    internal inline fun <T> plain(r: IRect = doc.full, f: (Tex) -> T): T {
        flushComposite()
        if (skin.ghost == null) return f(comp.comp!!)
        return g.scope {
            stroke.syncLive(r)
            val t = tex(doc.w, doc.h)
            comp.recomposite(doc, r, t) { shown(it) }
            f(t)
        }
    }

    private var unread = false
    /** Un cuadro guardado no se pudo leer (se avisa una vez). */
    internal fun unreadable() { if (!unread) { unread = true; toast("Hay un cuadro que no se pudo leer: se ve vacío") } }

    /** La capa que se está editando y la textura con la que se ve. */
    private val shownLayer get() = if (stroke.active) stroke.layer else live?.layer
    private val shownTex get() = if (stroke.active) stroke.live else live?.shown

    // ---------- leer ----------

    /** Color del lienzo (con papel) bajo el punto de la pantalla, o null si está fuera o es transparente. */
    fun pickAt(sx: Float, sy: Float): Int? {
        val x = floor(view.toDocX(sx, sy)).toInt(); val y = floor(view.toDocY(sx, sy)).toInt()
        if (!ready || !doc.contains(x, y)) return null
        val r = IRect(x, y, x + 1, y + 1)
        val px = Fill.pixels(plain(r) { it.read(r) })
        fun c(i: Int) = px[i].toInt() and 255
        return if (c(3) == 0) null else (c(0) shl 16) or (c(1) shl 8) or c(2)
    }

    /** Píxeles de una capa (RGBA premultiplicado, fila 0 arriba). */
    fun readLayer(l: Layer): ByteBuffer = l.tex.read()
    /** Como [readLayer], sin esperar a la GPU (para guardar sin frenar el dibujo). */
    fun readLayerAsync(l: Layer): PendingRead = l.tex.readAsync()

    /** La imagen final, como se ve (con papel si [paper]). */
    fun readComposite(paper: Boolean): ByteBuffer = g.scope {
        flushComposite()
        stroke.syncLive(doc.full)
        val t = tex(doc.w, doc.h)
        comp.recomposite(doc, doc.full, t, paper && doc.paperOn) { shown(it) }
        t.read()
    }

    // ---------- miniaturas ----------

    /**
     * Aceleración por hardware: las miniaturas se leen de la GPU sin esperarla (PBO y valla), así el cuadro no se frena mientras
     * la GPU termina de copiar.
     */
    var asyncReads = false
    /** Hay miniaturas pendientes (la app vuelve a llamar a [thumbs] más tarde). */
    val thumbsPending get() = thumbQueue.pending || frameThumbs.pending
    /** Conviene volver pronto: hay miniaturas en camino desde la GPU, o de cuadros para hacer (no hace falta dibujar). */
    val thumbsInFlight get() = thumbQueue.inFlight || (frameThumbs.busy && !stroking && !playing)
    internal fun queueThumb(id: Int, delay: Long = 350L) { thumbQueue.add(id, delay); redraw() }
    /** Hace las miniaturas que tocan (y entrega las que ya llegaron de la GPU). No dibuja en la pantalla. */
    fun thumbs() { if (ready) { thumbQueue.step(asyncReads); frameThumbs.step() } }
    /**
     * Los cuadros de la animación que se ven en la interfaz: sus miniaturas llegan a [EngineListener.onFrameThumb] y se rehacen cuando
     * cambian. [have]: la versión de las que ya tiene.
     */
    fun watchFrames(ids: List<Int>, have: Map<Int, Long>) { frameThumbs.show(ids, have); redraw() }

    fun release() {
        closeDoc()
        stroke.release(); comp.release(); textures.release(); sampler.release()
    }

    companion object {
        /** Igual que la versión web: lienzos de hasta 4096 px por lado. */
        const val MAX_DOC = 4096
    }
}
