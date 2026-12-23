package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Lo que la interfaz muestra de una capa. */
data class LayerInfo(
    val id: Int, val name: String, val opacity: Float, val visible: Boolean, val blend: Blend,
    val lockAlpha: Boolean, val clip: Boolean, val hasMask: Boolean, val maskOn: Boolean, val version: Long,
    val locked: Boolean = false, val reference: Boolean = false,
)

/** Estado del documento para la interfaz (inmutable: se puede pasar a otro hilo). */
data class DocInfo(
    val id: String, val name: String, val w: Int, val h: Int, val dpi: Float, val paper: Int, val paperOn: Boolean,
    val layers: List<LayerInfo>, val cur: Int,
    val canUndo: Boolean, val canRedo: Boolean, val undoLabel: String?, val redoLabel: String?,
    val zoom: Float, val rotation: Float, val flipped: Boolean, val serial: Long,
    val hasSel: Boolean = false, val selVersion: Long = 0L,
)

/** Miniatura de una capa (id) o de todo el documento (id = −1): RGBA premultiplicado, fila 0 arriba. */
class Thumb(val id: Int, val version: Long, val w: Int, val h: Int, val px: ByteBuffer)

/** Avisos del motor a la interfaz. Se llaman en el hilo de dibujo. */
interface EngineListener {
    fun onState(s: DocInfo) {}
    fun onThumb(t: Thumb) {}
    fun onToast(msg: String) {}
}

/** Una capa leída de un archivo: píxeles RGBA premultiplicados del tamaño del documento. */
class LoadedLayer(
    val name: String, val opacity: Float, val visible: Boolean, val blend: Blend, val lockAlpha: Boolean, val clip: Boolean,
    val px: ByteBuffer?, val maskPx: ByteBuffer? = null, val maskOn: Boolean = true, val extra: String? = null, val locked: Boolean = false,
)

/**
 * El motor de dibujo: documento, capas, trazos, historial y vista. Todo se llama desde el hilo que tiene el
 * contexto de OpenGL (en Android, el hilo de dibujo; en las pruebas, el de JUnit).
 */
class Engine(val gl: GL, var listener: EngineListener? = null) {
    val g = Gfx(gl)
    val comp = Compositor(g)
    val stroke = StrokeRenderer(g)
    val hist = History()
    val view = View()
    var doc = Doc(gl, 1, 1)
        private set
    private val ctx get() = EditCtx(doc, g)

    /** Herramienta activa y ajustes de cada pincel (los cambia la interfaz). */
    var tool = "pluma"
    val brushes = HashMap<String, BrushSettings>().apply { Brushes.all.forEach { put(it.id, it.defaults.copy()) } }
    var color = 0x24242A
    /** Simetría de los trazos (asistencia de dibujo). */
    var symmetry = Symmetry.OFF
    /** Guía que se ve sobre el lienzo (cuadrícula, isométrica). */
    var guide = Guide()
    /** Mostrar los ejes de simetría. */
    var showSymAxes = true
    var gamma = 1f
    /** Color de fondo de la zona de trabajo (alrededor del lienzo). */
    var workspace = 0x1B1C1F

    private var dirty: IRect? = null
    private var mipDirty: IRect? = null
    /** Hace falta dibujar otro cuadro. */
    var needsFrame = true
        private set
    private var stateDirty = true
    private val thumbQ = LinkedHashMap<Int, Long>()
    /** Miniaturas que vienen en camino desde la GPU (con [asyncReads]). */
    private class ThumbRead(val id: Int, val version: Long, val read: PendingRead)
    private val thumbReads = ArrayList<ThumbRead>()
    /**
     * Aceleración por hardware: las miniaturas se leen de la GPU sin esperarla (PBO y valla), así el cuadro no se
     * frena mientras la GPU termina de copiar.
     */
    var asyncReads = false
    private var hoverX = Float.NaN
    private var hoverY = Float.NaN
    private var pendingProps: Pair<Layer, LayerProps>? = null
    /** Dibujo extra sobre el lienzo (formas, vértices…), en px de pantalla. */
    var overlay: ((Overlay) -> Unit)? = null
    /** Documento → pantalla en el último cuadro (para el hilo principal: tocar nodos de una forma, etc.). */
    @Volatile var screenM: Affine = Affine.I
        private set
    private val ov = Overlay(this)

    // ---------- selección, ajustes y transformar ----------
    val sel = Selection(g)
    val fx = Fx(g)
    val adj = Adjuster(this)
    val xf = Transformer(this)
    /** Mientras se ajusta o transforma, esta capa se ve con esta textura (como el trazo en curso). */
    internal var fxLayer: Layer? = null
    internal var fxTex: Tex? = null
    internal var clipboard: Tex? = null
    /** Capa de referencia: la selección automática y el relleno con color miran esta capa (−1 = la activa). */
    var refLayerId = -1
    internal var pxCache: PixelCache? = null
    internal var drop: DropSession? = null
    internal var covTex: Tex? = null
    internal fun pxCacheClear() { pxCache = null }

    /** Hay algo que se mueve en pantalla (el borde de la selección): la app pide cuadros cada tanto. */
    val animating get() = sel.mask != null && selVisible
    /** Se muestra el borde de la selección (la app lo oculta, p. ej., mientras se dibuja con la selección activa). */
    var selVisible = true

    val maxSide get() = minOf(g.maxTex, MAX_DOC)

    // ---------- documento ----------

    fun newDoc(w: Int, h: Int, dpi: Float = 72f, paper: Int = 0xFFFFFF, name: String = "Sin título", id: String = "") {
        val dw = w.coerceIn(1, maxSide); val dh = h.coerceIn(1, maxSide)
        resetDoc(dw, dh)
        doc.dpi = dpi; doc.paper = paper; doc.name = name; doc.id = id
        val l = doc.newLayer("Capa 1")
        doc.layers.add(l); doc.cur = 0
        ready()
    }

    /** Abre un documento ya leído (de la galería, un .trazo o una imagen). */
    fun loadDoc(w: Int, h: Int, layers: List<LoadedLayer>, cur: Int, dpi: Float = 72f, paper: Int = 0xFFFFFF,
                paperOn: Boolean = true, name: String = "Sin título", id: String = "", created: Long = System.currentTimeMillis()) {
        beginDoc(w, h, dpi, paper, paperOn, name, id, created)
        layers.forEach { appendLayer(it) }
        finishDoc(cur)
    }

