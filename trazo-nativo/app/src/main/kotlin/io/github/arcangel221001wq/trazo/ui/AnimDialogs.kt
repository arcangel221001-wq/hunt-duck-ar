package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.FilmKind
import io.github.arcangel221001wq.trazo.FilmWay
import io.github.arcangel221001wq.trazo.engine.*
import kotlin.math.roundToInt

/** Una opción de una lista, con su explicación: la elegida, con el borde naranja. */
@Composable
internal fun Choice(icon: String, title: String, text: String, on: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(Th.r10).background(if (on) Th.ac.copy(alpha = .16f) else Th.pn).border(1.5.dp, if (on) Th.ac else Th.ln, Th.r10)
        .pick(on, onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, size = 22.dp, color = if (on) Th.ink else Th.mu)
        Column(Modifier.weight(1f)) {
            Txt(title, weight = FontWeight.SemiBold, lines = 2)
            Para(text, size = 13.sp, color = if (on) Th.ink else Th.mu)
        }
    }

/** Animar un dibujo que ya tiene algo: qué se mueve y qué queda de fondo. */
@Composable
fun AnimateDialog(m: AppModel, close: () -> Unit) {
    val d = m.doc
    if (d == null || d.anim != null) { SideEffect(close); return }
    var how by remember { mutableStateOf(AnimStart.ACTIVE) }
    Dlg("Animar este dibujo", close, width = 520.dp, actions = { Btn("Cancelar", onClick = close); Btn("Animar", icon = "film", pri = true) { close(); m.film.begin(how) } }) {
        Para("Una animación es una tira de cuadros que se ven uno detrás del otro. Elige qué va a cambiar de un cuadro a otro.", size = 13.5.sp)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val name = d.layers.getOrNull(d.cur)?.name.orEmpty()
            Choice("pencil", if (d.layers.size == 1) "Lo que dibujé" else "La capa «$name»",
                if (d.layers.size == 1) "Lo que hay ahora es el primer cuadro." else "Lo que tiene ahora es el primer cuadro. Las otras capas se ven en todos.",
                how == AnimStart.ACTIVE) { how = AnimStart.ACTIVE }
            Choice("image", "Una capa nueva, encima de todo", "Lo que ya dibujaste queda de fondo en todos los cuadros.", how == AnimStart.OVER) { how = AnimStart.OVER }
            if (d.layers.size > 1) Choice("layers", "Cada capa es un cuadro", "En orden, desde la de más abajo. Las capas bloqueadas quedan de fondo.", how == AnimStart.LAYERS) { how = AnimStart.LAYERS }
        }
        Para("Se puede deshacer.", size = 13.sp)
    }
}

/** Las velocidades que se ofrecen (con el deslizador se elige cualquier otra). */
internal val SPEEDS = listOf(6, 8, 12, 15, 24, 30)

/** Cómo se reproduce la animación y cómo se ve el papel cebolla. */
@Composable
fun AnimDialog(m: AppModel, close: () -> Unit) {
    val a = m.film.anim
    if (a == null) { SideEffect(close); return }
    // mientras se arrastra: entra al dibujo al soltar, y es un solo paso
    var fps by remember(a.fps) { mutableIntStateOf(a.fps) }
    val o = m.film.onion
    Dlg("Ajustes de la animación", close, width = 560.dp, actions = {
        EndButtons({ Btn("Quitar la animación…", icon = "trash") { m.film.askEnd(back = true) } }) { Btn("Listo", pri = true, onClick = close) }
    }) {
        Title("Velocidad")
        Seg(SPEEDS.map { "$it" to "$it" }, "$fps") { v -> m.film.speed(v.toInt(), a.loop) }
        LabeledSlider("Cuadros por segundo", (fps - 1) / (Anim.MAX_FPS - 1f), "$fps", width = 260.dp) { v, end ->
            fps = 1 + (v * (Anim.MAX_FPS - 1)).roundToInt()
            if (end) m.film.speed(fps, a.loop)
        }
        val n = a.frames.size
        Para((if (n == 1) "1 cuadro" else "$n cuadros") + ": dura ${seconds(a.ticks, fps)}." + if (fps < 10) " Con pocos cuadros por segundo, el movimiento va a saltos." else "", size = 13.sp)
        Title("Al llegar al final")
        Seg(Loop.entries.map { it.key to it.label }, a.loop.key) { m.film.speed(a.fps, Loop.of(it)) }
        Title("Papel cebolla")
        Toggle("Ver los cuadros de al lado, debajo del que dibujas", o.on) { on -> m.film.setOnion(o.copy(on = on)) }
        if (o.on) {
            fun count(n: Int) = if (n == 0) "ninguno" else "$n"
            val col = 60.dp * LocalDensity.current.fontScale
            LabeledSlider("Antes", o.before / Onion.MAX.toFloat(), count(o.before), width = 240.dp, label0 = col) { v, _ -> m.film.setOnion(m.film.onion.copy(before = (v * Onion.MAX).roundToInt())) }
            LabeledSlider("Después", o.after / Onion.MAX.toFloat(), count(o.after), width = 240.dp, label0 = col) { v, _ -> m.film.setOnion(m.film.onion.copy(after = (v * Onion.MAX).roundToInt())) }
            LabeledSlider("Opacidad", (o.opacity - .05f) / .95f, "${(o.opacity * 100).roundToInt()} %", width = 240.dp, label0 = col) { v, _ -> m.film.setOnion(m.film.onion.copy(opacity = .05f + v * .95f)) }
            Toggle("Con color: en naranja los de antes y en azul los de después", o.tint) { on -> m.film.setOnion(o.copy(tint = on)) }
        }
        Para("El papel cebolla es una guía: no se ve al reproducir ni al exportar.", size = 13.sp)
    }
}

