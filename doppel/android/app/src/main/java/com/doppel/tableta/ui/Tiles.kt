package com.doppel.tableta.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * Cuadrícula de fichas con filas parejas: las fichas de una fila miden lo
 * mismo de alto aunque una tenga más texto, y nunca hay menos de [minColumns]
 * columnas (en un teléfono, dos en vez de una sola muy larga). Se desliza por
 * dentro si no cabe. No es perezosa: es para menús de unas decenas de fichas.
 *
 * [tile] recibe el ancho de cada ficha (para acomodar su texto) y el
 * Modifier que la hace llenar su lugar en la fila.
 */
@Composable
fun <T> TileGrid(
    items: List<T>,
    minCellWidth: Dp,
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    minColumns: Int = 2,
    background: Color = Panel,
    tile: @Composable (item: T, width: Dp, modifier: Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val columns = maxOf(minColumns, ((maxWidth + spacing) / (minCellWidth + spacing)).toInt())
        val width = (maxWidth - spacing * (columns - 1)) / columns
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().fadingEdges(scroll, background).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            for (row in items.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    for (item in row) tile(item, width, Modifier.weight(1f).fillMaxHeight())
                    // La última fila, aunque esté incompleta, con fichas del mismo ancho.
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * Un degradado al color del fondo en el borde de arriba o de abajo mientras
 * haya más fichas por ese lado: así se nota que la lista sigue y se desliza.
 */
private fun Modifier.fadingEdges(scroll: ScrollState, color: Color) = drawWithContent {
    drawContent()
    val h = 36.dp.toPx().coerceAtMost(size.height / 3f)
    if (scroll.canScrollBackward) {
        drawRect(Brush.verticalGradient(listOf(color, Color.Transparent), startY = 0f, endY = h), size = Size(size.width, h))
    }
    if (scroll.canScrollForward) {
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, color), startY = size.height - h, endY = size.height),
            topLeft = Offset(0f, size.height - h),
            size = Size(size.width, h),
        )
    }
}

/**
 * Un nombre corto (de una ficha) que no parte palabras a la mitad: si su
 * palabra más larga no cabe en [width], la letra se achica lo justo, hasta
 * [minFontSize]. Las frases se reparten en líneas por los espacios, como
 * siempre, y lo que no cabe en [maxLines] termina en «…».
 */
@Composable
fun FitText(
    text: String,
    width: Dp,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    color: Color = Color.Unspecified,
    maxLines: Int = 2,
    minFontSize: TextUnit = 12.sp,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight))
    val scale = remember(text, width, style, density) {
        val room = with(density) { width.toPx() }
        val words = text.split(' ', '\n').filter { it.isNotEmpty() }
        fun widest(k: Float): Int {
            val s = style.copy(fontSize = fontSize * k)
            return words.maxOfOrNull { measurer.measure(it, s, maxLines = 1, softWrap = false).size.width } ?: 0
        }
        val least = (minFontSize.value / fontSize.value).coerceAtMost(1f)
        val full = widest(1f)
        if (full <= room || full == 0) {
            1f
        } else {
            // El ancho crece casi en proporción con la letra; se comprueba por el redondeo de los píxeles.
            var k = (room / full).coerceIn(least, 1f)
            while (k > least && widest(k) > room) k = (k - 0.02f).coerceAtLeast(least)
            k
        }
    }
    Text(
        text,
        modifier,
        color = color,
        fontSize = fontSize * scale,
        lineHeight = if (lineHeight.isSpecified) lineHeight * scale else lineHeight,
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
