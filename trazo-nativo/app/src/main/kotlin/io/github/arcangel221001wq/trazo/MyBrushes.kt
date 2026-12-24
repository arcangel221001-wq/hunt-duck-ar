package io.github.arcangel221001wq.trazo

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.arcangel221001wq.trazo.engine.*
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/*
 * Los pinceles propios: crear, duplicar, editar, importar (también de Photoshop), agrupar y borrar. La lista está en [BrushLib] y sus
 * ajustes, como los de todos, en [AppModel.brush]. Todo se llama desde el hilo principal.
 */

private const val NOT_SAVED = "No se pudieron guardar tus pinceles"

/** Cuándo se escribe la lista de pinceles propios. */
internal class BrushFile(private val m: AppModel) {
    private var pending = false
    private val write = Runnable { now() }

    /** Dentro de un momento: mientras se mueve un control llegan muchos cambios seguidos. */
    fun soon() { pending = true; m.main.removeCallbacks(write); m.main.postDelayed(write, 600) }

    /** Ya. [then] corre en el hilo del disco cuando la lista nueva está guardada. */
    fun now(then: () -> Unit = {}) {
        pending = false
        m.main.removeCallbacks(write)
        val all = m.brushLib.list.map { it to (m.brush[it.id] ?: BrushLib.BASE).copy() }
        m.onDisk(NOT_SAVED) { m.brushLib.save(all); then() }
    }

    /** Si falta escribir algo, ya (la app se va). */
    fun flush() { if (pending) now() }
}

// ---------- crear y cambiar ----------

private fun AppModel.settingsOf(id: String) = (brush[id] ?: Brushes.def(id).defaults).copy()

/** Un pincel nuevo en «Mis pinceles», elegido para su herramienta. Devuelve su id. */
private fun AppModel.addMine(name: String, kind: BrushKind, s: BrushSettings): String {
    val id = brushLib.newId()
    val st = BrushJson.clamp(s.copy())
    brushLib.add(MyBrush(id, brushLib.freeName(name), kind), st)
    brush[id] = st
    val c = st.copy()
    rt.post { it.brushes[id] = c }
    brushFile.now()
    pickBrush(Tools.of(kind), id)
    return id
}

private fun AppModel.copyOf(id: String): String { val d = Brushes.def(id); return addMine("Copia de ${d.name}", d.kind, settingsOf(id)) }

fun AppModel.openEditor(id: String) { editBrush = id; dialog = "brush" }

/** «Crear pincel»: uno redondo y sencillo, para la herramienta de ahora, y se abre el editor. */
fun AppModel.createBrush() = openEditor(addMine("Mi pincel", Tools.kindOf(tool), BrushLib.BASE))

/** Una copia propia del pincel [id] (queda elegida); devuelve su id. */
fun AppModel.duplicateBrush(id: String): String {
    val copy = copyOf(id)
    if (editBrush == id) editBrush = copy
    say("Pincel duplicado: ${Brushes.def(copy).name}")
    return copy
}

fun AppModel.renameBrush(id: String, name: String) {
    if (!brushLib.isMine(id)) return
    brushLib.rename(id, name.trim().ifEmpty { "Mi pincel" })
    brushFile.now()
}

fun AppModel.setBrushKind(id: String, k: BrushKind) {
    if (!brushLib.isMine(id) || brushLib.get(id)?.kind == k) return
    brushLib.setKind(id, k)
    brushFile.now()
    shapes.refresh()
}

fun AppModel.deleteBrush(id: String) {
    if (!brushLib.isMine(id)) return
    val name = Brushes.def(id).name
    brushLib.remove(id)
    removed(setOf(id))
    say("Pincel «$name» eliminado")
}

/** Los pinceles [ids] ya no están en la biblioteca: se sacan de todos lados y se guarda la lista. */
private fun AppModel.removed(ids: Set<String>) {
    if (editBrush in ids) { editBrush = null; if (dialog == "brush") dialog = null }
    for (id in ids) brush.remove(id)
    sampler.forget(ids)
    useKnownBrushes()
    val now = brushId()
    rt.post { e -> for (id in ids) e.brushes.remove(id); e.tool = now; e.redraw() }
    dropUnusedImages()
    shapes.refresh()
}

/** Si el pincel de una herramienta ya no existe, de vuelta al de siempre. */
private fun AppModel.useKnownBrushes() {
    if (!Brushes.isBrush(paintId)) paintId = "pluma"
    if (!Brushes.isBrush(smudgeId)) smudgeId = "dedo"
    if (!Brushes.isBrush(eraseId)) eraseId = "borrador"
}

