package com.doppel.tableta.license

/**
 * La prueba gratis: dura [LENGTH_MS] desde la primera vez que la tableta se
 * conecta a una PC. Sin Android, para poder probarla sola.
 *
 * Atrasar el reloj no la alarga: el tiempo que cuenta es el más adelantado que
 * se ha visto ([latestSeenMs]). Y si el reloj está más de [CLOCK_SLACK_MS] por
 * detrás de lo ya visto (alguien lo adelantó para empezar la prueba «en el
 * futuro» y luego lo regresó), la prueba se da por terminada mientras siga así.
 */
data class Trial(val firstConnectionMs: Long = 0L, val latestSeenMs: Long = 0L) {

    /** Ya empezó (hubo una primera conexión). */
    val started: Boolean get() = firstConnectionMs > 0L

    /** Lo que queda de prueba, de 0 a [LENGTH_MS]; completa si aún no empieza. */
    fun remainingMs(nowMs: Long): Long {
        if (!started) return LENGTH_MS
        if (nowMs < latestSeenMs - CLOCK_SLACK_MS) return 0L
        val now = maxOf(nowMs, latestSeenMs)
        return (firstConnectionMs + LENGTH_MS - now).coerceIn(0L, LENGTH_MS)
    }

    fun expired(nowMs: Long): Boolean = started && remainingMs(nowMs) == 0L

    /** Se conectó a una PC: la primera vez, la prueba empieza ahora. */
    fun connected(nowMs: Long): Trial = if (!started) Trial(nowMs, nowMs) else seen(nowMs)

    /** Recuerda la hora más adelantada vista (solo cuenta con la prueba en marcha). */
    fun seen(nowMs: Long): Trial = if (started && nowMs > latestSeenMs) copy(latestSeenMs = nowMs) else this

    companion object {
        const val LENGTH_MS = 3L * 24 * 60 * 60 * 1000
        const val CLOCK_SLACK_MS = 24L * 60 * 60 * 1000
    }
}

/** «2 días y 5 horas», «5 horas y 12 minutos», «12 minutos», «menos de un minuto». */
fun remainingText(ms: Long): String {
    val minutes = ms / 60_000
    val days = minutes / (24 * 60)
    val hours = (minutes / 60) % 24
    val mins = minutes % 60
    fun n(v: Long, one: String, many: String) = if (v == 1L) "1 $one" else "$v $many"
    return when {
        days > 0 && hours > 0 -> "${n(days, "día", "días")} y ${n(hours, "hora", "horas")}"
        days > 0 -> n(days, "día", "días")
        hours > 0 && mins > 0 -> "${n(hours, "hora", "horas")} y ${n(mins, "minuto", "minutos")}"
        hours > 0 -> n(hours, "hora", "horas")
        mins > 0 -> n(mins, "minuto", "minutos")
        else -> "menos de un minuto"
    }
}