    /**
     * Abrir por partes (una capa a la vez, para no tener todas las capas en memoria al mismo tiempo):
     * [beginDoc], luego [appendLayer] por cada capa (de abajo hacia arriba) y al final [finishDoc].
     */
    fun beginDoc(w: Int, h: Int, dpi: Float = 72f, paper: Int = 0xFFFFFF, paperOn: Boolean = true, name: String = "Sin título",
                 id: String = "", created: Long = System.currentTimeMillis()) {
        resetDoc(w.coerceIn(1, maxSide), h.coerceIn(1, maxSide))
        doc.dpi = dpi; doc.paper = paper; doc.paperOn = paperOn; doc.name = name; doc.id = id; doc.created = created
    }

    fun appendLayer(ll: LoadedLayer, saved: Boolean = true) {
        val full = IRect(0, 0, doc.w, doc.h)
        val l = doc.newLayer(ll.name)
        l.opacity = ll.opacity.coerceIn(0f, 1f); l.visible = ll.visible; l.blend = ll.blend
        l.lockAlpha = ll.lockAlpha; l.clip = ll.clip; l.extra = ll.extra; l.maskOn = ll.maskOn; l.locked = ll.locked
        if (ll.px != null && ll.px.capacity() >= doc.w * doc.h * 4) l.tex.write(full, ll.px)
        if (ll.maskPx != null && ll.maskPx.capacity() >= doc.w * doc.h * 4) {
            l.mask = Tex(gl, doc.w, doc.h).also { it.write(full, ll.maskPx) }
        }
        if (saved) { l.savedVersion = l.version; l.maskSaved = true }
        doc.layers.add(l)
    }

    fun finishDoc(cur: Int) {
        if (doc.layers.isEmpty()) doc.layers.add(doc.newLayer("Capa 1"))
        doc.cur = cur.coerceIn(0, doc.layers.size - 1)
        ready()
    }

    private fun resetDoc(w: Int, h: Int) {
        if (stroke.active) stroke.cancel()
        if (xf.active) xf.end(false)
        if (adj.active) adj.end(false)
        drop?.before?.release(); drop = null
        clipboard?.release(); clipboard = null
        refLayerId = -1
        hist.clear()
        doc.release()
        doc = Doc(gl, w, h)
        pendingProps = null
    }

    private fun ready() {
        comp.ensure(doc.w, doc.h)
        stroke.ensure(doc.w, doc.h)
        sel.reset(doc.w, doc.h)
        stroke.sel = null
        covTex?.release(); covTex = null
        pxCache = null
        fx.release()
        // un dibujo se abre derecho y ajustado (después, Store puede devolverle la vista con que se dejó)
        view.f = 1f
        view.fit(doc.w, doc.h)
        thumbQ.clear()
        dropThumbReads()
        doc.layers.forEach { queueThumb(it.id, 0L) }
        queueThumb(-1, 0L)
        invalidate()
        publish()
    }

    /** El lienzo cambió de tamaño (recortar, o deshacerlo). */
    internal fun docResized(w: Int, h: Int) {
        doc.resizeTo(w, h)
        comp.ensure(w, h)
        stroke.ensure(w, h)
        if (sel.mask != null && (sel.mask!!.w != w || sel.mask!!.h != h)) { sel.mask = null }
        sel.resize(w, h)
        stroke.sel = sel.mask
        covTex?.release(); covTex = null
        pxCache = null
        fx.release()
        view.fit(w, h)
        doc.dirtyMeta()
        doc.layers.forEach { queueThumb(it.id, 100L) }
        invalidate(); publish()
    }

    /** Redibujar todo (cambió algo que afecta a todo el lienzo). */
    fun invalidate() { dirty = IRect(0, 0, doc.w, doc.h); needsFrame = true }
    fun dirtyRect(r: IRect) { dirty = r.union(dirty); needsFrame = true }
    fun redraw() { needsFrame = true }
    fun publish() { stateDirty = true; needsFrame = true }

    fun info(): DocInfo = DocInfo(
        doc.id, doc.name, doc.w, doc.h, doc.dpi, doc.paper, doc.paperOn,
        doc.layers.map { LayerInfo(it.id, it.name, it.opacity, it.visible, it.blend, it.lockAlpha, it.clip, it.mask != null, it.maskOn, it.version,
            it.locked, it.id == refLayerId) },
        doc.cur, hist.canUndo && !stroke.active, hist.canRedo && !stroke.active, hist.undoLabel, hist.redoLabel,
        view.s, view.r, view.f < 0, hist.serial, sel.mask != null, sel.version,
    )

    // ---------- trazos ----------

    fun docPoint(sx: Float, sy: Float, p: Float, t: Long) = PenPoint(view.toDocX(sx, sy), view.toDocY(sx, sy), p, t)

    /** Empieza un trazo con la herramienta activa en (sx, sy) de la pantalla. false si no se puede pintar. */
    fun strokeBegin(sx: Float, sy: Float, p: Float, t: Long, toolId: String = tool, kind: BrushKind? = null): Boolean {
        if (stroke.active) strokeEnd()
        if (!Brushes.isBrush(toolId)) return false
        if (xf.active || adj.active) return false
        commitProps()
        val l = doc.curLayer
        if (!editable(l)) return false
        val def = Brushes.def(toolId)
        val bs = brushes[toolId] ?: def.defaults
        stroke.sel = sel.mask
        stroke.grain = grainFor(bs)
        stroke.begin(l, kind ?: def.kind, bs, color, symmetry, gamma, docPoint(sx, sy, p, t), tip = tipTexture(bs.tip))
        strokeTool = toolId; strokeLabel = null
        needsFrame = true; stateDirty = true
        return true
    }
    private var strokeTool = ""
    private var strokeLabel: String? = null

    fun strokeMove(sx: Float, sy: Float, p: Float, t: Long) {
        if (!stroke.active) return
        stroke.move(docPoint(sx, sy, p, t)); needsFrame = true
    }

