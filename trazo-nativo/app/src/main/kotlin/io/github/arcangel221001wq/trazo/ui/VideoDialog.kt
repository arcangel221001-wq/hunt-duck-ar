package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Clip
import io.github.arcangel221001wq.trazo.engine.*
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Antes de insertar un video: qué parte se usa, a cuántos cuadros por segundo y cómo queda en el lienzo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDialog(m: AppModel) {
    val c = m.film.clip
    if (c == null) { SideEffect { m.dialog = null }; return }
    val cancel = { m.film.choose(false) }
    Dlg("Insertar un video", cancel, width = 640.dp, outside = false, actions = {
        Btn("Cancelar", onClick = cancel); Btn("Insertar", icon = "video", pri = true) { m.film.choose(true) }
    }) {
        Look(c)
        Para("Arrastra las puntas para elegir qué parte se usa.", size = 13.5.sp)
        Trim(c)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Time("Desde", "el comienzo", c.from, c.ms) { c.start(it) }
            Time("Hasta", "el final", c.to, c.ms) { c.end(it) }
        }
        if (c.anim == null) {
            Title("Cuadros por segundo")
            Seg(SPEEDS.map { "$it" to "$it" }, "${c.fps}") { c.speed(it.toInt()) }
        }
        if (!c.fits) {
            Title("En el lienzo")
            Seg(listOf("whole" to "Que entre entero", "fill" to "Que llene el lienzo"), if (c.fill) "fill" else "whole") { c.fill = it == "fill" }
        }
        Para(summary(c), size = 13.5.sp)
    }
}

/** Qué va a pasar al insertarlo. */
private fun summary(c: Clip): String {
    val n = c.frames
    val many = if (n == 1) "1 cuadro" else "$n cuadros"
    val a = c.anim
    val what = when {
        a != null -> "Son $many (${seconds(n, c.fps)}), a la velocidad de esta animación: ${c.fps} por segundo. " +
            (if (a.at == 0) "Empieza en el primer cuadro." else "Empieza en el cuadro ${a.at + 1}, el que estás viendo.")
        c.into -> "Son $many (${seconds(n, c.fps)}). El video va en su propia capa, y se dibuja en otra, encima de él."
        else -> c.size.let { (w, h) -> "Son $many (${seconds(n, c.fps)}), en un dibujo nuevo de $w\u00a0×\u00a0$h\u00a0px." }
    }
    val size = "Ocupa unos ${max(1, (c.bytes / 1_000_000f).roundToInt())} MB."
    return "$what $size" + (if (c.cut) " Una animación tiene hasta ${Anim.MAX_FRAMES} cuadros: por eso no entra más." else "") + " El sonido del video no se agrega."
}

/** El lienzo con el video como va a quedar, en el momento que se está eligiendo. */
@Composable
private fun Look(c: Clip) = BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    val (w, h) = c.size
    val r = (w.toFloat() / h).coerceIn(.3f, 4f)
    Box(Modifier.height(min(LOOK_H, maxWidth.value / r).dp).aspectRatio(r, matchHeightConstraintsFirst = true).clip(Th.r8)
        .background(rgbColor(c.paper)).border(1.dp, Th.ln, Th.r8)
        .semantics { contentDescription = "Cómo se ve el video en ${clock(c.from)}" }, contentAlignment = Alignment.Center) {
        val shot = c.shown
        if (shot != null) Image(shot, null, Modifier.fillMaxSize(), contentScale = if (c.fill || c.fits) ContentScale.Crop else ContentScale.Fit)
        else if (c.blind) Icon("video", size = 40.dp, color = NOTE) else Spinner()
    }
}
private const val LOOK_H = 250f

/**
 * El video de principio a fin. Lo que se usa queda a la vista, entre dos puntas que se arrastran; del medio se lleva la parte entera. Las
 * puntas van por fuera: aunque la parte sea muy corta, se las puede agarrar.
 */