/** Quitar la animación, cuando se dejan de ver otros cuadros. */
@Composable
fun AnimEndDialog(m: AppModel, close: () -> Unit) {
    val a = m.film.anim
    if (a == null) { SideEffect(close); return }
    val back = { if (m.film.endBack) m.dialog = "anim" else close() }
    Dlg("¿Quitar la animación?", back, actions = { Btn("Cancelar", onClick = back); Btn("Quitar", icon = "trash", danger = true) { close(); m.film.end() } }) {
        Para("Queda solo el cuadro ${m.film.at + 1}, el que estás viendo, y se quitan " + (if (a.frames.size == 2) "el otro" else "los otros ${a.frames.size - 1}") +
            ". Puedes deshacerlo mientras el dibujo siga abierto.")
    }
}

/** Guardar la animación en un archivo, o compartirla. */
@Composable
fun AnimExportDialog(m: AppModel, act: Actions, close: () -> Unit) {
    val d = m.doc; val a = m.film.anim
    if (d == null || a == null) { SideEffect(close); return }
    var kind by remember { mutableStateOf(FilmKind.VIDEO) }
    val sizes = remember(kind, d.w, d.h) { kind.sizes(d.w, d.h) }
    var size by remember(sizes) { mutableStateOf(kind.usual(sizes)) }
    var video by remember { mutableStateOf(true) }
    var turns by remember { mutableIntStateOf(1) }
    val again = kind == FilmKind.VIDEO && a.loop != Loop.ONCE
    val go = { share: Boolean -> close(); act.exportFilm(FilmWay(kind, size.first, size.second, video, if (again) turns else 1), share) }
    Dlg("Exportar la animación", close, width = 560.dp, actions = {
        Btn("Cancelar", onClick = close); Btn("Compartir", icon = "share") { go(true) }; Btn("Guardar", icon = "down", pri = true) { go(false) }
    }) {
        Seg(FilmKind.entries.map { it.name to it.label }, kind.name) { kind = FilmKind.valueOf(it) }
        Para(when (kind) {
            FilmKind.VIDEO -> "Se ve en cualquier aparato y se puede subir a las redes. No lleva sonido." + if (d.paperOn) "" else " Un video no puede ser transparente: el fondo queda blanco."
            FilmKind.GIF -> "Se mueve solo en los chats y en las páginas. Tiene hasta 256 colores por cuadro y, si es largo o lleva un video, pesa mucho."
            FilmKind.FRAMES -> "Una imagen por tiempo, numeradas, en un .zip: para seguir en un programa de edición." + if (d.paperOn) "" else " El fondo queda transparente."
        }, size = 13.5.sp)
        val name = { (w, h): Pair<Int, Int> -> "$w\u00a0×\u00a0$h" }
        if (sizes.size > 1) { Title("Tamaño"); Seg(sizes.map { name(it) to name(it) }, name(size)) { k -> size = sizes.first { name(it) == k } } }
        if (d.layers.any { it.video && it.visible }) Toggle("Que se vea el video de abajo", video) { video = it }
        val ticks = remember(a.frames, a.loop) { a.turn().size }
        if (again) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt("Veces que se repite", Modifier.weight(1f, fill = false), size = 14.sp, lines = 2)
            IconBtn("minus", "Una vez menos", size = 44.dp, enabled = turns > 1) { turns-- }
            Txt("$turns", Modifier.widthIn(min = 28.dp), weight = FontWeight.SemiBold, align = TextAlign.Center)
            IconBtn("plus", "Una vez más", size = 44.dp, enabled = turns < 20) { turns++ }
        }
        val px = name(size) + "\u00a0px"
        val long = seconds(ticks * if (again) turns else 1, a.fps)
        Para(when {
            kind == FilmKind.FRAMES -> (if (ticks == 1) "Es 1 imagen" else "Son $ticks imágenes") + " de $px: ${a.fps} por segundo."
            kind == FilmKind.GIF && a.loop != Loop.ONCE -> "Mide $px y dura $long. Vuelve a empezar solo."
            else -> "Mide $px y dura $long."
        }, size = 13.5.sp)
    }
}
