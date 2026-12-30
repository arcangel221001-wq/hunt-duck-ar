package io.github.arcangel221001wq.trazo.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Store
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.mergeDown
import io.github.arcangel221001wq.trazo.openEditor
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------- color ----------

fun hsvOf(rgb: Int): FloatArray { val h = FloatArray(3); android.graphics.Color.colorToHSV(rgb or 0xFF000000.toInt(), h); return h }
fun rgbOf(h: Float, s: Float, v: Float): Int = android.graphics.Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))) and 0xFFFFFF

/** Los paneles que salen de la barra de arriba. Tocar afuera los cierra. */
@Composable
fun Popovers(m: AppModel, act: Actions) {
    val s = m.studio
    val p = s.pop ?: return
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { s.pop = null } })
    val right = p in setOf("brushes", "layers", "colors")
    if (p == "clip") { ClipMenu(m); return }
    // Pinceles, Color y Capas: arrastrar el título los despega y quedan fijos donde se sueltan
    val tear = p in s.pinnable
    var off by remember(p) { mutableStateOf(Offset.Zero) }
    val area = remember { arrayOfNulls<LayoutCoordinates>(2) }
    // con el teclado abierto se achica, para que no lo tape
    Box(Modifier.fillMaxSize().onGloballyPositioned { area[0] = it }.imePadding().padding(top = 54.dp, start = 8.dp, end = 8.dp, bottom = 8.dp),
        contentAlignment = if (right) Alignment.TopEnd else Alignment.TopStart) {
        // dónde está sin lo arrastrado (lo arrastrado se suma al soltar: así no depende de que ya se haya dibujado)
        Box(Modifier.onGloballyPositioned { area[1] = it }.offset { IntOffset(off.x.roundToInt(), off.y.roundToInt()) }
            .shadow(18.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Th.pn).border(1.dp, Th.ln, RoundedCornerShape(16.dp))
            .pointerInput(Unit) { detectTapGestures { } }.testTag("pop-$p")
            .then(if (!tear) Modifier else Modifier.pointerInput(p) {
                val head = PANEL_HEAD.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.position.y > head) return@awaitEachGesture
                    val first = awaitTouchSlopOrCancellation(down.id) { ch, _ -> ch.consume() } ?: return@awaitEachGesture
                    off += first.position - down.position
                    drag(first.id) { ch -> off += ch.positionChange(); ch.consume() }
                    val root = area[0]; val card = area[1]
                    // un arrastre corto no lo despega (vuelve a su lugar)
                    if (off.getDistance() > 32.dp.toPx() && root != null && card != null && root.isAttached && card.isAttached) {
                        val at = (root.localPositionOf(card, Offset.Zero) + off) / density
                        // al soltar se pega a los costados y a los otros paneles fijos
                        val b = moveBox(PanelBox(at.x, at.y, card.size.width / density, card.size.height / density + PANEL_FOOT), 0f, 0f,
                            panelBoxes(m).values, s.areaW, s.roomH, !s.rightHand)
                        s.tearOff(p, b.x, b.y, b.w, b.h)
                    }
                    off = Offset.Zero
                }
            })) {
            when (p) {
                "brushes" -> BrushLibrary(m, act)
                "layers" -> LayersPanel(m)
                "colors" -> ColorsPanel(m)
                "actions" -> ActionsPanel(m, act)
                "adjust" -> AdjustMenu(m)
            }
        }
    }
}

