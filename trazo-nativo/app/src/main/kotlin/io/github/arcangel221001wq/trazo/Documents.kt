package io.github.arcangel221001wq.trazo

import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.ui.graphics.asImageBitmap
import io.github.arcangel221001wq.trazo.engine.DocInfo
import java.io.File
import java.util.concurrent.Future
import kotlin.math.roundToInt

/**
 * Los dibujos: la galería, abrir, guardar solo y salir. Todo se llama desde el hilo principal; lo que espera al disco o a la GPU va
 * en el hilo del disco, de a uno y en orden ([AppModel.onDisk]).
 *
 * Reglas para no perder nada: el dibujo se guarda un rato después del último cambio (o cada minuto, si se dibuja sin parar); no se
 * sale de un dibujo hasta que está guardado; y si no se puede guardar, se avisa y se pregunta antes de salir.
 */
internal class Documents(private val m: AppModel) {
    private val store get() = m.store

    /** Hay un dibujo abierto en el lienzo. */
    private var inside = false
    /** Se está guardando para salir. */
    var leaving = false
        private set
    /** Se está abriendo otro. */
    private var opening = false
    /** Cuenta los cambios del dibujo abierto: así se sabe si lo que se guardó es lo último. */
    private var edits = 0L
    /** Desde cuándo hay algo sin guardar (0: nada). */
    private var unsavedSince = 0L
    /** Ya se avisó que el guardado automático no funciona. */
    private var warned = false
    /** Lo que se iba a hacer al salir, mientras se pregunta qué hacer con lo que no se pudo guardar. */
    private var waiting: (() -> Unit)? = null

    private val open get() = inside && m.rt.failed == null
    /** Hay un dibujo abierto, o se está abriendo: se le puede agregar algo (el hilo del disco va en orden). */
    val here get() = inside || opening
    private fun now() = SystemClock.uptimeMillis()

    // ---------- el estado que publica el motor ----------

    fun state(s: DocInfo) {
        val old = m.doc
        // si solo se movió la vista, «doc» queda igual: los paneles y las capas no se vuelven a armar en cada cuadro
        if (old == null || old != s.copy(zoom = old.zoom, rotation = old.rotation, flipped = old.flipped)) m.doc = s
        m.viewZoom = s.zoom; m.viewRot = s.rotation; m.viewFlip = s.flipped
        m.zoomText = "${(s.zoom * 100).roundToInt()} %"
        m.studio.hasSel = s.hasSel
        if (!s.hasSel) m.studio.featherOpen = false
        m.stateTick++
        if (old?.id == s.id) changed()
    }

    // ---------- guardar solo ----------

    private val autosave = Runnable {
        if (!open) return@Runnable
        // con el lápiz apoyado se espera a que termine el trazo
        if (m.penDown) plan(250) else save()
    }

    private fun plan(delay: Long) { m.main.removeCallbacks(autosave); m.main.postDelayed(autosave, delay) }

    private fun changed() {
        edits++
        m.saved = false
        if (unsavedSince == 0L) unsavedSince = now()
        plan((unsavedSince + MAX_WAIT - now()).coerceIn(0, 2500))
    }

    /** Guarda ahora. [then] llega siempre: con null, o con el error si no se pudo. */
    fun save(then: (Throwable?) -> Unit = {}) {
        m.main.removeCallbacks(autosave)
        if (!open) { then(null); return }
        val n = edits
        val gentle = m.hwAccel
        m.onDisk({ store.save(gentle) }) { r ->
            val err = r.exceptionOrNull()
            if (err == null) {
                warned = false
                // si algo cambió mientras se guardaba, sigue habiendo algo sin guardar
                if (edits == n) { unsavedSince = 0L; m.saved = true } else unsavedSince = now()
            } else if (open) {
                if (!warned) { warned = true; m.say(explain(err, "No se pudo guardar el dibujo. Se vuelve a intentar en un momento.")) }
                plan(20_000)
            }
            then(err)
        }
    }