    fun strokePredict(pts: List<PenPoint>?) {
        if (!stroke.active) return
        stroke.predict(pts?.map { docPoint(it.x, it.y, it.p, it.t) }); needsFrame = true
    }

    fun strokeEnd() {
        if (!stroke.active) return
        val res = stroke.end() ?: return
        res.area?.let { dirtyRect(it) }
        if (res.rect != null && res.before != null) {
            hist.push(PixelEdit(strokeLabel ?: Brushes.def(strokeTool).name, res.layer, res.rect, res.before))
            queueThumb(res.layer.id)
        }
        publish()
    }

    fun strokeCancel() {
        val r = stroke.cancel() ?: return
        dirtyRect(r); publish()
    }

    val stroking get() = stroke.active

    // ---------- formas ----------

    /**
     * Pinta una forma como trazo pendiente: se ve, pero no entra a la capa ni al historial hasta [strokeEnd] (o se
     * descarta con [strokeCancel]). Si ya había un trazo pendiente lo reemplaza, en la misma capa.
     * [pts]: el contorno (px del documento), pintado con el pincel [toolId] (o con [settings]) a presión fija.
     * Extremos: con [pointed] terminan en punta (con el afilado del pincel, o uno según el tamaño si el pincel no lo
     * tiene); si no, redondos. Una figura cerrada no tiene extremos.
     */
    fun shapeStroke(pts: List<P2>, pressure: Float, toolId: String, settings: BrushSettings? = null, label: String = "Forma",
                    seed: Long = 1L, pointed: Boolean = false): Boolean {
        val l = stroke.layer ?: doc.curLayer
        stroke.cancel()?.let { dirtyRect(it) }
        if (pts.isEmpty() || !l.visible || l.locked) { publish(); return false }
        stroke.sel = sel.mask
        commitProps()
        val def = Brushes.def(toolId)
        var s = (settings ?: brushes[toolId] ?: def.defaults).copy(smoothing = 0f)
        val k = if (def.kind == BrushKind.SMUDGE) BrushKind.PAINT else def.kind
        val p = pressure.coerceIn(.01f, 1f)
        var total = 0.0
        for (i in 1 until pts.size) total += kotlin.math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        val closed = pts.size > 2 && kotlin.math.hypot(pts[0].x - pts.last().x, pts[0].y - pts.last().y) < 1.0
        var ends = 0f
        if (closed || !pointed) s = s.copy(taperIn = 0f, taperOut = 0f)
        else ends = minOf(total.toFloat() * .4f, maxOf(24f, s.size * 5f))
        stroke.grain = grainFor(s)
        stroke.begin(l, k, s, color, symmetry, gamma, PenPoint(pts[0].x.toFloat(), pts[0].y.toFloat(), p, 0L), seed,
            tip = tipTexture(s.tip), total = if (closed) -1f else total.toFloat(), ends = ends)
        for (i in 1 until pts.size) stroke.move(PenPoint(pts[i].x.toFloat(), pts[i].y.toFloat(), p, i.toLong()))
        strokeTool = toolId; strokeLabel = label
        needsFrame = true; stateDirty = true
        return true
    }

    /** Igual que [shapeStroke], pero rellena el polígono [poly] (regla par-impar) con el color. */
    fun shapeFill(poly: List<P2>, opacity: Float = 1f, label: String = "Forma"): Boolean {
        val l = stroke.layer ?: doc.curLayer
        stroke.cancel()?.let { dirtyRect(it) }
        if (!l.visible || l.locked) { publish(); return false }
        stroke.sel = sel.mask
        val cov = Shapes.coverage(poly, doc.w, doc.h)
        if (cov == null) { publish(); return false }
        commitProps()
        stroke.beginCoverage(l, color, opacity, cov.first, cov.second)
        strokeTool = ""; strokeLabel = label
        needsFrame = true; stateDirty = true
        return true
    }

    // ---------- vista ----------

    fun hover(sx: Float, sy: Float) { hoverX = sx; hoverY = sy; needsFrame = true }
    fun hoverEnd() { if (!hoverX.isNaN()) { hoverX = Float.NaN; needsFrame = true } }
    fun viewChanged() { needsFrame = true; stateDirty = true }

    /** La vista con que se dejó el dibujo (se pone cuando se sepa el tamaño de la pantalla). */
    fun restoreView(v: View.Saved) { view.restore(v, doc.w, doc.h); viewChanged() }

    // ---------- cuadro ----------

    /** Dibuja un cuadro en la pantalla (framebuffer [fbo], normalmente 0), de sw × sh px. */
    fun frame(sw: Int, sh: Int, fbo: Int = 0) {
        needsFrame = false
        if (view.setScreen(sw, sh)) stateDirty = true
        screenM = view.m()
        flushComposite()
        val c = comp.comp ?: return
        if (view.s < .999f) {
            mipDirty?.let { r ->
                if (r.w * r.h >= doc.w * doc.h / 2) { c.mipsDirty = true; c.updateMips() } else g.updateMips(c, r)
            }
            mipDirty = null
        }
        drawScreen(sw, sh, fbo)
        if (stateDirty) { stateDirty = false; listener?.onState(info()) }
        thumbs()
    }

    /** Pone al día la composición (trazo en curso y zonas sucias). */
    fun flushComposite() {
        val sr = stroke.render()
        val ll = if (stroke.active) stroke.layer else fxLayer
        val lt = if (stroke.active) stroke.live else fxTex
        if (sr != null) { comp.recomposite(doc, sr, ll, lt); mipDirty = sr.union(mipDirty) }
        val d = dirty
        if (d != null) {
            dirty = null
            // con un trazo pendiente, la capa se compone desde «live»: antes hay que ponerlo al día en esa zona (si no, al
            // cambiar una forma queda la versión anterior, un fantasma)
            if (stroke.active) stroke.syncLive(d)
            comp.recomposite(doc, d, ll, lt)
            mipDirty = d.clip(doc.w, doc.h).union(mipDirty)
        }
    }

    private var magNearest = false

