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
    object Menu : Action()
    object None : Action()
    data class Keys(val chord: String) : Action()
    data class Hold(val chord: String) : Action()
    object EraserToggle : Action()
    object TouchToggle : Action()
    object NextMonitor : Action()
    object OpenSettings : Action()
    object Disconnect : Action()

    /** Texto para guardar en preferencias o JSON. */
    fun encode(): String = when (this) {
        Undo -> "undo"
        Redo -> "redo"
        Menu -> "menu"
        None -> "none"
        is Keys -> "keys:$chord"
        is Hold -> "hold:$chord"
        EraserToggle -> "eraser"
        TouchToggle -> "touch"
        NextMonitor -> "monitor"
        OpenSettings -> "settings"
        Disconnect -> "disconnect"
    }

    companion object {
        fun decode(s: String?): Action = when {
            s == null -> None
            s == "undo" -> Undo
            s == "redo" -> Redo
            s == "menu" -> Menu
            s == "eraser" -> EraserToggle
            s == "touch" -> TouchToggle
            s == "monitor" -> NextMonitor
            s == "settings" -> OpenSettings
            s == "disconnect" -> Disconnect
            s.startsWith("keys:") && s.length > 5 -> Keys(s.substring(5))
            s.startsWith("hold:") && s.length > 5 -> Hold(s.substring(5))
            else -> None
        }
    }
}
