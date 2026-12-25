package com.dopler.tableta.settings

/** Qué hacen los dedos (aparte de los gestos de toques). */
enum class TouchMode(val label: String, val description: String) {
    NAVIGATION(
        "Gestos de navegación",
        "Dos o más dedos se envían a la PC para mover, girar y hacer zoom en el lienzo. Un solo dedo no hace nada, así la mano no deja marcas.",
    ),
    TOUCHSCREEN(
        "Pantalla táctil",
        "Los dedos tocan la PC como una pantalla táctil (un dedo también).",
    ),
    TOUCHPAD(
        "Touchpad",
        "Un dedo mueve el cursor, un toque es clic, mantener es clic derecho, dos dedos desplazan y pellizcar hace zoom.",
    ),
    GESTURES(
        "Solo gestos",
        "Los dedos solo sirven para los gestos de 2, 3 y 4 dedos.",
    ),
}

/** Qué hace el botón lateral del lápiz (S Pen). */
enum class SideButton(val label: String) {
    BARREL("Botón del lápiz (clic derecho en la mayoría de los programas)"),
    ERASER("Borrador mientras lo mantienes presionado"),
    KEYS("Mantener un atajo de teclado"),
    NONE("Nada"),
}

enum class AreaMode(val label: String, val description: String) {
    FULL("Toda la tableta", "Toda la pantalla de la tableta cubre el monitor (puede estirar un poco las proporciones)."),
    KEEP_ASPECT("Misma proporción que el monitor", "Usa solo la parte de la tableta con la proporción del monitor: los círculos salen redondos."),
}

/** Cómo se manda la pantalla de la PC a la tableta. */
enum class MirrorQuality(val label: String, val description: String, val scale: Float, val jpeg: Int) {
    FAST("Rápida", "Menos datos: lo más ágil por Wi-Fi (se ve un poco más suave).", 0.75f, 65),
    BALANCED("Equilibrada", "La nitidez de la tableta con muy poco retraso. Recomendada.", 1f, 80),
    SHARP("Nítida", "Más detalle en monitores 4K; mejor por cable USB o con Wi-Fi de 5 GHz.", 1.5f, 90),
}

enum class Orientation(val label: String, val androidValue: Int) {
    AUTO("Automática", -1),             // SCREEN_ORIENTATION_UNSPECIFIED
    LANDSCAPE("Horizontal", 0),          // SCREEN_ORIENTATION_LANDSCAPE
    LANDSCAPE_REVERSE("Horizontal (girada 180°)", 8),
    PORTRAIT("Vertical", 1),
    PORTRAIT_REVERSE("Vertical (girada 180°)", 9),
}

enum class Corner(val label: String) {
    NONE("Sin botón"),
    TOP_LEFT("Arriba a la izquierda"),
    TOP_RIGHT("Arriba a la derecha"),
    BOTTOM_LEFT("Abajo a la izquierda"),
    BOTTOM_RIGHT("Abajo a la derecha"),
}

/** Lo que hace un gesto de toques o un botón del menú. */
sealed class Action {
    object Undo : Action()
    object Redo : Action()
    /** Abre (o cierra) la rueda de 4 dedos. */
    object Menu : Action()
    /** Abre el menú de botones (la lista con nombres y los ajustes rápidos). */
    object Grid : Action()
    object None : Action()
    data class Keys(val chord: String) : Action()
    data class Hold(val chord: String) : Action()
    object EraserToggle : Action()
    object TouchToggle : Action()
    object NextMonitor : Action()
    object MirrorToggle : Action()
    object OpenSettings : Action()
    object Disconnect : Action()

    /** Texto para guardar en preferencias o JSON. */
    fun encode(): String = when (this) {
        Undo -> "undo"
        Redo -> "redo"
        Menu -> "menu"
        Grid -> "grid"
        None -> "none"
        is Keys -> "keys:$chord"
        is Hold -> "hold:$chord"
        EraserToggle -> "eraser"
        TouchToggle -> "touch"
        NextMonitor -> "monitor"
        MirrorToggle -> "mirror"
        OpenSettings -> "settings"
        Disconnect -> "disconnect"
    }

    companion object {
        fun decode(s: String?): Action = when {
            s == null -> None
            s == "undo" -> Undo
            s == "redo" -> Redo
            s == "menu" -> Menu
            s == "grid" -> Grid
            s == "eraser" -> EraserToggle
            s == "touch" -> TouchToggle
            s == "monitor" -> NextMonitor
            s == "mirror" -> MirrorToggle
            s == "settings" -> OpenSettings
            s == "disconnect" -> Disconnect
            s.startsWith("keys:") && s.length > 5 -> Keys(s.substring(5))
            s.startsWith("hold:") && s.length > 5 -> Hold(s.substring(5))
            else -> None
        }
    }
}