    private fun drawScreen(sw: Int, sh: Int, fbo: Int) {
        val c = comp.comp ?: return
        gl.bindFramebuffer(GL.FRAMEBUFFER, fbo)
        gl.viewport(0, 0, sw, sh)
        gl.clearColor(((workspace shr 16) and 255) / 255f, ((workspace shr 8) and 255) / 255f, (workspace and 255) / 255f, 1f)
        gl.clear(GL.COLOR_BUFFER_BIT)
        val toClip = Affine.screenToClip(sw, sh)
        val m = toClip * view.m() * Affine.unitTo(0f, 0f, doc.w.toFloat(), doc.h.toFloat())
        g.noBlend()
        if (!doc.paperOn) {
            val p = g.check.use()
            p.f("u_cs", 12f); p.f4("u_a", 1f, 1f, 1f, 1f); p.f4("u_b", .85f, .85f, .87f, 1f)
            p.m("u_m", m); p.m("u_t", Affine.I)
            g.quad.draw()
        }
        val near = view.s >= 2f
        if (near != magNearest) { c.setMag(if (near) GL.NEAREST else GL.LINEAR); magNearest = near }
        g.blendNormal()
        c.bind(0)
        val p = g.copy.use()
        p.i("u_tex", 0); p.f("u_op", 1f); p.m("u_m", m); p.m("u_t", Affine.I)
        g.quad.draw()
        drawGuides(m, sw, sh)
        // contorno del pincel bajo el lápiz que flota
        if (!hoverX.isNaN() && Brushes.isBrush(tool) && !stroke.active) {
            val b = brushes[tool] ?: Brushes.def(tool).defaults
            val r = maxOf(b.size / 2f * view.s, 1.5f)
            ov.begin(sw, sh)
            ov.ring(hoverX, hoverY, r, 3f, 0f, 0f, 0f, .5f)
            ov.ring(hoverX, hoverY, r, 1.2f, 1f, 1f, 1f, .92f)
            ov.end()
        }
        overlay?.let { ov.begin(sw, sh); it(ov); ov.end() }
        g.noBlend()
    }

    // ---------- miniaturas ----------

    /** Cuadrícula, borde de la selección y ejes de simetría sobre el lienzo (m: cuadrado unidad → recorte). */
    private fun drawGuides(m: Affine, sw: Int, sh: Int) {
        val gd = guide
        if (gd.kind != 0) {
            g.blendNormal()
            val p = g.grid.use()
            p.f2("u_doc", doc.w.toFloat(), doc.h.toFloat()); p.f("u_step", gd.step.coerceAtLeast(4f)); p.i("u_kind", gd.kind - 1)
            p.f4("u_col", ((gd.rgb shr 16) and 255) / 255f, ((gd.rgb shr 8) and 255) / 255f, (gd.rgb and 255) / 255f, gd.opacity)
            p.m("u_m", m); p.m("u_t", Affine.I)
            g.quad.draw()
        }
        val sm = sel.mask
        if (sm != null && selVisible) {
            g.blendNormal()
            sm.bind(0)
            val p = g.selView.use()
            p.i("u_sel", 0)
            p.f("u_time", (System.currentTimeMillis() % 600000L) / 1000f)
            p.f4("u_tint", .08f, .09f, .11f, .28f)
            p.m("u_m", m); p.m("u_t", Affine.I)
            g.quad.draw()
        }
        val sy = symmetry
        if (sy.on && showSymAxes) {
            val vm = view.m()
            val cx = doc.w / 2f; val cy = doc.h / 2f
            val R = maxOf(doc.w, doc.h).toFloat()
            fun axis(ang: Double) {
                val dx = (kotlin.math.cos(ang) * R).toFloat(); val dy = (kotlin.math.sin(ang) * R).toFloat()
                val x0 = (cx - dx).coerceIn(0f, doc.w.toFloat()); val y0 = cy - dy
                val x1 = cx + dx; val y1 = cy + dy
                ov.line(vm.mapX(x0, y0), vm.mapY(x0, y0), vm.mapX(x1, y1), vm.mapY(x1, y1), 1.6f, .23f, .52f, 1f, .85f)
            }
            ov.begin(sw, sh)
            when (sy.mode) {
                1 -> axis(Math.PI / 2)
                2 -> axis(0.0)
                3 -> { axis(0.0); axis(Math.PI / 2) }
                4 -> for (k in 0 until 4) axis(k * Math.PI / 4)
            }
            ov.end()
        }
        g.noBlend()
    }

    internal fun queueThumb(id: Int, delay: Long = 350L) {
        thumbQ[id] = System.currentTimeMillis() + delay
        if (id != -1) thumbQ[-1] = System.currentTimeMillis() + delay + 400L
        needsFrame = true
    }

    /** Hay miniaturas pendientes (la app vuelve a llamar a [thumbs] más tarde). */
    val thumbsPending get() = thumbQ.isNotEmpty() || thumbReads.isNotEmpty()
    /** Hay miniaturas en camino desde la GPU (conviene mirar pronto, no hace falta dibujar). */
    val thumbsInFlight get() = thumbReads.isNotEmpty()

    /** Hace las miniaturas que tocan (y entrega las que ya llegaron de la GPU). No dibuja en la pantalla. */
    fun thumbs() {
        if (thumbReads.isNotEmpty()) {
            val it = thumbReads.iterator()
            while (it.hasNext()) {
                val t = it.next(); val r = t.read
                if (!r.ready()) continue
                it.remove()
                val px = r.take() ?: continue
                listener?.onThumb(Thumb(t.id, t.version, r.w, r.h, px))
            }
        }
        if (thumbQ.isEmpty() || stroke.active || listener == null) return
        val now = System.currentTimeMillis()
        var done = 0
        val it = thumbQ.entries.iterator()
        while (it.hasNext() && done < 2) {
            val (id, at) = it.next()
            if (at > now) continue
            it.remove()
            if (asyncReads) {
                val l = if (id == -1) null else doc.layer(id)
                if (id != -1 && l == null) continue
                val r = if (l == null) docThumbRead(256) else downscaleRead(l.tex, 96)
                thumbReads.add(ThumbRead(id, l?.version ?: hist.serial, r))
            } else {
                val t = if (id == -1) docThumb(256) else doc.layer(id)?.let { layerThumb(it, 96) }
                if (t != null) listener?.onThumb(t)
            }
            done++
        }
    }