// ---------- sus imágenes ----------

/** Las imágenes propias (puntas y granos «img:…») que usa algún pincel. */
private fun AppModel.imagesInUse(): Set<String> = brush.values.flatMapTo(HashSet()) { listOf(it.tip, it.grainImg) }.filterTo(HashSet()) { it.startsWith("img:") }

/** Guarda la lista y después borra las imágenes que ya no usa nadie (también del motor). */
private fun AppModel.dropUnusedImages() {
    val gone = brushLib.forgetUnused(imagesInUse())
    if (gone.keys.isNotEmpty()) rt.post { e -> for (k in gone.keys) { e.dropTip(k); e.dropGrain(k) } }
    brushFile.now { gone.delete() }
}

/** Al arrancar: puntas y texturas que ya no usa nadie (p. ej., de una importación que no terminó) y pinceles que ya no existen. */
internal fun AppModel.cleanBrushes() {
    useKnownBrushes()
    if (!brushLib.whole) { say("Algunos de tus pinceles no se pudieron leer: el archivo donde se guardan está dañado"); return }
    val gone = brushLib.forgetUnused(imagesInUse())
    if (gone.keys.isNotEmpty()) store.io.execute { gone.delete() }
}

/** Una punta nueva: se puede usar enseguida, y el archivo se escribe en el hilo del disco. */
private fun AppModel.newTip(n: Int, a: ByteArray): String {
    val key = brushLib.addTip(n, a)
    rt.post { it.setTipImage(key, n, a) }
    onDisk(NOT_SAVED) { brushLib.writeTip(key, n, a) }
    return key
}

/** Una imagen como punta del pincel [id] (si es de fábrica, se crea una copia propia con esa punta). */
fun AppModel.setTipImage(id: String, n: Int, a: ByteArray) {
    val key = newTip(n, a)
    val target = if (brushLib.isMine(id)) id else copyOf(id).also { editBrush = it }
    setBrush(target) { it.tip = key }
    tipKey = key
    dropUnusedImages()
}

// ---------- compartir ----------

/** Un pincel leído de un .trazopincel: queda en «Mis pinceles» y elegido. */
fun AppModel.importBrush(b: BrushLib.Imported) {
    val s = b.s.copy()
    b.tip?.let { (n, a) -> s.tip = newTip(n, a) }
    s.grainImg = b.grain?.let { g -> brushLib.addGrain(g).also { k -> onDisk(NOT_SAVED) { brushLib.writeGrain(k, g) } } } ?: ""
    val id = addMine(b.name, b.kind, s)
    say("Pincel «${Brushes.def(id).name}» importado")
}

/** Arma el .trazopincel del pincel [id] (en el hilo del disco) y lo entrega a [done] (null si no se pudo). */
fun AppModel.exportBrush(id: String, done: (File?) -> Unit) {
    val d = Brushes.def(id)
    val s = settingsOf(id)
    val mine = brushLib.get(id)
    onDisk({
        val dir = File(ctx.cacheDir, "pinceles")
        dir.deleteRecursively(); dir.mkdirs()
        File(dir, Store.safeName(d.name) + ".trazopincel").also { brushLib.export(mine, d.name, d.kind, s, it) }
    }) { done(it.getOrNull()) }
}

// ---------- grupos y pinceles de Photoshop ----------

/** Un pincel convertido, con sus imágenes ya guardadas. [src]: de qué archivo salió. */
private class Converted(val src: Int, val name: String, val group: String, val kind: BrushKind, val s: BrushSettings,
                        val approx: Set<String>, val tip: String?, val grain: String?)

/** Lo que salió de leer unos .abr. */
private class Haul {
    val made = ArrayList<Converted>()
    /** Los que no se pueden usar (les falta la imagen de su punta…). */
    var skipped = 0
    val failed = ArrayList<String>()
    /** Lo que falló no es del archivo, sino de la tableta (no hay espacio, no hay memoria). */
    var trouble = ""
}

/**
 * Importa pinceles de Photoshop: [files] son .abr ya copiados a la app (se borran al terminar), cada uno con el nombre que traía. Se
 * leen y convierten de a uno en el hilo del disco (el avance, en [AppModel.busy]); las puntas y texturas se guardan en el disco, y los
 * pinceles quedan en la biblioteca, un grupo por carpeta de Photoshop (o por archivo).
 */