/** Copiar y pegar (tres dedos hacia abajo): una barra abajo, al centro. */
@Composable
private fun ClipMenu(m: AppModel) {
    val s = m.studio
    Box(Modifier.fillMaxSize().padding(bottom = 28.dp + m.film.height.dp), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.shadow(18.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Th.pn).border(1.dp, Th.ln, RoundedCornerShape(16.dp))
            .pointerInput(Unit) { detectTapGestures { } }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Txt("Copiar y pegar", Modifier.padding(bottom = 6.dp), size = 13.sp, color = Th.mu, weight = FontWeight.SemiBold)
            Line(gap = 6.dp, align = Alignment.CenterHorizontally) {
                for ((label, ic, f) in listOfNotNull<Triple<String, String, () -> Unit>>(
                    Triple("Cortar", "cut") { s.cut() }, Triple("Copiar", "copy") { s.copy() }, Triple("Copiar todo", "copyall") { s.copy(merged = true) },
                    Triple("Duplicar", "dup") { s.copyPaste() }, Triple("Cortar y pegar", "cutpaste") { s.cutPaste() }, Triple("Pegar", "paste") { s.paste() },
                    if (m.film.anim != null) Triple("Pegar en la capa", "clip") { s.pasteInto() } else null)) {
                    Column(Modifier.width(88.dp).heightIn(min = 64.dp).clip(RoundedCornerShape(10.dp)).background(Th.bg).tap { s.pop = null; f() }.padding(vertical = 9.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        Icon(ic, size = 22.dp); Txt(label, size = 12.sp, fit = true, align = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Header(title: String, grip: Boolean = false, trailing: @Composable () -> Unit = {}) {
    if (grip) {
        // fijo: de aquí se arrastra el panel (por eso mide siempre lo mismo)
        Row(Modifier.fillMaxWidth().height(PANEL_HEAD.dp).padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon("grip", size = 18.dp, color = Th.mu, stroke = 3.4f)
            Gap(w = 4.dp)
            Txt(title, Modifier.weight(1f).semantics { heading() }, size = 16.sp, weight = FontWeight.Bold, fit = true)
            trailing()
        }
        return
    }
    Row(Modifier.fillMaxWidth().heightIn(min = PANEL_HEAD.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(title, Modifier.weight(1f).semantics { heading() }, size = 17.sp, weight = FontWeight.Bold, fit = true)
        trailing()
    }
}

// ---------- pinceles ----------

/** Muestra del pincel: una curva con su grosor, su dureza, su grano y su punta. */
@Composable
fun BrushPreview(m: AppModel, id: String, modifier: Modifier) {
    val b = m.brush[id] ?: Brushes.def(id).defaults
    val kind = Brushes.def(id).kind
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val base = (b.size.coerceIn(2f, 60f) / 60f * h * .55f).coerceAtLeast(2f)
        val col = if (kind == BrushKind.ERASE) Th.mu else Th.ink
        // los pasos, tan juntos que se vea una línea (y no puntos)
        val n = (w / (base * .12f).coerceAtLeast(1.5f * density)).toInt().coerceIn(70, 420)
        val rnd = java.util.Random(id.hashCode().toLong())
        var px = 0f; var py = 0f
        for (i in 0..n) {
            val u = i / n.toFloat()
            val x = w * (.04f + .92f * u)
            val y = h / 2 + sin(u * Math.PI * 2).toFloat() * h * .22f
            val pr = if (b.pressureSize) (b.minSize + (1 - b.minSize) * sin(u * Math.PI).toFloat()) else 1f
            var r = base * pr / 2
            if (b.roundness < .95f && i > 0) {
                // punta plana: el ancho depende de la dirección respecto del ángulo de la punta
                val dir = atan2(y - py, x - px); val a = Math.toRadians(b.angle.toDouble()).toFloat()
                r *= (b.roundness + (1 - b.roundness) * kotlin.math.abs(sin(dir - a)))
            }
            val op = (b.opacity * (if (b.pressureOpacity) .35f + .65f * sin(u * Math.PI).toFloat() else 1f)).coerceIn(.08f, 1f)
            if (b.hardness < .6f) drawCircle(col.copy(alpha = op * .18f), r * 1.5f, Offset(x, y))
            drawCircle(col.copy(alpha = op * (if (b.hardness < .6f) .5f else .9f) * b.flow.coerceAtLeast(.35f)), r.coerceAtLeast(.8f), Offset(x, y))
            if (b.grain > 0f) repeat((b.grain * 5).toInt()) {
                val gx = x + (rnd.nextFloat() - .5f) * r * 2; val gy = y + (rnd.nextFloat() - .5f) * r * 2
                drawCircle(Th.bg.copy(alpha = .8f), (r * .22f).coerceIn(.6f, 2.5f), Offset(gx, gy))
            }
            px = x; py = y
        }
    }
}

/** Los ajustes de siempre, rápidos, dentro de la biblioteca (el editor de pinceles tiene todos). */
@Composable
internal fun BrushSettingsPanel(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    Column(Modifier.scrolls().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(Brushes.def(id).name, Modifier.weight(1f), size = 15.sp, weight = FontWeight.Bold, lines = 2)
            Btn("Editor de pinceles", icon = "brush") { m.openEditor(id) }
        }
        Gap(h = 4.dp)
        BrushSample(m, id, Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(8.dp)).background(Th.bg))
        fun pct(v: Float) = "${(v * 100).roundToInt()} %"
        Row2("Tamaño", sizeToV(b.size), fmtSize(b.size)) { v -> m.setBrush(id) { it.size = vToSize(v) } }
        Row2("Opacidad", b.opacity, pct(b.opacity)) { v -> m.setBrush(id) { it.opacity = v } }
        Row2("Dureza", b.hardness, pct(b.hardness)) { v -> m.setBrush(id) { it.hardness = v } }
        Row2("Flujo", b.flow, pct(b.flow)) { v -> m.setBrush(id) { it.flow = v } }
        Row2("Espaciado", (b.spacing / .5f).coerceIn(0f, 1f), pct(b.spacing)) { v -> m.setBrush(id) { it.spacing = (v * .5f).coerceAtLeast(.02f) } }
        Row2("Estabilización", b.smoothing / 100f, "${b.smoothing.roundToInt()}") { v -> m.setBrush(id) { it.smoothing = v * 100f } }
        Row2("Grano", b.grain, pct(b.grain)) { v -> m.setBrush(id) { it.grain = v } }
        Row2("Escala del grano", (b.grainScale - .2f) / 3.8f, "×%.1f".format(b.grainScale)) { v -> m.setBrush(id) { it.grainScale = .2f + v * 3.8f } }
        Row2("Redondez", b.roundness, pct(b.roundness)) { v -> m.setBrush(id) { it.roundness = v.coerceAtLeast(.05f) } }
        Row2("Ángulo", b.angle / 180f, "${b.angle.roundToInt()}°") { v -> m.setBrush(id) { it.angle = v * 180f } }
        Row2("Tamaño mínimo", b.minSize, pct(b.minSize)) { v -> m.setBrush(id) { it.minSize = v } }
        Line(Modifier.padding(vertical = 6.dp)) {
            Toggle("Presión → tamaño", b.pressureSize) { v -> m.setBrush(id) { it.pressureSize = v } }
            Toggle("Presión → opacidad", b.pressureOpacity) { v -> m.setBrush(id) { it.pressureOpacity = v } }
        }
        if (!m.brushLib.isMine(id)) Btn("Restablecer pincel", icon = "reset") { m.resetBrush(id) }
        Gap(h = 8.dp)
    }
}

/** Un ajuste: el nombre (en un tercio de la fila, a lo más [label] de ancho), su control y cuánto vale. */
@Composable
private fun Row2(name: String, v: Float, text: String, label: Dp = 128.dp, track: List<Color>? = null, onChange: (Float) -> Unit) {
    Row(Modifier.sliderRow(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Txt(name, Modifier.width(label), size = 13.5.sp, color = Th.mu, fit = true)
        HSlider(v, Modifier.weight(1f), track = track) { x, _ -> onChange(x) }
        Txt(text, Modifier.widthIn(min = 48.dp), size = 13.sp)
    }
}

// ---------- capas ----------

@Composable
fun LayersPanel(m: AppModel, docked: Boolean = false, w: Dp = 330.dp) {
    val d = m.doc ?: return
    // de qué capa se ven las opciones, o la opacidad y el modo (si la capa ya no está, de ninguna)
    var optionsOf by remember { mutableIntStateOf(-1) }
    var blendOf by remember { mutableIntStateOf(-1) }
    fun known(id: Int) = if (d.layers.any { it.id == id }) id else -1
    val options = known(optionsOf); val blendFor = known(blendOf)
    val fold = folded(m, "layers", docked)
    // fijo, o en una ventana angosta, las opciones de la capa van en lugar de la lista (si no, a su lado)
    val inside = docked || m.studio.areaW in 1f..<w.value + 266f
    Row(verticalAlignment = Alignment.Top) {
        if (options >= 0 && !inside) LayerOptions(m, options) { optionsOf = -1 }
        if (blendFor >= 0 && !inside) BlendPanel(m, blendFor)
        Column(Modifier.width(w).then(panelHeight(docked, fold, 600.dp))) {
            Header("Capas", grip = docked) { IconBtn("plus", "Agregar una capa", size = 44.dp) { m.act { it.addLayer() } }; PinBtns(m, "layers") }
            if (fold) return@Column
            if (inside && options >= 0) {
                BackRow { optionsOf = -1 }
                Column(Modifier.weight(1f).scrolls()) { LayerOptions(m, options, fill = true) { optionsOf = -1 } }
                return@Column
            }
            if (inside && blendFor >= 0) {
                BackRow { blendOf = -1 }
                BlendPanel(m, blendFor, Modifier.weight(1f), fill = true)
                return@Column
            }
            // la capa que se está cambiando de lugar, y cuánto se movió
            var dragId by remember { mutableIntStateOf(-1) }
            var dragDy by remember { mutableFloatStateOf(0f) }
            val rowH = 62f * m.dp
            Column(Modifier.weight(1f, fill = docked).scrolls().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (i in d.layers.indices.reversed()) {
                    val l = d.layers[i]
                    LayerRow(m, l, i == d.cur, d.anim != null, if (dragId == l.id) dragDy else 0f,
                        onThumb = { if (i == d.cur) { blendOf = -1; optionsOf = if (options == l.id) -1 else l.id } else m.onLayer(l.id) },
                        onBlend = { optionsOf = -1; blendOf = if (blendFor == l.id) -1 else l.id },
                        onDrag = { dy, end ->
                            if (!end) { dragId = l.id; dragDy = dy } else {
                                val to = (i - (dy / rowH).roundToInt()).coerceIn(0, d.layers.size - 1)
                                dragId = -1; dragDy = 0f
                                if (to != i) m.moveLayer(l.id, to)
                            }
                        })
                }
                // fijo al costado suele ser bajo: el papel va al final de la lista, y deja lugar a las capas
                if (docked) PaperRow(m, d, Modifier.padding(top = 5.dp, bottom = 8.dp))
            }
            if (!docked) PaperRow(m, d, Modifier.padding(8.dp))
        }
    }
}

/** El papel, debajo de todas las capas: tocar la fila abre su color, y la casilla lo muestra o lo esconde. */
@Composable
private fun PaperRow(m: AppModel, d: DocInfo, modifier: Modifier) {
    Row(modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(10.dp)).background(Th.bg).tap { m.dialog = "paper" }
        .padding(start = 9.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(44.dp, 32.dp).colorBox(d.paper, RoundedCornerShape(6.dp)))
        Txt("Color del papel", Modifier.weight(1f))
        CheckBox(d.paperOn, "Mostrar el papel") { on -> m.act { it.setPaper(d.paper, on) } }
    }
}

/** De qué capa son las opciones que se ven (no siempre es la activa). */
@Composable
private fun LayerTitle(name: String, modifier: Modifier) = Txt(name, modifier.semantics { heading() }, size = 14.5.sp, weight = FontWeight.Bold)

/** El alto de un panel: fijo, el que le dan (plegado, solo el título); abierto desde la barra, hasta [max]. */
internal fun panelHeight(docked: Boolean, fold: Boolean, max: Dp): Modifier =
    if (!docked) Modifier.heightIn(max = max) else if (fold) Modifier else Modifier.fillMaxHeight()

@Composable
private fun BackRow(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp).tap(onClick = onClick).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon("back", size = 18.dp, color = Th.mu); Txt("Volver a las capas", size = 13.5.sp, color = Th.mu)
    }
}

/** Una capa: miniatura, nombre, letra del modo de fusión y la casilla para verla. Deslizar a la izquierda muestra más. [film]: es una animación. */
@Composable
private fun LayerRow(m: AppModel, l: LayerInfo, cur: Boolean, film: Boolean, dragDy: Float, onThumb: () -> Unit, onBlend: () -> Unit, onDrag: (Float, Boolean) -> Unit) {
    var swipe by remember(l.id) { mutableFloatStateOf(0f) }
    val open = swipe < -40f * m.dp
    val ox by animateFloatAsState(if (open) -3 * (SWIPE_W + 2f) else 0f, label = "swipe")
    var dy by remember { mutableFloatStateOf(0f) }
    // los gestos siguen andando mientras exista la fila: tienen que usar lo de ahora, no lo de cuando apareció
    val isCur by rememberUpdatedState(cur)
    val drag by rememberUpdatedState(onDrag)
    Box(Modifier.fillMaxWidth().height(59.dp).zIndex(if (dragDy != 0f) 2f else 0f).offset { IntOffset(0, dragDy.roundToInt()) }) {
        // acciones detrás de la fila
        Row(Modifier.align(Alignment.CenterEnd).height(59.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            SwipeBtn(if (l.locked) "Desbloquear" else "Bloquear", open) { swipe = 0f; m.act { it.setProps(l.id) { x -> x.locked = !x.locked } } }
            SwipeBtn("Duplicar", open) { swipe = 0f; m.onLayer(l.id) { it.duplicateLayer() } }
            SwipeBtn("Eliminar", open, danger = true) { swipe = 0f; m.onLayer(l.id) { it.deleteLayer() } }
        }
        Row(Modifier.fillMaxSize().offset(x = ox.dp).shadow(if (dragDy != 0f) 10.dp else 0.dp, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp)).background(if (cur) Th.ac else Th.bg)
            .pointerInput(l.id) {
                fun settle() { if (swipe > -40f * m.dp) swipe = 0f }
                detectHorizontalDragGestures(onDragEnd = ::settle, onDragCancel = ::settle) { _, dx -> swipe = (swipe + dx).coerceIn(-150f * m.dp, 0f) }
            }
            .pointerInput(l.id) {
                detectDragGesturesAfterLongPress(onDragStart = { dy = 0f; drag(0f, false) }, onDragEnd = { drag(dy, true) }, onDragCancel = { drag(0f, true) }) { c, a ->
                    c.consume(); dy += a.y; drag(dy, false)
                }
            }
            .pick(cur) { if (swipe < 0f) swipe = 0f else if (!isCur) m.onLayer(l.id) }
            .padding(start = 6.dp, end = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val fg = if (cur) Th.onAc else Th.ink
            // la capa que recorta va corrida, con una flecha hacia la capa de abajo (la que la contiene)
            if (l.clip) { Icon("dn", size = 15.dp, color = if (cur) Th.onAc else Th.mu); Gap(w = 6.dp) }
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, if (cur) Th.onAc.copy(alpha = .6f) else Th.ln, RoundedCornerShape(6.dp))
                .hint(if (cur) "Opciones de la capa" else "Elegir «${l.name}»", hold = false).tap(onClick = onThumb)) {
                Checker(Modifier.fillMaxSize(), 4.dp)
                m.thumbs[l.id]?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            Column(Modifier.weight(1f).padding(start = 9.dp, end = 4.dp)) {
                Txt(l.name, color = fg, weight = FontWeight.SemiBold)
                val tags = listOfNotNull(if (l.video) "video" else if (film && !l.animated) "igual en todos" else null, if (l.locked) "bloqueada" else null, if (l.lockAlpha) "alfa" else null,
                    if (l.clip) "recorte" else null, if (l.reference) "referencia" else null, if (l.opacity < .995f) "${(l.opacity * 100).roundToInt()} %" else null)
                if (tags.isNotEmpty()) Txt(tags.joinToString(" · "), size = 12.sp, color = if (cur) Th.onAc else Th.mu)
            }
            if (l.locked) Icon("lock", size = 16.dp, color = fg)
            Box(Modifier.size(44.dp).clip(Th.r10).hint("Opacidad y modo: ${l.blend.label}", hold = false).tap(onClick = onBlend), contentAlignment = Alignment.Center) {
                Txt(blendLetter(l.blend), color = fg, weight = FontWeight.Bold, size = 15.sp)
            }
            CheckBox(l.visible, "Mostrar la capa", inverted = cur, hold = false) { on -> m.act { it.setProps(l.id) { x -> x.visible = on } } }
        }
    }
}

/** El ancho de cada acción detrás de una capa. */
private const val SWIPE_W = 68f

/** Una acción detrás de la capa; mientras está tapada, no existe para el teclado ni para el lector de pantalla. */
@Composable
private fun SwipeBtn(label: String, open: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.width(SWIPE_W.dp).height(59.dp).clip(RoundedCornerShape(10.dp)).background(if (danger) Th.dan else Th.hi)
        .then(if (open) Modifier.tap(onClick = onClick) else Modifier.clearAndSetSemantics {}), contentAlignment = Alignment.Center) {
        Txt(label, Modifier.padding(horizontal = 4.dp), size = 12.sp, color = if (danger) Color.White else Th.ink, weight = FontWeight.SemiBold, fit = true)
    }
}

fun blendLetter(b: Blend) = when (b) {
    Blend.NORMAL -> "N"; Blend.MULTIPLY -> "M"; Blend.SCREEN -> "T"; Blend.OVERLAY -> "S"; Blend.DARKEN -> "O"; Blend.LIGHTEN -> "A"
    Blend.DODGE -> "Sc"; Blend.BURN -> "Bc"; Blend.SOFT -> "Ls"; Blend.HARD -> "Lf"; Blend.DIFFERENCE -> "D"; Blend.EXCLUSION -> "E"
    Blend.HUE -> "Tn"; Blend.SATURATION -> "Sa"; Blend.COLOR -> "C"; Blend.LUMINOSITY -> "L"
}

/** Opciones de la capa [id] (se abren tocando la miniatura de la capa activa). */
@Composable
private fun LayerOptions(m: AppModel, id: Int, fill: Boolean = false, close: () -> Unit) {
    val l = m.doc?.layers?.firstOrNull { it.id == id } ?: return
    Column(Modifier.padding(8.dp).then(if (fill) Modifier.fillMaxWidth() else Modifier.width(236.dp).heightIn(max = 584.dp)).clip(RoundedCornerShape(12.dp))
        .background(Th.bg).border(1.dp, Th.ln, RoundedCornerShape(12.dp)).then(if (fill) Modifier else Modifier.scrolls()).padding(vertical = 4.dp)) {
        LayerTitle(l.name, Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp))
        @Composable fun row(mod: Modifier, content: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .then(mod).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        @Composable fun item(label: String, danger: Boolean = false, f: () -> Unit) = row(Modifier.tap { f() }) { Txt(label, Modifier.weight(1f), color = if (danger) Th.danTx else Th.ink) }
        // lo que se prende y se apaga lleva su interruptor
        @Composable fun switch(label: String, on: Boolean, f: () -> Unit) = row(Modifier.flip(on) { f() }) { Txt(label, Modifier.weight(1f), lines = 2); Switch(on, 32.dp) }
        @Composable fun line() = Box(Modifier.padding(horizontal = 14.dp, vertical = 3.dp).fillMaxWidth().height(1.dp).background(Th.ln))
        item("Cambiar nombre") { close(); m.renameLayerId = id; m.dialog = "renameLayer" }
        item("Duplicar") { close(); m.onLayer(id) { it.duplicateLayer() } }
        item("Combinar hacia abajo") { close(); m.mergeDown(id) }
        line()
        item("Seleccionar") { close(); m.studio.pop = null; m.act { it.selectFromLayer(id) }; m.selectTool("select") }
        item("Copiar") { close(); m.onLayer(id) { it.copySelection(false) } }
        item("Rellenar capa") { close(); val c = m.color; m.onLayer(id) { it.fillLayer(c) } }
        item("Invertir colores") { close(); m.onLayer(id) { it.adjustNow(AdjKind.INVERT) } }
        line()
        // un fondo que no cambia, o algo distinto en cada cuadro
        if (m.film.anim != null && !l.video) switch("Igual en todos los cuadros", !l.animated) { m.film.still(id, l.animated) }
        switch("Bloquear", l.locked) { m.act { it.setProps(id) { x -> x.locked = !x.locked } } }
        switch("Bloqueo alfa", l.lockAlpha) { m.act { it.setProps(id) { x -> x.lockAlpha = !x.lockAlpha } } }
        switch("Máscara de recorte", l.clip) { m.act { it.setProps(id) { x -> x.clip = !x.clip } } }
        switch("Referencia", l.reference) { m.act { e -> e.refLayerId = if (e.refLayerId == id) -1 else id; e.publish() } }
        line()
        item("Borrar contenido", danger = true) { close(); m.onLayer(id) { it.clearLayer() } }
        item("Eliminar", danger = true) { close(); m.onLayer(id) { it.deleteLayer() } }
    }
}

/** Opacidad y modo de fusión de una capa. */
@Composable
private fun BlendPanel(m: AppModel, id: Int, modifier: Modifier = Modifier, fill: Boolean = false) {
    val l = m.doc?.layers?.firstOrNull { it.id == id } ?: return
    Column(modifier.padding(8.dp).then(if (fill) Modifier.fillMaxWidth() else Modifier.width(250.dp).heightIn(max = 520.dp)).clip(RoundedCornerShape(12.dp)).background(Th.bg).border(1.dp, Th.ln, RoundedCornerShape(12.dp))
        .padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LayerTitle(l.name, Modifier.padding(bottom = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("Opacidad", Modifier.weight(1f), color = Th.mu, size = 13.sp); Txt("${(l.opacity * 100).roundToInt()} %", size = 13.sp)
        }
        HSlider(l.opacity, Modifier.fillMaxWidth(), name = "Opacidad de la capa", say = "${(l.opacity * 100).roundToInt()} %") { v, end ->
            m.act { it.setProps(id, end) { x -> x.opacity = v } }
        }
        Column(Modifier.scrolls().selectableGroup()) {
            for (b in Blend.entries) {
                val on = b == l.blend
                Row(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp)).background(if (on) Th.hi else Color.Transparent)
                    .pick(on) { m.act { it.setProps(id) { x -> x.blend = b } } }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt(blendLetter(b), Modifier.width(30.dp).clearAndSetSemantics {}, color = if (on) Th.acTx else Th.mu, weight = FontWeight.Bold)
                    Txt(b.label, color = if (on) Th.acTx else Th.ink)
                }
            }
        }
    }
}

// ---------- colores ----------

@Composable
fun ColorsPanel(m: AppModel, docked: Boolean = false, w: Dp = 350.dp, h: Dp = 620.dp) {
    // fijo, el disco crece o se achica con el panel (siempre entero)
    val disc = if (docked) minOf(w - 32.dp, h - 136.dp).coerceIn(120.dp, 420.dp) else 260.dp
    var tab by remember { mutableStateOf(m.pref("colTab", "disc")) }
    val fold = folded(m, "colors", docked)
    Column(Modifier.width(w).then(panelHeight(docked, fold, 620.dp))) {
        Header("Colores", grip = docked) {
            // el principal y el secundario: tocarlos los cambia de lugar
            Row(Modifier.height(44.dp).clip(Th.r10).hint("Cambiar el color por el secundario").tap { m.swapColors() }.padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val shape = RoundedCornerShape(6.dp)
                Box(Modifier.size(44.dp, 28.dp).colorBox(m.color, shape))
                Icon("swap", size = 16.dp, color = Th.mu)
                Box(Modifier.size(28.dp).colorBox(m.bgColor, shape))
            }
            PinBtns(m, "colors")
        }
        if (fold) return@Column
        Column(Modifier.weight(1f, fill = docked).scrolls().padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (tab) {
                "disc" -> DiscPicker(m, disc)
                "classic" -> ClassicPicker(m)
                "harmony" -> HarmonyPicker(m)
                "value" -> ValuePicker(m)
                else -> PalettesPicker(m, ((w.value - 24f) / 32f).toInt().coerceIn(6, 16))
            }
            if (m.recent.isNotEmpty()) Column {
                Txt("Historial", size = 12.5.sp, color = Th.mu)
                Swatches(m.recent.take(10), 10, round = true) { m.setColor(it) }
            }
        }
        Row(Modifier.fillMaxWidth().background(Th.bg).padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly) {
            for ((k, label) in listOf("disc" to "Disco", "classic" to "Clásico", "harmony" to "Armonía", "value" to "Valores", "palettes" to "Paletas")) {
                Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp)).background(if (tab == k) Th.hi else Color.Transparent)
                    .pick(tab == k, Role.Tab) { tab = k; m.setPref("colTab", k) }, contentAlignment = Alignment.Center) {
                    Txt(label, size = 12.5.sp, color = if (tab == k) Th.acTx else Th.mu, weight = FontWeight.SemiBold, fit = true)
                }
            }
        }
    }
}

