package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Los íconos de la versión web: trazos sobre una cuadrícula de 24 × 24, grosor 1.8, puntas redondas. */
object Ic {
    val paths: Map<String, String> = mapOf(
        "addl" to "M10 4.1L3 8l9 5 4.5-2.5M3 12.5l9 5 9-5M3 17l9 5 9-5M18 2v6M15 5h6",
        "air" to "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0M5 12h.01M19 12h.01M12 5h.01M12 19h.01M7 7h.01M17 7h.01M7 17h.01M17 17h.01",
        "back" to "M15 5l-7 7 7 7",
        "blur" to "M12 3s6 6.5 6 11a6 6 0 0 1-12 0c0-4.5 6-11 6-11z",
        "brush" to "M19.4 3.6a1.5 1.5 0 0 1 2.1 2.1L13 14.2 10.8 12zM10 13.2c-2.4 0-4 1.6-4 3.8 0 1.4-.8 2.4-2.5 3 3.4 1.4 8.4.6 8.6-4.3",
        "bucket" to "M11 4l8 8-6.5 6.5a2 2 0 0 1-2.8 0L4.5 13.3a2 2 0 0 1 0-2.8zM4.6 12H19M20 15.5s-1.6 2-1.6 3.1a1.6 1.6 0 0 0 3.2 0c0-1.1-1.6-3.1-1.6-3.1z",
        "burn" to "M6 20.5c0-5.5 2.4-8.5 6-8.5s6 3 6 8.5M9 12V7.5a1.5 1.5 0 0 1 3 0V12M12 8.5V5.5a1.5 1.5 0 0 1 3 0V12",
        "check" to "M5 12.5l4.5 4.5L19 7",
        "chev" to "M6 9l6 6 6-6",
        "clear" to "M5 5h14v14H5zM5 19 19 5",
        "clip" to "M7 4v9a3 3 0 0 0 3 3h9M15 12l4 4-4 4",
        "close" to "M6 6l12 12M18 6 6 18",
        "crop" to "M6 2v16h16M2 6h16v16",
        "cube" to "M12 3.2 19.6 7.6v8.8L12 20.8l-7.6-4.4V7.6zM4.4 7.6 12 12l7.6-4.4M12 12v8.8",
        "dn" to "M12 5v14M6 13l6 6 6-6",
        "dodge" to "M12 13v8M12 3a5 5 0 1 0 0 10a5 5 0 1 0 0-10z",
        "down" to "M12 4v11M7 10l5 5 5-5M5 20h14",
        "dup" to "M9 9h11v11H9zM5 15H4V4h11v1",
        "eraser" to "M8 20h12M5.2 15.6l9.2-9.2a2 2 0 0 1 2.8 0l2.4 2.4a2 2 0 0 1 0 2.8L12 19.2H8.8zM9.6 11.2l4.8 4.8",
        "eye" to "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12zM9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0",
        "eyeoff" to "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12zM9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0M3 3l18 18",
        "fell" to "M12 5c4.4 0 8.5 3.1 8.5 7s-4.1 7-8.5 7-8.5-3.1-8.5-7 4.1-7 8.5-7z",
        "fline" to "M5 19L19 5",
        "flip" to "M12 3v18M9 7l-5 5 5 5zM15 7l5 5-5 5z",
        "folder" to "M3.5 7A1.5 1.5 0 0 1 5 5.5h4.4l2 2.5H19a1.5 1.5 0 0 1 1.5 1.5v8.5A1.5 1.5 0 0 1 19 19.5H5A1.5 1.5 0 0 1 3.5 18z",
        "fpoli" to "M12 3l8.5 6.2-3.2 10H6.7L3.5 9.2z",
        "frect" to "M4 6h16v12H4z",
        "full" to "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5",
        "fvert" to "M4.5 17.5L9 6.5l6 9 4.5-8M4.5 15.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM9 4.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM15 13.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM19.5 5.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8z",
        "fx" to "M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5L18 18M6 18l2.5-2.5M15.5 8.5L18 6",
        "gradient" to "M4 4h16v16H4zM4 15L15 4M4 20L20 4M9 20l11-11",
        "grid" to "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z",
        "hand" to "M8 13V5.5a1.5 1.5 0 0 1 3 0V12M11 11V4.5a1.5 1.5 0 0 1 3 0V12M14 11V6a1.5 1.5 0 0 1 3 0v8a7 7 0 0 1-7 7c-2.8 0-4.4-1.4-5.6-3.3L2.6 14.5a1.6 1.6 0 0 1 2.7-1.7L8 16",
        "heal" to "M4.6 13.9l9.3-9.3a3.5 3.5 0 0 1 5 5l-9.3 9.3a3.5 3.5 0 0 1-5-5zM8.5 10l5.5 5.5M11 12.5h.01M12.5 11h.01M12.5 14h.01M14 12.5h.01",
        "help" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM9.6 9.4a2.5 2.5 0 1 1 3.4 2.3c-.6.3-1 .8-1 1.5v.5M12 16.8h.01",
        "hist" to "M12 7v5l3 2M3.5 12a8.5 8.5 0 1 0 2.5-6M3 4v4h4",
        "home" to "M3.5 11 12 4l8.5 7M6 9.5V20h12V9.5M10 20v-5.5h4V20",
        "image" to "M4 5h16v14H4zM4 16l5-5 4 4 2.5-2.5L20 17M14 9.5a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0",
        "info" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 11v5.5M12 7.6h.01",
        "install" to "M7 2.5h10a1.5 1.5 0 0 1 1.5 1.5v16a1.5 1.5 0 0 1-1.5 1.5H7A1.5 1.5 0 0 1 5.5 20V4A1.5 1.5 0 0 1 7 2.5zM12 7v7M9 11l3 3 3-3M10 18.5h4",
        "k_arc" to "M4 18a10 10 0 0 1 16 0",
        "k_circ" to "M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16z",
        "k_ell" to "M12 6.5c4.7 0 8.5 2.5 8.5 5.5s-3.8 5.5-8.5 5.5-8.5-2.5-8.5-5.5 3.8-5.5 8.5-5.5z",
        "k_eq" to "M12 4l8.5 15h-17z",
        "k_line" to "M5 19L19 5",
        "k_pl" to "M3 18l5-10 5 7 7-10",
        "k_poly" to "M11 3l9.5 6.5-4 10.5H6.5L3 9.5z",
        "k_quad" to "M4 7l16-3-2 15-12-1z",
        "k_rect" to "M3 7h18v10H3z",
        "k_reg" to "M12 3l8.5 6.2-3.2 10H6.7L3.5 9.2z",
        "k_sq" to "M5 5h14v14H5z",
        "k_tri" to "M3.5 19L9 5l11.5 14z",
        "lasso" to "M8.6 16.4C5.4 15.6 3 13.6 3 11c0-3.9 4-6.5 9-6.5s9 2.6 9 6.5-4 6.5-9 6.5c-1.2 0-2.3-.1-3.4-.4M8.6 16.4a2 2 0 1 0 1 2.7M9.6 19.1c.3 1 .3 1.9-.2 2.4",
        "layers" to "M12 3l9 5-9 5-9-5zM3 12.5l9 5 9-5M3 17l9 5 9-5",
        "lock" to "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3",
        "marker" to "M15.5 3.5l5 5L11 18H6v-5zM13 6l5 5M6 18l-2.5 2.5",
        "mask" to "M4 4h16v16H4zM12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z",
        "mell" to "M12 5c4.4 0 8.5 3.1 8.5 7s-4.1 7-8.5 7-8.5-3.1-8.5-7 4.1-7 8.5-7z",
        "menu" to "M4 6h16M4 12h16M4 18h16",
        "meraser" to "M8 20h12M5.2 15.6l7.2-7.2a2 2 0 0 1 2.8 0l2.4 2.4a2 2 0 0 1 0 2.8L12 19.2H8.8zM9.6 11.2l4.8 4.8M19 2.5v4M17 4.5h4",
        "merge" to "M12 4v11M7.5 10.5 12 15l4.5-4.5M5 20h14",
        "move" to "M12 3v18M3 12h18M9 6l3-3 3 3M9 18l3 3 3-3M6 9l-3 3 3 3M18 9l3 3-3 3",
        "mrect" to "M4 5h16v14H4z",
        "nib" to "M12 21l-5.5-9L9 4h6l2.5 8zM12 21v-8.6M10.8 11.2a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0-2.4 0",
        "orbit" to "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM7 7.2C4.6 8.2 3 9.9 3 12c0 3 4 5.5 9 5.5s9-2.5 9-5.5c0-2.1-1.6-3.8-4-4.8M14.6 4.6l2.6 2.7-3.1 1.6",
        "pencil" to "M4 20l1-4L16 5l3 3L8 19zM14 7l3 3",
        "picker" to "M17 3.8a2.3 2.3 0 0 1 3.2 3.2l-2.7 2.7-3.2-3.2zM14.3 6.5 6 14.8V18h3.2l8.3-8.3M6 18l-2 2",
        "plasso" to "M4 10l7-6 9 4-2.5 9-8 1zM10.5 18l-3 3.5",
        "plus" to "M12 5v14M5 12h14",
        "radial" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 8.6a3.4 3.4 0 1 0 0 6.8a3.4 3.4 0 1 0 0-6.8zM12 3v5.6M12 15.4V21M3 12h5.6M15.4 12H21",
        "recolor" to "M16.5 3.5a1.4 1.4 0 0 1 2 2L11 13l-2-2zM8.5 12.5c-2 0-3.3 1.3-3.3 3.1 0 1.2-.7 2-2.1 2.5 2.8 1.2 7 .5 7.2-3.6M20 13a6 6 0 0 1-5 6.8M14 20l1-1.2-1.2-1",
        "redo" to "M15 14l5-5-5-5M20 9H9.5a5.5 5.5 0 0 0 0 11H13",
        "rotview" to "M20 12a8 8 0 1 1-2.3-5.7M20 4v4h-4",
        "sel" to "M4 4h3M10 4h4M17 4h3v3M20 10v4M20 17v3h-3M14 20h-4M7 20H4v-3M4 14v-4M4 7V4",
        "share" to "M12 3v12M8 7l4-4 4 4M5 12v8h14v-8",
        "sharpen" to "M12 3l8 17H4z",
        "smudge" to "M9 13V5.5a1.5 1.5 0 0 1 3 0V12M12 11V9.5a1.5 1.5 0 0 1 3 0V12M15 11.5a1.5 1.5 0 0 1 3 0V15a6 6 0 0 1-6 6h-.5a6 6 0 0 1-5-2.7L4.2 15a1.5 1.5 0 0 1 2.4-1.8L9 15.5",
        "sponge" to "M5 8h14v11H5zM5 8c1.2-2 3.5-3 7-3s5.8 1 7 3M9 12h.01M14 11.5h.01M11 15.5h.01M16 15.5h.01",
        "stamp" to "M9.5 3h5v4.5l-1.5 3h4.5a2 2 0 0 1 2 2V15h-15v-2.5a2 2 0 0 1 2-2h4.5L9.5 7.5zM5 18.5h14",
        "swap" to "M7 4L4 7l3 3M4 7h11a4 4 0 0 1 4 4M17 20l3-3-3-3M20 17H9a4 4 0 0 1-4-4",
        "target" to "M12 3v5M12 16v5M3 12h5M16 12h5M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z",
        "text" to "M5 5h14M12 5v15M9 20h6",
        "transform" to "M7 4.5h10M7 19.5h10M4.5 7v10M19.5 7v10M3 3h3v3H3zM18 3h3v3h-3zM3 18h3v3H3zM18 18h3v3h-3z",
        "trash" to "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3",
        "bolt" to "M13 2.5L5 13.5h6l-1 8 8-11h-6l1-8z",
        "gauge" to "M4.2 17a8.5 8.5 0 1 1 15.6 0M12 15.5l4.2-5.2M12 15.5h.01",
        "chip" to "M7 7h10v10H7zM10 3.5V7M14 3.5V7M10 17v3.5M14 17v3.5M3.5 10H7M3.5 14H7M17 10h3.5M17 14h3.5",
        "tune" to "M4 7h9M17 7h3M4 17h3M11 17h9M15 5v4M9 15v4",
        "undo" to "M9 14 4 9l5-5M4 9h10.5a5.5 5.5 0 0 1 0 11H11",
        "up" to "M12 19V5M6 11l6-6 6 6",
        "vang" to "M4 19h16M4 19L15.5 7.5M10.5 19a6.5 6.5 0 0 0-1.9-4.6",
        "vclose" to "M9 19H5L3.5 9 12 4l8.5 5L19 19h-4",
        "vcurve" to "M4 18C5 8 11 6 12 12s7 4 8-6",
        // vértice en punta (esquina con un rombo) y en curva (arco con un círculo)
        "vsharp" to "M4 19.5L12 7l8 12.5M12 3.8l3.2 3.2-3.2 3.2-3.2-3.2z",
        "vsmooth" to "M4 19.5C4.6 11 8 7 12 7s7.4 4 8 12.5M12 4.6a2.4 2.4 0 1 0 0 4.8a2.4 2.4 0 1 0 0-4.8z",
        // extremo de la línea: redondo o en punta
        "eround" to "M3.5 8.5H14a3.5 3.5 0 0 1 0 7H3.5",
        "epoint" to "M3.5 8.5H12l8.5 3.5-8.5 3.5H3.5",
        // fijar un panel (chincheta) y plegar
        "pin" to "M9 3.5h6M10 3.5l-.6 6L6.5 13v1.5h11V13l-2.9-3.5-.6-6M12 14.5V21",
        "chevu" to "M6 15l6-6 6 6",
        "grip" to "M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01",
        "vopen" to "M5 19L3.5 9 12 4l8.5 5L19 19",
        "vtx" to "M4.5 17.5L9 6.5l6 9 4.5-8M4.5 15.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM9 4.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM15 13.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM19.5 5.6a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8z",
        "wand" to "M4 20L15 9M13.5 7.5l2-2 3 3-2 2M18 2v3M21 5h-3M20.5 2.5l-1.5 1.5M9 3v2M8 4h2",
        "zoom" to "M10 4a6 6 0 1 0 0 12a6 6 0 1 0 0-12zM14.5 14.5L20 20M10 7.5v5M7.5 10h5",
        // íconos del estudio (trazos propios sobre la misma cuadrícula)
        "wrench" to "M14.7 6.3a4 4 0 0 0-5.4 5.3L4 16.9 7.1 20l5.3-5.3a4 4 0 0 0 5.3-5.4l-2.6 2.6-2.4-.6-.6-2.4z",
        "cursor" to "M5.5 3.5l13 7-5.6 1.9-2.4 5.6z",
        "flipv" to "M4 12h16M9 9h6l-3-5zM9 15h6l-3 5z",
        "rot45" to "M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4h-4",
        "fit" to "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5",
        "reset" to "M4.5 12a7.5 7.5 0 1 0 2.2-5.3M4.5 4.5v4h4",
        "minus" to "M5 12h14",
        // la animación: reproducir, detener, una tira de cuadros, un video, hojas una detrás de otra (el papel cebolla) y siguiente
        "play" to "M8 5.5v13l10.5-6.5z",
        "pause" to "M8.5 5.5v13M15.5 5.5v13",
        "film" to "M4 5h16v14H4zM8 5v14M16 5v14M4 9.7h4M4 14.3h4M16 9.7h4M16 14.3h4",
        "video" to "M3.5 7h11.5v10H3.5zM15 10.5l5.5-3v9l-5.5-3",
        "onion" to "M10 10h10v10H10zM7 17V7h10M4 14V4h10",
        "fwd" to "M9 5l7 7-7 7",
        // licuar y lo que hace su pincel (la clave es la de cada modo)
        "liquify" to "M3 8c3-4 6 4 9 0s6-4 9 0M3 14c3-4 6 4 9 0s6-4 9 0",
        "push" to "M3 12h9M9 8.5l3.5 3.5L9 15.5M15 3.5c0 3 4.5 4.5 4.5 8.5s-4.5 5.5-4.5 8.5",
        "bloat" to "M9.5 9.5L4.5 4.5M4.5 8V4.5H8M14.5 9.5l5-5M16 4.5h3.5V8M9.5 14.5l-5 5M4.5 16v3.5H8M14.5 14.5l5 5M19.5 16v3.5H16",
        "pinch" to "M4.5 4.5l5 5M9.5 6v3.5H6M19.5 4.5l-5 5M14.5 6v3.5H18M4.5 19.5l5-5M6 14.5h3.5V18M19.5 19.5l-5-5M18 14.5h-3.5V18",
        "twirl" to "M12 12c0-1.2 1.8-1.2 1.8.3 0 2-3.6 2.4-4.1-.3-.5-3.3 3.6-5 6.2-2.9 3 2.5 1.6 7.4-2 8.6-4.6 1.5-9-1.9-9-6.4 0-4.6 3.9-7.8 8.3-7.8",
        "copy" to "M9 9h10v10H9zM5 15V5h10",
        // copiar todo (un visto dentro de un marco doble) y cortar y pegar (las tijeras sobre una hoja)
        "copyall" to "M8 8h12v12H8zM4 16V4h12M11 14.2l2.2 2.2 4-4.4",
        "cutpaste" to "M4.8 3.5a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM4.8 9.7a1.9 1.9 0 1 0 0 3.8a1.9 1.9 0 1 0 0-3.8zM6.4 6.4L13 11M6.4 10.6L13 6M9 14.5V20.5h11V7.5h-3.5M12.5 17h4.5M14.5 13.5h2.5",
        "noise" to "M5 6h.01M11 4.8h.01M17.5 6.5h.01M8 10h.01M14 10.5h.01M19.5 12h.01M5 14h.01M11 15h.01M16.5 16h.01M7.5 19h.01M13 19.8h.01M19.5 19.5h.01",
        "paste" to "M9 3.5h6v3H9zM7 5H5v15.5h14V5h-2",
        "cut" to "M6.5 4.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5zM6.5 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5zM8.6 8.4L20 17M8.6 15.6L20 7",
        "feather" to "M19.5 4.5C12 4.5 6.5 10 6.5 17.5L4 20M6.5 17.5c6 0 10-3.5 11-9M9.5 14.5h5",
        "invert" to "M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16zM12 4v16M12 7.5h4M12 11.5h7M12 15.5h5",
        "dots" to "M6 12h.01M12 12h.01M18 12h.01",
        "grid4" to "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z",
        "camera" to "M4 8h3l2-2.5h6L17 8h3v11H4zM12 10a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z",
        "import" to "M20 12H9M13 7.5L8.5 12l4.5 4.5M11 4H5v16h6",
        "palette" to "M12 3.5a8.5 8.5 0 1 0 0 17c1.4 0 2-.9 2-1.8s-.9-1.9 0-2.8 1.9-.4 3-.4c2.2 0 3.5-1.4 3.5-4.2A8.4 8.4 0 0 0 12 3.5zM7.5 11h.01M10 7.5h.01M14.5 7.5h.01",
        "selauto" to "M4 20L14 10M12.5 8.5l2-2 3 3-2 2M18 3v3M21 6h-3M9 4v2M8 5h2M19 12v2M18 13h2",
        "free" to "M5 15c-1.5-4 1-9 6-10s9 2 8 6-6 5-9 4-4 3-1 5",
        "symm" to "M12 3v18M8.5 7.5L5 12l3.5 4.5M15.5 7.5L19 12l-3.5 4.5",
        "adjust" to "M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16zM12 4a8 8 0 0 1 0 16z",
        "wheel" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8zM12 3v5M12 16v5M3 12h5M16 12h5",
    )
    /** Íconos con línea punteada. */
    val dashed = setOf("mrect", "mell")
    private val cache = HashMap<String, Path>()
    fun path(name: String): Path? = cache[name] ?: paths[name]?.let { d -> PathParser().parsePathString(d).toPath().also { cache[name] = it } }
}

@Composable
fun Icon(name: String, modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = Th.ink, stroke: Float = if (name == "dots") 3.2f else 1.8f) {
    val p = remember(name) { Ic.path(name) }
    val dash = name in Ic.dashed
    Canvas(modifier.size(size)) {
        val k = this.size.minDimension / 24f
        if (p == null) return@Canvas
        scale(k, k, pivot = Offset.Zero) {
            drawPath(p, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round,
                pathEffect = if (dash) PathEffect.dashPathEffect(floatArrayOf(2.6f, 2.6f)) else null))
        }
    }
}