fun AppModel.importAbr(files: List<Pair<File, String>>, done: (() -> Unit)? = null) {
    if (files.isEmpty()) { done?.invoke(); return }
    busy = "Importando pinceles…"
    onDisk({ readAbrs(files) }) { r ->
        busy = null
        r.fold(::addImported) { say(explain(it, "No se pudieron importar los pinceles")) }
        done?.invoke()
    }
}

private fun AppModel.readAbrs(files: List<Pair<File, String>>): Haul {
    val out = Haul()
    val stamp = System.currentTimeMillis().toString(36)
    var seq = 0
    var shown = 0L
    for ((n, file) in files.withIndex()) {
        val (f, name) = file
        try {
            val buf = RandomAccessFile(f, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
            // cada imagen se guarda una vez; los pinceles que la repiten usan la misma clave
            val tips = HashMap<String, String>()
            val grains = HashMap<String, String>()
            val lost = AbrConvert.stream(Abr.read(buf), name, { i, t ->
                val now = SystemClock.uptimeMillis()
                if (now - shown > 120) {
                    shown = now
                    val msg = "Importando pinceles… ${i + 1} de $t" + if (files.size > 1) " · archivo ${n + 1} de ${files.size}" else ""
                    main.post { if (busy != null) busy = msg }
                }
            }) { b ->
                b.tipId?.let { id -> b.tip?.let { g -> tips[id] = "img:a${stamp}_${seq++}".also { brushLib.writeTip(it, g.w, g.px) } } }
                b.grainId?.let { id -> b.grain?.let { g -> grains[id] = "img:g${stamp}_${seq++}".also { brushLib.writeGrain(it, g) } } }
                val tip = b.tipId?.let(tips::get)
                val grain = b.grainId?.let(grains::get)
                if (b.tipId != null && tip == null) out.skipped++
                else {
                    val s = b.settings.copy()
                    if (tip != null) s.tip = tip
                    s.grainImg = grain ?: ""
                    out.made += Converted(n, b.name, b.group, b.kind, s, b.approx, tip, grain)
                }
            }
            out.skipped += lost
        } catch (t: Throwable) {
            if (t !is Abr.Bad) Log.e("Trazo", name, t)
            out.failed += name
            if (out.trouble.isEmpty()) out.trouble = explain(t, "")
        } finally { f.delete() }
    }
    return out
}

private fun AppModel.addImported(h: Haul) {
    val made = h.made
    // las imágenes ya están en el disco: se anotan (si sobra alguna, la limpieza la borra)
    brushLib.addKeys(made.mapNotNull { it.tip }.distinct(), made.mapNotNull { it.grain }.distinct())
    if (made.isEmpty()) {
        when {
            h.trouble.isNotEmpty() -> tell("No se pudieron importar los pinceles", h.trouble)
            h.failed.isNotEmpty() -> tell("No se pudieron leer los pinceles", "«${h.failed.joinToString("», «")}» parece un archivo de " +
                "pinceles de Photoshop, pero no se pudo leer: puede estar dañado o incompleto (por ejemplo, si no terminó de " +
                "descargarse). Prueba a descargarlo otra vez.")
            h.skipped > 0 -> tell("No hay pinceles para usar", "Ese archivo de Photoshop trae pinceles que Trazo no puede " +
                "usar: les falta la imagen de su punta o están dañados.")
            else -> tell("No trae pinceles", "Ese archivo de Photoshop no trae ningún pincel. Puede que esté incompleto (por ejemplo, " +
                "si no terminó de descargarse): prueba a descargarlo otra vez.")
        }
        return
    }
    // un grupo nuevo por cada carpeta de cada archivo, sin repetir nombres de la biblioteca
    val taken = brushLib.groups().map { it.first }.toMutableSet()
    val names = HashMap<Pair<Int, String>, String>()
    val ids = brushLib.newIds(made.size)
    val items = made.mapIndexed { i, c ->
        val g = names.getOrPut(c.src to c.group) { brushLib.freeGroup(c.group, taken).also { taken += it } }
        MyBrush(ids[i], c.name.take(60), c.kind, g) to BrushJson.clamp(c.s.copy())
    }
    brushLib.addAll(items)
    for ((b, s) in items) brush[b.id] = s.copy()
    val forEngine = items.map { (b, s) -> b.id to s.copy() }
    rt.post { it.brushes.putAll(forEngine) }
    brushFile.now()
    // queda elegido el primero que pinta, y la biblioteca muestra su grupo
    val first = (items.firstOrNull { it.first.kind == BrushKind.PAINT } ?: items.first()).first
    pickBrush(Tools.of(first.kind), first.id)
    libGroup = "i:${first.group}"
    val approx = made.flatMap { it.approx }.groupingBy { it }.eachCount()
    abrReport = AppModel.AbrReport(items.groupBy { it.first.group }.map { (g, l) -> g to l.size }, items.size, h.skipped, h.failed,
        approx.entries.sortedByDescending { it.value }.map { it.key to it.value })
    dialog = "abrDone"
}

fun AppModel.renameGroup(old: String, name: String) {
    val n = name.trim().take(40)
    if (n.isEmpty() || n == old) return
    val free = brushLib.freeGroup(n, brushLib.groups().map { it.first }.toSet() - old)
    brushLib.renameGroup(old, free)
    if (libGroup == "i:$old") libGroup = "i:$free"
    brushFile.now()
}

/** Borra el grupo importado [name] con todos sus pinceles. */
fun AppModel.deleteGroup(name: String) {
    val ids = brushLib.removeGroup(name).toSet()
    if (ids.isEmpty()) return
    if (libGroup == "i:$name") libGroup = null
    removed(ids)
    say("Grupo «$name» eliminado (${ids.size} ${if (ids.size == 1) "pincel" else "pinceles"})")
}

// ---------- muestras ----------

/** Dibuja con el motor, fuera del lienzo, y entrega la imagen en el hilo principal. Contesta siempre: con null si no se pudo. */
private fun AppModel.picture(w: Int, h: Int, draw: (Engine) -> ByteBuffer, done: (ImageBitmap?) -> Unit) =
    rt.post(lost = { main.post { done(null) } }) { e ->
        // si falla, el dibujo que se está haciendo sigue como si nada
        val img = try { Images.bitmap(draw(e), w, h).asImageBitmap() } catch (t: Throwable) { Log.e("Trazo", "muestra", t); e.g.recover(); null }
        main.post { done(img) }
    }

/** Las muestras de los pinceles que se ven en la biblioteca: una por pincel, tamaño y color. */
internal class Samples(private val m: AppModel) {
    val ready = mutableStateMapOf<String, AppModel.Sample>()
    /** En el orden en que se pidieron: las más viejas se sueltan (con cientos de pinceles no conviene guardarlas todas). */
    private val order = LinkedHashSet<String>()
    /** Las que se están haciendo, y si al terminar hay que hacer otra (cambiaron los ajustes). */
    private val making = HashMap<String, Boolean>()

    /** Pide la muestra del pincel [id] con sus ajustes de ahora. Mientras se hace, se sigue viendo la anterior. */
    fun ask(id: String, w: Int, h: Int, rgb: Int) {
        if (w < 8 || h < 8 || !Brushes.isBrush(id)) return
        val slot = "$id|$w|$h|$rgb"
        val s = m.settingsOf(id)
        val kind = Brushes.def(id).kind
        val key = "$kind|$s"
        if (ready[slot]?.key == key) return
        if (slot in making) { making[slot] = true; return }
        making[slot] = false
        m.picture(w, h, { e -> e.brushSample(s, kind, w, h, rgb, boost = true) }) { img ->
            val again = making.remove(slot) == true
            if (img == null || !Brushes.isBrush(id)) return@picture
            ready[slot] = AppModel.Sample(key, img)
            order.remove(slot); order.add(slot)
            while (order.size > MAX) order.first().let { order.remove(it); ready.remove(it) }
            if (again) ask(id, w, h, rgb)
        }
    }

    fun forget(ids: Set<String>) { for (k in ready.keys.toList()) if (k.substringBefore('|') in ids) { ready.remove(k); order.remove(k) } }

    private companion object { const val MAX = 160 }
}

fun AppModel.sample(id: String, w: Int, h: Int, rgb: Int) = sampler.ask(id, w, h, rgb)

/**
 * La zona de prueba del editor: los trazos [strokes] (px de la zona) con el pincel [id]. [done] llega siempre, en el hilo principal: con
 * la imagen o, si no se pudo dibujar, con null.
 */
fun AppModel.padSample(id: String, w: Int, h: Int, rgb: Int, strokes: List<List<PenPoint>>, done: (ImageBitmap?) -> Unit) {
    if (w < 8 || h < 8 || !Brushes.isBrush(id)) { main.post { done(null) }; return }
    val s = settingsOf(id)
    val kind = Brushes.def(id).kind
    val all = strokes.map { it.toList() }.ifEmpty { null }
    picture(w, h, { e -> e.brushSample(s, kind, w, h, rgb, all, seed = 5L) }, done)
}