    /** Miniatura de una capa: el lado mayor mide [side] px. */
    fun layerThumb(l: Layer, side: Int): Thumb {
        val t = downscale(l.tex, side)
        val px = t.read()
        val out = Thumb(l.id, l.version, t.w, t.h, px)
        t.release()
        return out
    }

    /** Reduce [src] (ver [downscale]) y lo lee sin esperar a la GPU. */
    private fun downscaleRead(src: Tex, side: Int): PendingRead {
        val t = downscale(src, side)
        val r = t.readAsync()
        // borrarla ya está bien: OpenGL la mantiene hasta que termine la copia
        t.release()
        return r
    }

    /** Como [docThumb], sin esperar a la GPU: [PendingRead.take] da los píxeles cuando estén. */
    fun docThumbRead(side: Int): PendingRead {
        flushComposite()
        return downscaleRead(comp.comp!!, side)
    }

    private fun dropThumbReads() { thumbReads.forEach { it.read.release() }; thumbReads.clear() }

    /** Miniatura del documento con papel (para la galería). */
    fun docThumb(side: Int): Thumb {
        flushComposite()
        val t = downscale(comp.comp!!, side)
        val out = Thumb(-1, hist.serial, t.w, t.h, t.read())
        t.release()
        return out
    }

    /** Reduce una textura a la mitad varias veces (promediando) hasta que su lado mayor sea [side]. */
    fun downscale(src: Tex, side: Int): Tex {
        var cur = src
        var cw = src.w; var ch = src.h
        val k = side.toFloat() / maxOf(cw, ch)
        val tw = maxOf(1, (cw * k).toInt()); val th = maxOf(1, (ch * k).toInt())
        while (cw > tw * 2 || ch > th * 2) {
            val nw = maxOf(tw, (cw + 1) / 2); val nh = maxOf(th, (ch + 1) / 2)
            val n = Tex(gl, nw, nh)
            g.drawScaled(cur, n)
            if (cur !== src) cur.release()
            cur = n; cw = nw; ch = nh
        }
        val out = Tex(gl, tw, th)
        g.drawScaled(cur, out)
        if (cur !== src) cur.release()
        return out
    }

    // ---------- color ----------

    /** Color del lienzo (con papel) bajo el punto de la pantalla, o null si está fuera o es transparente. */
    fun pickAt(sx: Float, sy: Float): Int? {
        val x = view.toDocX(sx, sy).toInt(); val y = view.toDocY(sx, sy).toInt()
        if (x < 0 || y < 0 || x >= doc.w || y >= doc.h) return null
        flushComposite()
        val px = comp.comp!!.read(IRect(x, y, x + 1, y + 1))
        val r = px.get(0).toInt() and 255; val gg = px.get(1).toInt() and 255; val b = px.get(2).toInt() and 255
        val a = px.get(3).toInt() and 255
        if (a == 0) return null
        fun un(v: Int) = minOf(255, (v * 255 + a / 2) / a)
        return (un(r) shl 16) or (un(gg) shl 8) or un(b)
    }

    // ---------- capas ----------

    internal fun commitProps() {
        val pp = pendingProps ?: return
        pendingProps = null
        val now = LayerProps.of(pp.first)
        if (now != pp.second) hist.push(PropsEdit(propsLabel(pp.second, now), pp.first, pp.second, now))
        publish()
    }

    private fun propsLabel(a: LayerProps, b: LayerProps) = when {
        a.opacity != b.opacity -> "Opacidad de capa"
        a.visible != b.visible -> if (b.visible) "Mostrar capa" else "Ocultar capa"
        a.blend != b.blend -> "Modo de fusión"
        a.lockAlpha != b.lockAlpha -> "Bloquear transparencia"
        a.clip != b.clip -> "Máscara de recorte"
        a.locked != b.locked -> if (b.locked) "Bloquear capa" else "Desbloquear capa"
        a.name != b.name -> "Cambiar nombre"
        else -> "Propiedades de capa"
    }

    /**
     * Cambia propiedades de una capa. Con [final] = false (mientras se arrastra un control) no se guarda en el
     * historial hasta el final, y así un deslizador cuenta como un solo paso.
     */
    fun setProps(id: Int, final: Boolean = true, f: (Layer) -> Unit) {
        val l = doc.layer(id) ?: return
        val pp = pendingProps
        if (pp != null && pp.first !== l) commitProps()
        if (pendingProps == null) pendingProps = l to LayerProps.of(l)
        f(l)
        invalidate()
        if (final) commitProps() else publish()
    }

    fun selectLayer(i: Int) {
        commitProps()
        if (i in doc.layers.indices && i != doc.cur) { doc.cur = i; publish() }
    }

    fun addLayer(): Layer {
        commitProps()
        val l = doc.newLayer(doc.nextLayerName())
        val i = doc.cur + 1
        val prev = doc.cur
        doc.layers.add(i, l); doc.cur = i
        hist.push(AddLayerEdit("Nueva capa", l, i, prev))
        queueThumb(l.id, 0L)
        invalidate(); publish()
        return l
    }

    /** Una capa nueva con estos píxeles (RGBA premultiplicado del tamaño del documento), encima de la activa. */
    fun addImageLayer(name: String, px: ByteBuffer) {
        commitProps()
        val l = doc.newLayer(name)
        l.tex.write(IRect(0, 0, doc.w, doc.h), px)
        val i = doc.cur + 1
        val prev = doc.cur
        doc.layers.add(i, l); doc.cur = i
        hist.push(AddLayerEdit("Colocar imagen", l, i, prev))
        queueThumb(l.id, 0L)
        invalidate(); publish()
    }

    fun duplicateLayer() {
        commitProps()
        val s = doc.curLayer
        val l = doc.newLayer(s.name + " copia")
        g.copyRect(s.tex, l.tex, IRect(0, 0, doc.w, doc.h))
        l.opacity = s.opacity; l.visible = s.visible; l.blend = s.blend; l.lockAlpha = s.lockAlpha; l.clip = s.clip
        l.maskOn = s.maskOn; l.extra = s.extra
        s.mask?.let { m -> l.mask = Tex(gl, doc.w, doc.h).also { g.copyRect(m, it, IRect(0, 0, doc.w, doc.h)) } }
        val i = doc.cur + 1
        val prev = doc.cur
        doc.layers.add(i, l); doc.cur = i
        hist.push(AddLayerEdit("Duplicar capa", l, i, prev))
        queueThumb(l.id, 0L)
        invalidate(); publish()
    }

