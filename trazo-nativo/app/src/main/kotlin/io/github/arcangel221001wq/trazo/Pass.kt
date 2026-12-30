package io.github.arcangel221001wq.trazo

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * El mismo dibujo en las dos versiones: cuál es ([id]) y sus marcas, de la más vieja a la última.
 *
 * Un dibujo que pasa de una versión a la otra tiene el mismo id en las dos galerías: al volver se actualiza el que ya estaba, en vez
 * de quedar una copia más. Para que eso nunca borre nada, cada vez que pasa con cambios lleva una marca nueva, y cada copia recuerda
 * las marcas por las que pasó. Con ellas se sabe si la copia de aquí es la de antes (se reemplaza), si es la misma o siguió desde
 * ella (se abre la de aquí), o si cada una cambió por su lado (se conservan las dos). La página de la versión completa lleva las
 * suyas de la misma manera.
 */
internal class Pass(val id: String, val marks: List<String>) {
    /** La marca de lo que tenía el dibujo la última vez que pasó. */
    val last get() = marks.last()

    /** Otro paso, con cambios: lleva la marca [mark]. */
    fun next(mark: String) = Pass(id, (marks + mark).takeLast(MAX))

    /** Como va escrito en doc.json y en el .trazo que pasa de una versión a la otra (los que se exportan no lo llevan). */
    override fun toString() = id + ":" + marks.joinToString(",")

    companion object {
        /** El campo con las marcas y, en doc.json, el que dice qué tenía el dibujo en la última ([contentSum]). */
        const val KEY = "passes"
        const val SUM = "passSum"
        /** Cuántas marcas se recuerdan. */
        private const val MAX = 30
        private val ID = Regex("[0-9a-z]{6,40}")

        /** Un dibujo que todavía no había pasado. null si su id no sirve en la otra versión. */
        fun first(id: String, mark: String): Pass? = if (ID.matches(id)) Pass(id, listOf(mark)) else null

        /** Lo que dice [text]; null si no dice nada válido. */
        fun of(text: String?): Pass? {
            val (id, marks) = text?.split(':', limit = 2)?.takeIf { it.size == 2 } ?: return null
            val l = marks.split(',')
            return if (ID.matches(id) && l.all(ID::matches)) Pass(id, l.takeLast(MAX)) else null
        }
    }
}

/**
 * Un resumen de lo que tiene un dibujo guardado ([doc], su doc.json): cambia con cualquier cambio del dibujo. La vista, la capa
 * activa, el cuadro que se está viendo, las fechas y los números de las capas (cambian al volver a abrirlo) no cuentan. Los píxeles,
 * sí: una capa que cambia pasa a otro archivo.
 */
internal fun contentSum(doc: JSONObject): String {
    val out = StringBuilder()
    fun add(v: Any?, skip: Set<String>) {
        when (v) {
            is JSONObject -> {
                out.append('{')
                for (k in v.keys().asSequence().filter { it !in skip }.sorted()) {
                    out.append(JSONObject.quote(k)).append(':')
                    add(v.get(k), if (k == "layers") setOf("id") else emptySet())
                    out.append(',')
                }
                out.append('}')
            }
            is JSONArray -> { out.append('['); for (i in 0 until v.length()) { add(v.get(i), skip); out.append(',') }; out.append(']') }
            is String -> out.append(JSONObject.quote(v))
            else -> out.append(v)
        }
    }
    // (escrito y vuelto a leer: así da lo mismo desde el disco que recién armado)
    add(JSONObject(doc.toString()), setOf("updated", "view", "cur", Store.FRAME, Pass.KEY, Pass.SUM))
    return MessageDigest.getInstance("SHA-256").digest(out.toString().toByteArray()).joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }.take(32)
}
