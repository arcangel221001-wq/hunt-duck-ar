package com.dopler.tableta.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.IconStyle
import com.dopler.tableta.settings.Ring
import com.dopler.tableta.settings.SlotIcon
import com.dopler.tableta.settings.SlotRef
import com.dopler.tableta.settings.WheelConfig
import com.dopler.tableta.settings.WheelSize
import com.dopler.tableta.settings.WheelSlot
import com.dopler.tableta.ui.icons.WheelIcons
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Cómo se ve la rueda (de los ajustes). */
data class WheelLook(
    val style: IconStyle = IconStyle.ROUNDED,
    val size: WheelSize = WheelSize.MEDIUM,
    val animate: Boolean = true,
)

private val RingColor = Color(0xFF2E2E33)
private val RingHover = Color(0xFF4B4B53)
private val RingPressed = Color(0xFF5F5F69)
private val SeparatorColor = Color(0x30FFFFFF)
private val CenterColor = Color(0xFFF4F4F6)
private val CenterPressed = Color(0xFFD6D6DC)
private val CenterInk = Color(0xFF2E2E33)

const val WHEEL_OPEN_MS = 340
const val WHEEL_CLOSE_MS = 220
const val WHEEL_LONG_PRESS_MS = 550L

/** Progreso de cada anillo al abrir (el interior va primero, el exterior lo sigue). */
private fun ringT(p: Float, r: Ring): Float {
    val (from, len) = if (r == Ring.INNER) 0f to 0.7f else 0.28f to 0.72f
    return FastOutSlowInEasing.transform(((p - from) / len).coerceIn(0f, 1f))
}

/** Giro de la espiral: al abrirse, cada anillo llega girando a su lugar. */
private fun spin(t: Float) = -140f * (1f - t)

private fun radiusAt(r: Float, t: Float) = r * (0.55f + 0.45f * t)

/**
 * La rueda de 4 dedos: un anillo interior y uno exterior de iconos alrededor
 * de un botón central. Se toca un icono (o se desliza hasta él y se suelta)
 * para usarlo; se mantiene presionado para cambiarlo. Fuera de la rueda, un
 * toque la cierra.
 *
 * [at] es dónde se quiere el centro (en píxeles); se corre lo necesario para
 * que la rueda entera quepa en la pantalla.
 */