/** Colores para tocar, en filas de [perRow] que ocupan todo el ancho. */
@Composable
private fun Swatches(cs: List<Int>, perRow: Int, round: Boolean = false, onHold: Pair<String, (Int) -> Unit>? = null, onPick: (Int) -> Unit) {
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    Column {
        for (row in cs.chunked(perRow)) Row {
            for (c in row) Box(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(6.dp)).semantics { contentDescription = "Color ${Store.hex(c).uppercase()}" }
                .then(if (onHold == null) Modifier.tap { onPick(c) } else Modifier.tapHold(onHold.first, { onHold.second(c) }) { onPick(c) }), contentAlignment = Alignment.Center) {
                Box(Modifier.size(28.dp).clip(shape).background(rgbColor(c)).border(1.dp, Th.mu.copy(alpha = .45f), shape))
            }
            repeat(perRow - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** Tono, saturación y brillo del color de la app: lo siguen si cambia por otro lado, pero se acuerdan del tono cuando es gris. */
@Stable
private class Hsv(private val m: AppModel) {
    var h by mutableFloatStateOf(0f)
        private set
    var s by mutableFloatStateOf(0f)
        private set
    var v by mutableFloatStateOf(0f)
        private set
    /** El color del que salieron. */
    private var of by mutableIntStateOf(-1)

    fun follow(c: Int) {
        if (of == c) return
        of = c
        val x = hsvOf(c)
        if (x[1] > .001f && x[2] > .001f) h = x[0]
        if (x[2] > .001f) s = x[1]
        v = x[2]
    }

    fun set(h: Float = this.h, s: Float = this.s, v: Float = this.v, end: Boolean = false) {
        this.h = h; this.s = s; this.v = v
        val c = rgbOf(h, s, v); of = c
        m.setColor(c, recentToo = end)
    }
}

@Composable
private fun rememberHsv(m: AppModel): Hsv = remember(m) { Hsv(m) }.also { it.follow(m.color) }

/** Disco: anillo de tono afuera y cuadrado de saturación y brillo adentro. */
@Composable
private fun DiscPicker(m: AppModel, diam: Dp = 260.dp) {
    val hsv = rememberHsv(m)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        var zone by remember { mutableIntStateOf(0) }
        Canvas(Modifier.size(diam).drawnPicker("Disco de color").pointerInput(Unit) {
            fun at(p: Offset, end: Boolean, start: Boolean) {
                val cx = size.width / 2f; val cy = size.height / 2f
                val R = size.width / 2f; val ring = R * .2f
                val d = hypot(p.x - cx, p.y - cy)
                if (start) zone = if (d > R - ring - 6) 1 else 2
                if (zone == 1) {
                    val a = Math.toDegrees(atan2(p.y - cy, p.x - cx).toDouble()).toFloat()
                    hsv.set(h = (a + 360f) % 360f, end = end)
                } else {
                    val half = (R - ring - 8) / 1.4142f
                    val s = ((p.x - (cx - half)) / (2 * half)).coerceIn(0f, 1f); val v = 1f - ((p.y - (cy - half)) / (2 * half)).coerceIn(0f, 1f)
                    hsv.set(s = s, v = v, end = end)
                }
            }
            detectDragGestures(onDragStart = { at(it, false, true) }, onDragEnd = { hsv.set(end = true) }) { c, _ -> at(c.position, false, false) }
        }.pointerInput(Unit) {
            detectTapGestures { p ->
                val cx = size.width / 2f; val cy = size.height / 2f; val R = size.width / 2f; val ring = R * .2f
                if (hypot(p.x - cx, p.y - cy) > R - ring - 6) { val a = Math.toDegrees(atan2(p.y - cy, p.x - cx).toDouble()).toFloat(); hsv.set(h = (a + 360f) % 360f, end = true) }
                else { val half = (R - ring - 8) / 1.4142f; hsv.set(s = ((p.x - (cx - half)) / (2 * half)).coerceIn(0f, 1f), v = 1f - ((p.y - (cy - half)) / (2 * half)).coerceIn(0f, 1f), end = true) }
            }
        }) {
            val cx = size.width / 2; val cy = size.height / 2; val R = size.width / 2; val ring = R * .2f
            drawCircle(Brush.sweepGradient(List(13) { rgbColor(rgbOf(it * 30f, 1f, 1f)) }, Offset(cx, cy)), R - ring / 2, Offset(cx, cy), style = Stroke(ring))
            val half = (R - ring - 8) / 1.4142f
            val tl = Offset(cx - half, cy - half); val sz = Size(2 * half, 2 * half)
            drawRect(rgbColor(rgbOf(hsv.h, 1f, 1f)), tl, sz)
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), tl.x, tl.x + sz.width), tl, sz)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), tl.y, tl.y + sz.height), tl, sz)
            val a = Math.toRadians(hsv.h.toDouble())
            val hx = cx + cos(a).toFloat() * (R - ring / 2); val hy = cy + sin(a).toFloat() * (R - ring / 2)
            drawCircle(Color.White, ring * .42f, Offset(hx, hy), style = Stroke(3f * density))
            val sx = tl.x + hsv.s * sz.width; val sy = tl.y + (1 - hsv.v) * sz.height
            drawCircle(Color.Black.copy(alpha = .5f), 9f * density, Offset(sx, sy), style = Stroke(4f * density))
            drawCircle(Color.White, 9f * density, Offset(sx, sy), style = Stroke(2.2f * density))
        }
    }
}

