package com.dopler.tableta.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.dopler.tableta.settings.IconStyle
import java.util.concurrent.ConcurrentHashMap

/**
 * Iconos que la biblioteca de Material no trae (borrador y lazo) e iconos con
 * un «+» o un «−» encima (pincel más grande, nueva capa). Se dibujan en el
 * mismo marco de 24×24 que los de Material, en los cuatro estilos.
 */
internal object CustomIcons {
    private val cache = ConcurrentHashMap<String, ImageVector>()
    private val ink = SolidColor(Color.Black)

    private fun builder(name: String) = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )

    private fun polygon(points: List<Pair<Float, Float>>): PathBuilder.() -> Unit = {
        moveTo(points[0].first, points[0].second)
        for (p in points.drop(1)) lineTo(p.first, p.second)
        close()
    }

    /** Goma de borrar inclinada sobre una línea, en dos piezas (cuerpo y punta). */
    fun eraser(s: IconStyle): ImageVector = cache.getOrPut("eraser/$s") {
        // Rectángulo de 16×8 girado 45°, partido a 3/8 de su largo.
        val body = listOf(7.76f to 9.59f, 14.83f to 2.51f, 20.49f to 8.17f, 13.41f to 15.24f)
        val tip = listOf(3.51f to 13.83f, 7.76f to 9.59f, 13.41f to 15.24f, 9.17f to 19.49f)
        val whole = listOf(3.51f to 13.83f, 14.83f to 2.51f, 20.49f to 8.17f, 9.17f to 19.49f)
        val round = s != IconStyle.FILLED
        val join = if (round) StrokeJoin.Round else StrokeJoin.Miter
        builder("eraser").apply {
            when (s) {
                IconStyle.FILLED, IconStyle.ROUNDED -> {
                    // Las piezas se separan un poco para que se lea la punta.
                    path(fill = ink, stroke = ink, strokeLineWidth = 1.2f, strokeLineJoin = join, pathBuilder = polygon(shift(body, 0.55f)))
                    path(fill = ink, stroke = ink, strokeLineWidth = 1.2f, strokeLineJoin = join, pathBuilder = polygon(shift(tip, -0.55f)))
                }
                IconStyle.OUTLINED, IconStyle.TWO_TONE -> {
                    if (s == IconStyle.TWO_TONE) path(fill = ink, fillAlpha = 0.3f, pathBuilder = polygon(body))
                    path(stroke = ink, strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round, pathBuilder = polygon(whole))
                    path(stroke = ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                        moveTo(7.76f, 9.59f)
                        lineTo(13.41f, 15.24f)
                    }
                }
            }
            // El papel sobre el que borra.
            path(stroke = ink, strokeLineWidth = 2f, strokeLineCap = if (round) StrokeCap.Round else StrokeCap.Butt) {
                moveTo(12.5f, 21f)
                lineTo(21f, 21f)
            }
        }.build()
    }

    /** Mueve los puntos a lo largo del eje de la goma (hacia arriba a la derecha). */
    private fun shift(points: List<Pair<Float, Float>>, d: Float) = points.map { (x, y) -> (x + d * 0.707f) to (y - d * 0.707f) }

    /** Lazo: una vuelta casi cerrada con la cuerda que cuelga y su nudo. */
    fun lasso(s: IconStyle): ImageVector = cache.getOrPut("lasso/$s") {
        val width = if (s == IconStyle.FILLED) 2.4f else 2f
        val cap = if (s == IconStyle.FILLED) StrokeCap.Butt else StrokeCap.Round
        builder("lasso").apply {
            if (s == IconStyle.TWO_TONE) {
                path(fill = ink, fillAlpha = 0.3f) {
                    moveTo(5f, 9f)
                    arcToRelative(8f, 5.5f, 0f, true, true, 16f, 0f)
                    arcToRelative(8f, 5.5f, 0f, true, true, -16f, 0f)
                    close()
                }
            }
            path(stroke = ink, strokeLineWidth = width, strokeLineCap = cap, strokeLineJoin = StrokeJoin.Round) {
                // De abajo a la izquierda (120°) a casi la vuelta completa (95°).
                moveTo(9f, 13.76f)
                arcTo(8f, 5.5f, 0f, true, true, 12.3f, 14.48f)
                // La cuerda.
                moveTo(9f, 13.76f)
                curveTo(7.6f, 15.3f, 9.6f, 16.6f, 8.2f, 18.2f)
            }
            path(fill = ink) {
                moveTo(5.6f, 19.6f)
                arcToRelative(1.7f, 1.7f, 0f, true, true, 3.4f, 0f)
                arcToRelative(1.7f, 1.7f, 0f, true, true, -3.4f, 0f)
                close()
            }
        }.build()
    }

    /** [base] un poco más chico, con un «+» o un «−» abajo a la derecha. */
    fun badge(id: String, s: IconStyle, base: ImageVector, plus: Boolean): ImageVector = cache.getOrPut("$id/$s") {
        builder(id).apply {
            group(scaleX = 0.8f, scaleY = 0.8f) { copy(base.root) }
            path(stroke = ink, strokeLineWidth = 2.4f, strokeLineCap = if (s == IconStyle.FILLED) StrokeCap.Square else StrokeCap.Round) {
                moveTo(15.4f, 19.2f)
                lineTo(22.6f, 19.2f)
                if (plus) {
                    moveTo(19f, 15.6f)
                    lineTo(19f, 22.8f)
                }
            }
        }.build()
    }

    private fun ImageVector.Builder.copy(g: VectorGroup) {
        for (n in g) {
            when (n) {
                is VectorPath -> addPath(
                    pathData = n.pathData,
                    pathFillType = n.pathFillType,
                    name = n.name,
                    fill = n.fill,
                    fillAlpha = n.fillAlpha,
                    stroke = n.stroke,
                    strokeAlpha = n.strokeAlpha,
                    strokeLineWidth = n.strokeLineWidth,
                    strokeLineCap = n.strokeLineCap,
                    strokeLineJoin = n.strokeLineJoin,
                    strokeLineMiter = n.strokeLineMiter,
                    trimPathStart = n.trimPathStart,
                    trimPathEnd = n.trimPathEnd,
                    trimPathOffset = n.trimPathOffset,
                )
                is VectorGroup -> group(
                    name = n.name,
                    rotate = n.rotation,
                    pivotX = n.pivotX,
                    pivotY = n.pivotY,
                    scaleX = n.scaleX,
                    scaleY = n.scaleY,
                    translationX = n.translationX,
                    translationY = n.translationY,
                    clipPathData = n.clipPathData,
                ) { copy(n) }
            }
        }
    }
}

/** Biblioteca de iconos de la rueda (Material + los propios). */
object WheelIcons {
    val all: List<IconInfo> get() = iconList
    private val byId by lazy { iconList.associateBy { it.id } }

    fun info(id: String): IconInfo? = byId[id]

    fun vector(id: String, style: IconStyle): ImageVector? = materialIcon(id, style)

    /** Busca por nombre o palabra (sin importar acentos ni mayúsculas). */
    fun search(query: String, cat: IconCat? = null): List<IconInfo> {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        return iconList.filter { i ->
            (cat == null || i.cat == cat) &&
                words.all { w -> fold(i.name).contains(w) || fold(i.keywords).contains(w) || i.id.contains(w) }
        }
    }

    internal fun fold(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
}