@Composable
fun RadialWheel(
    config: WheelConfig,
    look: WheelLook,
    open: Boolean,
    onPick: (SlotRef) -> Unit,
    onEdit: (SlotRef) -> Unit,
    onCenter: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    at: Offset? = null,
    isActive: (Action) -> Boolean = { false },
    dim: Boolean = true,
    centerLabel: String = "Menú de botones",
) {
    val progress = remember { Animatable(if (open && !look.animate) 1f else 0f) }
    LaunchedEffect(open, look.animate) {
        val target = if (open) 1f else 0f
        if (!look.animate) {
            progress.snapTo(target)
        } else {
            progress.animateTo(target, tween(if (open) WHEEL_OPEN_MS else WHEEL_CLOSE_MS, easing = LinearEasing))
        }
    }
    val openNow by rememberUpdatedState(open)
    val visible by remember { derivedStateOf { openNow || progress.value > 0f } }
    if (!visible) return

    val pick by rememberUpdatedState(onPick)
    val edit by rememberUpdatedState(onEdit)
    val center by rememberUpdatedState(onCenter)
    val dismiss by rememberUpdatedState(onDismiss)
    val slots by rememberUpdatedState(config)
    val view = LocalView.current

    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current.density
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val nIn = config.inner.size
        val nOut = config.outer.size
        val margin = 8f * density
        val geom = remember(nIn, nOut, look.size, density, wPx, hPx) {
            val base = WheelGeometry(nIn, nOut, look.size.scale, density)
            // En una pantalla chica la rueda se achica hasta caber.
            val fit = ((min(wPx, hPx) / 2f - margin) / base.extent).coerceIn(0.35f, 1f)
            if (fit < 1f) WheelGeometry(nIn, nOut, look.size.scale * fit, density) else base
        }
        val c = remember(at, geom, wPx, hPx) {
            val e = geom.extent + margin
            fun clamp(v: Float, size: Float) = if (size <= 2 * e) size / 2f else v.coerceIn(e, size - e)
            Offset(clamp(at?.x ?: (wPx / 2f), wPx), clamp(at?.y ?: (hPx / 2f), hPx))
        }
        var pressed by remember { mutableStateOf<WheelGeometry.Hit?>(null) }
        var hover by remember { mutableStateOf<WheelGeometry.Hit?>(null) }
        val hold = remember { Animatable(0f) }
        LaunchedEffect(pressed) {
            hold.snapTo(0f)
            val p = pressed
            if (p is WheelGeometry.Hit.Slot && slots[p.ref]?.isEmpty == false) {
                kotlinx.coroutines.delay(150)
                hold.animateTo(1f, tween((WHEEL_LONG_PRESS_MS - 150).toInt(), easing = LinearEasing))
            }
        }

        fun hitAt(o: Offset) = geom.hit(o.x - c.x, o.y - c.y)

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(geom, c) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val id = down.id
                        val start = hitAt(down.position)
                        var current = start
                        var since = down.uptimeMillis
                        var last = down.uptimeMillis
                        var fingers = 1
                        var editing = false
                        pressed = start
                        down.consume()
                        while (true) {
                            val wait = if (!editing && fingers == 1 && current is WheelGeometry.Hit.Slot) WHEEL_LONG_PRESS_MS - (last - since) else -1L
                            val event = if (wait < 0) awaitPointerEvent() else withTimeoutOrNull(wait.coerceAtLeast(1L)) { awaitPointerEvent() }
                            if (event == null) {
                                // Se mantuvo presionado: cambiar esa ranura.
                                val ref = (current as WheelGeometry.Hit.Slot).ref
                                editing = true
                                pressed = null
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                edit(ref)
                                continue
                            }
                            fingers = max(fingers, event.changes.count { it.pressed })
                            if (fingers > 1) pressed = null
                            val ch = event.changes.firstOrNull { it.id == id } ?: break
                            last = ch.uptimeMillis
                            ch.consume()
                            if (!ch.pressed) {
                                pressed = null
                                if (editing) break
                                val end = hitAt(ch.position)
                                when {
                                    // Varios dedos sobre la rueda (otro toque de 4 dedos): se cierra.
                                    fingers >= 3 -> dismiss()
                                    fingers > 1 -> Unit
                                    end is WheelGeometry.Hit.Slot ->
                                        if (slots[end.ref]?.isEmpty != false) edit(end.ref) else pick(end.ref)
                                    end is WheelGeometry.Hit.Center && start is WheelGeometry.Hit.Center -> center()
                                    end is WheelGeometry.Hit.Outside && start is WheelGeometry.Hit.Outside -> dismiss()
                                }
                                break
                            }
                            val h = hitAt(ch.position)
                            if (h != current) {
                                current = h
                                since = last
                                if (!editing && fingers == 1) {
                                    pressed = h
                                    if (h is WheelGeometry.Hit.Slot) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                        }
                    }
                }
                .pointerInput(geom, c) {
                    // El lápiz cerca de la pantalla ilumina la ranura que tiene debajo.
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent()
                            val ch = e.changes.firstOrNull() ?: continue
                            hover = when {
                                e.type == PointerEventType.Exit -> null
                                e.changes.any { it.pressed } -> null
                                e.type == PointerEventType.Move || e.type == PointerEventType.Enter -> hitAt(ch.position).takeIf { it !is WheelGeometry.Hit.Outside }
                                else -> hover
                            }
                        }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val p = progress.value
                if (dim) drawRect(Color.Black.copy(alpha = 0.14f * p))
                drawWheel(geom, c, p, slots, pressed, hover, hold.value, isActive)
            }
            val glyphIn = (26f * geom.unit / density).dp
            val glyphOut = (28f * geom.unit / density).dp
            for (ring in Ring.entries) {
                val list = if (ring == Ring.INNER) config.inner else config.outer
                for (i in list.indices) {
                    val ref = SlotRef(ring, i)
                    key(ring, i) {
                        SlotInWheel(list[i], look.style, if (ring == Ring.INNER) glyphIn else glyphOut, geom, c, ref) { progress.value }
                    }
                }
            }
            CenterGlyph(geom, c, (24f * geom.unit / density).dp) { progress.value }
            val focus = pressed ?: hover
            if (focus != null && focus !is WheelGeometry.Hit.Outside && progress.value >= 1f) {
                NamePill(focus, config, centerLabel, holding = pressed != null, geom, c, wPx, hPx)
            }
        }
    }
}

