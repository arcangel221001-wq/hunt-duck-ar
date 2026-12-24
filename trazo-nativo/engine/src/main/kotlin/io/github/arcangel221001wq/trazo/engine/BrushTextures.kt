package io.github.arcangel221001wq.trazo.engine

/**
 * Las texturas de las puntas y de los granos de los pinceles. Se cargan la primera vez que hacen falta, y las que hace más que
 * no se usan se sueltan: con cientos de pinceles importados no entran todas.
 */
internal class BrushTextures(private val g: Gfx, private val inUse: (Tex) -> Boolean) {
    /**
     * De dónde sacar una punta o un grano «img:…» que la app no subió con [setTip] o [setGrain] (los lee del disco cuando hacen
     * falta).
     */
    @Volatile var tipSource: ((String) -> Pair<Int, ByteArray>?)? = null
    @Volatile var grainSource: ((String) -> Abr.Gray?)? = null

    private inner class Shelf<T>(private val max: Int, private val find: (String) -> T?, private val load: (T) -> Tex?) {
        private val images = HashMap<String, T>()
        private val loaded = LinkedHashMap<String, Tex>(32, .75f, true)

        fun put(key: String, img: T) { drop(key); images[key] = img }
        fun drop(key: String) { images.remove(key); loaded.remove(key)?.let(::retire) }

        fun texture(key: String): Tex? {
            loaded[key]?.let { return it }
            val t = (images[key] ?: find(key))?.let(load) ?: return null
            loaded[key] = t
            val it = loaded.entries.iterator()
            while (loaded.size > max && it.hasNext()) {
                val e = it.next()
                if (e.value === t || inUse(e.value)) continue
                e.value.release(); it.remove()
            }
            return t
        }

        fun release() { loaded.values.forEach { it.release() }; loaded.clear() }
    }

    private val tips = Shelf<Pair<Int, ByteArray>>(48,
        { key -> Tips.make(key)?.let { Tips.N to it } ?: tipSource?.let { read -> runCatching { read(key) }.getOrNull() } },
        { (n, a) -> if (n > 0 && a.size >= n * n) g.byteTex(n, n, a, mips = true) else null })

    private val grains = Shelf<Abr.Gray>(12,
        { key -> grainSource?.let { read -> runCatching { read(key) }.getOrNull() } },
        { i -> if (i.w > 1 && i.h > 1 && i.px.size >= i.w * i.h) g.byteTex(i.w, i.h, i.px).also { it.repeat() } else null })

    /** Las que se cambiaron o se borraron mientras un trazo las estaba usando: se sueltan en cuanto se pueda. */
    private val retired = ArrayList<Tex>()

    private fun retire(t: Tex) {
        val it = retired.iterator()
        while (it.hasNext()) { val old = it.next(); if (!inUse(old)) { old.release(); it.remove() } }
        if (inUse(t)) retired.add(t) else t.release()
    }

    fun setTip(key: String, n: Int, alpha: ByteArray) { require(alpha.size >= n * n); tips.put(key, n to alpha) }
    fun dropTip(key: String) = tips.drop(key)
    fun setGrain(key: String, img: Abr.Gray) { require(img.px.size >= img.w * img.h); grains.put(key, img) }
    fun dropGrain(key: String) = grains.drop(key)

    /** La punta [key], con mipmaps. null si es la redonda, o si no se encuentra (entonces se pinta redonda). */
    fun tip(key: String): Tex? = if (key.isEmpty()) null else tips.texture(key)

    /** El grano del pincel [s]: el suyo (si tiene y se encuentra) o el del papel. null si no usa grano. */
    fun grain(s: BrushSettings): Tex? = when {
        s.grain <= 0f -> null
        s.grainImg.isEmpty() -> g.grain
        else -> grains.texture(s.grainImg) ?: g.grain
    }

    fun release() { tips.release(); grains.release(); retired.forEach { it.release() }; retired.clear() }
}

/** La app sube una punta importada: alfa [n] × [n], fila 0 arriba. */
fun Engine.setTipImage(key: String, n: Int, alpha: ByteArray) = textures.setTip(key, n, alpha)
fun Engine.dropTip(key: String) = textures.dropTip(key)
/** La app sube un grano propio (gris; lo claro deja pasar la tinta; se repite). */
fun Engine.setGrainImage(key: String, img: Abr.Gray) = textures.setGrain(key, img)
fun Engine.dropGrain(key: String) = textures.dropGrain(key)

/** De dónde lee el motor las puntas y los granos importados que no están cargados. Se llaman en el hilo de dibujo. */
var Engine.tipSource: ((String) -> Pair<Int, ByteArray>?)?
    get() = textures.tipSource
    set(v) { textures.tipSource = v }
var Engine.grainSource: ((String) -> Abr.Gray?)?
    get() = textures.grainSource
    set(v) { textures.grainSource = v }
