package io.github.arcangel221001wq.trazo.engine

/**
 * Una edición de una capa que se ve en vivo antes de aplicarse: un ajuste, transformar o licuar. Hay una a la vez
 * ([Engine.live]); mientras dura, la capa se muestra con [shown] y sus píxeles de verdad no cambian.
 */
internal interface LiveEdit {
    val layer: Layer?
    val shown: Tex?

    /** Termina: con [apply] entra a la capa (un paso del historial); si no, queda como estaba. */
    fun end(apply: Boolean)
}
