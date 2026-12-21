package io.github.arcangel221001wq.trazo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.CanvasView
import io.github.arcangel221001wq.trazo.Screen
import io.github.arcangel221001wq.trazo.Tools
import io.github.arcangel221001wq.trazo.engine.Brushes
import io.github.arcangel221001wq.trazo.engine.Shapes
import kotlin.math.pow
import kotlin.math.roundToInt

/** Lo que necesita la actividad (elegir archivos, compartir, pantalla completa). */
interface Actions {
    fun openImage(asLayer: Boolean)
    fun openProject()
    fun saveProject()
    fun shareImage()
    fun exportImage(jpg: Boolean)
    fun applyFullscreen(on: Boolean)
}

/** Dónde está el lienzo en la ventana (para abrir la rueda donde se tocó). */
object StageBox { var x = 0f; var y = 0f; var w = 0f; var h = 0f }

@Composable
fun App(m: AppModel, act: Actions) {
    Box(Modifier.fillMaxSize().background(Th.bg)) {
        // la app dibuja detrás de las barras del sistema: el contenido se aparta de ellas (y del recorte de la cámara)
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            if (m.screen == Screen.CANVAS) CanvasScreen(m, act) else Home(m, act)
        }
        m.wheelAt?.let { at -> if (m.screen == Screen.CANVAS) ColorWheel(m, Offset(StageBox.x + at.first, StageBox.y + at.second)) }
        Dialogs(m, act)
        ToastHost(m)
        m.busy?.let { b ->
            Scrim({}, .35f) {
                Row(Modifier.clip(Th.r10).background(Th.pn).padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) { Spinner(); Txt(b) }
            }
        }
        m.glError?.let { e ->
            Scrim({}, .7f) {
                Column(Modifier.widthIn(max = 420.dp).clip(Th.r10).background(Th.pn).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt("No se pudo iniciar el dibujo", size = 18.sp, weight = FontWeight.Bold)
                    Txt(e, color = Th.mu, lines = 6)
                }
            }
        }
    }
}

