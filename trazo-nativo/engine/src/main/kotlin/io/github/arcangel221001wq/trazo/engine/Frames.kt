package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

// ---------- lo que tienen las capas en cada cuadro ----------

val Engine.animated get() = doc.anim != null

/** Guarda fuera de la GPU lo que tiene [t] (solo la parte donde hay algo). */
private fun Engine.boxed(t: Tex, source: String?, version: Long): Cel {
    val r = g.boundsOf(t, Channel.ALPHA) ?: return Cel(null, Place.NONE, source, version)
    return Cel(boxes.put(t.read(r), r.w, r.h), Place.at(r), source, version)
}

/** Lo que [l] tiene ahora, guardado (si no cambió desde la última vez, no hay nada que hacer). En una animada, es lo del cuadro que se ve. */
internal fun Engine.stow(l: Layer): Cel {
    val c = l.home?.takeIf { it.version == l.version } ?: boxed(l.tex, l.source, l.version).also { l.home = it }
    val m = l.cels ?: return c
    val id = doc.anim!!.frame.id
    if (c.blank) { if (id in m) l.cels = m - id } else if (m[id] !== c) l.cels = m + (id to c)
    return c
}

private fun Engine.stowAll() = doc.layers.forEach { if (it.animated) stow(it) }

/**
 * Lo que [l] tiene en cada cuadro como se ve ahora, para guardar el dibujo: también lo que se esté ajustando, transformando o
 * licuando. null: es fija.
 */
fun Engine.celsOf(l: Layer): Map<Int, Cel>? {
    if (!l.animated) return null
    stow(l)
    val now = look(l)
    if (now.version == l.version) return l.cels
    val c = lookCel?.takeIf { it.version == now.version } ?: boxed(now.tex, now.source, now.version).also { lookCel = it }
    val id = doc.anim!!.frame.id
    return if (c.blank) l.cels!! - id else l.cels!! + (id to c)
}

/** La textura con lo que [l] tiene en el cuadro [id] (null: nada). Se llama dentro de [CelCache.use]. */
internal fun Engine.texAt(l: Layer, id: Int): Tex? {
    val m = l.cels ?: return l.tex
    if (id == doc.anim?.frame?.id) return l.tex
    val c = m[id] ?: return null
    // está en varios cuadros, y uno es el que se ve
    if (c.version == l.version) return l.tex
    return if (c.blank) null else cels.of(c)
}

/** Dibuja en [dst] el cuadro [id] entero, como se ve (sin papel cebolla), o solo las capas [only]. */
internal fun Engine.paintFrame(id: Int, dst: Tex, paper: Boolean, only: ((Layer) -> Boolean)? = null) =
    cels.use { comp.recomposite(doc, doc.full, dst, paper, only = only) { texAt(it, id) } }

/** El cuadro del lugar [i] como se ve, a [w] × [h]: para exportarlo. Con el papel si [paper], y sin el video si no se quiere [video]. */
fun Engine.readFrame(i: Int, w: Int, h: Int, paper: Boolean = doc.paperOn, video: Boolean = true): ByteBuffer = g.scope {
    val full = tex(doc.w, doc.h)
    paintFrame(doc.anim!!.frames[i].id, full, paper && doc.paperOn, if (video) null else ({ !it.video }))
    if (w == doc.w && h == doc.h) full.read() else own(g.resized(full, w, h)).read()
}

/** Lo que hay en [c] como lo tendría una capa: del tamaño del lienzo (null: nada). */
fun Engine.readCel(c: Cel?): ByteBuffer = cels.use {
    if (c == null || c.blank) ByteBuffer.allocateDirect(doc.w * doc.h * 4).order(ByteOrder.nativeOrder()) else cels.of(c).read()
}

/**
 * Un número que dice cómo se ve el cuadro [id]: mientras sea el mismo, la imagen es la misma. [only]: contando solo esas capas (y las que
 * las recortan).
 */
