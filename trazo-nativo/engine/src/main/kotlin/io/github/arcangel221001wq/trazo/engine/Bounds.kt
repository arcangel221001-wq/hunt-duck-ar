package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/** Canal de una textura que se mira al buscar dónde hay algo. */
internal enum class Channel(val index: Int) { RED(0), ALPHA(3) }

/** Lado de los bloques que resume cada pasada. */
private const val BLOCK = 8
/** Hasta este tamaño sale más barato leer la imagen entera. */
private const val SMALL = 256 * 256

/**
 * La caja exacta de los píxeles que tienen algo en el canal [ch], o null si no hay ninguno.
 *
 * Traer una capa de 4096 × 4096 a la CPU son 64 MB y se nota. Aquí la GPU la resume dos veces (cada píxel del resumen dice si
 * hay algo en un bloque de 8 × 8), se lee ese resumen chico y después solo las cuatro franjas donde pueden estar los bordes.
 */
internal fun Gfx.boundsOf(t: Tex, ch: Channel): IRect? {
    if (t.w * t.h <= SMALL) return scan(t, t.full, ch)
    val cells = scope {
        val a = tex((t.w + BLOCK - 1) / BLOCK, (t.h + BLOCK - 1) / BLOCK, TexFmt.R8)
        val b = tex((a.w + BLOCK - 1) / BLOCK, (a.h + BLOCK - 1) / BLOCK, TexFmt.R8)
        summarize(t, a, ch); summarize(a, b, Channel.RED)
        scan(b, b.full, Channel.RED)
    } ?: return null
    val s = BLOCK * BLOCK
    val box = IRect(cells.x0 * s, cells.y0 * s, cells.x1 * s, cells.y1 * s).clip(t.w, t.h)
    if (box.w * box.h <= SMALL) return scan(t, box, ch)
    // en cada franja hay algo seguro: es el borde de la fila o columna de bloques más alejada
    val left = scan(t, box.copy(x1 = min(box.x1, box.x0 + s)), ch)!!
    val top = scan(t, box.copy(y1 = min(box.y1, box.y0 + s)), ch)!!
    val right = scan(t, box.copy(x0 = max(box.x0, (cells.x1 - 1) * s)), ch)!!
    val bottom = scan(t, box.copy(y0 = max(box.y0, (cells.y1 - 1) * s)), ch)!!
    return IRect(left.x0, top.y0, right.x1, bottom.y1)
}

private fun Gfx.summarize(src: Tex, dst: Tex, ch: Channel) {
    dst.target(); noBlend()
    val p = any.use()
    sampler(p, "u_tex", 0, src)
    p.f4("u_ch", if (ch == Channel.RED) 1f else 0f, 0f, 0f, if (ch == Channel.ALPHA) 1f else 0f)
    fullPass(p, dst)
}

/** Lee [r] de la GPU y busca la caja de lo que tiene algo (en coordenadas de la imagen entera). */
private fun scan(t: Tex, r: IRect, ch: Channel): IRect? = scan(t.read(r), r, ch)

internal fun scan(px: ByteBuffer, r: IRect, ch: Channel): IRect? {
    var x0 = r.w; var y0 = r.h; var x1 = -1; var y1 = -1
    var i = ch.index
    for (y in 0 until r.h) for (x in 0 until r.w) {
        if (px.get(i).toInt() != 0) {
            if (x < x0) x0 = x
            if (x > x1) x1 = x
            if (y0 > y) y0 = y
            y1 = y
        }
        i += 4
    }
    return if (x1 < 0) null else IRect(r.x0 + x0, r.y0 + y0, r.x0 + x1 + 1, r.y0 + y1 + 1)
}
