package io.github.arcangel221001wq.trazo

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

/** Lo que se elige y se recuerda la próxima vez (el archivo de preferencias «trazo», que también usa la versión completa). */
class Prefs(ctx: Context) {
    private val file = ctx.getSharedPreferences("trazo", Context.MODE_PRIVATE)

    /** Un valor de otro tipo (de una versión vieja) cuenta como si no estuviera. */
    private inline fun <T> or(d: T, read: () -> T): T = try { read() } catch (e: ClassCastException) { d }

    operator fun get(k: String, d: String): String = or(d) { file.getString(k, d) ?: d }
    operator fun get(k: String, d: Boolean): Boolean = or(d) { file.getBoolean(k, d) }
    operator fun get(k: String, d: Int): Int = or(d) { file.getInt(k, d) }
    operator fun get(k: String, d: Float): Float = or(d) { file.getFloat(k, d) }.let { if (it.isFinite()) it else d }

    operator fun set(k: String, v: Any) {
        val e = file.edit()
        when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Float -> e.putFloat(k, v)
            else -> throw IllegalArgumentException(k)
        }
        e.apply()
    }

    // ---------- estados de la interfaz que se guardan solos al cambiar ----------

    fun state(k: String, d: String) = Saved(get(k, d)) { set(k, it) }
    fun state(k: String, d: Boolean) = Saved(get(k, d)) { set(k, it) }
    fun state(k: String, d: Int) = Saved(get(k, d)) { set(k, it) }
    fun state(k: String, d: Float) = Saved(get(k, d)) { set(k, it) }

    /** Un estado de Compose que además pasa cada valor nuevo a [save]. */
    class Saved<T : Any> internal constructor(first: T, private val save: (T) -> Unit) : MutableState<T> {
        private val now = mutableStateOf(first)
        override var value: T
            get() = now.value
            set(v) { if (v != now.value) { now.value = v; save(v) } }
        override fun component1() = value
        override fun component2(): (T) -> Unit = { value = it }
    }
}