@Composable
fun Spinner(size: androidx.compose.ui.unit.Dp = 22.dp) {
    val t = rememberTicker()
    Canvas(Modifier.size(size)) {
        val a = (t % 1000L) / 1000f * 360f
        drawArc(Th.ac, a, 270f, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Un reloj que cambia cada cuadro (para animaciones simples). */
@Composable
fun rememberTicker(): Long {
    var t by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { androidx.compose.runtime.withFrameMillis { t = it } } }
    return t
}

@Composable
fun ToastHost(m: AppModel) {
    Box(Modifier.fillMaxSize().padding(bottom = 26.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(m.toast != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
            var last by remember { mutableStateOf("") }
            m.toast?.let { last = it }
            Box(Modifier.shadow(10.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(Color(0xF22D2E33))
                .border(1.dp, Th.ln, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 11.dp)) { Txt(last, lines = 3) }
        }
    }
}

@Composable
fun Wordmark(size: androidx.compose.ui.unit.Dp = 24.dp, text: Boolean = true, fontSize: androidx.compose.ui.unit.TextUnit = 20.sp) {
    val p = remember { PathParser().parsePathString("M3.5 16.5c2.6-5.2 5.4-7.6 8.3-4.6 2.6 2.7 5.2.6 8.7-5").toPath() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
        Canvas(Modifier.size(size)) {
            val k = this.size.minDimension / 24f
            scale(k, k, pivot = Offset.Zero) {
                drawPath(p, Th.ac, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (text) Txt("Trazo", size = fontSize, weight = FontWeight.ExtraBold)
    }
}

// ---------- pantalla del lienzo ----------

@Composable
fun CanvasScreen(m: AppModel, act: Actions) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 760.dp
        val docked = maxWidth >= 980.dp
        Column(Modifier.fillMaxSize()) {
            TopBar(m, act, narrow)
            OptionsBar(m)
            Row(Modifier.fillMaxWidth().weight(1f)) {
                ToolsColumn(m, narrow)
                Box(Modifier.width(1.dp).fillMaxHeight().background(Th.ln))
                Box(Modifier.weight(1f).fillMaxHeight().background(Th.st).onGloballyPositioned {
                    val p = it.positionInRoot(); StageBox.x = p.x; StageBox.y = p.y; StageBox.w = it.size.width.toFloat(); StageBox.h = it.size.height.toFloat()
                }) {
                    AndroidView(factory = { ctx -> CanvasView(ctx, m) }, modifier = Modifier.fillMaxSize())
                    ShapeBar(m, Modifier.align(Alignment.TopCenter))
                    ZoomChip(m, Modifier.align(Alignment.BottomStart))
                    if (m.panel && !docked) {
                        Box(Modifier.fillMaxSize().tap { m.panel = false })
                        Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().shadow(16.dp)) { SidePanel(m, act) }
                    }
                }
                if (m.panel && docked) {
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Th.ln))
                    SidePanel(m, act)
                }
            }
        }
    }
}

private fun statusText(m: AppModel): String {
    val d = m.doc ?: return ""
    return (if (m.saved) "Guardado" else "Sin guardar") + " · ${d.w} × ${d.h}"
}

@Composable
fun TopBar(m: AppModel, act: Actions, narrow: Boolean) {
    val d = m.doc
    val canUndo = (d?.canUndo ?: false) || m.shapes.canUndo
    val canRedo = (d?.canRedo ?: false) && m.shapes.geo == null
    Row(Modifier.fillMaxWidth().height(46.dp).background(Th.bg).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        IconBtn("home") { m.goHome() }
        if (!narrow) Wordmark()
        val menus = menus(m, act)
        if (narrow) MenuButton("Menú", menus.flatMapIndexed { i, (_, items) -> (if (i > 0) listOf(null) else emptyList()) + items })
        else for ((name, items) in menus) MenuButton(name, items)
        Gap(w = 6.dp)
        DocName(m, Modifier.widthIn(min = 90.dp, max = if (narrow) 130.dp else 220.dp))
        if (!narrow) Txt(statusText(m), Modifier.padding(start = 8.dp), size = 13.sp, color = Th.mu)
        Spacer(Modifier.weight(1f))
        IconBtn("undo", enabled = canUndo) { m.undo() }
        IconBtn("redo", enabled = canRedo) { m.redo() }
        IconBtn("full", on = m.fullscreen) { m.fullscreen = !m.fullscreen; m.setPref("full", m.fullscreen); act.applyFullscreen(m.fullscreen) }
        IconBtn("layers", on = m.panel) { m.panel = !m.panel }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
}

@Composable
fun DocName(m: AppModel, modifier: Modifier = Modifier) {
    val name = m.doc?.name ?: ""
    var v by remember(name) { mutableStateOf(name) }
    Field(v, { v = it.take(60) }, modifier, onDone = { val n = v.trim().ifEmpty { "Sin título" }; v = n; m.act { it.rename(n) } })
}

@Composable
fun MenuButton(label: String, items: List<MenuItem?>) {
    var open by remember { mutableStateOf(false) }
    val dy = with(LocalDensity.current) { 42.dp.roundToPx() }
    Box {
        Box(Modifier.height(38.dp).clip(Th.r10).background(if (open) Th.hi else Color.Transparent).tap { open = true }.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center) { Txt(label, weight = FontWeight.Medium) }
        if (open) DropMenu(items, { open = false }, IntOffset(0, dy))
    }
}

fun menus(m: AppModel, act: Actions): List<Pair<String, List<MenuItem?>>> {
    val d = m.doc
    val cur = d?.layers?.getOrNull(d.cur)
    val n = d?.layers?.size ?: 0
    val i = d?.cur ?: 0
    return listOf(
        "Archivo" to listOf(
            MenuItem("Inicio", icon = "home") { m.goHome() },
            null,
            MenuItem("Nuevo…", icon = "plus") { m.dialog = "new" },
            MenuItem("Abrir imagen…", icon = "image") { act.openImage(false) },
            MenuItem("Colocar imagen como capa…", icon = "addl") { act.openImage(true) },
            null,
            MenuItem("Guardar ahora", icon = "check") { m.shapes.commit(); m.saveNow { m.say("Guardado") } },
            MenuItem("Exportar imagen…", icon = "down") { m.dialog = "export" },
            MenuItem("Compartir imagen…", icon = "share") { m.shapes.commit(); act.shareImage() },
            null,
            MenuItem("Guardar proyecto (.trazo)…", icon = "folder") { m.shapes.commit(); act.saveProject() },
            MenuItem("Abrir proyecto (.trazo)…", icon = "folder") { act.openProject() },
            null,
            MenuItem("Ajustes del S Pen…", icon = "nib") { m.dialog = "pen" },
            MenuItem("Ajustes de gestos…", icon = "radial") { m.dialog = "gest" },
        ),
        "Edición" to listOf(
            MenuItem("Deshacer", "2 dedos", (d?.canUndo ?: false) || m.shapes.canUndo, "undo") { m.undo() },
            MenuItem("Rehacer", "3 dedos", d?.canRedo ?: false, "redo") { m.redo() },
            null,
            MenuItem("Rellenar la capa con el color", icon = "bucket") { m.act { it.fillLayer(m.color) } },
            MenuItem("Borrar el contenido de la capa", icon = "clear") { m.act { it.clearLayer() } },
        ),
        "Capa" to listOf(
            MenuItem("Nueva capa", icon = "plus") { m.act { it.addLayer() } },
            MenuItem("Duplicar capa", icon = "dup") { m.act { it.duplicateLayer() } },
            MenuItem("Combinar hacia abajo", enabled = i > 0, icon = "merge") { m.act { it.mergeDown() } },
            MenuItem("Borrar capa", enabled = n > 1, icon = "trash") { m.act { it.deleteLayer() } },
            null,
            MenuItem("Subir capa", enabled = i < n - 1, icon = "up") { m.act { it.moveLayer(i, i + 1) } },
            MenuItem("Bajar capa", enabled = i > 0, icon = "dn") { m.act { it.moveLayer(i, i - 1) } },
            null,
            MenuItem(if (cur?.visible != false) "Ocultar capa" else "Mostrar capa", icon = "eye") {
                cur?.let { c -> m.act { it.setProps(c.id) { l -> l.visible = !l.visible } } }
            },
            MenuItem((if (cur?.lockAlpha == true) "✓ " else "") + "Bloquear transparencia", icon = "lock") {
                cur?.let { c -> m.act { it.setProps(c.id) { l -> l.lockAlpha = !l.lockAlpha } } }
            },
            MenuItem((if (cur?.clip == true) "✓ " else "") + "Máscara de recorte", enabled = i > 0, icon = "clip") {
                cur?.let { c -> m.act { it.setProps(c.id) { l -> l.clip = !l.clip } } }
            },
            MenuItem("Cambiar nombre…", icon = "text") { cur?.let { m.renameLayerId = it.id; m.dialog = "renameLayer" } },
        ),
        "Vista" to listOf(
            MenuItem("Ajustar a la pantalla", icon = "full") { m.engine { it.view.fit(it.doc.w, it.doc.h); it.viewChanged() } },
            MenuItem("Tamaño real (100 %)", icon = "zoom") { m.engine { it.view.setZoom(1f); it.viewChanged() } },
            MenuItem("Girar a 0°", icon = "rotview") { m.engine { it.view.resetRotation(); it.viewChanged() } },
            MenuItem("Voltear la vista", icon = "flip") { m.engine { it.view.flip(); it.viewChanged() } },
            null,
            MenuItem((if (m.symmetry) "✓ " else "") + "Simetría vertical", icon = "flip") { m.changeSymmetry(!m.symmetry) },
            MenuItem("Papel…", icon = "image") { m.dialog = "paper" },
            MenuItem("Rueda de color", "4 dedos", icon = "target") { m.openWheel(StageBox.w / 2, StageBox.h / 2) },
        ),
        "Ayuda" to listOf(
            MenuItem("Gestos y atajos…", icon = "help") { m.dialog = "help" },
            MenuItem("Acerca de Trazo…", icon = "info") { m.dialog = "about" },
        ),
    )
}

// ---------- barra de opciones ----------

/** Tamaño del pincel ↔ posición del deslizador (más precisión en los tamaños chicos). */
fun sizeToV(s: Float) = ((s - 1f) / 499f).coerceIn(0f, 1f).pow(1f / 2.2f)
fun vToSize(v: Float) = (1f + 499f * v.coerceIn(0f, 1f).pow(2.2f)).let { if (it < 10f) (it * 10f).roundToInt() / 10f else it.roundToInt().toFloat() }
fun fmtSize(s: Float) = if (s < 10f) "%.1f px".format(s) else "${s.roundToInt()} px"

@Composable
fun OptionsBar(m: AppModel) {
    val t = m.tool
    val def = Tools.def(t)
    Row(Modifier.fillMaxWidth().height(50.dp).background(Th.bg).horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(def.icon, size = 20.dp)
        Txt(def.name, weight = FontWeight.Bold)
        Sep()
        when {
            Brushes.isBrush(t) -> {
                val b = m.brush[t]
                if (b != null) {
                    LabeledSlider("Tamaño", sizeToV(b.size), fmtSize(b.size)) { v, _ -> m.setBrush(t) { it.size = vToSize(v) } }
                    LabeledSlider("Opacidad", b.opacity, "${(b.opacity * 100).roundToInt()} %", width = 110.dp) { v, _ -> m.setBrush(t) { it.opacity = v } }
                    LabeledSlider("Estabilizar", b.smoothing / 100f, "${b.smoothing.roundToInt()}", width = 100.dp) { v, _ -> m.setBrush(t) { it.smoothing = v * 100f } }
                }
                Sep()
                if (t != "dedo") Toggle("Formas rápidas", m.quickShapes, icon = "k_ell") { m.quickShapes = it; m.setPref("qs", it) }
                Toggle("Simetría", m.symmetry, icon = "flip") { m.changeSymmetry(it) }
                Btn("Más ajustes", icon = "tune") { m.panel = true; m.sideTab = "brushes" }
            }
            t == "cubeta" -> {
                LabeledSlider("Tolerancia", m.fillTol / 100f, "${m.fillTol}") { v, _ -> m.fillTol = (v * 100).roundToInt(); m.setPref("fTol", m.fillTol) }
                Toggle("Contiguo", m.fillCont) { m.fillCont = it; m.setPref("fCont", it) }
                Seg(listOf("all" to "Todas las capas", "cur" to "Capa actual"), if (m.fillAll) "all" else "cur") { m.fillAll = it == "all"; m.setPref("fAll", m.fillAll) }
            }
            t == "gotero" -> Txt("Toca o arrastra sobre el lienzo para tomar un color", color = Th.mu, size = 13.5.sp)
            t == "vertices" -> {
                Txt("Toca para poner puntos · arrastra un punto para moverlo · toca el primero para cerrar", color = Th.mu, size = 13.5.sp)
                Sep()
                Txt("Pinta con: " + Brushes.def(m.lastBrush).name, size = 13.5.sp)
            }
            t in Tools.shapes -> {
                Toggle("Relleno", m.shFill) { m.shFill = it; m.setPref("shFill", it); m.shapes.refresh() }
                if (!m.shFill || t == "flinea")
                    LabeledSlider("Grosor", ((m.shWidth - 1f) / 99f).coerceIn(0f, 1f), "${m.shWidth.roundToInt()} px") { v, _ ->
                        m.shWidth = 1f + 99f * v; m.setPref("shW", m.shWidth); m.shapes.refresh()
                    }
                if (t == "fpoli") {
                    Txt("Lados", size = 13.5.sp, color = Th.mu)
                    IconBtn("dn", size = 34.dp, enabled = m.shSides > 3) { m.shSides--; m.setPref("shSides", m.shSides) }
                    Txt("${m.shSides}", size = 15.sp, weight = FontWeight.Bold)
                    IconBtn("up", size = 34.dp, enabled = m.shSides < 24) { m.shSides++; m.setPref("shSides", m.shSides) }
                }
                Txt("Arrastra en el lienzo · después ajusta los nodos", color = Th.mu, size = 13.5.sp)
            }
            else -> {
                Btn("Ajustar", icon = "full") { m.engine { it.view.fit(it.doc.w, it.doc.h); it.viewChanged() } }
                Btn("100 %") { m.engine { it.view.setZoom(1f); it.viewChanged() } }
                Btn("Girar a 0°", icon = "rotview") { m.engine { it.view.resetRotation(); it.viewChanged() } }
                Btn("Voltear", icon = "flip") { m.engine { it.view.flip(); it.viewChanged() } }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
}

// ---------- herramientas ----------

@Composable
fun ToolsColumn(m: AppModel, narrow: Boolean) {
    Column(Modifier.width(if (narrow) 58.dp else 96.dp).fillMaxHeight().background(Th.bg).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (row in Tools.all.chunked(if (narrow) 1 else 2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (t in row) IconBtn(t.icon, on = m.tool == t.id, size = 42.dp) { m.selectTool(t.id) }
            }
        }
        Gap(h = 8.dp)
        FgBg(m, narrow)
        val t = m.tool
        val b = m.brush[t]
        if (b != null) {
            Gap(h = 8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VSlider(sizeToV(b.size), Modifier.height(140.dp)) { v, _ -> m.setBrush(t) { it.size = vToSize(v) } }
                if (!narrow) VSlider(b.opacity, Modifier.height(140.dp)) { v, _ -> m.setBrush(t) { it.opacity = v } }
            }
            Txt(fmtSize(b.size), size = 11.5.sp, color = Th.mu)
            if (!narrow) Txt("${(b.opacity * 100).roundToInt()} %", size = 11.5.sp, color = Th.mu)
        }
    }
}

@Composable
fun FgBg(m: AppModel, narrow: Boolean) {
    val s = if (narrow) .7f else 1f
    Box(Modifier.size(80.dp * s, 66.dp * s)) {
        Box(Modifier.offset(28.dp * s, 24.dp * s).size(38.dp * s).clip(Th.r8).background(Color.Black).padding(1.dp).clip(Th.r8).background(Color(0xFFF4F4F6)).padding(2.dp)
            .clip(RoundedCornerShape(6.dp)).background(rgbColor(m.bgColor)).tap { m.swapColors() })
        Box(Modifier.offset(8.dp * s, 4.dp * s).size(38.dp * s).clip(Th.r8).background(Color.Black).padding(1.dp).clip(Th.r8).background(Color(0xFFF4F4F6)).padding(2.dp)
            .clip(RoundedCornerShape(6.dp)).background(rgbColor(m.color)).tap { m.panel = true })
        if (!narrow) {
            Box(Modifier.offset(56.dp, 0.dp).size(24.dp).tap { m.swapColors() }, contentAlignment = Alignment.Center) { Icon("swap", size = 16.dp, color = Th.mu) }
            Box(Modifier.offset(2.dp, 46.dp).size(20.dp).tap { m.setColor(0x000000); m.setBg(0xFFFFFF) }) {
                Box(Modifier.offset(2.dp, 2.dp).size(10.dp).border(1.dp, Th.mu).background(Color.White))
                Box(Modifier.offset(7.dp, 7.dp).size(10.dp).border(1.dp, Th.mu).background(Color.Black))
            }
        }
    }
}

// ---------- sobre el lienzo ----------

@Composable
fun ZoomChip(m: AppModel, modifier: Modifier = Modifier) {
    val d = m.doc ?: return
    val deg = Math.toDegrees(d.rotation.toDouble()).roundToInt()
    val txt = m.zoomText + (if (deg != 0) " · ${(((deg % 360) + 540) % 360) - 180}°" else "") + (if (d.flipped) " · volteado" else "")
    Box(modifier.padding(10.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xCC17181B)).tap {
        m.engine { it.view.fit(it.doc.w, it.doc.h); it.viewChanged() }
    }.padding(horizontal = 10.dp, vertical = 5.dp)) { Txt(txt, size = 12.5.sp, color = Th.mu) }
}

/** Barra de la forma en edición: tipo, versión perfecta, curva, cerrar, deshacer, descartar y aplicar. */
@Composable
fun ShapeBar(m: AppModel, modifier: Modifier = Modifier) {
    val sh = m.shapes
    val g = sh.geo
    AnimatedVisibility(g != null, modifier, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        val geo = sh.geo ?: return@AnimatedVisibility
        val vtx = sh.mode == "vtx"
        val kind = geo.kind
        Row(Modifier.padding(top = 10.dp).shadow(12.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Th.pn)
            .border(1.dp, Th.ln, RoundedCornerShape(16.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(if (vtx) "vtx" else "k_$kind", size = 20.dp, color = Th.ac)
            Txt(if (vtx) "Vértices" else geo.name, Modifier.padding(horizontal = 4.dp), weight = FontWeight.Bold)
            if (!vtx) {
                Sep()
                for (k in Shapes.family(kind)) IconBtn("k_$k", on = k == kind, size = 38.dp) { sh.convert(k) }
                Btn("Perfecta") { sh.perfect() }
            }
            if (geo.vertexKind && geo.p.size >= 3) {
                Sep()
                Toggle("Curva", geo.sm, icon = "vcurve") { sh.toggleCurve() }
                if (vtx) Btn(if (geo.t == "poly") "Abrir" else "Cerrar", icon = if (geo.t == "poly") "vopen" else "vclose") { sh.toggleClosed() }
            }
            Sep()
            IconBtn("undo", size = 38.dp, enabled = sh.canUndo) { sh.undo() }
            IconBtn("close", size = 38.dp) { sh.discard() }
            Btn("Listo", icon = "check", pri = true) { sh.commit() }
        }
    }
}
