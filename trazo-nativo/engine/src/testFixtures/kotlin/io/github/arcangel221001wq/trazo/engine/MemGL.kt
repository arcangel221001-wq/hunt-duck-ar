package io.github.arcangel221001wq.trazo.engine

/**
 * Lleva la cuenta de la memoria de las texturas (para encontrar las que se pierden) y, con un [limit], contesta como una GPU que
 * se quedó sin memoria.
 */
class MemGL(private val d: GL) : GL by d {
    var limit = Long.MAX_VALUE
    var used = 0L
        private set
    val textures get() = sizes.size
    /** Cuántas veces no hubo memoria, y cuántas se leyeron píxeles de la GPU. */
    var denied = 0
        private set
    var reads = 0
        private set

    private val sizes = HashMap<Int, Long>()
    private val bound = IntArray(32)
    private var unit = 0
    private var error = 0

    override fun activeTexture(unit: Int) { this.unit = unit - GL.TEXTURE0; d.activeTexture(unit) }
    override fun bindTexture(target: Int, id: Int) { bound[unit] = id; d.bindTexture(target, id) }
    override fun texStorage2D(target: Int, levels: Int, internalFormat: Int, w: Int, h: Int) {
        val bpp = when (internalFormat) { GL.R8 -> 1; GL.R16F, GL.RGB565 -> 2; GL.RGBA16F -> 8; else -> 4 }
        val n = w.toLong() * h * bpp * (if (levels > 1) 4 else 3) / 3
        if (used + n > limit) { denied++; error = GL.OUT_OF_MEMORY; return }
        d.texStorage2D(target, levels, internalFormat, w, h)
        sizes[bound[unit]] = n; used += n
    }
    override fun deleteTexture(id: Int) { used -= sizes.remove(id) ?: 0L; d.deleteTexture(id) }
    override fun getError(): Int { val e = error; error = 0; return if (e != 0) e else d.getError() }
    override fun readPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, dst: java.nio.ByteBuffer) { reads++; d.readPixels(x, y, w, h, format, type, dst) }
}