internal fun Engine.frameKey(id: Int, only: ((Layer) -> Boolean)? = null): Long {
    var k = 1125899906842597L
    fun mix(v: Long) { k = (k xor v) * -7046029254386353131L; k = k xor (k ushr 32) }
    mix(doc.w.toLong() shl 32 or doc.h.toLong())
    if (only == null) mix(if (doc.paperOn) doc.paper.toLong() else -1L)
    val now = doc.anim?.frame?.id
    val used = if (only == null) null else doc.layers.withIndex().filter { only(it.value) }.flatMapTo(HashSet()) { listOf(it.value, doc.baseOf(it.index)) }
    for (l in doc.layers) {
        if (used != null && l !in used) continue
        mix(l.id.toLong())
        if (!l.visible || l.opacity <= 0f) { mix(if (l.visible) -2L else -1L); continue }
        if (only != null) mix(if (only(l)) 1L else 0L)
        mix(l.opacity.toRawBits().toLong() shl 8 or (l.blend.code.toLong() shl 1) or (if (l.clip) 1L else 0L))
        mix(if (l.shownMask != null) l.maskVersion else 0L)
        val m = l.cels
        mix(if (m == null || id == now) l.version else m[id]?.version ?: 0L)
    }
    return k
}

// ---------- pasar de un cuadro a otro ----------

/** Muestra el cuadro del lugar [i]. No es un paso del historial. */
fun Engine.showFrame(i: Int) {
    val a = doc.anim ?: return
    val to = i.coerceIn(a.frames.indices)
    if (to == a.at && !playing) return
    settle()
    turnTo(to)
    publish()
}

/** Pone en las capas lo que tienen en el cuadro del lugar [i]. Todo o nada. */
internal fun Engine.turnTo(i: Int) {
    val a = doc.anim ?: return
    if (i == a.at) return
    stowAll()
    val id = a.frames[i].id
    val moved = wear(doc.layers.mapNotNull { l -> l.cels?.let { l to (it[id] ?: Cel.empty()) } })
    doc.anim = a.copy(at = i)
    if (moved) { invalidate(); doc.layers.forEach { if (it.animated) queueThumb(it.id, 200L) } } else redraw()
    frameThumbs.changed(0L)
    expectAround()
}

/** Cada capa pasa a tener lo que dice [now]: lo que tenía ya tiene que estar guardado. Todo o nada. false: ya lo tenían. */
private fun Engine.wear(now: List<Pair<Layer, Cel>>): Boolean {
    val ready = ArrayList<Triple<Layer, Cel, Tex>>()
    try { for ((l, c) in now) if (c.version != l.version) ready.add(Triple(l, c, cels.take(c))) }
    catch (x: Throwable) { ready.forEach { (_, c, t) -> cels.give(c, t) }; throw x }
    for ((l, c, t) in ready) {
        val old = l.tex; val was = l.home?.takeIf { it.version == l.version }
        l.show(c, t)
        cels.give(was, old)
    }
    return ready.isNotEmpty()
}

/** Los cuadros de al lado se van a ver pronto: que vayan llegando del disco. */
private fun Engine.expectAround() {
    val a = doc.anim ?: return
    val ids = listOf(1, -1, 2, -2).mapNotNull { a.frames.getOrNull(a.at + it)?.id }
    boxes.expect(ids.flatMap { id -> doc.layers.mapNotNull { l -> l.cels?.get(id)?.takeIf { !cels.near(it) }?.box } })
}

// ---------- la tira, en el historial ----------

/** Lo que tiene una capa: algo en cada cuadro ([cels]), o lo mismo en todos ([still]). */
internal class Track(val cels: Map<Int, Cel>?, val still: Cel? = null)

/**
 * Cambia los cuadros, y lo que tienen en ellos las capas de [tracks]: guarda lo que no está puesto y lo intercambia con lo que está.
 * Al deshacer se vuelve al cuadro en que se estaba, y al rehacer, al que quedó.
 */