    // ---------- salir de un dibujo ----------

    private val slow = Runnable { if (m.busy == null) m.busy = SAVING }

    /** Guarda y cierra el dibujo abierto (si hay uno) y sigue con [next]. */
    private fun leave(next: () -> Unit) {
        if (!open) { closed(); next(); return }
        m.finish()
        m.main.removeCallbacks(autosave)
        leaving = true
        // solo se ve si tarda
        m.main.removeCallbacks(slow); m.main.postDelayed(slow, 400)
        val gentle = m.hwAccel
        m.onDisk({ store.saveAndClose(gentle) }) { r ->
            leaving = false
            m.main.removeCallbacks(slow)
            if (m.busy == SAVING) m.busy = null
            val err = r.exceptionOrNull()
            if (err == null) { closed(); next() } else {
                m.busy = null
                waiting = next
                m.unsaved = explain(err, "Algo falló al escribirlo en la tableta.")
                m.dialog = "unsaved"
                plan(20_000)
            }
        }
    }

    /** «Salir sin guardar»: se pierde lo que cambió desde el último guardado. («Quedarme» solo cierra el aviso.) */
    fun leaveAnyway() {
        m.dialog = null
        val next = waiting ?: return
        waiting = null
        m.onDisk({ store.close() }) { closed(); next() }
    }

    /** Ya no hay ningún dibujo abierto. */
    private fun closed() {
        inside = false
        m.main.removeCallbacks(autosave)
        m.doc = null; m.thumbs.clear(); m.docThumb = null
        m.shapes.discard()
        m.studio.forget()
        m.film.forget()
        edits = 0L; unsavedSince = 0L; warned = false; m.saved = true
    }

    fun goHome(then: () -> Unit) = leave { gallery(); then() }

    private fun gallery() { m.screen = Screen.GALLERY; refresh() }

    // ---------- entrar en un dibujo ----------

    /** Sale del de ahora y abre otro con [run]. */
    private fun enter(label: String?, failed: String, run: () -> Store.Entry) {
        // sin OpenGL no se puede abrir nada: la pantalla ya dice por qué
        if (m.rt.failed != null) { m.busy = null; return }
        val from = m.doc?.id?.takeIf { inside }
        if (label != null) m.busy = label
        leave {
            if (label != null) m.busy = label
            opening = true
            m.onDisk(run) { r ->
                opening = false
                m.busy = null
                r.fold(::entered) { err ->
                    if (err !is Stopped) m.say(explain(err, failed))
                    if (from == null) gallery() else back(from)
                }
            }
        }
    }

    private fun entered(e: Store.Entry) {
        inside = true
        m.screen = Screen.CANVAS
        if (m.pref(RESTORING, "").isNotEmpty()) m.setPref(RESTORING, "")
        m.saved = !e.fresh
        if (e.fresh) { edits++; unsavedSince = now(); plan(800) }
        val damaged = e.damaged
        if (damaged.isNotEmpty()) m.tell("Hay partes que no se pudieron leer",
            (if (damaged.size == 1) "La capa «${damaged[0]}» estaba dañada" else "Las capas «${damaged.joinToString("», «")}» estaban dañadas") +
                ": se abrió con lo que se pudo leer. Lo demás del dibujo está completo.")
        if (e.apart != null) m.tell("Quedaron dos dibujos",
            "Este dibujo también había cambiado aquí desde la última vez que lo pasaste. Se abrió el que traes de la versión completa, y " +
                "el que estaba aquí quedó en la galería como «${e.apart}».")
    }

    private fun stored(id: String) = Store.Entry(store.open(id), false)

    /** No se pudo abrir lo otro: de vuelta al dibujo en que se estaba. */
    private fun back(id: String) = m.onDisk({ stored(id) }) { r -> r.fold(::entered) { gallery() } }

    fun create(w: Int, h: Int, dpi: Float, paper: Int, name: String, animated: Boolean) =
        enter(null, "No se pudo crear el dibujo") { store.create(w, h, dpi, paper, name, animated); Store.Entry(emptyList(), true) }