/** Lo que se elige sobre un dibujo no lo puede usar el lector de pantalla: dice dónde está lo mismo con deslizadores. */
private fun Modifier.drawnPicker(name: String) = semantics { contentDescription = "$name. En «Valores» se elige con deslizadores" }

private val LABEL = 84.dp
private val HUES = List(7) { rgbColor(rgbOf(it * 60f, 1f, 1f)) }

/** Tono, saturación y brillo; la pista de cada uno enseña hacia dónde va el color. */
@Composable
private fun HsvRows(hsv: Hsv) {
    val h = hsv.h; val s = hsv.s; val v = hsv.v
    Row2("Tono", h / 360f, "${h.roundToInt()}°", LABEL, HUES) { hsv.set(h = it * 359.9f) }
    Row2("Saturación", s, "${(s * 100).roundToInt()} %", LABEL, listOf(rgbColor(rgbOf(h, 0f, v)), rgbColor(rgbOf(h, 1f, v)))) { hsv.set(s = it) }
    BrightRow(hsv)
}

@Composable
private fun BrightRow(hsv: Hsv) =
    Row2("Brillo", hsv.v, "${(hsv.v * 100).roundToInt()} %", LABEL, listOf(Color.Black, rgbColor(rgbOf(hsv.h, hsv.s, 1f)))) { hsv.set(v = it) }