internal class StripEdit(label: String, private val e: Engine, private var anim: Anim?, private var tracks: Map<Layer, Track>) : Edit(label) {
    private val before = e.doc.anim?.frame?.id
    private val after = anim?.frame?.id

    override fun undo(c: EditCtx) = swap(after)
    override fun redo(c: EditCtx) = swap(before)

    /** [back]: el cuadro que se tiene que ver cuando vuelva lo que se saca ahora. */
    private fun swap(back: Int?) {
        val old = tracks.keys.associateWith { l -> val c = e.stow(l); if (l.animated) Track(l.cels) else Track(null, c) }
        val was = e.doc.anim
        e.putStrip(anim, tracks)
        anim = was?.let { a -> a.copy(at = a.indexOf(back ?: -1).coerceAtLeast(0)) }
        tracks = old
    }

    override val touched get() = e.doc.layers.filter { it.animated || it in tracks }
    override val framed get() = false
}

/** Pone otra tira, y en las capas de [tracks], lo que dicen. Todo o nada. */
private fun Engine.putStrip(anim: Anim?, tracks: Map<Layer, Track>) {
    stowAll()
    val id = anim?.frame?.id
    val now = ArrayList<Pair<Layer, Cel>>()
    for (l in doc.layers) {
        val t = tracks[l]
        val m = if (t == null) l.cels else t.cels
        if (m != null) now.add(l to (m[id!!] ?: Cel.empty())) else if (t != null) now.add(l to t.still!!)
    }
    wear(now)
    for ((l, t) in tracks) l.cels = t.cels
    doc.anim = anim
    expectAround()
}

private fun Engine.strip(label: String, anim: Anim?, tracks: Map<Layer, Track> = emptyMap()) = perform(StripEdit(label, this, anim, tracks))

/** Cambia lo que las capas animadas tienen en la tira. [f] recibe lo de cada una (con lo que se ve ya guardado). */
private fun Engine.tracks(f: (Layer, Map<Int, Cel>) -> Map<Int, Cel>): Map<Layer, Track> {
    val out = LinkedHashMap<Layer, Track>()
    for (l in doc.layers) if (l.animated) {
        stow(l)
        val m = l.cels!!
        val n = f(l, m)
        if (n !== m) out[l] = Track(n)
    }
    return out
}

// ---------- empezar y terminar una animación ----------

/** Cómo se empieza a animar un dibujo que ya tiene algo. */
enum class AnimStart {
    /** Lo de la capa activa es el primer cuadro; las demás se ven en todos. */
    ACTIVE,
    /** Todo lo que hay se ve en todos los cuadros, y se anima en una capa nueva. */
    OVER,
    /** Cada capa es un cuadro, de abajo hacia arriba. Las bloqueadas quedan de fondo. */
    LAYERS,
}

/** El dibujo pasa a ser una animación. */
fun Engine.animate(how: AnimStart = AnimStart.ACTIVE, fps: Int = Anim.FPS, loop: Loop = Loop.REPEAT) {
    if (!ready || animated) return
    settle()
    val label = "Animar el dibujo"
    val f = doc.newFrame()
    val first = Anim(listOf(f), 0, fps.coerceIn(1, Anim.MAX_FPS), loop)
    when (how) {
        AnimStart.ACTIVE -> doc.curLayer.let { l -> val c = stow(l); record(strip(label, first, mapOf(l to Track(if (c.blank) emptyMap() else mapOf(f.id to c)))), 0L) }
        AnimStart.OVER -> record(together(label, listOf({ strip("", first) }, { insertLayer("", animatedLayer(doc.nextLayerName()), doc.aboveGroup()) })), 0L)
        AnimStart.LAYERS -> layersToFrames(label, first)
    }
}

/** Una capa nueva, vacía en todos los cuadros (si no es una animación, una como las demás). */
internal fun Engine.animatedLayer(name: String) = doc.newLayer(name).also { if (animated) it.cels = emptyMap() }