    fun deleteLayer() {
        commitProps()
        if (doc.layers.size <= 1) { toast("Debe quedar al menos una capa"); return }
        val i = doc.cur
        val l = doc.layers.removeAt(i)
        doc.cur = (i - 1).coerceAtLeast(0)
        hist.push(DeleteLayerEdit("Borrar capa", l, i, i))
        invalidate(); publish(); queueThumb(-1)
    }

    fun moveLayer(from: Int, to: Int) {
        commitProps()
        if (from !in doc.layers.indices || to !in doc.layers.indices || from == to) return
        val l = doc.layers.removeAt(from)
        doc.layers.add(to, l); doc.cur = to
        hist.push(MoveLayerEdit("Mover capa", l, from, to))
        invalidate(); publish(); queueThumb(-1)
    }

    /** Combina la capa activa con la de abajo (con su modo, opacidad, máscara y recorte). */
    fun mergeDown() {
        commitProps()
        val i = doc.cur
        if (i <= 0) { toast("No hay una capa debajo"); return }
        val up = doc.layers[i]; val lo = doc.layers[i - 1]
        val full = IRect(0, 0, doc.w, doc.h)
        val out = Tex(gl, doc.w, doc.h)
        out.clear()
        if (lo.visible) comp.drawLayer(out, lo.tex, if (lo.maskOn) lo.mask else null, null, null, Blend.NORMAL, 1f, full)
        if (up.visible) comp.drawLayer(out, up.tex, if (up.maskOn) up.mask else null,
            if (up.clip) lo.tex else null, if (up.clip && lo.maskOn) lo.mask else null, up.blend, up.opacity, full)
        val before = Tex(gl, doc.w, doc.h)
        g.copyRect(lo.tex, before, full)
        g.copyRect(out, lo.tex, full)
        out.release()
        lo.touch()
        val parts = ArrayList<Edit>()
        parts.add(PixelEdit("", lo, full, before))
        if (lo.mask != null) { parts.add(MaskEdit("", lo, lo.mask, null)); lo.mask = null }
        doc.layers.removeAt(i)
        doc.cur = i - 1
        parts.add(DeleteLayerEdit("", up, i, i))
        hist.push(CompoundEdit("Combinar hacia abajo", parts))
        queueThumb(lo.id); invalidate(); publish()
    }

    /** Borra el contenido de la capa activa (con selección: solo lo seleccionado). */
    fun clearLayer() = eraseSelection("Borrar contenido")

    /** Rellena la capa activa con el color (con selección: solo lo seleccionado; respeta el bloqueo de transparencia). */
    fun fillLayer(rgb: Int = color) {
        commitProps()
        val l = doc.curLayer
        if (!editable(l)) return
        val full = IRect(0, 0, doc.w, doc.h)
        val before = Tex(gl, doc.w, doc.h)
        g.copyRect(l.tex, before, full)
        l.tex.target()
        if (l.lockAlpha) g.blendAtop() else g.blendNormal()
        val p = g.fillSel.use()
        val m = sel.mask
        m?.bind(1)
        p.f4("u_col", ((rgb shr 16) and 255) / 255f, ((rgb shr 8) and 255) / 255f, (rgb and 255) / 255f, 1f)
        p.i("u_sel", 1); p.i("u_hasSel", if (m != null) 1 else 0)
        g.docPassSel(p, full, doc.w, doc.h)
        g.noBlend()
        gl.activeTexture(GL.TEXTURE0)
        l.touch()
        hist.push(PixelEdit(if (m != null) "Rellenar selección" else "Rellenar capa", l, full, before))
        queueThumb(l.id); invalidate(); publish()
    }

    /**
     * Pinta en la capa activa una máscara de cobertura (0..255 por píxel, del tamaño de [r]) con el color dado:
     * lo usan el bote de pintura y las formas rellenas. Respeta la selección.
     */
    fun paintCoverage(r: IRect, cov: ByteBuffer, rgb: Int, opacity: Float, label: String) {
        commitProps()
        if (r.empty || r.x0 < 0 || r.y0 < 0 || r.x1 > doc.w || r.y1 > doc.h) return
        val l = doc.curLayer
        if (!editable(l)) return
        val before = Tex(gl, r.w, r.h)
        g.blit(l.tex, r, before, 0, 0)
        paintCoverageRaw(l, r, cov, rgb, opacity)
        l.touch()
        hist.push(PixelEdit(label, l, r, before))
        queueThumb(l.id); dirtyRect(r); publish()
    }

    // ---------- historial ----------

    fun undo() {
        if (stroke.active || xf.active || adj.active || drop != null) return
        if (sel.pending) selectCommit()
        commitProps()
        val e = hist.undo(ctx) ?: return
        afterHistory(e)
    }

    fun redo() {
        if (stroke.active || xf.active || adj.active || drop != null) return
        if (sel.pending) selectCommit()
        commitProps()
        val e = hist.redo(ctx) ?: return
        afterHistory(e)
    }

    private fun afterHistory(e: Edit) {
        stroke.sel = sel.mask
        pxCache = null
        val a = e.area
        if (a == null || e.meta) invalidate() else dirtyRect(a)
        fun thumbsOf(x: Edit) {
            when (x) {
                is PixelEdit -> queueThumb(x.layer.id, 150L)
                is CompoundEdit -> x.parts.forEach { thumbsOf(it) }
                is AddLayerEdit -> queueThumb(x.layer.id, 150L)
                is DeleteLayerEdit -> queueThumb(x.layer.id, 150L)
                else -> queueThumb(-1, 300L)
            }
        }
        thumbsOf(e)
        publish()
    }

    // ---------- papel y documento ----------

    fun setPaper(rgb: Int, on: Boolean) {
        commitProps()
        val b = doc.paper to doc.paperOn
        if (b == (rgb to on)) return
        doc.paper = rgb; doc.paperOn = on
        hist.push(PaperEdit(b, rgb to on))
        invalidate(); publish(); queueThumb(-1)
    }