@Composable
private fun SlotInWheel(slot: WheelSlot, style: IconStyle, size: Dp, geom: WheelGeometry, c: Offset, ref: SlotRef, progress: () -> Float) {
    val a = geom.angle(ref)
    val mid = geom.mid(ref.ring)
    Box(
        Modifier
            .layout { measurable, _ ->
                val pl = measurable.measure(Constraints())
                layout(pl.width, pl.height) {
                    val t = ringT(progress(), ref.ring)
                    val rad = Math.toRadians((a - 90f + spin(t)).toDouble())
                    val r = radiusAt(mid, t)
                    pl.place(
                        (c.x + cos(rad).toFloat() * r - pl.width / 2f).roundToInt(),
                        (c.y + sin(rad).toFloat() * r - pl.height / 2f).roundToInt(),
                    )
                }
            }
            .graphicsLayer {
                val t = ringT(progress(), ref.ring)
                // Cada icono aparece cuando la espiral pasa por él.
                val k = (((360f * t - a + 25f) / 45f).coerceIn(0f, 1f)) * (t * 4f).coerceAtMost(1f)
                alpha = k
                scaleX = 0.6f + 0.4f * k
                scaleY = 0.6f + 0.4f * k
            },
    ) {
        if (slot.isEmpty) {
            Icon(Icons.Rounded.Add, contentDescription = "Ranura vacía", tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(size))
        } else {
            SlotGlyph(slot.icon, style, size, description = slot.name)
        }
    }
}

@Composable
private fun CenterGlyph(geom: WheelGeometry, c: Offset, size: Dp, progress: () -> Float) {
    Box(
        Modifier
            .layout { measurable, _ ->
                val pl = measurable.measure(Constraints())
                layout(pl.width, pl.height) { pl.place((c.x - pl.width / 2f).roundToInt(), (c.y - pl.height / 2f).roundToInt()) }
            }
            .graphicsLayer {
                val t = ringT(progress(), Ring.INNER)
                alpha = t
                scaleX = t
                scaleY = t
            },
    ) {
        Icon(Icons.Rounded.MoreHoriz, contentDescription = "Menú de botones", tint = CenterInk, modifier = Modifier.size(size))
    }
}