    fun open(id: String) = enter("Abriendo…", "No se pudo abrir el dibujo") { stored(id) }

    fun import(label: String, run: () -> List<String>) = enter(label, "No se pudo abrir ese archivo") { Store.Entry(run(), true) }

    /** Sigue aquí el dibujo que llega de la versión completa ([f], que se borra). */
    fun arrive(f: File) = enter("Abriendo tu dibujo…", "No se pudo abrir aquí tu dibujo. Sigue guardado en la versión completa.") {
        try { store.arrive(f) } finally { f.delete(); f.parentFile?.delete() }
    }

    /** Android cerró la app en segundo plano: al volver, sigue el dibujo que estaba abierto. */
    fun restore(id: String) {
        // si la vez pasada la app se cerró al intentarlo, no se insiste: se empieza en la galería
        val again = m.pref(RESTORING, "") == id
        m.setPref(RESTORING, if (again) "" else id)
        if (!again) open(id)
    }

    /** Android reinició la GPU y lo que tenía se perdió: se vuelve a abrir el dibujo como quedó la última vez que se guardó. */
    fun reopen() {
        if (!inside || leaving) return
        val id = m.doc?.id
        val lost = "La tableta reinició la GPU y no se pudo recuperar el dibujo"
        closed()
        if (id == null) { gallery(); m.say(lost); return }
        m.busy = "Recuperando el dibujo…"
        m.onDisk({ stored(id) }) { r ->
            m.busy = null
            r.fold({ entered(it); m.say("La tableta reinició la GPU. Se recuperó lo último guardado.") }) { gallery(); m.say(lost) }
        }
    }

    // ---------- la galería ----------

    private fun key(d: DrawingMeta) = "${d.id}:${d.updated}"

    fun refresh() = m.onDisk({ store.list() }) { r ->
        val l = r.getOrElse { m.say(explain(it, "No se pudo leer la galería")); return@onDisk }
        m.gallery.clear(); m.gallery.addAll(l)
        m.galleryRead = true
        val now = l.mapTo(HashSet()) { key(it) }
        for (k in m.galleryThumbs.keys.toList()) if (k !in now) m.galleryThumbs.remove(k)
    }

    /** Miniatura de un dibujo (se lee del disco una vez). */
    fun loadThumb(d: DrawingMeta) {
        val f = d.thumb ?: return
        if (key(d) in m.galleryThumbs) return
        m.onDisk({ BitmapFactory.decodeFile(f.path)?.asImageBitmap() }) { r -> r.getOrNull()?.let { m.galleryThumbs[key(d)] = it } }
    }

    /** Hace [f] con cada dibujo; si alguno falla, sigue con los demás y avisa. */
    private fun each(ids: List<String>, failed: String, f: (String) -> Unit) {
        m.onDisk(failed) { ids.mapNotNull { runCatching { f(it) }.exceptionOrNull() }.firstOrNull()?.let { throw it } }
        refresh()
    }

    fun duplicate(ids: List<String>) = each(ids, "No se pudo duplicar") { store.duplicate(it) }
    fun delete(ids: List<String>) = each(ids, "No se pudo borrar todo") { store.delete(it) }
    fun rename(id: String, name: String) = each(listOf(id), "No se pudo cambiar el nombre") { store.rename(it, name) }

    // ---------- la app ----------

    fun onStop() {
        m.brushFile.flush()
        if (!open) return
        m.shapes.commit()
        save { refresh() }
    }

    fun close(): Future<*> {
        m.main.removeCallbacks(autosave)
        m.brushFile.flush()
        return store.io.submit { m.rt.shutdown() }
    }

    private companion object {
        const val SAVING = "Guardando…"
        /** (Preferencia) El dibujo que se está volviendo a abrir solo. */
        const val RESTORING = "volver"
        /** Aunque se dibuje sin parar, no pasa más de esto sin guardar. */
        const val MAX_WAIT = 60_000L
    }
}