@Composable
private fun Trim(c: Clip) {
    fun x(t: Long, w: Float, pad: Float) = pad + (w - 2 * pad) * t / c.ms
    BoxWithConstraints(Modifier.fillMaxWidth().height(60.dp).testTag("trim").pointerInput(c) {
        awaitEachGesture {
            val d = awaitFirstDown()
            val pad = PAD.toPx(); val w = size.width.toFloat()
            val a = x(c.from, w, pad); val b = x(c.to, w, pad)
            val x0 = d.position.x; val from = c.from; val to = c.to
            val in0 = min(20.dp.toPx(), (b - a) / 3)
            val pull: (Long) -> Unit = when {
                x0 < a + in0 -> { t -> c.start(from + t) }
                x0 > b - in0 -> { t -> c.end(to + t) }
                else -> { t -> c.slide(from + t) }
            }
            if (!sideways(d, FloatArray(2)) {}) return@awaitEachGesture
            while (true) {
                val p = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                if (!p.pressed) break
                if (p.positionChange() != Offset.Zero) { p.consume(); pull(((p.position.x - x0) * c.ms / max(1f, w - 2 * pad)).roundToLong()) }
            }
        }
    }) {
        val w = with(LocalDensity.current) { maxWidth.toPx() }
        Row(Modifier.fillMaxSize().padding(horizontal = PAD, vertical = 3.dp).background(Th.st)) {
            for (i in 0 until Clip.STRIP) Box(Modifier.weight(1f).fillMaxHeight()) { c.strip[i]?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        }
        Canvas(Modifier.fillMaxSize()) {
            val pad = PAD.toPx(); val a = x(c.from, size.width, pad); val b = x(c.to, size.width, pad)
            val edge = 3.dp.toPx(); val round = CornerRadius(5.dp.toPx())
            val dim = Color.Black.copy(alpha = .62f)
            drawRect(dim, Offset(pad, edge), Size(a - pad, size.height - 2 * edge))
            drawRect(dim, Offset(b, edge), Size(size.width - pad - b, size.height - 2 * edge))
            drawRect(Th.ac, Offset(a - 1, 0f), Size(b - a + 2, edge)); drawRect(Th.ac, Offset(a - 1, size.height - edge), Size(b - a + 2, edge))
            val g = GRIP.toPx()
            for (left in listOf(a - g, b)) {
                drawRoundRect(Th.ac, Offset(left, 0f), Size(g, size.height), round)
                // el lado de adentro es recto: marca el lugar justo
                drawRect(Th.ac, Offset(if (left < a) a - g / 2 else b, 0f), Size(g / 2, size.height))
                drawRoundRect(Th.onAc, Offset(left + g / 2 - 1.25f.dp.toPx(), size.height / 2 - 9.dp.toPx()), Size(2.5.dp.toPx(), 18.dp.toPx()), round)
            }
        }
        // para el lector de pantalla, cada punta es un deslizador
        val end = 44.dp - PAD
        Box(Modifier.offset { IntOffset((x(c.from, w, PAD.toPx()) - PAD.toPx()).roundToInt(), 0) }.size(44.dp, 60.dp)
            .slider("Dónde empieza", clock(c.from), c.from / c.ms.toFloat(), true) { c.start((it * c.ms).roundToLong()) })
        Box(Modifier.offset { IntOffset((x(c.to, w, PAD.toPx()) - end.toPx()).roundToInt(), 0) }.size(44.dp, 60.dp)
            .slider("Dónde termina", clock(c.to), c.to / c.ms.toFloat(), true) { c.end((it * c.ms).roundToLong()) })
    }
}
/** Lo que queda libre a cada lado de la tira, para las puntas, y lo que miden. */
private val PAD = 24.dp
private val GRIP = 18.dp

/** Un momento del video: [what], qué marca. Se ajusta de a una décima; mientras se mantiene apretado sigue solo, cada vez más rápido. */
@Composable
private fun Time(label: String, what: String, t: Long, ms: Long, set: (Long) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Txt(label, size = 13.5.sp, color = Th.mu)
    Step("minus", "Mover $what hacia atrás", t > 0) { set(t - it) }
    Txt(clock(t), Modifier.widthIn(min = 58.dp), weight = FontWeight.SemiBold, align = TextAlign.Center)
    Step("plus", "Mover $what hacia adelante", t < ms) { set(t + it) }
}

@Composable
private fun Step(icon: String, name: String, enabled: Boolean, move: (Long) -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val go by rememberUpdatedState(move)
    /** Cuántas veces se movió solo desde que se apretó. */
    val runs = remember { intArrayOf(0) }
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        runs[0] = 0
        delay(450)
        while (true) { go(if (runs[0]++ < 12) 100 else 1000); delay(90) }
    }
    Box(Modifier.size(44.dp).alpha(if (enabled) 1f else .38f).clip(Th.r10).hint(name, hold = false).tap(touch, enabled) { if (runs[0] == 0) go(100) else runs[0] = 0 },
        contentAlignment = Alignment.Center) { Icon(icon, size = 22.dp) }
}

/** Un momento de un video: 1:05.3 */
private fun clock(t: Long): String { val d = (t + 50) / 100; return "%d:%04.1f".format(d / 600, d % 600 / 10f) }
