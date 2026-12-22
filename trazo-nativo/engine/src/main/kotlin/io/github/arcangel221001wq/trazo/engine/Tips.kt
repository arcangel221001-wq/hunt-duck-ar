package io.github.arcangel221001wq.trazo.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Formas de punta con imagen: las de fábrica (se dibujan aquí, en la CPU, la primera vez) y las que importa la app
 * («img:…», las sube con [Engine.setTipImage]). Una punta es un alfa cuadrado, fila 0 arriba; el centro de la estampa es
 * el centro de la imagen y el eje x de la imagen sigue al giro de la punta (con «seguir el trazo», la dirección del trazo).
 */
object Tips {
    /** Lado de las puntas de fábrica. */
    const val N = 128
    /** Lado de las puntas importadas. */
    const val IMPORT = 256

    /** Las de fábrica: id y nombre. "" es la redonda de siempre (no es imagen: usa la dureza). */
    val builtin: List<Pair<String, String>> = listOf(
        "" to "Redonda", "sq" to "Cuadrada", "tiza" to "Tiza", "carbon" to "Carbón", "salpic" to "Salpicadura",
        "cerdas" to "Cerdas", "hoja" to "Hoja", "estrella" to "Estrella",
    )

    fun name(key: String) = builtin.firstOrNull { it.first == key }?.second ?: "Imagen propia"
    fun isBuiltin(key: String) = builtin.any { it.first == key }

    private val cache = HashMap<String, ByteArray>()

    /** Alfa (N × N, fila 0 arriba) de una punta de fábrica, o null si [key] no es una. */
    @Synchronized
    fun make(key: String): ByteArray? {
        cache[key]?.let { return it }
        val f: (Double, Double) -> Double = when (key) {
            "sq" -> { x, y -> if (abs(x) <= .76 && abs(y) <= .76) 1.0 else 0.0 }
            "tiza" -> ::chalk
            "carbon" -> ::charcoal
            "salpic" -> splatter()
            "cerdas" -> bristles()
            "hoja" -> ::leaf
            "estrella" -> ::star
            else -> return null
        }
        return render(f).also { cache[key] = it }
    }

    /** Cada píxel con 4 × 4 muestras (bordes suaves) y 2 px de margen vacío alrededor. */
    private fun render(f: (Double, Double) -> Double): ByteArray {
        val out = ByteArray(N * N)
        val k = (N - 4.0) / 2.0
        for (py in 0 until N) for (px in 0 until N) {
            var acc = 0.0
            for (sy in 0 until 4) for (sx in 0 until 4) {
                val x = (px + (sx + .5) / 4 - N / 2.0) / k
                val y = (py + (sy + .5) / 4 - N / 2.0) / k
                acc += f(x, y).coerceIn(0.0, 1.0)
            }
            out[py * N + px] = (acc / 16 * 255 + .5).toInt().coerceIn(0, 255).toByte()
        }
        return out
    }

    // ---------- ruido ----------

    private fun hash(ix: Int, iy: Int, s: Int): Double {
        var h = ix * 374761393 + iy * 668265263 + s * 982451653
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215.0
    }

    private fun vnoise(x: Double, y: Double, s: Int): Double {
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val u = fx * fx * (3 - 2 * fx); val v = fy * fy * (3 - 2 * fy)
        val a = hash(ix, iy, s); val b = hash(ix + 1, iy, s); val c = hash(ix, iy + 1, s); val d = hash(ix + 1, iy + 1, s)
        return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
    }

    private fun fbm(x: Double, y: Double, s: Int): Double {
        var t = 0.0; var amp = .5; var f = 1.0
        for (i in 0 until 4) { t += amp * vnoise(x * f, y * f, s + i); amp *= .5; f *= 2.0 }
        return t / .9375
    }

    private fun smooth(a: Double, b: Double, x: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

    // ---------- formas ----------

    /** Tiza: borde irregular y huecos del grano. */
    private fun chalk(x: Double, y: Double): Double {
        val r = hypot(x, y); val a = atan2(y, x)
        val edge = .8 + .16 * (fbm(cos(a) * 2.2 + 3, sin(a) * 2.2 + 3, 7) - .5)
        if (r > edge) return 0.0
        return smooth(.32, .58, fbm(x * 5 + 11, y * 5 + 4, 3))
    }

    /** Carbón: mancha irregular, más llena en el centro. */
    private fun charcoal(x: Double, y: Double): Double {
        val r = hypot(x, y); val a = atan2(y, x)
        val edge = .72 + .24 * (fbm(cos(a) * 1.7 + 8, sin(a) * 1.7 + 1, 21) - .5)
        if (r > edge) return 0.0
        val tex = fbm(x * 7 + 2, y * 7 + 9, 13)
        return (.5 + .6 * tex - .35 * (r / edge)).coerceIn(0.0, 1.0)
    }

    /** Salpicadura: una mancha y gotas alrededor. */
    private fun splatter(): (Double, Double) -> Double {
        val rnd = java.util.Random(5)
        val drops = ArrayList<DoubleArray>()
        drops.add(doubleArrayOf(0.0, 0.0, .34))
        repeat(16) {
            val a = rnd.nextDouble() * 2 * PI; val d = .32 + rnd.nextDouble() * .58
            drops.add(doubleArrayOf(cos(a) * d, sin(a) * d, .035 + rnd.nextDouble() * (.14 - d * .1)))
        }
        return { x, y -> if (drops.any { hypot(x - it[0], y - it[1]) <= it[2] }) 1.0 else 0.0 }
    }

    /** Cerdas: puntos en fila a lo ancho (con «seguir el trazo» dejan líneas paralelas). */
    private fun bristles(): (Double, Double) -> Double {
        val rnd = java.util.Random(9)
        val n = 15
        val dots = List(n) { i ->
            doubleArrayOf((rnd.nextDouble() - .5) * .3, -.84 + 1.68 * i / (n - 1) + (rnd.nextDouble() - .5) * .05,
                .028 + rnd.nextDouble() * .036, .5 + rnd.nextDouble() * .5)
        }
        return { x, y -> var v = 0.0; for (d in dots) if (hypot(x - d[0], y - d[1]) <= d[2]) v = max(v, d[3]); v }
    }

    /** Hoja: dos arcos que se juntan en punta, a lo largo del eje x. */
    private fun leaf(x: Double, y: Double): Double {
        val u = x / .94
        if (abs(u) >= 1) return 0.0
        val half = .4 * (1 - u * u) * (1 + .12 * u)
        if (abs(y) > half) return 0.0
        // la vena del medio, un poco más clara
        return if (abs(y) < .03 && abs(u) < .85) .7 else 1.0
    }

    /** Estrella de cinco puntas, con una punta hacia arriba. */
    private val starPts = List(10) { i ->
        val a = -PI / 2 + i * PI / 5; val r = if (i % 2 == 0) .97 else .4
        doubleArrayOf(cos(a) * r, sin(a) * r)
    }

    private fun star(x: Double, y: Double): Double {
        var c = false
        for (i in starPts.indices) {
            val a = starPts[i]; val b = starPts[(i + 1) % starPts.size]
            if ((a[1] > y) != (b[1] > y) && x < a[0] + (y - a[1]) / (b[1] - a[1]) * (b[0] - a[0])) c = !c
        }
        return if (c) 1.0 else 0.0
    }
}