/** Clásico: cuadrado grande y deslizadores de tono, saturación y brillo. */
@Composable
private fun ClassicPicker(m: AppModel) {
    val hsv = rememberHsv(m)
    Canvas(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(8.dp)).drawnPicker("Cuadro de color").pointerInput(Unit) {
        detectDragGestures(onDragEnd = { hsv.set(end = true) }) { c, _ ->
            hsv.set(s = (c.position.x / size.width).coerceIn(0f, 1f), v = 1f - (c.position.y / size.height).coerceIn(0f, 1f))
        }
    }.pointerInput(Unit) { detectTapGestures { p -> hsv.set(s = (p.x / size.width).coerceIn(0f, 1f), v = 1f - (p.y / size.height).coerceIn(0f, 1f), end = true) } }) {
        drawRect(rgbColor(rgbOf(hsv.h, 1f, 1f)))
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val p = Offset(hsv.s * size.width, (1 - hsv.v) * size.height)
        drawCircle(Color.Black.copy(alpha = .5f), 9f * density, p, style = Stroke(4f * density))
        drawCircle(Color.White, 9f * density, p, style = Stroke(2.2f * density))
    }
    Column { HsvRows(hsv) }
}

/** Armonía: el color y sus compañeros según una regla. */
@Composable
private fun HarmonyPicker(m: AppModel) {
    val hsv = rememberHsv(m)
    var mode by remember { mutableStateOf(m.pref("harm", "comp")) }
    val offs = when (mode) { "comp" -> listOf(180f); "split" -> listOf(150f, 210f); "analog" -> listOf(-30f, 30f); "triad" -> listOf(120f, 240f); else -> listOf(90f, 180f, 270f) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        fun pickAt(p: Offset, size: IntSize) {
            val cx = size.width / 2f; val cy = size.height / 2f
            val a = Math.toDegrees(atan2(p.y - cy, p.x - cx).toDouble()).toFloat()
            hsv.set(h = (a + 360f) % 360f, s = (hypot(p.x - cx, p.y - cy) / cx).coerceIn(0f, 1f))
        }
        Canvas(Modifier.size(240.dp).drawnPicker("Rueda de armonía").pointerInput(Unit) {
            fun at(p: Offset) = pickAt(p, size)
            detectDragGestures(onDragEnd = { hsv.set(end = true) }) { c, _ -> at(c.position) }
        }.pointerInput(Unit) { detectTapGestures { pickAt(it, size); hsv.set(end = true) } }) {
            val c = Offset(size.width / 2, size.height / 2); val R = size.width / 2
            drawCircle(Brush.sweepGradient(List(13) { rgbColor(rgbOf(it * 30f, 1f, 1f)) }, c), R, c)
            drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), c, R), R, c)
            drawCircle(Color.Black.copy(alpha = 1f - hsv.v), R, c)
            fun dot(h: Float, big: Boolean) {
                val a = Math.toRadians(h.toDouble()); val r = hsv.s * R
                val p = Offset(c.x + cos(a).toFloat() * r, c.y + sin(a).toFloat() * r)
                drawCircle(rgbColor(rgbOf(h, hsv.s, hsv.v)), (if (big) 12f else 9f) * density, p)
                drawCircle(Color.White, (if (big) 12f else 9f) * density, p, style = Stroke(2.5f * density))
            }
            for (o in offs) dot(hsv.h + o, false)
            dot(hsv.h, true)
        }
    }
    BrightRow(hsv)
    HarmonyMode(mode) { mode = it; m.setPref("harm", it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (h in listOf(0f) + offs) {
            val c = rgbOf(hsv.h + h, hsv.s, hsv.v)
            Box(Modifier.size(52.dp, 40.dp).clip(Th.r8).background(rgbColor(c)).border(1.dp, Th.mu.copy(alpha = .45f), Th.r8)
                .semantics { contentDescription = "Color ${Store.hex(c).uppercase()}" }.tap { m.setColor(c, true) })
        }
    }
}