private fun Engine.layersToFrames(label: String, first: Anim) {
    // cada capa con las que recorta es un cuadro
    val groups = ArrayList<ArrayList<Layer>>()
    doc.layers.forEachIndexed { i, l -> if (doc.baseOf(i) != null) groups.last().add(l) else groups.add(arrayListOf(l)) }
    val used = groups.filter { it[0].locked.not() }.takeLast(Anim.MAX_FRAMES)
    if (used.isEmpty()) { toast("Todas las capas están bloqueadas: desbloquea las que van a ser cuadros"); return }
    val cur = used.indexOfFirst { doc.curLayer in it }.let { if (it < 0) used.size - 1 else it }
    val pics = used.map { group ->
        val l = group[0]
        val plain = group.size == 1 && l.shownMask == null && l.opacity == 1f
        if (plain) stow(l) else g.scope {
            val t = tex(doc.w, doc.h)
            t.clear()
            // la base se ve aunque esté oculta: si no, su cuadro quedaría vacío
            comp.drawLayer(t, l.tex, l.shownMask, null, null, Blend.NORMAL, l.opacity, doc.full)
            for (x in group.drop(1)) if (x.visible) comp.drawLayer(t, x.tex, x.shownMask, l.tex, l.shownMask, x.blend, x.opacity, doc.full)
            boxed(t, null, Layer.nextVersion())
        }
    }
    val frames = first.frames + List(used.size - 1) { doc.newFrame() }
    val gone = used.flatten()
    val at = doc.layers.indexOf(used.last()[0]) + used.last().size
    val steps = ArrayList<() -> Edit>()
    steps.add { strip("", first.copy(frames = frames, at = cur)) }
    steps.add { insertLayer("", filled(animatedLayer("Animación"), frames.zip(pics).filter { !it.second.blank }.associate { (f, c) -> f.id to c }), at) }
    for (l in gone) steps.add {
        val i = doc.layers.indexOf(l)
        doc.layers.removeAt(i)
        val cl = doc.layers.indexOfFirst { it.animated }
        doc.cur = cl
        DeleteLayerEdit("", l, i, cl)
    }
    record(together(label, steps), 0L)
}

/** La capa nueva [l], vacía hasta ahora, con lo que tiene en cada cuadro. */
internal fun Engine.filled(l: Layer, m: Map<Int, Cel>): Layer {
    val c = m[doc.anim!!.frame.id]
    if (c != null) {
        val t = try { cels.take(c) } catch (x: Throwable) { l.release(); throw x }
        l.tex.release()
        l.show(c, t)
    }
    l.cels = m
    return l
}

/** El dibujo deja de ser una animación: queda lo que se ve ahora. */
fun Engine.stopAnimating() {
    if (!animated) return
    settle()
    record(strip("Quitar la animación", null, doc.layers.filter { it.animated }.associateWith { Track(null, stow(it)) }), 0L)
}

// ---------- los cuadros ----------

/** Un cuadro vacío después del que se ve (las capas fijas se siguen viendo, y el video también). */
fun Engine.addFrame() = insertFrame("Agregar cuadro") { l -> l.video }
/** Una copia del que se ve, después de él. */
fun Engine.duplicateFrame() = insertFrame("Duplicar cuadro") { true }

private fun Engine.insertFrame(label: String, copied: (Layer) -> Boolean) {
    val a = doc.anim ?: return
    settle()
    if (a.frames.size >= Anim.MAX_FRAMES) { toast("Una animación puede tener hasta ${Anim.MAX_FRAMES} cuadros"); return }
    val f = doc.newFrame()
    val t = tracks { l, m -> if (copied(l)) m[a.frame.id]?.let { m + (f.id to it) } ?: m else m }
    val now = doc.anim!!
    record(strip(label, now.copy(frames = now.frames.toMutableList().apply { add(now.at + 1, f) }, at = now.at + 1), t), 200L)
}