/** El nombre de lo que está bajo el dedo o el lápiz, arriba (o abajo) de la rueda. */
@Composable
private fun NamePill(
    focus: WheelGeometry.Hit,
    config: WheelConfig,
    centerLabel: String,
    holding: Boolean,
    geom: WheelGeometry,
    c: Offset,
    wPx: Float,
    hPx: Float,
) {
    val slot = (focus as? WheelGeometry.Hit.Slot)?.let { config[it.ref] }
    val title = when {
        focus is WheelGeometry.Hit.Center -> centerLabel
        slot == null || slot.isEmpty -> "Vacía: toca para elegir qué hace"
        else -> slot.name.ifBlank { "Sin nombre" }
    }
    val hint = if (holding && slot != null && !slot.isEmpty) "Mantén presionado para cambiarla" else null
    val gap = 12f * geom.unit
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xF0222227),
        modifier = Modifier.layout { measurable, _ ->
            val pl = measurable.measure(Constraints(maxWidth = (wPx * 0.9f).roundToInt()))
            layout(pl.width, pl.height) {
                val above = c.y - geom.outerTo - gap - pl.height
                val y = if (above >= 4f) above else min(c.y + geom.outerTo + gap, hPx - pl.height - 4f)
                val x = (c.x - pl.width / 2f).coerceIn(4f, max(4f, wPx - pl.width - 4f))
                pl.place(x.roundToInt(), y.roundToInt())
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (hint != null) Text(hint, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
    }
}

/** Un icono de ranura: de la biblioteca, emoji o texto corto. */
@Composable
fun SlotGlyph(icon: SlotIcon, style: IconStyle, size: Dp, modifier: Modifier = Modifier, description: String? = null) {
    val color = Color(icon.color)
    when (icon.type) {
        SlotIcon.Type.ICON -> {
            val v = WheelIcons.vector(icon.value, style)
            if (v != null) {
                Icon(v, contentDescription = description, tint = color, modifier = modifier.size(size))
            } else {
                Box(modifier.size(size).semantics { description?.let { contentDescription = it } }, contentAlignment = Alignment.Center) {
                    Text("?", color = color, fontSize = (size.value * 0.6f).sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        SlotIcon.Type.EMOJI -> Box(modifier.size(size).semantics { description?.let { contentDescription = it } }, contentAlignment = Alignment.Center) {
            // El tamaño del emoji en sp sigue al del icono en dp (sin la escala de letra del sistema).
            val px = size.value * 0.78f / LocalDensity.current.fontScale
            Text(icon.value, fontSize = px.sp, maxLines = 1, softWrap = false)
        }
        SlotIcon.Type.TEXT -> Box(modifier.size(size).semantics { description?.let { contentDescription = it } }, contentAlignment = Alignment.Center) {
            val k = when (icon.value.length) {
                0, 1 -> 0.74f
                2 -> 0.6f
                3 -> 0.47f
                else -> 0.4f
            }
            val sp = size.value * k / LocalDensity.current.fontScale
            Text(
                icon.value,
                color = color,
                fontSize = sp.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                letterSpacing = 0.sp,
            )
        }
    }
}

// ----------------------------------------------------------------------
// Dibujo

private fun DrawScope.drawWheel(
    g: WheelGeometry,
    c: Offset,
    p: Float,
    config: WheelConfig,
    pressed: WheelGeometry.Hit?,
    hover: WheelGeometry.Hit?,
    hold: Float,
    isActive: (Action) -> Boolean,
) {
    val tIn = ringT(p, Ring.INNER)
    val tOut = ringT(p, Ring.OUTER)
    if (tIn <= 0f) return
    val u = g.unit

    // Sombra suave alrededor para separar la rueda del dibujo.
    if (tOut > 0f) {
        val r = radiusAt(g.outerTo, tOut) + 16f * u
        drawCircle(
            Brush.radialGradient(
                0f to Color.Transparent,
                (g.innerFrom / r) to Color.Transparent,
                ((radiusAt(g.outerTo, tOut) - 6f * u) / r) to Color.Black.copy(alpha = 0.38f * tOut),
                1f to Color.Transparent,
                center = c,
                radius = r,
            ),
            r,
            c,
        )
    }

    // Los anillos se tocan (y se meten un poco bajo el centro y la línea blanca)
    // para que no se vea el dibujo entre ellos.
    val inFrom = g.rCenter - 2f * u
    val inTo = g.divider + 0.75f * u
    val outFrom = g.divider - 0.75f * u
    ring(c, (inFrom + inTo) / 2f, inTo - inFrom, tIn, RingColor)
    ring(c, (outFrom + g.outerTo) / 2f, g.outerTo - outFrom, tOut, RingColor)

    // Divisiones entre ranuras (cuando ya terminó de abrirse).
    val sepA = ((p - 0.85f) / 0.15f).coerceIn(0f, 1f)
    if (sepA > 0f) {
        for (ring in Ring.entries) {
            val n = g.count(ring)
            if (n < 2) continue
            val r0 = max(g.bandFrom(ring), g.innerFrom) + 6f * u
            val r1 = g.bandTo(ring) - 6f * u
            for (i in 0 until n) {
                val a = Math.toRadians((360.0 / n) * (i + 0.5) - 90.0)
                val cs = cos(a).toFloat()
                val sn = sin(a).toFloat()
                drawLine(SeparatorColor.copy(alpha = SeparatorColor.alpha * sepA), Offset(c.x + cs * r0, c.y + sn * r0), Offset(c.x + cs * r1, c.y + sn * r1), strokeWidth = 1f * u)
            }
        }
    }

    // La ranura bajo el dedo (o el lápiz): una cápsula más clara.
    val focus = pressed ?: hover
    if (focus is WheelGeometry.Hit.Slot && (if (focus.ref.ring == Ring.INNER) tIn else tOut) >= 1f) {
        segment(c, g, focus.ref, if (pressed != null) RingPressed else RingHover, 5f * u)
    }

    // Línea blanca entre los dos anillos.
    val rDiv = radiusAt(g.divider, tIn)
    if (tIn >= 1f) {
        drawCircle(Color.White.copy(alpha = 0.9f), rDiv, c, style = Stroke(1.6f * u))
    } else {
        drawArc(
            Color.White.copy(alpha = 0.9f * tIn),
            -90f + spin(tIn),
            360f * tIn,
            false,
            Offset(c.x - rDiv, c.y - rDiv),
            Size(rDiv * 2, rDiv * 2),
            style = Stroke(1.6f * u, cap = StrokeCap.Round),
        )
    }

    // Botón central.
    drawCircle(if (pressed is WheelGeometry.Hit.Center) CenterPressed else CenterColor, g.rCenter * tIn, c)

    // Lo que está activo (borrador, tecla mantenida…) lleva un punto.
    for (ring in Ring.entries) {
        val t = if (ring == Ring.INNER) tIn else tOut
        if (t < 1f) continue
        val list = config.ring(ring)
        for (i in list.indices) {
            val s = list[i]
            if (s.isEmpty || !isActive(s.action)) continue
            val ref = SlotRef(ring, i)
            val a = Math.toRadians((g.angle(ref) - 90f).toDouble())
            val r = g.bandTo(ring) - 8f * u
            drawCircle(Coral, 3.5f * u, Offset(c.x + cos(a).toFloat() * r, c.y + sin(a).toFloat() * r))
        }
    }

    // Al mantener presionado, un círculo que se llena: al completarse se edita la ranura.
    if (pressed is WheelGeometry.Hit.Slot && hold > 0f) {
        val (dx, dy) = g.slotCenter(pressed.ref)
        val r = (if (pressed.ref.ring == Ring.INNER) 19f else 20f) * u
        drawArc(
            Coral,
            -90f,
            360f * hold,
            false,
            Offset(c.x + dx - r, c.y + dy - r),
            Size(r * 2, r * 2),
            style = Stroke(2.5f * u, cap = StrokeCap.Round),
        )
    }
}

/** Un anillo a medio abrir: un arco con puntas redondas que gira hasta su lugar. */
private fun DrawScope.ring(c: Offset, radius: Float, width: Float, t: Float, color: Color) {
    if (t <= 0f) return
    val r = radiusAt(radius, t)
    val w = width * (0.7f + 0.3f * t)
    if (t >= 1f) {
        drawCircle(color, r, c, style = Stroke(w))
    } else {
        drawArc(color, -90f + spin(t), 360f * t, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** La cápsula de una ranura, con el mismo margen a los lados que arriba y abajo. */
private fun DrawScope.segment(c: Offset, g: WheelGeometry, ref: SlotRef, color: Color, inset: Float) {
    val n = g.count(ref.ring)
    val r = g.mid(ref.ring)
    val w = g.thickness(ref.ring) - inset * 2f
    if (n <= 1) {
        drawCircle(color, r, c, style = Stroke(w))
        return
    }
    val seg = 360f / n
    val capDeg = Math.toDegrees((w / 2f / r).toDouble()).toFloat()
    val gapDeg = Math.toDegrees((inset / r).toDouble()).toFloat()
    val sweep = (seg - 2f * capDeg - 2f * gapDeg).coerceAtLeast(0.5f)
    drawArc(
        color,
        g.angle(ref) - 90f - sweep / 2f,
        sweep,
        false,
        Offset(c.x - r, c.y - r),
        Size(r * 2, r * 2),
        style = Stroke(w, cap = StrokeCap.Round),
    )
}