private val HARM = listOf("comp" to "Complementario", "split" to "Complementario dividido", "analog" to "Análogo",
    "triad" to "Triádico", "tetra" to "Tetrádico")

/** El modo de la armonía: muestra el nombre completo y al tocarlo abre la lista. */
@Composable
private fun HarmonyMode(mode: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("Modo", color = Th.mu, size = 13.5.sp)
        Box {
            Row(Modifier.height(42.dp).clip(Th.r8).background(Th.hi).tap { open = true }.padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt(HARM.firstOrNull { it.first == mode }?.second ?: HARM[0].second, weight = FontWeight.SemiBold)
                Icon("chev", size = 16.dp, color = Th.mu)
            }
            if (open) DropMenu(HARM.map { (k, label) -> MenuItem(label, on = k == mode) { onSelect(k) } }, { open = false })
        }
    }
}

/** Valores: tono, saturación y brillo; rojo, verde y azul; y el código hexadecimal. */
@Composable
private fun ValuePicker(m: AppModel) {
    val hsv = rememberHsv(m)
    val c = m.color
    Column { HsvRows(hsv) }
    val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
    /** Un canal: su pista va de nada a todo, con los otros dos como están. */
    @Composable fun channel(name: String, now: Int, shift: Int) {
        val rest = c and (255 shl shift).inv()
        Row2(name, now / 255f, "$now", LABEL, listOf(rgbColor(rest), rgbColor(rest or (255 shl shift)))) { m.setColor(rest or ((it * 255).roundToInt() shl shift)) }
    }
    Column { channel("Rojo", r, 16); channel("Verde", g, 8); channel("Azul", b, 0) }
    val code = Store.hex(c).drop(1).uppercase()
    var hex by remember(c) { mutableStateOf(code) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt("Código  #", color = Th.mu, size = 13.5.sp)
        // se puede pegar con «#»; lo que no es un dígito no entra, y si se deja a medias vuelve el del color
        Field(hex, { v -> hex = v.filter { it in "0123456789abcdefABCDEF" }.take(6); if (hex.length == 6) m.setColor(hex.toInt(16), true) },
            "Código hexadecimal del color", Modifier.width(120.dp).onFocusChanged { if (!it.hasFocus) hex = code }, KeyboardType.Ascii)
    }
}