fun Engine.deleteFrame(i: Int = doc.anim?.at ?: 0) {
    if (doc.anim?.frames?.getOrNull(i) == null) return
    settle()
    val a = doc.anim!!
    if (a.frames.size == 1) { toast("Debe quedar al menos un cuadro"); return }
    val id = a.frames[i].id
    val at = if (i < a.at || a.at == a.frames.size - 1) a.at - 1 else a.at
    record(strip("Eliminar cuadro", a.copy(frames = a.frames.filterIndexed { j, _ -> j != i }, at = at), tracks { _, m -> if (id in m) m - id else m }), 200L)
}

/** Lleva el cuadro del lugar [from] al lugar [to] (se sigue viendo el mismo). */
fun Engine.moveFrame(from: Int, to: Int) {
    val n = doc.anim?.frames?.size ?: return
    if (from !in 0 until n || to !in 0 until n || from == to) return
    settle()
    val a = doc.anim!!
    val l = a.frames.toMutableList().apply { add(to, removeAt(from)) }
    record(strip("Mover cuadro", a.copy(frames = l, at = l.indexOf(a.frame))), 200L)
}

/** Cuánto dura el cuadro del lugar [i]: [hold] tiempos. */
fun Engine.holdFrame(i: Int, hold: Int) {
    val f = doc.anim?.frames?.getOrNull(i) ?: return
    val n = hold.coerceIn(1, Anim.MAX_HOLD)
    if (n == f.hold) return
    settle()
    val a = doc.anim!!
    record(strip("Duración del cuadro", a.copy(frames = a.frames.toMutableList().apply { set(i, f.copy(hold = n)) })))
}

/** La velocidad (tiempos por segundo) y qué pasa al llegar al final. */
fun Engine.setSpeed(fps: Int, loop: Loop) {
    val a = doc.anim ?: return
    val n = a.copy(fps = fps.coerceIn(1, Anim.MAX_FPS), loop = loop)
    if (n == a) return
    settle()
    record(strip(if (n.fps != a.fps) "Cuadros por segundo" else "Al llegar al final", doc.anim!!.copy(fps = n.fps, loop = n.loop)))
}

/**
 * Una capa pasa a ser animada (con lo que tiene, igual en todos los cuadros: ahora cada uno se puede cambiar por separado) o fija (lo
 * que se ve ahora queda en todos).
 */
fun Engine.setAnimated(id: Int, on: Boolean) {
    val l = doc.layer(id) ?: return
    if (!animated || l.animated == on) return
    settle()
    val c = stow(l)
    val t = if (!on) Track(null, c) else Track(if (c.blank) emptyMap() else doc.anim!!.frames.associate { it.id to c })
    record(strip(if (on) "Animar la capa" else "Igual en todos los cuadros", doc.anim, mapOf(l to t)))
}

// ---------- el video ----------

/**
 * Pone un video para dibujar encima: [shots] es lo que se ve en cada tiempo (un tiempo, un cuadro de los que hay o uno nuevo) y [place]
 * dónde va en el lienzo. Queda en una capa bloqueada debajo de la activa, que es donde se dibuja; si la activa no es animada, arriba de
 * ella y con una capa nueva encima. En un dibujo que ya es una animación, empieza en el cuadro que se ve.
 */
