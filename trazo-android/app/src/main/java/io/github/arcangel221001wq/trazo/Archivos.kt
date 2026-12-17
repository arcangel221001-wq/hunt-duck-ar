package io.github.arcangel221001wq.trazo

/** Dónde termina un archivo que la página exporta. */
enum class Destino { IMAGENES, DESCARGAS }

/** Reglas sobre nombres y tipos de archivo. No usan Android: se prueban en la JVM. */
object Archivos {
    private const val MAX_NOMBRE = 120
    private val PROHIBIDOS = Regex("[\\p{Cntrl}/\\\\:*?\"<>|]+")
    private val ESPACIOS = Regex("\\s+")
    private val IMAGENES = mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
    )

    fun extension(nombre: String): String = nombre.substringAfterLast('.', "").lowercase()

    /** Un nombre de archivo válido: sin carpetas ni caracteres reservados, nunca vacío. */
    fun nombreSeguro(nombre: String): String {
        val limpio = nombre.replace(PROHIBIDOS, " ").replace(ESPACIOS, " ").trim().trimStart('.', ' ')
        if (limpio.isEmpty()) return "trazo"
        if (limpio.length <= MAX_NOMBRE) return limpio
        val ext = limpio.substringAfterLast('.', "").let { if (it.length in 1..10) ".$it" else "" }
        return limpio.take(MAX_NOMBRE - ext.length).trimEnd() + ext
    }

    /**
     * Tipo MIME según la extensión. Lo que no es imagen (.trazo, el modelo 3D .glb) viaja como binario:
     * así Android no le agrega otra extensión al guardarlo.
     */
    fun mime(nombre: String): String = IMAGENES[extension(nombre)] ?: "application/octet-stream"

    fun destino(nombre: String): Destino =
        if (extension(nombre) in IMAGENES) Destino.IMAGENES else Destino.DESCARGAS

    /** Qué mostrar en el selector de archivos según el atributo accept de la página. */
    fun tipoSelector(aceptados: Array<String>?): String {
        val tipos = aceptados.orEmpty()
            .flatMap { it.split(',') }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val soloImagenes = tipos.isNotEmpty() && tipos.all {
            it.startsWith("image/") || (it.startsWith('.') && it.drop(1) in IMAGENES)
        }
        return if (soloImagenes) "image/*" else "*/*"
    }
}