/** Paletas propias y una para los colores que guardes. */
@Composable
private fun PalettesPicker(m: AppModel, perRow: Int = 10) {
    val mine = remember { mutableStateOf(m.pref("myPal", "").split(',').mapNotNull { it.toIntOrNull(16) }) }
    fun keep(cs: List<Int>) { mine.value = cs; m.setPref("myPal", cs.joinToString(",") { "%06x".format(it) }) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Txt("Mis colores", Modifier.weight(1f).semantics { heading() }, weight = FontWeight.SemiBold, fit = true)
        Btn("Guardar el color", icon = "plus") {
            if (m.color in mine.value) m.say("Ese color ya está en «Mis colores»") else keep((mine.value + m.color).takeLast(40))
        }
    }
    if (mine.value.isNotEmpty()) Swatches(mine.value, perRow, onHold = "Quitarlo de «Mis colores»" to { c -> keep(mine.value - c); m.say("Color quitado de «Mis colores»") }) { m.setColor(it, true) }
    Para(if (mine.value.isEmpty()) "Toca «Guardar el color» para agregar el actual." else "Mantén apretado un color para quitarlo.", size = 12.5.sp)
    for ((name, cs) in Palettes.all) Column {
        Txt(name, Modifier.semantics { heading() }, size = 12.5.sp, color = Th.mu, weight = FontWeight.SemiBold)
        Swatches(cs, perRow) { m.setColor(it, true) }
    }
}