fun Engine.addVideo(name: String, shots: List<Box>, place: Place, fps: Int) {
    if (!ready || shots.isEmpty()) return
    settle()
    val was = doc.anim
    // el mismo cuadro del video puede verse más de un tiempo
    val same = HashMap<Box, Cel>()
    val cel = shots.map { b -> same.getOrPut(b) { Cel(b, place) } }
    val at: Int
    val frames: List<Frame>
    val m = LinkedHashMap<Int, Cel>()
    if (was == null) {
        at = 0
        frames = cel.take(Anim.MAX_FRAMES).map { c -> doc.newFrame().also { m[it.id] = c } }
    } else {
        at = was.at
        val all = was.frames.toMutableList()
        var t = 0
        for (i in at until all.size) { cel.getOrNull(t)?.let { c -> m[all[i].id] = c }; t += all[i].hold }
        while (t < cel.size && all.size < Anim.MAX_FRAMES) { val f = doc.newFrame(); all.add(f); m[f.id] = cel[t++] }
        frames = all
    }
    val anim = was?.copy(frames = frames) ?: Anim(frames, 0, fps.coerceIn(1, Anim.MAX_FPS))
    val cur = doc.curLayer
    val video = { index: Int -> insertLayer("", filled(animatedLayer(name), m).also { it.video = true; it.locked = true }, index) }
    // un dibujo recién empezado, sin nada: se dibuja en la capa que ya tiene
    val blank = was == null && doc.layers.size == 1 && !cur.locked && cur.mask == null && stow(cur).blank
    val next = doc.nextLayerName()
    val steps = ArrayList<() -> Edit>()
    if (blank || (cur.animated && !cur.video && !cur.locked)) {
        steps.add { strip("", anim, if (blank) mapOf(cur to Track(emptyMap())) else emptyMap()) }
        // debajo del grupo de la activa: metido entre una máscara de recorte y su base, la recortaría a él
        var i = doc.layers.indexOf(cur)
        while (i > 0 && doc.layers[i].clip) i--
        steps.add { video(i) }
        // la activa sigue siendo la misma
        steps.add { perform(CurEdit(cur, doc.curLayer)) }
    } else {
        steps.add { strip("", anim) }
        steps.add { video(doc.aboveGroup()) }
        steps.add { insertLayer("", animatedLayer(next), doc.cur + 1) }
    }
    record(together("Insertar video", steps), 0L)
}

/** Cambia la capa activa (dentro de un paso más grande). */
private class CurEdit(private val to: Layer, private val from: Layer) : Edit("") {
    override fun undo(c: EditCtx) { c.doc.cur = c.doc.layers.indexOf(from).coerceAtLeast(0) }
    override fun redo(c: EditCtx) { c.doc.cur = c.doc.layers.indexOf(to).coerceAtLeast(0) }
    override val area get() = IRect.EMPTY
}

// ---------- combinar capas animadas ----------

/**
 * Combinar dos capas cuando alguna es animada: se hace cuadro por cuadro ([step]), y al final entra todo junto ([finish]). Si mientras
 * tanto el dibujo cambia, no se hace.
 */
class FrameMerge internal constructor(private val e: Engine, private val plan: MergePlan) {
    private val serial = e.hist.serial
    private val frames = e.doc.anim!!.frames
    private val out = HashMap<Int, Cel>()
    val size get() = frames.size
    val valid get() = e.ready && e.hist.serial == serial

    /** Combina el cuadro del lugar [i]. */
    fun step(i: Int) {
        if (!valid) return
        val id = frames[i].id
        val up = e.texAt0(plan.up, id); val lo = e.texAt0(plan.lo, id)
        // en muchos cuadros una de las dos no tiene nada: queda la otra tal cual
        val same = if (up == null && plan.loPlain) lo else if (lo == null && plan.upPlain) up else null
        val c = if (up == null && lo == null) null else same ?: e.cels.use {
            e.g.scope { val t = own(plan.merged(e) { e.texAt(it, id) }); e.boxed(t, null, Layer.nextVersion()) }
        }
        if (c != null && !c.blank) out[id] = c
    }

    fun finish() { if (valid) e.record(e.mergeEdit(plan) { e.strip("", e.doc.anim, mapOf(plan.lo to Track(out))) }) }
}

/** Lo que [l] tiene en el cuadro [id], guardado (null: nada). */
private fun Engine.texAt0(l: Layer, id: Int): Cel? = (l.cels.let { if (it == null || id == doc.anim!!.frame.id) stow(l) else it[id] })?.takeIf { !it.blank }