    fun setDpi(dpi: Float) { doc.dpi = dpi; doc.dirtyMeta(); publish() }
    fun rename(name: String) { doc.name = name; doc.dirtyMeta(); publish() }

    /** Píxeles de una capa (RGBA premultiplicado, fila 0 arriba). */
    fun readLayer(l: Layer): ByteBuffer = l.tex.read()

    /** Como [readLayer], sin esperar a la GPU (para guardar sin frenar el dibujo). */
    fun readLayerAsync(l: Layer): PendingRead = l.tex.readAsync()

    /** La imagen final (con papel si [paper]). */
    fun readComposite(paper: Boolean): ByteBuffer {
        flushComposite()
        val t = Tex(gl, doc.w, doc.h)
        comp.recomposite(doc, IRect(0, 0, doc.w, doc.h), target = t, paper = paper && doc.paperOn)
        val px = t.read()
        t.release()
        return px
    }

    fun toast(msg: String) { listener?.onToast(msg) }

    // ---------- puntas y muestras de pinceles ----------

    /** Texturas de puntas y granos cargadas (las menos usadas se sueltan: con cientos de pinceles importados no entran todas). */
    private val tipTex = LinkedHashMap<String, Tex>(32, .75f, true)
    private val tipImg = HashMap<String, Pair<Int, ByteArray>>()
    private val grainTex = LinkedHashMap<String, Tex>(8, .75f, true)
    private val grainImg = HashMap<String, Abr.Gray>()

    /**
     * De dónde sacar una punta o un grano «img:…» que la app no subió con [setTipImage] o [setGrainImage] (los lee del
     * disco cuando hacen falta). Se llaman en el hilo de dibujo.
     */
    @Volatile var tipSource: ((String) -> Pair<Int, ByteArray>?)? = null
    @Volatile var grainSource: ((String) -> Abr.Gray?)? = null

    /** La app sube una punta importada: alfa [n] × [n], fila 0 arriba. */
    fun setTipImage(key: String, n: Int, alpha: ByteArray) {
        require(alpha.size >= n * n)
        tipTex.remove(key)?.release()
        tipImg[key] = n to alpha
    }

    fun dropTip(key: String) { tipTex.remove(key)?.release(); tipImg.remove(key) }

    /** La textura de la punta [key] (con mipmaps), o null si es la redonda o no se conoce (entonces se pinta redonda). */
    fun tipTexture(key: String): Tex? {
        if (key.isEmpty()) return null
        tipTex[key]?.let { return it }
        val (n, a) = tipImg[key] ?: Tips.make(key)?.let { Tips.N to it } ?: tipSource?.let { src -> runCatching { src(key) }.getOrNull() }
            ?: return null
        if (a.size < n * n) return null
        val buf = ByteBuffer.allocateDirect(n * n).order(ByteOrder.nativeOrder())
        buf.put(a, 0, n * n); buf.flip()
        val t = Tex(gl, n, n, TexFmt.R8)
        t.write(IRect(0, 0, n, n), buf)
        t.useMips(true)
        tipTex[key] = t
        trim(tipTex, 48)
        return t
    }

    /** La app sube un grano propio (gris [Abr.Gray.w] × [Abr.Gray.h], lo claro deja pasar la tinta; se repite). */
    fun setGrainImage(key: String, img: Abr.Gray) {
        require(img.px.size >= img.w * img.h)
        grainTex.remove(key)?.release()
        grainImg[key] = img
    }

    fun dropGrain(key: String) { grainTex.remove(key)?.release(); grainImg.remove(key) }

    /** El grano del pincel [s]: el suyo propio (si lo tiene y se encuentra) o el del papel; null si no usa grano. */
    fun grainFor(s: BrushSettings): Tex? {
        if (s.grain <= 0f) return null
        val key = s.grainImg
        if (key.isEmpty()) return g.grain
        grainTex[key]?.let { return it }
        val img = grainImg[key] ?: grainSource?.let { src -> runCatching { src(key) }.getOrNull() } ?: return g.grain
        if (img.w < 2 || img.h < 2 || img.px.size < img.w * img.h) return g.grain
        val buf = ByteBuffer.allocateDirect(img.w * img.h).order(ByteOrder.nativeOrder())
        buf.put(img.px, 0, img.w * img.h); buf.flip()
        val t = Tex(gl, img.w, img.h, TexFmt.R8)
        t.write(IRect(0, 0, img.w, img.h), buf)
        t.repeat()
        grainTex[key] = t
        trim(grainTex, 12)
        return t
    }

    /** Suelta las texturas menos usadas, menos las del trazo que se está pintando. */
    private fun trim(m: LinkedHashMap<String, Tex>, max: Int) {
        if (m.size <= max) return
        val it = m.entries.iterator()
        while (m.size > max && it.hasNext()) {
            val e = it.next()
            if (stroke.uses(e.value)) continue
            e.value.release(); it.remove()
        }
    }

    private val samplers = LinkedHashMap<Long, StrokeRenderer>()