/** Colores base de la rueda. */
val PAL = listOf(0x000000, 0x4a4a52, 0x8a8a92, 0xffffff, 0xe53935, 0xfb8c00, 0xfdd835, 0x43a047, 0x00acc1, 0x1e88e5, 0x5e35b1, 0xd81b60,
    0xf6d5bd, 0xe0a87e, 0xa0623a, 0x5d3a1a)

object Palettes {
    val all: List<Pair<String, List<Int>>> = listOf(
        "Básica" to listOf(0x1A1A1E, 0x4A4B52, 0x9A9BA3, 0xF2F2F4, 0xD9443A, 0xF28A2E, 0xF2CC3E, 0x4CB86A, 0x3B85FF, 0x8A5CD6),
        "Piel" to listOf(0xFBE3D3, 0xF2C9AC, 0xE0A985, 0xC98A66, 0xA86B4C, 0x8A5239, 0x6B3D2A, 0x4E2B1F, 0xF0B8A6, 0xD98C7A),
        "Pastel" to listOf(0xFFD6DC, 0xFFE7C7, 0xFFF6BF, 0xD8F5C8, 0xC8EEF0, 0xCADCFF, 0xE3D2FF, 0xF8D2F0, 0xFFFFFF, 0xEDE7E1),
        "Tierra" to listOf(0x3B2A20, 0x5C4030, 0x7E5A3C, 0xA87F52, 0xC9A66B, 0x6E7445, 0x4F5A36, 0x8C4B32, 0xB56A45, 0xE1C79A),
        "Grises" to listOf(0x000000, 0x1C1C1F, 0x38383D, 0x55555B, 0x737379, 0x919197, 0xAFAFB4, 0xCDCDD1, 0xE8E8EB, 0xFFFFFF),
        "Noche" to listOf(0x0B1026, 0x1B2550, 0x2E3F7F, 0x4C64B0, 0x7F97D9, 0x23123A, 0x4A2266, 0x7A3B8F, 0xE0B04C, 0xF5E6B8),
    )
}

// ---------- ajustes (lista) ----------

@Composable
fun AdjustMenu(m: AppModel) {
    Column(Modifier.width(290.dp).heightIn(max = 720.dp)) {
        Header("Ajustes")
        Column(Modifier.weight(1f, fill = false).scrolls().padding(bottom = 6.dp)) {
            AdjustGroup("Deformar")
            AdjustRow("liquify", "Licuar") { m.studio.pop = null; m.selectTool("liquify") }
            AdjustGroup("Color")
            for ((k, ic) in listOf(AdjKind.HSB to "tune", AdjKind.BALANCE to "adjust", AdjKind.CURVES to "vcurve", AdjKind.GRADIENT to "gradient",
                AdjKind.INVERT to "invert")) AdjustRow(ic, k.label) { m.studio.adjustStart(k) }
            AdjustGroup("Efectos")
            for ((k, ic) in listOf(AdjKind.OPACITY to "layers", AdjKind.GAUSSIAN to "blur", AdjKind.MOTION to "move", AdjKind.SHARPEN to "sharpen",
                AdjKind.NOISE to "noise", AdjKind.BLOOM to "fx", AdjKind.CHROMA to "radial", AdjKind.HALFTONE to "grid", AdjKind.PIXELATE to "grid4"))
                AdjustRow(ic, k.label) { m.studio.adjustStart(k) }
        }
    }
}

@Composable
private fun AdjustGroup(name: String) =
    Txt(name, Modifier.padding(start = 16.dp, top = 6.dp, bottom = 2.dp).semantics { heading() }, size = 12.5.sp, color = Th.mu, weight = FontWeight.SemiBold)

@Composable
private fun AdjustRow(icon: String, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(46.dp).tap(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, size = 20.dp, color = Th.mu); Txt(label, fit = true)
    }
}