    /**
     * Una muestra del pincel para la interfaz: los trazos [strokes] (px de la imagen) o, si no hay, una curva de ejemplo
     * con la presión subiendo y bajando, pintados con [s] en una imagen [w] × [h] con la tinta [rgb]. El borrador se ve
     * sobre una franja de tinta y el dedo sobre franjas de colores. Devuelve RGBA premultiplicado (fila 0 arriba).
     * [boost]: en un pincel muy tenue (que se usa a pasadas), la muestra se refuerza para que se vea su forma.
     */
    fun brushSample(s0: BrushSettings, kind: BrushKind, w: Int, h: Int, rgb: Int, strokes: List<List<PenPoint>>? = null,
                    seed: Long = 3L, boost: Boolean = false): ByteBuffer {
        val key = w.toLong() shl 20 or h.toLong()
        val sr = samplers.remove(key) ?: StrokeRenderer(g)
        samplers[key] = sr
        while (samplers.size > 3) { val k0 = samplers.keys.first(); samplers.remove(k0)?.release() }
        sr.ensure(w, h)
        // en una muestra el pincel no puede ser más grande que el dibujo
        val s = s0.copy(size = s0.size.coerceAtMost(h * .5f))
        val tex = Tex(gl, w, h)
        val ir = ((rgb shr 16) and 255) / 255f; val ig = ((rgb shr 8) and 255) / 255f; val ib = (rgb and 255) / 255f
        when (kind) {
            BrushKind.PAINT -> tex.clear()
            BrushKind.ERASE -> { tex.clear(); tex.clear(IRect(0, h / 5, w, h - h / 5), ir, ig, ib, 1f) }
            BrushKind.SMUDGE -> {
                tex.clear()
                val cols = listOf(floatArrayOf(1f, .353f, .212f), floatArrayOf(.231f, .522f, 1f), floatArrayOf(ir, ig, ib), floatArrayOf(.98f, .78f, .2f))
                val n = 8
                for (i in 0 until n) { val c = cols[i % cols.size]; tex.clear(IRect(i * w / n, h / 5, (i + 1) * w / n, h - h / 5), c[0], c[1], c[2], 1f) }
            }
        }
        val layer = Layer(-7, "muestra", tex)
        val paths = strokes ?: listOf(samplePath(w, h))
        for (path in paths) {
            if (path.isEmpty()) continue
            sr.sel = null
            sr.grain = grainFor(s)
            sr.begin(layer, kind, s, rgb, Symmetry.OFF, gamma, path[0], seed, tip = tipTexture(s.tip))
            for (i in 1 until path.size) sr.move(path[i])
            sr.end()?.before?.release()
        }
        val px = tex.read()
        tex.release()
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        if (boost && kind == BrushKind.PAINT) {
            var mx = 0
            for (i in 0 until w * h) mx = maxOf(mx, px.get(i * 4 + 3).toInt() and 255)
            if (mx in 1 until 140) {
                val k = minOf(140f / mx, 40f)
                for (i in 0 until w * h * 4) px.put(i, minOf(255f, (px.get(i).toInt() and 255) * k + .5f).toInt().toByte())
            }
        }
        return px
    }

    /** La curva de ejemplo de las muestras: una ese, con la presión subiendo y bajando. */
    private fun samplePath(w: Int, h: Int): List<PenPoint> {
        val n = 90
        return List(n + 1) { i ->
            val u = i / n.toFloat()
            val x = w * (.07f + .86f * u)
            val y = h / 2f + kotlin.math.sin(u * Math.PI * 2).toFloat() * h * .2f
            val p = (.25f + .75f * kotlin.math.sin(u * Math.PI).toFloat()).coerceIn(.05f, 1f)
            PenPoint(x, y, p, i * 8L)
        }
    }

    fun release() {
        dropThumbReads()
        if (xf.active) xf.end(false)
        if (adj.active) adj.end(false)
        xf.release(); adj.release()
        drop?.before?.release(); drop = null
        stroke.release(); comp.release(); hist.clear(); doc.release()
        sel.reset(0, 0); fx.release()
        clipboard?.release(); clipboard = null
        covTex?.release(); covTex = null
        tipTex.values.forEach { it.release() }; tipTex.clear()
        grainTex.values.forEach { it.release() }; grainTex.clear()
        samplers.values.forEach { it.release() }; samplers.clear()
    }

    companion object {
        /** Igual que la versión web: lienzos de hasta 4096 px por lado. */
        const val MAX_DOC = 4096
    }
}

/** Dibujo de ayudas en pantalla (px de pantalla, y hacia abajo): círculos, aros y segmentos suavizados. */
class Overlay(private val e: Engine) {
    private val g = e.g
    private var sw = 1
    private var sh = 1

    fun begin(w: Int, h: Int) { sw = w; sh = h; g.blendNormal(); g.dots.reset(); g.lines.reset() }

    /** Círculo relleno. Color sin premultiplicar. Todo se dibuja en el orden de las llamadas. */
    fun dot(x: Float, y: Float, r: Float, cr: Float, cg: Float, cb: Float, ca: Float) {
        if (g.lines.count > 0) flushLines()
        if (g.dots.full()) flushDots()
        g.dots.put(x, y, r, 0f, cr * ca, cg * ca, cb * ca, ca)
    }

    fun ring(x: Float, y: Float, r: Float, width: Float, cr: Float, cg: Float, cb: Float, ca: Float) {
        if (g.lines.count > 0) flushLines()
        if (g.dots.full()) flushDots()
        g.dots.put(x, y, r, width, cr * ca, cg * ca, cb * ca, ca)
    }

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, cr: Float, cg: Float, cb: Float, ca: Float, dash: Float = 0f, phase: Float = 0f) {
        if (g.dots.count > 0) flushDots()
        if (g.lines.full()) flushLines()
        g.lines.put(x0, y0, x1, y1, width, dash, phase, 0f, cr * ca, cg * ca, cb * ca, ca)
    }

    /** Cuadrado relleno de lado 2·[half], girado [rot] radianes (con π/4, un rombo). */
    fun square(x: Float, y: Float, half: Float, rot: Float, cr: Float, cg: Float, cb: Float, ca: Float) {
        if (g.dots.count > 0) flushDots()
        if (g.lines.full()) flushLines()
        val c = kotlin.math.cos(rot) * half; val s = kotlin.math.sin(rot) * half
        g.lines.put(x - c, y - s, x + c, y + s, half * 2f, 0f, 0f, 1f, cr * ca, cg * ca, cb * ca, ca)
    }

    /** Pasa de documento a pantalla. */
    fun sx(x: Float, y: Float) = e.view.m().mapX(x, y)
    fun sy(x: Float, y: Float) = e.view.m().mapY(x, y)
    val scale get() = e.view.s

    private fun flushDots() {
        if (g.dots.count == 0) return
        val p = g.dot.use(); p.m("u_m", Affine.screenToClip(sw, sh)); g.dots.draw()
    }

    private fun flushLines() {
        if (g.lines.count == 0) return
        val p = g.line.use(); p.m("u_m", Affine.screenToClip(sw, sh)); g.lines.draw()
    }

    fun end() {
        flushLines(); flushDots()
        g.noBlend()
    }
}
