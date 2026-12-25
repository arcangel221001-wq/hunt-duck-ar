// Generado por tools/iconos/generar_iconos.py desde tools/iconos/iconos.txt: no lo
// edites a mano. Iconos de Material (Apache 2.0), cada uno en los cuatro estilos de
// IconStyle; R8 deja en la app solo estos.
package com.dopler.tableta.ui.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.twotone.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.automirrored.twotone.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.dopler.tableta.settings.IconStyle

/** Categorías de la biblioteca de iconos de la rueda. */
enum class IconCat(val label: String) {
    DRAW("Dibujo"),
    SELECT("Selección"),
    LAYERS("Capas"),
    VIEW("Vista"),
    EDIT("Edición"),
    COLOR("Color"),
    KEYS("Teclado"),
    SHAPES("Formas"),
    FUN("Símbolos"),
    DOPLER("Dopler"),
}

/** Un icono de la biblioteca: id estable (se guarda), nombre y palabras para buscarlo. */
class IconInfo(val id: String, val name: String, val cat: IconCat, val keywords: String)

internal val iconList: List<IconInfo> = listOf(
    IconInfo("brush", "Pincel", IconCat.DRAW, "brocha pintar pintura"),
    IconInfo("brush_bigger", "Pincel más grande", IconCat.DRAW, "tamaño aumentar grosor mas"),
    IconInfo("brush_smaller", "Pincel más chico", IconCat.DRAW, "tamaño reducir grosor menos"),
    IconInfo("pencil", "Lápiz", IconCat.DRAW, "lapiz editar escribir"),
    IconInfo("pen", "Pluma", IconCat.DRAW, "dibujar trazo tinta"),
    IconInfo("marker", "Rotulador", IconCat.DRAW, "marcador plumon linea"),
    IconInfo("eraser", "Borrador", IconCat.DRAW, "goma borrar limpiar"),
    IconInfo("fill", "Bote de pintura", IconCat.DRAW, "relleno cubeta balde"),
    IconInfo("eyedropper", "Cuentagotas", IconCat.DRAW, "gotero muestra color tomar"),
    IconInfo("roller", "Brocha plana", IconCat.DRAW, "rodillo formato pintar"),
    IconInfo("paint_roller", "Rodillo", IconCat.DRAW, "pintar pared"),
    IconInfo("gradient", "Degradado", IconCat.DRAW, "gradiente"),
    IconInfo("blur", "Difuminar", IconCat.DRAW, "desenfocar suavizar"),
    IconInfo("blur_circle", "Desenfoque", IconCat.DRAW, "difuminar suave"),
    IconInfo("grain", "Aerógrafo", IconCat.DRAW, "spray granulado puntos"),
    IconInfo("texture", "Textura", IconCat.DRAW, "trama patron"),
    IconInfo("highlight", "Resaltar", IconCat.DRAW, "brillo luz"),
    IconInfo("wand", "Varita mágica", IconCat.DRAW, "magia seleccion automatica"),
    IconInfo("wand_simple", "Varita", IconCat.DRAW, "magia"),
    IconInfo("stamp", "Sello / clonar", IconCat.DRAW, "tampon clonar copiar"),
    IconInfo("healing", "Corrector", IconCat.DRAW, "parche curita reparar"),
    IconInfo("line_weight", "Grosor de línea", IconCat.DRAW, "ancho trazo tamaño"),
    IconInfo("line_style", "Línea punteada", IconCat.DRAW, "estilo linea discontinua"),
    IconInfo("gesture", "Trazo libre", IconCat.DRAW, "garabato curva mano alzada"),
    IconInfo("polyline", "Polilínea", IconCat.DRAW, "linea quebrada vector"),
    IconInfo("shape_line", "Figuras", IconCat.DRAW, "forma linea vector"),
    IconInfo("straighten", "Regla", IconCat.DRAW, "medir recta"),
    IconInfo("set_square", "Escuadra", IconCat.DRAW, "regla angulo"),
    IconInfo("opacity", "Opacidad", IconCat.DRAW, "transparencia gota"),
    IconInfo("water_drop", "Gota", IconCat.DRAW, "agua acuarela"),
    IconInfo("text", "Texto", IconCat.DRAW, "letras escribir tipografia"),
    IconInfo("title", "Título", IconCat.DRAW, "texto letra T"),
    IconInfo("touch_app", "Dedo", IconCat.DRAW, "difuminar tocar smudge"),
    IconInfo("lasso", "Lazo", IconCat.SELECT, "seleccion libre"),
    IconInfo("select_rect", "Selección", IconCat.SELECT, "rectangulo marco seleccionar"),
    IconInfo("select_frame", "Marco de selección", IconCat.SELECT, "seleccion esquinas"),
    IconInfo("select_all", "Seleccionar todo", IconCat.SELECT, "todo"),
    IconInfo("deselect", "Deseleccionar", IconCat.SELECT, "quitar seleccion"),
    IconInfo("move", "Mover", IconCat.SELECT, "desplazar flechas"),
    IconInfo("transform", "Transformar", IconCat.SELECT, "escalar deformar tamaño"),
    IconInfo("crop", "Recortar", IconCat.SELECT, "cortar marco lienzo"),
    IconInfo("cut", "Cortar", IconCat.SELECT, "tijeras"),
    IconInfo("copy", "Copiar", IconCat.SELECT, "duplicar"),
    IconInfo("paste", "Pegar", IconCat.SELECT, "portapapeles"),
    IconInfo("copy_all", "Copiar todo", IconCat.SELECT, "duplicar todo"),
    IconInfo("filter_center", "Enfocar", IconCat.SELECT, "centro objetivo"),
    IconInfo("layers", "Capas", IconCat.LAYERS, "capa pila"),
    IconInfo("layer_add", "Nueva capa", IconCat.LAYERS, "agregar capa crear"),
    IconInfo("layer_delete", "Borrar capa", IconCat.LAYERS, "eliminar capa quitar"),
    IconInfo("layer_duplicate", "Duplicar capa", IconCat.LAYERS, "copiar capa"),
    IconInfo("merge", "Combinar capas", IconCat.LAYERS, "fusionar unir acoplar"),
    IconInfo("merge_type", "Combinar", IconCat.LAYERS, "unir fusionar"),
    IconInfo("flatten", "Acoplar", IconCat.LAYERS, "aplanar comprimir"),
    IconInfo("lock", "Bloquear", IconCat.LAYERS, "candado proteger"),
    IconInfo("lock_open", "Desbloquear", IconCat.LAYERS, "candado abierto"),
    IconInfo("visible", "Mostrar", IconCat.LAYERS, "ojo ver visible"),
    IconInfo("hidden", "Ocultar", IconCat.LAYERS, "ojo invisible"),
    IconInfo("layer_up", "Subir capa", IconCat.LAYERS, "arriba orden"),
    IconInfo("layer_down", "Bajar capa", IconCat.LAYERS, "abajo orden"),
    IconInfo("to_front", "Traer al frente", IconCat.LAYERS, "orden arriba"),
    IconInfo("to_back", "Enviar atrás", IconCat.LAYERS, "orden abajo"),
    IconInfo("clip", "Máscara de recorte", IconCat.LAYERS, "enlazar recorte clipping"),
    IconInfo("unlink", "Quitar enlace", IconCat.LAYERS, "desenlazar"),
    IconInfo("zoom_in", "Acercar", IconCat.VIEW, "zoom mas aumentar lupa"),
    IconInfo("zoom_out", "Alejar", IconCat.VIEW, "zoom menos reducir lupa"),
    IconInfo("fit_screen", "Ajustar a pantalla", IconCat.VIEW, "encuadrar ver todo"),
    IconInfo("zoom_map", "Ver todo el lienzo", IconCat.VIEW, "expandir esquinas"),
    IconInfo("zoom_in_map", "Acercar al centro", IconCat.VIEW, "contraer esquinas"),
    IconInfo("fullscreen", "Pantalla completa", IconCat.VIEW, "maximizar"),
    IconInfo("fullscreen_exit", "Salir de pantalla completa", IconCat.VIEW, "minimizar"),
    IconInfo("center", "Centrar", IconCat.VIEW, "centro enfoque"),
    IconInfo("hand", "Mano", IconCat.VIEW, "mover lienzo desplazar arrastrar"),
    IconInfo("back_hand", "Mano (dorso)", IconCat.VIEW, "mover lienzo"),
    IconInfo("front_hand", "Mano abierta", IconCat.VIEW, "mover lienzo palma"),
    IconInfo("rotate_left", "Girar a la izquierda", IconCat.VIEW, "rotar antihorario"),
    IconInfo("rotate_right", "Girar a la derecha", IconCat.VIEW, "rotar horario"),
    IconInfo("rotate_view", "Rotar vista", IconCat.VIEW, "girar lienzo"),
    IconInfo("rotate_reset", "Quitar giro", IconCat.VIEW, "restablecer rotacion"),
    IconInfo("rotate_90", "Girar 90°", IconCat.VIEW, "rotar noventa"),
    IconInfo("mirror", "Espejo", IconCat.VIEW, "voltear reflejar invertir horizontal"),
    IconInfo("compare", "Comparar", IconCat.VIEW, "espejo antes despues"),
    IconInfo("grid", "Cuadrícula", IconCat.VIEW, "rejilla guia"),
    IconInfo("grid_off", "Sin cuadrícula", IconCat.VIEW, "rejilla quitar"),
    IconInfo("golden", "Proporción áurea", IconCat.VIEW, "composicion tercios"),
    IconInfo("preview", "Vista previa", IconCat.VIEW, "ojo ver"),
    IconInfo("undo", "Deshacer", IconCat.EDIT, "atras volver"),
    IconInfo("redo", "Rehacer", IconCat.EDIT, "adelante repetir"),
    IconInfo("history", "Historial", IconCat.EDIT, "tiempo pasos"),
    IconInfo("restore", "Restaurar", IconCat.EDIT, "recuperar volver"),
    IconInfo("replay", "Repetir", IconCat.EDIT, "otra vez"),
    IconInfo("refresh", "Actualizar", IconCat.EDIT, "recargar"),
    IconInfo("save", "Guardar", IconCat.EDIT, "disco salvar"),
    IconInfo("save_as", "Guardar como", IconCat.EDIT, "disco copia"),
    IconInfo("download", "Exportar", IconCat.EDIT, "descargar bajar"),
    IconInfo("open", "Abrir", IconCat.EDIT, "carpeta archivo"),
    IconInfo("new_file", "Nuevo lienzo", IconCat.EDIT, "archivo nuevo crear"),
    IconInfo("import_image", "Importar imagen", IconCat.EDIT, "foto agregar referencia"),
    IconInfo("image", "Imagen", IconCat.EDIT, "foto"),
    IconInfo("camera", "Captura", IconCat.EDIT, "camara foto pantalla"),
    IconInfo("share", "Compartir", IconCat.EDIT, "enviar"),
    IconInfo("upload", "Exportar (subir)", IconCat.EDIT, "compartir subir"),
    IconInfo("print", "Imprimir", IconCat.EDIT, "impresora"),
    IconInfo("delete", "Eliminar", IconCat.EDIT, "basura borrar papelera"),
    IconInfo("clear_all", "Limpiar", IconCat.EDIT, "borrar todo barrer"),
    IconInfo("clear", "Quitar", IconCat.EDIT, "equis cerrar"),
    IconInfo("close", "Cerrar", IconCat.EDIT, "equis salir"),
    IconInfo("done", "Listo", IconCat.EDIT, "aceptar palomita check"),
    IconInfo("ok", "Aceptar", IconCat.EDIT, "ok palomita"),
    IconInfo("add", "Agregar", IconCat.EDIT, "mas nuevo"),
    IconInfo("remove", "Quitar", IconCat.EDIT, "menos"),
    IconInfo("search", "Buscar", IconCat.EDIT, "lupa"),
    IconInfo("settings", "Ajustes", IconCat.EDIT, "engrane configuracion opciones"),
    IconInfo("tune", "Niveles", IconCat.EDIT, "ajustes imagen controles curvas"),
    IconInfo("filter", "Filtros", IconCat.EDIT, "efecto"),
    IconInfo("palette", "Paleta", IconCat.COLOR, "colores pintura"),
    IconInfo("color_lens", "Colores", IconCat.COLOR, "paleta pintura"),
    IconInfo("swap_colors", "Intercambiar colores", IconCat.COLOR, "cambiar alternar"),
    IconInfo("swap_vertical", "Intercambiar (vertical)", IconCat.COLOR, "cambiar"),
    IconInfo("default_colors", "Colores por defecto", IconCat.COLOR, "blanco negro restablecer"),
    IconInfo("invert_colors", "Invertir colores", IconCat.COLOR, "negativo gota"),
    IconInfo("contrast", "Contraste", IconCat.COLOR, "claro oscuro"),
    IconInfo("brightness", "Brillo", IconCat.COLOR, "luz luminosidad"),
    IconInfo("light", "Claro", IconCat.COLOR, "sol dia"),
    IconInfo("dark", "Oscuro", IconCat.COLOR, "luna noche"),
    IconInfo("exposure", "Exposición", IconCat.COLOR, "mas menos luz"),
    IconInfo("black_white", "Blanco y negro", IconCat.COLOR, "gris escala"),
    IconInfo("color_filter", "Filtro de color", IconCat.COLOR, "tono"),
    IconInfo("text_color", "Color de texto", IconCat.COLOR, "letra"),
    IconInfo("keyboard", "Teclado", IconCat.KEYS, "tecla atajo"),
    IconInfo("space", "Espacio", IconCat.KEYS, "barra tecla"),
    IconInfo("shift", "Shift", IconCat.KEYS, "mayusculas flecha"),
    IconInfo("ctrl", "Ctrl", IconCat.KEYS, "control tecla"),
    IconInfo("alt", "Alt / Opción", IconCat.KEYS, "option tecla"),
    IconInfo("cmd", "Cmd", IconCat.KEYS, "comando mac"),
    IconInfo("enter", "Enter", IconCat.KEYS, "intro aceptar"),
    IconInfo("tab", "Tab", IconCat.KEYS, "tabulador"),
    IconInfo("backspace", "Retroceso", IconCat.KEYS, "borrar tecla"),
    IconInfo("arrow_up", "Flecha arriba", IconCat.KEYS, "subir"),
    IconInfo("arrow_down", "Flecha abajo", IconCat.KEYS, "bajar"),
    IconInfo("arrow_left", "Flecha izquierda", IconCat.KEYS, "atras"),
    IconInfo("arrow_right", "Flecha derecha", IconCat.KEYS, "adelante"),
    IconInfo("mouse", "Mouse", IconCat.KEYS, "raton clic"),
    IconInfo("swipe", "Deslizar", IconCat.KEYS, "gesto dedo"),
    IconInfo("pinch", "Pellizcar", IconCat.KEYS, "zoom dedos"),
    IconInfo("shortcut", "Atajo", IconCat.KEYS, "flecha acceso"),
    IconInfo("circle", "Círculo", IconCat.SHAPES, "redondo punto"),
    IconInfo("ring", "Anillo", IconCat.SHAPES, "elipse circulo contorno"),
    IconInfo("square", "Cuadrado", IconCat.SHAPES, "caja"),
    IconInfo("rectangle", "Rectángulo", IconCat.SHAPES, "cuadro contorno"),
    IconInfo("triangle", "Triángulo", IconCat.SHAPES, "delta"),
    IconInfo("pentagon", "Pentágono", IconCat.SHAPES, "cinco lados"),
    IconInfo("hexagon", "Hexágono", IconCat.SHAPES, "seis lados"),
    IconInfo("star", "Estrella", IconCat.SHAPES, "favorito"),
    IconInfo("star_outline", "Estrella (contorno)", IconCat.SHAPES, "favorito"),
    IconInfo("heart", "Corazón", IconCat.SHAPES, "amor me gusta"),
    IconInfo("heart_outline", "Corazón (contorno)", IconCat.SHAPES, "amor"),
    IconInfo("category", "Formas", IconCat.SHAPES, "figuras geometricas"),
    IconInfo("interests", "Figuras variadas", IconCat.SHAPES, "formas"),
    IconInfo("one", "Uno", IconCat.SHAPES, "numero 1"),
    IconInfo("two", "Dos", IconCat.SHAPES, "numero 2"),
    IconInfo("three", "Tres", IconCat.SHAPES, "numero 3"),
    IconInfo("four", "Cuatro", IconCat.SHAPES, "numero 4"),
    IconInfo("five", "Cinco", IconCat.SHAPES, "numero 5"),
    IconInfo("six", "Seis", IconCat.SHAPES, "numero 6"),
    IconInfo("bolt", "Rayo", IconCat.FUN, "energia rapido"),
    IconInfo("lightbulb", "Idea", IconCat.FUN, "foco bombilla"),
    IconInfo("flag", "Bandera", IconCat.FUN, "marca"),
    IconInfo("bookmark", "Marcador", IconCat.FUN, "guardar favorito"),
    IconInfo("label", "Etiqueta", IconCat.FUN, "marca"),
    IconInfo("pets", "Huellita", IconCat.FUN, "mascota gato perro"),
    IconInfo("face", "Cara", IconCat.FUN, "persona retrato"),
    IconInfo("mood", "Carita feliz", IconCat.FUN, "sonrisa"),
    IconInfo("emoji", "Emoji", IconCat.FUN, "cara feliz"),
    IconInfo("music", "Música", IconCat.FUN, "nota"),
    IconInfo("cloud", "Nube", IconCat.FUN, "cielo"),
    IconInfo("sun", "Sol", IconCat.FUN, "dia clima"),
    IconInfo("fire", "Fuego", IconCat.FUN, "llama"),
    IconInfo("leaf", "Hoja", IconCat.FUN, "planta naturaleza"),
    IconInfo("flower", "Flor", IconCat.FUN, "loto naturaleza"),
    IconInfo("tree", "Árbol", IconCat.FUN, "naturaleza bosque"),
    IconInfo("waves", "Olas", IconCat.FUN, "agua mar"),
    IconInfo("diamond", "Diamante", IconCat.FUN, "joya gema"),
    IconInfo("rocket", "Cohete", IconCat.FUN, "rapido espacio"),
    IconInfo("home", "Casa", IconCat.FUN, "inicio"),
    IconInfo("build", "Herramienta", IconCat.FUN, "llave arreglar"),
    IconInfo("toolbox", "Herramientas", IconCat.FUN, "martillo"),
    IconInfo("puzzle", "Pieza", IconCat.FUN, "rompecabezas"),
    IconInfo("dice", "Dado", IconCat.FUN, "azar juego"),
    IconInfo("animation", "Animación", IconCat.FUN, "cuadros movimiento"),
    IconInfo("monitor", "Cambiar monitor", IconCat.DOPLER, "pantalla monitor"),
    IconInfo("desktop", "Escritorio", IconCat.DOPLER, "pc computadora"),
    IconInfo("pc_screen", "Pantalla de la PC", IconCat.DOPLER, "espejo transmitir ver"),
    IconInfo("cast", "Transmitir", IconCat.DOPLER, "pantalla"),
    IconInfo("touch_off", "Tacto sí/no", IconCat.DOPLER, "dedos tocar"),
    IconInfo("grid_menu", "Menú de botones", IconCat.DOPLER, "lista menu"),
    IconInfo("apps", "Aplicaciones", IconCat.DOPLER, "menu puntos"),
    IconInfo("more", "Más", IconCat.DOPLER, "puntos opciones"),
    IconInfo("menu", "Menú", IconCat.DOPLER, "lineas"),
    IconInfo("disconnect", "Desconectar", IconCat.DOPLER, "salir apagar"),
    IconInfo("logout", "Salir", IconCat.DOPLER, "desconectar"),
)

internal fun materialIcon(id: String, s: IconStyle): ImageVector? = when (id) {
    "brush" -> when (s) { IconStyle.FILLED -> Icons.Filled.Brush; IconStyle.OUTLINED -> Icons.Outlined.Brush; IconStyle.ROUNDED -> Icons.Rounded.Brush; IconStyle.TWO_TONE -> Icons.TwoTone.Brush }
    "brush_bigger" -> CustomIcons.badge("brush_bigger", s, when (s) { IconStyle.FILLED -> Icons.Filled.Brush; IconStyle.OUTLINED -> Icons.Outlined.Brush; IconStyle.ROUNDED -> Icons.Rounded.Brush; IconStyle.TWO_TONE -> Icons.TwoTone.Brush }, plus = true)
    "brush_smaller" -> CustomIcons.badge("brush_smaller", s, when (s) { IconStyle.FILLED -> Icons.Filled.Brush; IconStyle.OUTLINED -> Icons.Outlined.Brush; IconStyle.ROUNDED -> Icons.Rounded.Brush; IconStyle.TWO_TONE -> Icons.TwoTone.Brush }, plus = false)
    "pencil" -> when (s) { IconStyle.FILLED -> Icons.Filled.Edit; IconStyle.OUTLINED -> Icons.Outlined.Edit; IconStyle.ROUNDED -> Icons.Rounded.Edit; IconStyle.TWO_TONE -> Icons.TwoTone.Edit }
    "pen" -> when (s) { IconStyle.FILLED -> Icons.Filled.Draw; IconStyle.OUTLINED -> Icons.Outlined.Draw; IconStyle.ROUNDED -> Icons.Rounded.Draw; IconStyle.TWO_TONE -> Icons.TwoTone.Draw }
    "marker" -> when (s) { IconStyle.FILLED -> Icons.Filled.BorderColor; IconStyle.OUTLINED -> Icons.Outlined.BorderColor; IconStyle.ROUNDED -> Icons.Rounded.BorderColor; IconStyle.TWO_TONE -> Icons.TwoTone.BorderColor }
    "eraser" -> CustomIcons.eraser(s)
    "fill" -> when (s) { IconStyle.FILLED -> Icons.Filled.FormatColorFill; IconStyle.OUTLINED -> Icons.Outlined.FormatColorFill; IconStyle.ROUNDED -> Icons.Rounded.FormatColorFill; IconStyle.TWO_TONE -> Icons.TwoTone.FormatColorFill }
    "eyedropper" -> when (s) { IconStyle.FILLED -> Icons.Filled.Colorize; IconStyle.OUTLINED -> Icons.Outlined.Colorize; IconStyle.ROUNDED -> Icons.Rounded.Colorize; IconStyle.TWO_TONE -> Icons.TwoTone.Colorize }
    "roller" -> when (s) { IconStyle.FILLED -> Icons.Filled.FormatPaint; IconStyle.OUTLINED -> Icons.Outlined.FormatPaint; IconStyle.ROUNDED -> Icons.Rounded.FormatPaint; IconStyle.TWO_TONE -> Icons.TwoTone.FormatPaint }
    "paint_roller" -> when (s) { IconStyle.FILLED -> Icons.Filled.ImagesearchRoller; IconStyle.OUTLINED -> Icons.Outlined.ImagesearchRoller; IconStyle.ROUNDED -> Icons.Rounded.ImagesearchRoller; IconStyle.TWO_TONE -> Icons.TwoTone.ImagesearchRoller }
    "gradient" -> when (s) { IconStyle.FILLED -> Icons.Filled.Gradient; IconStyle.OUTLINED -> Icons.Outlined.Gradient; IconStyle.ROUNDED -> Icons.Rounded.Gradient; IconStyle.TWO_TONE -> Icons.TwoTone.Gradient }
    "blur" -> when (s) { IconStyle.FILLED -> Icons.Filled.BlurOn; IconStyle.OUTLINED -> Icons.Outlined.BlurOn; IconStyle.ROUNDED -> Icons.Rounded.BlurOn; IconStyle.TWO_TONE -> Icons.TwoTone.BlurOn }
    "blur_circle" -> when (s) { IconStyle.FILLED -> Icons.Filled.BlurCircular; IconStyle.OUTLINED -> Icons.Outlined.BlurCircular; IconStyle.ROUNDED -> Icons.Rounded.BlurCircular; IconStyle.TWO_TONE -> Icons.TwoTone.BlurCircular }
    "grain" -> when (s) { IconStyle.FILLED -> Icons.Filled.Grain; IconStyle.OUTLINED -> Icons.Outlined.Grain; IconStyle.ROUNDED -> Icons.Rounded.Grain; IconStyle.TWO_TONE -> Icons.TwoTone.Grain }
    "texture" -> when (s) { IconStyle.FILLED -> Icons.Filled.Texture; IconStyle.OUTLINED -> Icons.Outlined.Texture; IconStyle.ROUNDED -> Icons.Rounded.Texture; IconStyle.TWO_TONE -> Icons.TwoTone.Texture }
    "highlight" -> when (s) { IconStyle.FILLED -> Icons.Filled.Highlight; IconStyle.OUTLINED -> Icons.Outlined.Highlight; IconStyle.ROUNDED -> Icons.Rounded.Highlight; IconStyle.TWO_TONE -> Icons.TwoTone.Highlight }
    "wand" -> when (s) { IconStyle.FILLED -> Icons.Filled.AutoFixHigh; IconStyle.OUTLINED -> Icons.Outlined.AutoFixHigh; IconStyle.ROUNDED -> Icons.Rounded.AutoFixHigh; IconStyle.TWO_TONE -> Icons.TwoTone.AutoFixHigh }
    "wand_simple" -> when (s) { IconStyle.FILLED -> Icons.Filled.AutoFixNormal; IconStyle.OUTLINED -> Icons.Outlined.AutoFixNormal; IconStyle.ROUNDED -> Icons.Rounded.AutoFixNormal; IconStyle.TWO_TONE -> Icons.TwoTone.AutoFixNormal }
    "stamp" -> when (s) { IconStyle.FILLED -> Icons.Filled.Approval; IconStyle.OUTLINED -> Icons.Outlined.Approval; IconStyle.ROUNDED -> Icons.Rounded.Approval; IconStyle.TWO_TONE -> Icons.TwoTone.Approval }
    "healing" -> when (s) { IconStyle.FILLED -> Icons.Filled.Healing; IconStyle.OUTLINED -> Icons.Outlined.Healing; IconStyle.ROUNDED -> Icons.Rounded.Healing; IconStyle.TWO_TONE -> Icons.TwoTone.Healing }
    "line_weight" -> when (s) { IconStyle.FILLED -> Icons.Filled.LineWeight; IconStyle.OUTLINED -> Icons.Outlined.LineWeight; IconStyle.ROUNDED -> Icons.Rounded.LineWeight; IconStyle.TWO_TONE -> Icons.TwoTone.LineWeight }
    "line_style" -> when (s) { IconStyle.FILLED -> Icons.Filled.LineStyle; IconStyle.OUTLINED -> Icons.Outlined.LineStyle; IconStyle.ROUNDED -> Icons.Rounded.LineStyle; IconStyle.TWO_TONE -> Icons.TwoTone.LineStyle }
    "gesture" -> when (s) { IconStyle.FILLED -> Icons.Filled.Gesture; IconStyle.OUTLINED -> Icons.Outlined.Gesture; IconStyle.ROUNDED -> Icons.Rounded.Gesture; IconStyle.TWO_TONE -> Icons.TwoTone.Gesture }
    "polyline" -> when (s) { IconStyle.FILLED -> Icons.Filled.Polyline; IconStyle.OUTLINED -> Icons.Outlined.Polyline; IconStyle.ROUNDED -> Icons.Rounded.Polyline; IconStyle.TWO_TONE -> Icons.TwoTone.Polyline }
    "shape_line" -> when (s) { IconStyle.FILLED -> Icons.Filled.ShapeLine; IconStyle.OUTLINED -> Icons.Outlined.ShapeLine; IconStyle.ROUNDED -> Icons.Rounded.ShapeLine; IconStyle.TWO_TONE -> Icons.TwoTone.ShapeLine }
    "straighten" -> when (s) { IconStyle.FILLED -> Icons.Filled.Straighten; IconStyle.OUTLINED -> Icons.Outlined.Straighten; IconStyle.ROUNDED -> Icons.Rounded.Straighten; IconStyle.TWO_TONE -> Icons.TwoTone.Straighten }
    "set_square" -> when (s) { IconStyle.FILLED -> Icons.Filled.SquareFoot; IconStyle.OUTLINED -> Icons.Outlined.SquareFoot; IconStyle.ROUNDED -> Icons.Rounded.SquareFoot; IconStyle.TWO_TONE -> Icons.TwoTone.SquareFoot }
    "opacity" -> when (s) { IconStyle.FILLED -> Icons.Filled.Opacity; IconStyle.OUTLINED -> Icons.Outlined.Opacity; IconStyle.ROUNDED -> Icons.Rounded.Opacity; IconStyle.TWO_TONE -> Icons.TwoTone.Opacity }
    "water_drop" -> when (s) { IconStyle.FILLED -> Icons.Filled.WaterDrop; IconStyle.OUTLINED -> Icons.Outlined.WaterDrop; IconStyle.ROUNDED -> Icons.Rounded.WaterDrop; IconStyle.TWO_TONE -> Icons.TwoTone.WaterDrop }
    "text" -> when (s) { IconStyle.FILLED -> Icons.Filled.TextFields; IconStyle.OUTLINED -> Icons.Outlined.TextFields; IconStyle.ROUNDED -> Icons.Rounded.TextFields; IconStyle.TWO_TONE -> Icons.TwoTone.TextFields }
    "title" -> when (s) { IconStyle.FILLED -> Icons.Filled.Title; IconStyle.OUTLINED -> Icons.Outlined.Title; IconStyle.ROUNDED -> Icons.Rounded.Title; IconStyle.TWO_TONE -> Icons.TwoTone.Title }
    "touch_app" -> when (s) { IconStyle.FILLED -> Icons.Filled.TouchApp; IconStyle.OUTLINED -> Icons.Outlined.TouchApp; IconStyle.ROUNDED -> Icons.Rounded.TouchApp; IconStyle.TWO_TONE -> Icons.TwoTone.TouchApp }
    "lasso" -> CustomIcons.lasso(s)
    "select_rect" -> when (s) { IconStyle.FILLED -> Icons.Filled.HighlightAlt; IconStyle.OUTLINED -> Icons.Outlined.HighlightAlt; IconStyle.ROUNDED -> Icons.Rounded.HighlightAlt; IconStyle.TWO_TONE -> Icons.TwoTone.HighlightAlt }
    "select_frame" -> when (s) { IconStyle.FILLED -> Icons.Filled.CropFree; IconStyle.OUTLINED -> Icons.Outlined.CropFree; IconStyle.ROUNDED -> Icons.Rounded.CropFree; IconStyle.TWO_TONE -> Icons.TwoTone.CropFree }
    "select_all" -> when (s) { IconStyle.FILLED -> Icons.Filled.SelectAll; IconStyle.OUTLINED -> Icons.Outlined.SelectAll; IconStyle.ROUNDED -> Icons.Rounded.SelectAll; IconStyle.TWO_TONE -> Icons.TwoTone.SelectAll }
    "deselect" -> when (s) { IconStyle.FILLED -> Icons.Filled.Deselect; IconStyle.OUTLINED -> Icons.Outlined.Deselect; IconStyle.ROUNDED -> Icons.Rounded.Deselect; IconStyle.TWO_TONE -> Icons.TwoTone.Deselect }
    "move" -> when (s) { IconStyle.FILLED -> Icons.Filled.OpenWith; IconStyle.OUTLINED -> Icons.Outlined.OpenWith; IconStyle.ROUNDED -> Icons.Rounded.OpenWith; IconStyle.TWO_TONE -> Icons.TwoTone.OpenWith }
    "transform" -> when (s) { IconStyle.FILLED -> Icons.Filled.Transform; IconStyle.OUTLINED -> Icons.Outlined.Transform; IconStyle.ROUNDED -> Icons.Rounded.Transform; IconStyle.TWO_TONE -> Icons.TwoTone.Transform }
    "crop" -> when (s) { IconStyle.FILLED -> Icons.Filled.Crop; IconStyle.OUTLINED -> Icons.Outlined.Crop; IconStyle.ROUNDED -> Icons.Rounded.Crop; IconStyle.TWO_TONE -> Icons.TwoTone.Crop }
    "cut" -> when (s) { IconStyle.FILLED -> Icons.Filled.ContentCut; IconStyle.OUTLINED -> Icons.Outlined.ContentCut; IconStyle.ROUNDED -> Icons.Rounded.ContentCut; IconStyle.TWO_TONE -> Icons.TwoTone.ContentCut }
    "copy" -> when (s) { IconStyle.FILLED -> Icons.Filled.ContentCopy; IconStyle.OUTLINED -> Icons.Outlined.ContentCopy; IconStyle.ROUNDED -> Icons.Rounded.ContentCopy; IconStyle.TWO_TONE -> Icons.TwoTone.ContentCopy }
    "paste" -> when (s) { IconStyle.FILLED -> Icons.Filled.ContentPaste; IconStyle.OUTLINED -> Icons.Outlined.ContentPaste; IconStyle.ROUNDED -> Icons.Rounded.ContentPaste; IconStyle.TWO_TONE -> Icons.TwoTone.ContentPaste }
    "copy_all" -> when (s) { IconStyle.FILLED -> Icons.Filled.CopyAll; IconStyle.OUTLINED -> Icons.Outlined.CopyAll; IconStyle.ROUNDED -> Icons.Rounded.CopyAll; IconStyle.TWO_TONE -> Icons.TwoTone.CopyAll }
    "filter_center" -> when (s) { IconStyle.FILLED -> Icons.Filled.FilterCenterFocus; IconStyle.OUTLINED -> Icons.Outlined.FilterCenterFocus; IconStyle.ROUNDED -> Icons.Rounded.FilterCenterFocus; IconStyle.TWO_TONE -> Icons.TwoTone.FilterCenterFocus }
    "layers" -> when (s) { IconStyle.FILLED -> Icons.Filled.Layers; IconStyle.OUTLINED -> Icons.Outlined.Layers; IconStyle.ROUNDED -> Icons.Rounded.Layers; IconStyle.TWO_TONE -> Icons.TwoTone.Layers }
    "layer_add" -> CustomIcons.badge("layer_add", s, when (s) { IconStyle.FILLED -> Icons.Filled.Layers; IconStyle.OUTLINED -> Icons.Outlined.Layers; IconStyle.ROUNDED -> Icons.Rounded.Layers; IconStyle.TWO_TONE -> Icons.TwoTone.Layers }, plus = true)
    "layer_delete" -> when (s) { IconStyle.FILLED -> Icons.Filled.LayersClear; IconStyle.OUTLINED -> Icons.Outlined.LayersClear; IconStyle.ROUNDED -> Icons.Rounded.LayersClear; IconStyle.TWO_TONE -> Icons.TwoTone.LayersClear }
    "layer_duplicate" -> when (s) { IconStyle.FILLED -> Icons.Filled.AddToPhotos; IconStyle.OUTLINED -> Icons.Outlined.AddToPhotos; IconStyle.ROUNDED -> Icons.Rounded.AddToPhotos; IconStyle.TWO_TONE -> Icons.TwoTone.AddToPhotos }
    "merge" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.CallMerge; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.CallMerge; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.CallMerge; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.CallMerge }
    "merge_type" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.MergeType; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.MergeType; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.MergeType; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.MergeType }
    "flatten" -> when (s) { IconStyle.FILLED -> Icons.Filled.Compress; IconStyle.OUTLINED -> Icons.Outlined.Compress; IconStyle.ROUNDED -> Icons.Rounded.Compress; IconStyle.TWO_TONE -> Icons.TwoTone.Compress }
    "lock" -> when (s) { IconStyle.FILLED -> Icons.Filled.Lock; IconStyle.OUTLINED -> Icons.Outlined.Lock; IconStyle.ROUNDED -> Icons.Rounded.Lock; IconStyle.TWO_TONE -> Icons.TwoTone.Lock }
    "lock_open" -> when (s) { IconStyle.FILLED -> Icons.Filled.LockOpen; IconStyle.OUTLINED -> Icons.Outlined.LockOpen; IconStyle.ROUNDED -> Icons.Rounded.LockOpen; IconStyle.TWO_TONE -> Icons.TwoTone.LockOpen }
    "visible" -> when (s) { IconStyle.FILLED -> Icons.Filled.Visibility; IconStyle.OUTLINED -> Icons.Outlined.Visibility; IconStyle.ROUNDED -> Icons.Rounded.Visibility; IconStyle.TWO_TONE -> Icons.TwoTone.Visibility }
    "hidden" -> when (s) { IconStyle.FILLED -> Icons.Filled.VisibilityOff; IconStyle.OUTLINED -> Icons.Outlined.VisibilityOff; IconStyle.ROUNDED -> Icons.Rounded.VisibilityOff; IconStyle.TWO_TONE -> Icons.TwoTone.VisibilityOff }
    "layer_up" -> when (s) { IconStyle.FILLED -> Icons.Filled.MoveUp; IconStyle.OUTLINED -> Icons.Outlined.MoveUp; IconStyle.ROUNDED -> Icons.Rounded.MoveUp; IconStyle.TWO_TONE -> Icons.TwoTone.MoveUp }
    "layer_down" -> when (s) { IconStyle.FILLED -> Icons.Filled.MoveDown; IconStyle.OUTLINED -> Icons.Outlined.MoveDown; IconStyle.ROUNDED -> Icons.Rounded.MoveDown; IconStyle.TWO_TONE -> Icons.TwoTone.MoveDown }
    "to_front" -> when (s) { IconStyle.FILLED -> Icons.Filled.FlipToFront; IconStyle.OUTLINED -> Icons.Outlined.FlipToFront; IconStyle.ROUNDED -> Icons.Rounded.FlipToFront; IconStyle.TWO_TONE -> Icons.TwoTone.FlipToFront }
    "to_back" -> when (s) { IconStyle.FILLED -> Icons.Filled.FlipToBack; IconStyle.OUTLINED -> Icons.Outlined.FlipToBack; IconStyle.ROUNDED -> Icons.Rounded.FlipToBack; IconStyle.TWO_TONE -> Icons.TwoTone.FlipToBack }
    "clip" -> when (s) { IconStyle.FILLED -> Icons.Filled.Link; IconStyle.OUTLINED -> Icons.Outlined.Link; IconStyle.ROUNDED -> Icons.Rounded.Link; IconStyle.TWO_TONE -> Icons.TwoTone.Link }
    "unlink" -> when (s) { IconStyle.FILLED -> Icons.Filled.LinkOff; IconStyle.OUTLINED -> Icons.Outlined.LinkOff; IconStyle.ROUNDED -> Icons.Rounded.LinkOff; IconStyle.TWO_TONE -> Icons.TwoTone.LinkOff }
    "zoom_in" -> when (s) { IconStyle.FILLED -> Icons.Filled.ZoomIn; IconStyle.OUTLINED -> Icons.Outlined.ZoomIn; IconStyle.ROUNDED -> Icons.Rounded.ZoomIn; IconStyle.TWO_TONE -> Icons.TwoTone.ZoomIn }
    "zoom_out" -> when (s) { IconStyle.FILLED -> Icons.Filled.ZoomOut; IconStyle.OUTLINED -> Icons.Outlined.ZoomOut; IconStyle.ROUNDED -> Icons.Rounded.ZoomOut; IconStyle.TWO_TONE -> Icons.TwoTone.ZoomOut }
    "fit_screen" -> when (s) { IconStyle.FILLED -> Icons.Filled.FitScreen; IconStyle.OUTLINED -> Icons.Outlined.FitScreen; IconStyle.ROUNDED -> Icons.Rounded.FitScreen; IconStyle.TWO_TONE -> Icons.TwoTone.FitScreen }
    "zoom_map" -> when (s) { IconStyle.FILLED -> Icons.Filled.ZoomOutMap; IconStyle.OUTLINED -> Icons.Outlined.ZoomOutMap; IconStyle.ROUNDED -> Icons.Rounded.ZoomOutMap; IconStyle.TWO_TONE -> Icons.TwoTone.ZoomOutMap }
    "zoom_in_map" -> when (s) { IconStyle.FILLED -> Icons.Filled.ZoomInMap; IconStyle.OUTLINED -> Icons.Outlined.ZoomInMap; IconStyle.ROUNDED -> Icons.Rounded.ZoomInMap; IconStyle.TWO_TONE -> Icons.TwoTone.ZoomInMap }
    "fullscreen" -> when (s) { IconStyle.FILLED -> Icons.Filled.Fullscreen; IconStyle.OUTLINED -> Icons.Outlined.Fullscreen; IconStyle.ROUNDED -> Icons.Rounded.Fullscreen; IconStyle.TWO_TONE -> Icons.TwoTone.Fullscreen }
    "fullscreen_exit" -> when (s) { IconStyle.FILLED -> Icons.Filled.FullscreenExit; IconStyle.OUTLINED -> Icons.Outlined.FullscreenExit; IconStyle.ROUNDED -> Icons.Rounded.FullscreenExit; IconStyle.TWO_TONE -> Icons.TwoTone.FullscreenExit }
    "center" -> when (s) { IconStyle.FILLED -> Icons.Filled.CenterFocusStrong; IconStyle.OUTLINED -> Icons.Outlined.CenterFocusStrong; IconStyle.ROUNDED -> Icons.Rounded.CenterFocusStrong; IconStyle.TWO_TONE -> Icons.TwoTone.CenterFocusStrong }
    "hand" -> when (s) { IconStyle.FILLED -> Icons.Filled.PanTool; IconStyle.OUTLINED -> Icons.Outlined.PanTool; IconStyle.ROUNDED -> Icons.Rounded.PanTool; IconStyle.TWO_TONE -> Icons.TwoTone.PanTool }
    "back_hand" -> when (s) { IconStyle.FILLED -> Icons.Filled.BackHand; IconStyle.OUTLINED -> Icons.Outlined.BackHand; IconStyle.ROUNDED -> Icons.Rounded.BackHand; IconStyle.TWO_TONE -> Icons.TwoTone.BackHand }
    "front_hand" -> when (s) { IconStyle.FILLED -> Icons.Filled.FrontHand; IconStyle.OUTLINED -> Icons.Outlined.FrontHand; IconStyle.ROUNDED -> Icons.Rounded.FrontHand; IconStyle.TWO_TONE -> Icons.TwoTone.FrontHand }
    "rotate_left" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.RotateLeft; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.RotateLeft; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.RotateLeft; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.RotateLeft }
    "rotate_right" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.RotateRight; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.RotateRight; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.RotateRight; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.RotateRight }
    "rotate_view" -> when (s) { IconStyle.FILLED -> Icons.Filled.ScreenRotationAlt; IconStyle.OUTLINED -> Icons.Outlined.ScreenRotationAlt; IconStyle.ROUNDED -> Icons.Rounded.ScreenRotationAlt; IconStyle.TWO_TONE -> Icons.TwoTone.ScreenRotationAlt }
    "rotate_reset" -> when (s) { IconStyle.FILLED -> Icons.Filled.RestartAlt; IconStyle.OUTLINED -> Icons.Outlined.RestartAlt; IconStyle.ROUNDED -> Icons.Rounded.RestartAlt; IconStyle.TWO_TONE -> Icons.TwoTone.RestartAlt }
    "rotate_90" -> when (s) { IconStyle.FILLED -> Icons.Filled.Rotate90DegreesCw; IconStyle.OUTLINED -> Icons.Outlined.Rotate90DegreesCw; IconStyle.ROUNDED -> Icons.Rounded.Rotate90DegreesCw; IconStyle.TWO_TONE -> Icons.TwoTone.Rotate90DegreesCw }
    "mirror" -> when (s) { IconStyle.FILLED -> Icons.Filled.Flip; IconStyle.OUTLINED -> Icons.Outlined.Flip; IconStyle.ROUNDED -> Icons.Rounded.Flip; IconStyle.TWO_TONE -> Icons.TwoTone.Flip }
    "compare" -> when (s) { IconStyle.FILLED -> Icons.Filled.Compare; IconStyle.OUTLINED -> Icons.Outlined.Compare; IconStyle.ROUNDED -> Icons.Rounded.Compare; IconStyle.TWO_TONE -> Icons.TwoTone.Compare }
    "grid" -> when (s) { IconStyle.FILLED -> Icons.Filled.GridOn; IconStyle.OUTLINED -> Icons.Outlined.GridOn; IconStyle.ROUNDED -> Icons.Rounded.GridOn; IconStyle.TWO_TONE -> Icons.TwoTone.GridOn }
    "grid_off" -> when (s) { IconStyle.FILLED -> Icons.Filled.GridOff; IconStyle.OUTLINED -> Icons.Outlined.GridOff; IconStyle.ROUNDED -> Icons.Rounded.GridOff; IconStyle.TWO_TONE -> Icons.TwoTone.GridOff }
    "golden" -> when (s) { IconStyle.FILLED -> Icons.Filled.GridGoldenratio; IconStyle.OUTLINED -> Icons.Outlined.GridGoldenratio; IconStyle.ROUNDED -> Icons.Rounded.GridGoldenratio; IconStyle.TWO_TONE -> Icons.TwoTone.GridGoldenratio }
    "preview" -> when (s) { IconStyle.FILLED -> Icons.Filled.RemoveRedEye; IconStyle.OUTLINED -> Icons.Outlined.RemoveRedEye; IconStyle.ROUNDED -> Icons.Rounded.RemoveRedEye; IconStyle.TWO_TONE -> Icons.TwoTone.RemoveRedEye }
    "undo" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.Undo; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.Undo; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.Undo; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.Undo }
    "redo" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.Redo; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.Redo; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.Redo; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.Redo }
    "history" -> when (s) { IconStyle.FILLED -> Icons.Filled.History; IconStyle.OUTLINED -> Icons.Outlined.History; IconStyle.ROUNDED -> Icons.Rounded.History; IconStyle.TWO_TONE -> Icons.TwoTone.History }
    "restore" -> when (s) { IconStyle.FILLED -> Icons.Filled.Restore; IconStyle.OUTLINED -> Icons.Outlined.Restore; IconStyle.ROUNDED -> Icons.Rounded.Restore; IconStyle.TWO_TONE -> Icons.TwoTone.Restore }
    "replay" -> when (s) { IconStyle.FILLED -> Icons.Filled.Replay; IconStyle.OUTLINED -> Icons.Outlined.Replay; IconStyle.ROUNDED -> Icons.Rounded.Replay; IconStyle.TWO_TONE -> Icons.TwoTone.Replay }
    "refresh" -> when (s) { IconStyle.FILLED -> Icons.Filled.Refresh; IconStyle.OUTLINED -> Icons.Outlined.Refresh; IconStyle.ROUNDED -> Icons.Rounded.Refresh; IconStyle.TWO_TONE -> Icons.TwoTone.Refresh }
    "save" -> when (s) { IconStyle.FILLED -> Icons.Filled.Save; IconStyle.OUTLINED -> Icons.Outlined.Save; IconStyle.ROUNDED -> Icons.Rounded.Save; IconStyle.TWO_TONE -> Icons.TwoTone.Save }
    "save_as" -> when (s) { IconStyle.FILLED -> Icons.Filled.SaveAs; IconStyle.OUTLINED -> Icons.Outlined.SaveAs; IconStyle.ROUNDED -> Icons.Rounded.SaveAs; IconStyle.TWO_TONE -> Icons.TwoTone.SaveAs }
    "download" -> when (s) { IconStyle.FILLED -> Icons.Filled.SaveAlt; IconStyle.OUTLINED -> Icons.Outlined.SaveAlt; IconStyle.ROUNDED -> Icons.Rounded.SaveAlt; IconStyle.TWO_TONE -> Icons.TwoTone.SaveAlt }
    "open" -> when (s) { IconStyle.FILLED -> Icons.Filled.FolderOpen; IconStyle.OUTLINED -> Icons.Outlined.FolderOpen; IconStyle.ROUNDED -> Icons.Rounded.FolderOpen; IconStyle.TWO_TONE -> Icons.TwoTone.FolderOpen }
    "new_file" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.NoteAdd; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.NoteAdd; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.NoteAdd; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.NoteAdd }
    "import_image" -> when (s) { IconStyle.FILLED -> Icons.Filled.AddPhotoAlternate; IconStyle.OUTLINED -> Icons.Outlined.AddPhotoAlternate; IconStyle.ROUNDED -> Icons.Rounded.AddPhotoAlternate; IconStyle.TWO_TONE -> Icons.TwoTone.AddPhotoAlternate }
    "image" -> when (s) { IconStyle.FILLED -> Icons.Filled.Image; IconStyle.OUTLINED -> Icons.Outlined.Image; IconStyle.ROUNDED -> Icons.Rounded.Image; IconStyle.TWO_TONE -> Icons.TwoTone.Image }
    "camera" -> when (s) { IconStyle.FILLED -> Icons.Filled.PhotoCamera; IconStyle.OUTLINED -> Icons.Outlined.PhotoCamera; IconStyle.ROUNDED -> Icons.Rounded.PhotoCamera; IconStyle.TWO_TONE -> Icons.TwoTone.PhotoCamera }
    "share" -> when (s) { IconStyle.FILLED -> Icons.Filled.Share; IconStyle.OUTLINED -> Icons.Outlined.Share; IconStyle.ROUNDED -> Icons.Rounded.Share; IconStyle.TWO_TONE -> Icons.TwoTone.Share }
    "upload" -> when (s) { IconStyle.FILLED -> Icons.Filled.IosShare; IconStyle.OUTLINED -> Icons.Outlined.IosShare; IconStyle.ROUNDED -> Icons.Rounded.IosShare; IconStyle.TWO_TONE -> Icons.TwoTone.IosShare }
    "print" -> when (s) { IconStyle.FILLED -> Icons.Filled.Print; IconStyle.OUTLINED -> Icons.Outlined.Print; IconStyle.ROUNDED -> Icons.Rounded.Print; IconStyle.TWO_TONE -> Icons.TwoTone.Print }
    "delete" -> when (s) { IconStyle.FILLED -> Icons.Filled.Delete; IconStyle.OUTLINED -> Icons.Outlined.Delete; IconStyle.ROUNDED -> Icons.Rounded.Delete; IconStyle.TWO_TONE -> Icons.TwoTone.Delete }
    "clear_all" -> when (s) { IconStyle.FILLED -> Icons.Filled.DeleteSweep; IconStyle.OUTLINED -> Icons.Outlined.DeleteSweep; IconStyle.ROUNDED -> Icons.Rounded.DeleteSweep; IconStyle.TWO_TONE -> Icons.TwoTone.DeleteSweep }
    "clear" -> when (s) { IconStyle.FILLED -> Icons.Filled.Clear; IconStyle.OUTLINED -> Icons.Outlined.Clear; IconStyle.ROUNDED -> Icons.Rounded.Clear; IconStyle.TWO_TONE -> Icons.TwoTone.Clear }
    "close" -> when (s) { IconStyle.FILLED -> Icons.Filled.Close; IconStyle.OUTLINED -> Icons.Outlined.Close; IconStyle.ROUNDED -> Icons.Rounded.Close; IconStyle.TWO_TONE -> Icons.TwoTone.Close }
    "done" -> when (s) { IconStyle.FILLED -> Icons.Filled.Done; IconStyle.OUTLINED -> Icons.Outlined.Done; IconStyle.ROUNDED -> Icons.Rounded.Done; IconStyle.TWO_TONE -> Icons.TwoTone.Done }
    "ok" -> when (s) { IconStyle.FILLED -> Icons.Filled.CheckCircle; IconStyle.OUTLINED -> Icons.Outlined.CheckCircle; IconStyle.ROUNDED -> Icons.Rounded.CheckCircle; IconStyle.TWO_TONE -> Icons.TwoTone.CheckCircle }
    "add" -> when (s) { IconStyle.FILLED -> Icons.Filled.Add; IconStyle.OUTLINED -> Icons.Outlined.Add; IconStyle.ROUNDED -> Icons.Rounded.Add; IconStyle.TWO_TONE -> Icons.TwoTone.Add }
    "remove" -> when (s) { IconStyle.FILLED -> Icons.Filled.Remove; IconStyle.OUTLINED -> Icons.Outlined.Remove; IconStyle.ROUNDED -> Icons.Rounded.Remove; IconStyle.TWO_TONE -> Icons.TwoTone.Remove }
    "search" -> when (s) { IconStyle.FILLED -> Icons.Filled.Search; IconStyle.OUTLINED -> Icons.Outlined.Search; IconStyle.ROUNDED -> Icons.Rounded.Search; IconStyle.TWO_TONE -> Icons.TwoTone.Search }
    "settings" -> when (s) { IconStyle.FILLED -> Icons.Filled.Settings; IconStyle.OUTLINED -> Icons.Outlined.Settings; IconStyle.ROUNDED -> Icons.Rounded.Settings; IconStyle.TWO_TONE -> Icons.TwoTone.Settings }
    "tune" -> when (s) { IconStyle.FILLED -> Icons.Filled.Tune; IconStyle.OUTLINED -> Icons.Outlined.Tune; IconStyle.ROUNDED -> Icons.Rounded.Tune; IconStyle.TWO_TONE -> Icons.TwoTone.Tune }
    "filter" -> when (s) { IconStyle.FILLED -> Icons.Filled.Filter; IconStyle.OUTLINED -> Icons.Outlined.Filter; IconStyle.ROUNDED -> Icons.Rounded.Filter; IconStyle.TWO_TONE -> Icons.TwoTone.Filter }
    "palette" -> when (s) { IconStyle.FILLED -> Icons.Filled.Palette; IconStyle.OUTLINED -> Icons.Outlined.Palette; IconStyle.ROUNDED -> Icons.Rounded.Palette; IconStyle.TWO_TONE -> Icons.TwoTone.Palette }
    "color_lens" -> when (s) { IconStyle.FILLED -> Icons.Filled.ColorLens; IconStyle.OUTLINED -> Icons.Outlined.ColorLens; IconStyle.ROUNDED -> Icons.Rounded.ColorLens; IconStyle.TWO_TONE -> Icons.TwoTone.ColorLens }
    "swap_colors" -> when (s) { IconStyle.FILLED -> Icons.Filled.SwapHoriz; IconStyle.OUTLINED -> Icons.Outlined.SwapHoriz; IconStyle.ROUNDED -> Icons.Rounded.SwapHoriz; IconStyle.TWO_TONE -> Icons.TwoTone.SwapHoriz }
    "swap_vertical" -> when (s) { IconStyle.FILLED -> Icons.Filled.SwapVert; IconStyle.OUTLINED -> Icons.Outlined.SwapVert; IconStyle.ROUNDED -> Icons.Rounded.SwapVert; IconStyle.TWO_TONE -> Icons.TwoTone.SwapVert }
    "default_colors" -> when (s) { IconStyle.FILLED -> Icons.Filled.FormatColorReset; IconStyle.OUTLINED -> Icons.Outlined.FormatColorReset; IconStyle.ROUNDED -> Icons.Rounded.FormatColorReset; IconStyle.TWO_TONE -> Icons.TwoTone.FormatColorReset }
    "invert_colors" -> when (s) { IconStyle.FILLED -> Icons.Filled.InvertColors; IconStyle.OUTLINED -> Icons.Outlined.InvertColors; IconStyle.ROUNDED -> Icons.Rounded.InvertColors; IconStyle.TWO_TONE -> Icons.TwoTone.InvertColors }
    "contrast" -> when (s) { IconStyle.FILLED -> Icons.Filled.Contrast; IconStyle.OUTLINED -> Icons.Outlined.Contrast; IconStyle.ROUNDED -> Icons.Rounded.Contrast; IconStyle.TWO_TONE -> Icons.TwoTone.Contrast }
    "brightness" -> when (s) { IconStyle.FILLED -> Icons.Filled.Brightness6; IconStyle.OUTLINED -> Icons.Outlined.Brightness6; IconStyle.ROUNDED -> Icons.Rounded.Brightness6; IconStyle.TWO_TONE -> Icons.TwoTone.Brightness6 }
    "light" -> when (s) { IconStyle.FILLED -> Icons.Filled.LightMode; IconStyle.OUTLINED -> Icons.Outlined.LightMode; IconStyle.ROUNDED -> Icons.Rounded.LightMode; IconStyle.TWO_TONE -> Icons.TwoTone.LightMode }
    "dark" -> when (s) { IconStyle.FILLED -> Icons.Filled.DarkMode; IconStyle.OUTLINED -> Icons.Outlined.DarkMode; IconStyle.ROUNDED -> Icons.Rounded.DarkMode; IconStyle.TWO_TONE -> Icons.TwoTone.DarkMode }
    "exposure" -> when (s) { IconStyle.FILLED -> Icons.Filled.Exposure; IconStyle.OUTLINED -> Icons.Outlined.Exposure; IconStyle.ROUNDED -> Icons.Rounded.Exposure; IconStyle.TWO_TONE -> Icons.TwoTone.Exposure }
    "black_white" -> when (s) { IconStyle.FILLED -> Icons.Filled.FilterBAndW; IconStyle.OUTLINED -> Icons.Outlined.FilterBAndW; IconStyle.ROUNDED -> Icons.Rounded.FilterBAndW; IconStyle.TWO_TONE -> Icons.TwoTone.FilterBAndW }
    "color_filter" -> when (s) { IconStyle.FILLED -> Icons.Filled.PhotoFilter; IconStyle.OUTLINED -> Icons.Outlined.PhotoFilter; IconStyle.ROUNDED -> Icons.Rounded.PhotoFilter; IconStyle.TWO_TONE -> Icons.TwoTone.PhotoFilter }
    "text_color" -> when (s) { IconStyle.FILLED -> Icons.Filled.FormatColorText; IconStyle.OUTLINED -> Icons.Outlined.FormatColorText; IconStyle.ROUNDED -> Icons.Rounded.FormatColorText; IconStyle.TWO_TONE -> Icons.TwoTone.FormatColorText }
    "keyboard" -> when (s) { IconStyle.FILLED -> Icons.Filled.Keyboard; IconStyle.OUTLINED -> Icons.Outlined.Keyboard; IconStyle.ROUNDED -> Icons.Rounded.Keyboard; IconStyle.TWO_TONE -> Icons.TwoTone.Keyboard }
    "space" -> when (s) { IconStyle.FILLED -> Icons.Filled.SpaceBar; IconStyle.OUTLINED -> Icons.Outlined.SpaceBar; IconStyle.ROUNDED -> Icons.Rounded.SpaceBar; IconStyle.TWO_TONE -> Icons.TwoTone.SpaceBar }
    "shift" -> when (s) { IconStyle.FILLED -> Icons.Filled.KeyboardCapslock; IconStyle.OUTLINED -> Icons.Outlined.KeyboardCapslock; IconStyle.ROUNDED -> Icons.Rounded.KeyboardCapslock; IconStyle.TWO_TONE -> Icons.TwoTone.KeyboardCapslock }
    "ctrl" -> when (s) { IconStyle.FILLED -> Icons.Filled.KeyboardControlKey; IconStyle.OUTLINED -> Icons.Outlined.KeyboardControlKey; IconStyle.ROUNDED -> Icons.Rounded.KeyboardControlKey; IconStyle.TWO_TONE -> Icons.TwoTone.KeyboardControlKey }
    "alt" -> when (s) { IconStyle.FILLED -> Icons.Filled.KeyboardOptionKey; IconStyle.OUTLINED -> Icons.Outlined.KeyboardOptionKey; IconStyle.ROUNDED -> Icons.Rounded.KeyboardOptionKey; IconStyle.TWO_TONE -> Icons.TwoTone.KeyboardOptionKey }
    "cmd" -> when (s) { IconStyle.FILLED -> Icons.Filled.KeyboardCommandKey; IconStyle.OUTLINED -> Icons.Outlined.KeyboardCommandKey; IconStyle.ROUNDED -> Icons.Rounded.KeyboardCommandKey; IconStyle.TWO_TONE -> Icons.TwoTone.KeyboardCommandKey }
    "enter" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.KeyboardReturn; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.KeyboardReturn; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.KeyboardReturn; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.KeyboardReturn }
    "tab" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.KeyboardTab; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.KeyboardTab; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.KeyboardTab; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.KeyboardTab }
    "backspace" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.Backspace; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.Backspace; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.Backspace; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.Backspace }
    "arrow_up" -> when (s) { IconStyle.FILLED -> Icons.Filled.ArrowUpward; IconStyle.OUTLINED -> Icons.Outlined.ArrowUpward; IconStyle.ROUNDED -> Icons.Rounded.ArrowUpward; IconStyle.TWO_TONE -> Icons.TwoTone.ArrowUpward }
    "arrow_down" -> when (s) { IconStyle.FILLED -> Icons.Filled.ArrowDownward; IconStyle.OUTLINED -> Icons.Outlined.ArrowDownward; IconStyle.ROUNDED -> Icons.Rounded.ArrowDownward; IconStyle.TWO_TONE -> Icons.TwoTone.ArrowDownward }
    "arrow_left" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.ArrowBack; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.ArrowBack; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.ArrowBack; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.ArrowBack }
    "arrow_right" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.ArrowForward; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.ArrowForward; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.ArrowForward; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.ArrowForward }
    "mouse" -> when (s) { IconStyle.FILLED -> Icons.Filled.Mouse; IconStyle.OUTLINED -> Icons.Outlined.Mouse; IconStyle.ROUNDED -> Icons.Rounded.Mouse; IconStyle.TWO_TONE -> Icons.TwoTone.Mouse }
    "swipe" -> when (s) { IconStyle.FILLED -> Icons.Filled.Swipe; IconStyle.OUTLINED -> Icons.Outlined.Swipe; IconStyle.ROUNDED -> Icons.Rounded.Swipe; IconStyle.TWO_TONE -> Icons.TwoTone.Swipe }
    "pinch" -> when (s) { IconStyle.FILLED -> Icons.Filled.Pinch; IconStyle.OUTLINED -> Icons.Outlined.Pinch; IconStyle.ROUNDED -> Icons.Rounded.Pinch; IconStyle.TWO_TONE -> Icons.TwoTone.Pinch }
    "shortcut" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.Shortcut; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.Shortcut; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.Shortcut; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.Shortcut }
    "circle" -> when (s) { IconStyle.FILLED -> Icons.Filled.Circle; IconStyle.OUTLINED -> Icons.Outlined.Circle; IconStyle.ROUNDED -> Icons.Rounded.Circle; IconStyle.TWO_TONE -> Icons.TwoTone.Circle }
    "ring" -> when (s) { IconStyle.FILLED -> Icons.Filled.PanoramaFishEye; IconStyle.OUTLINED -> Icons.Outlined.PanoramaFishEye; IconStyle.ROUNDED -> Icons.Rounded.PanoramaFishEye; IconStyle.TWO_TONE -> Icons.TwoTone.PanoramaFishEye }
    "square" -> when (s) { IconStyle.FILLED -> Icons.Filled.Square; IconStyle.OUTLINED -> Icons.Outlined.Square; IconStyle.ROUNDED -> Icons.Rounded.Square; IconStyle.TWO_TONE -> Icons.TwoTone.Square }
    "rectangle" -> when (s) { IconStyle.FILLED -> Icons.Filled.CropSquare; IconStyle.OUTLINED -> Icons.Outlined.CropSquare; IconStyle.ROUNDED -> Icons.Rounded.CropSquare; IconStyle.TWO_TONE -> Icons.TwoTone.CropSquare }
    "triangle" -> when (s) { IconStyle.FILLED -> Icons.Filled.ChangeHistory; IconStyle.OUTLINED -> Icons.Outlined.ChangeHistory; IconStyle.ROUNDED -> Icons.Rounded.ChangeHistory; IconStyle.TWO_TONE -> Icons.TwoTone.ChangeHistory }
    "pentagon" -> when (s) { IconStyle.FILLED -> Icons.Filled.Pentagon; IconStyle.OUTLINED -> Icons.Outlined.Pentagon; IconStyle.ROUNDED -> Icons.Rounded.Pentagon; IconStyle.TWO_TONE -> Icons.TwoTone.Pentagon }
    "hexagon" -> when (s) { IconStyle.FILLED -> Icons.Filled.Hexagon; IconStyle.OUTLINED -> Icons.Outlined.Hexagon; IconStyle.ROUNDED -> Icons.Rounded.Hexagon; IconStyle.TWO_TONE -> Icons.TwoTone.Hexagon }
    "star" -> when (s) { IconStyle.FILLED -> Icons.Filled.Star; IconStyle.OUTLINED -> Icons.Outlined.Star; IconStyle.ROUNDED -> Icons.Rounded.Star; IconStyle.TWO_TONE -> Icons.TwoTone.Star }
    "star_outline" -> when (s) { IconStyle.FILLED -> Icons.Filled.StarBorder; IconStyle.OUTLINED -> Icons.Outlined.StarBorder; IconStyle.ROUNDED -> Icons.Rounded.StarBorder; IconStyle.TWO_TONE -> Icons.TwoTone.StarBorder }
    "heart" -> when (s) { IconStyle.FILLED -> Icons.Filled.Favorite; IconStyle.OUTLINED -> Icons.Outlined.Favorite; IconStyle.ROUNDED -> Icons.Rounded.Favorite; IconStyle.TWO_TONE -> Icons.TwoTone.Favorite }
    "heart_outline" -> when (s) { IconStyle.FILLED -> Icons.Filled.FavoriteBorder; IconStyle.OUTLINED -> Icons.Outlined.FavoriteBorder; IconStyle.ROUNDED -> Icons.Rounded.FavoriteBorder; IconStyle.TWO_TONE -> Icons.TwoTone.FavoriteBorder }
    "category" -> when (s) { IconStyle.FILLED -> Icons.Filled.Category; IconStyle.OUTLINED -> Icons.Outlined.Category; IconStyle.ROUNDED -> Icons.Rounded.Category; IconStyle.TWO_TONE -> Icons.TwoTone.Category }
    "interests" -> when (s) { IconStyle.FILLED -> Icons.Filled.Interests; IconStyle.OUTLINED -> Icons.Outlined.Interests; IconStyle.ROUNDED -> Icons.Rounded.Interests; IconStyle.TWO_TONE -> Icons.TwoTone.Interests }
    "one" -> when (s) { IconStyle.FILLED -> Icons.Filled.LooksOne; IconStyle.OUTLINED -> Icons.Outlined.LooksOne; IconStyle.ROUNDED -> Icons.Rounded.LooksOne; IconStyle.TWO_TONE -> Icons.TwoTone.LooksOne }
    "two" -> when (s) { IconStyle.FILLED -> Icons.Filled.LooksTwo; IconStyle.OUTLINED -> Icons.Outlined.LooksTwo; IconStyle.ROUNDED -> Icons.Rounded.LooksTwo; IconStyle.TWO_TONE -> Icons.TwoTone.LooksTwo }
    "three" -> when (s) { IconStyle.FILLED -> Icons.Filled.Looks3; IconStyle.OUTLINED -> Icons.Outlined.Looks3; IconStyle.ROUNDED -> Icons.Rounded.Looks3; IconStyle.TWO_TONE -> Icons.TwoTone.Looks3 }
    "four" -> when (s) { IconStyle.FILLED -> Icons.Filled.Looks4; IconStyle.OUTLINED -> Icons.Outlined.Looks4; IconStyle.ROUNDED -> Icons.Rounded.Looks4; IconStyle.TWO_TONE -> Icons.TwoTone.Looks4 }
    "five" -> when (s) { IconStyle.FILLED -> Icons.Filled.Looks5; IconStyle.OUTLINED -> Icons.Outlined.Looks5; IconStyle.ROUNDED -> Icons.Rounded.Looks5; IconStyle.TWO_TONE -> Icons.TwoTone.Looks5 }
    "six" -> when (s) { IconStyle.FILLED -> Icons.Filled.Looks6; IconStyle.OUTLINED -> Icons.Outlined.Looks6; IconStyle.ROUNDED -> Icons.Rounded.Looks6; IconStyle.TWO_TONE -> Icons.TwoTone.Looks6 }
    "bolt" -> when (s) { IconStyle.FILLED -> Icons.Filled.Bolt; IconStyle.OUTLINED -> Icons.Outlined.Bolt; IconStyle.ROUNDED -> Icons.Rounded.Bolt; IconStyle.TWO_TONE -> Icons.TwoTone.Bolt }
    "lightbulb" -> when (s) { IconStyle.FILLED -> Icons.Filled.Lightbulb; IconStyle.OUTLINED -> Icons.Outlined.Lightbulb; IconStyle.ROUNDED -> Icons.Rounded.Lightbulb; IconStyle.TWO_TONE -> Icons.TwoTone.Lightbulb }
    "flag" -> when (s) { IconStyle.FILLED -> Icons.Filled.Flag; IconStyle.OUTLINED -> Icons.Outlined.Flag; IconStyle.ROUNDED -> Icons.Rounded.Flag; IconStyle.TWO_TONE -> Icons.TwoTone.Flag }
    "bookmark" -> when (s) { IconStyle.FILLED -> Icons.Filled.Bookmark; IconStyle.OUTLINED -> Icons.Outlined.Bookmark; IconStyle.ROUNDED -> Icons.Rounded.Bookmark; IconStyle.TWO_TONE -> Icons.TwoTone.Bookmark }
    "label" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.Label; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.Label; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.Label; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.Label }
    "pets" -> when (s) { IconStyle.FILLED -> Icons.Filled.Pets; IconStyle.OUTLINED -> Icons.Outlined.Pets; IconStyle.ROUNDED -> Icons.Rounded.Pets; IconStyle.TWO_TONE -> Icons.TwoTone.Pets }
    "face" -> when (s) { IconStyle.FILLED -> Icons.Filled.Face; IconStyle.OUTLINED -> Icons.Outlined.Face; IconStyle.ROUNDED -> Icons.Rounded.Face; IconStyle.TWO_TONE -> Icons.TwoTone.Face }
    "mood" -> when (s) { IconStyle.FILLED -> Icons.Filled.Mood; IconStyle.OUTLINED -> Icons.Outlined.Mood; IconStyle.ROUNDED -> Icons.Rounded.Mood; IconStyle.TWO_TONE -> Icons.TwoTone.Mood }
    "emoji" -> when (s) { IconStyle.FILLED -> Icons.Filled.EmojiEmotions; IconStyle.OUTLINED -> Icons.Outlined.EmojiEmotions; IconStyle.ROUNDED -> Icons.Rounded.EmojiEmotions; IconStyle.TWO_TONE -> Icons.TwoTone.EmojiEmotions }
    "music" -> when (s) { IconStyle.FILLED -> Icons.Filled.MusicNote; IconStyle.OUTLINED -> Icons.Outlined.MusicNote; IconStyle.ROUNDED -> Icons.Rounded.MusicNote; IconStyle.TWO_TONE -> Icons.TwoTone.MusicNote }
    "cloud" -> when (s) { IconStyle.FILLED -> Icons.Filled.Cloud; IconStyle.OUTLINED -> Icons.Outlined.Cloud; IconStyle.ROUNDED -> Icons.Rounded.Cloud; IconStyle.TWO_TONE -> Icons.TwoTone.Cloud }
    "sun" -> when (s) { IconStyle.FILLED -> Icons.Filled.WbSunny; IconStyle.OUTLINED -> Icons.Outlined.WbSunny; IconStyle.ROUNDED -> Icons.Rounded.WbSunny; IconStyle.TWO_TONE -> Icons.TwoTone.WbSunny }
    "fire" -> when (s) { IconStyle.FILLED -> Icons.Filled.LocalFireDepartment; IconStyle.OUTLINED -> Icons.Outlined.LocalFireDepartment; IconStyle.ROUNDED -> Icons.Rounded.LocalFireDepartment; IconStyle.TWO_TONE -> Icons.TwoTone.LocalFireDepartment }
    "leaf" -> when (s) { IconStyle.FILLED -> Icons.Filled.Eco; IconStyle.OUTLINED -> Icons.Outlined.Eco; IconStyle.ROUNDED -> Icons.Rounded.Eco; IconStyle.TWO_TONE -> Icons.TwoTone.Eco }
    "flower" -> when (s) { IconStyle.FILLED -> Icons.Filled.Spa; IconStyle.OUTLINED -> Icons.Outlined.Spa; IconStyle.ROUNDED -> Icons.Rounded.Spa; IconStyle.TWO_TONE -> Icons.TwoTone.Spa }
    "tree" -> when (s) { IconStyle.FILLED -> Icons.Filled.Park; IconStyle.OUTLINED -> Icons.Outlined.Park; IconStyle.ROUNDED -> Icons.Rounded.Park; IconStyle.TWO_TONE -> Icons.TwoTone.Park }
    "waves" -> when (s) { IconStyle.FILLED -> Icons.Filled.Water; IconStyle.OUTLINED -> Icons.Outlined.Water; IconStyle.ROUNDED -> Icons.Rounded.Water; IconStyle.TWO_TONE -> Icons.TwoTone.Water }
    "diamond" -> when (s) { IconStyle.FILLED -> Icons.Filled.Diamond; IconStyle.OUTLINED -> Icons.Outlined.Diamond; IconStyle.ROUNDED -> Icons.Rounded.Diamond; IconStyle.TWO_TONE -> Icons.TwoTone.Diamond }
    "rocket" -> when (s) { IconStyle.FILLED -> Icons.Filled.RocketLaunch; IconStyle.OUTLINED -> Icons.Outlined.RocketLaunch; IconStyle.ROUNDED -> Icons.Rounded.RocketLaunch; IconStyle.TWO_TONE -> Icons.TwoTone.RocketLaunch }
    "home" -> when (s) { IconStyle.FILLED -> Icons.Filled.Home; IconStyle.OUTLINED -> Icons.Outlined.Home; IconStyle.ROUNDED -> Icons.Rounded.Home; IconStyle.TWO_TONE -> Icons.TwoTone.Home }
    "build" -> when (s) { IconStyle.FILLED -> Icons.Filled.Build; IconStyle.OUTLINED -> Icons.Outlined.Build; IconStyle.ROUNDED -> Icons.Rounded.Build; IconStyle.TWO_TONE -> Icons.TwoTone.Build }
    "toolbox" -> when (s) { IconStyle.FILLED -> Icons.Filled.Handyman; IconStyle.OUTLINED -> Icons.Outlined.Handyman; IconStyle.ROUNDED -> Icons.Rounded.Handyman; IconStyle.TWO_TONE -> Icons.TwoTone.Handyman }
    "puzzle" -> when (s) { IconStyle.FILLED -> Icons.Filled.Extension; IconStyle.OUTLINED -> Icons.Outlined.Extension; IconStyle.ROUNDED -> Icons.Rounded.Extension; IconStyle.TWO_TONE -> Icons.TwoTone.Extension }
    "dice" -> when (s) { IconStyle.FILLED -> Icons.Filled.Casino; IconStyle.OUTLINED -> Icons.Outlined.Casino; IconStyle.ROUNDED -> Icons.Rounded.Casino; IconStyle.TWO_TONE -> Icons.TwoTone.Casino }
    "animation" -> when (s) { IconStyle.FILLED -> Icons.Filled.Animation; IconStyle.OUTLINED -> Icons.Outlined.Animation; IconStyle.ROUNDED -> Icons.Rounded.Animation; IconStyle.TWO_TONE -> Icons.TwoTone.Animation }
    "monitor" -> when (s) { IconStyle.FILLED -> Icons.Filled.Monitor; IconStyle.OUTLINED -> Icons.Outlined.Monitor; IconStyle.ROUNDED -> Icons.Rounded.Monitor; IconStyle.TWO_TONE -> Icons.TwoTone.Monitor }
    "desktop" -> when (s) { IconStyle.FILLED -> Icons.Filled.DesktopWindows; IconStyle.OUTLINED -> Icons.Outlined.DesktopWindows; IconStyle.ROUNDED -> Icons.Rounded.DesktopWindows; IconStyle.TWO_TONE -> Icons.TwoTone.DesktopWindows }
    "pc_screen" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.ScreenShare; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.ScreenShare; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.ScreenShare; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.ScreenShare }
    "cast" -> when (s) { IconStyle.FILLED -> Icons.Filled.CastConnected; IconStyle.OUTLINED -> Icons.Outlined.CastConnected; IconStyle.ROUNDED -> Icons.Rounded.CastConnected; IconStyle.TWO_TONE -> Icons.TwoTone.CastConnected }
    "touch_off" -> when (s) { IconStyle.FILLED -> Icons.Filled.DoNotTouch; IconStyle.OUTLINED -> Icons.Outlined.DoNotTouch; IconStyle.ROUNDED -> Icons.Rounded.DoNotTouch; IconStyle.TWO_TONE -> Icons.TwoTone.DoNotTouch }
    "grid_menu" -> when (s) { IconStyle.FILLED -> Icons.Filled.GridView; IconStyle.OUTLINED -> Icons.Outlined.GridView; IconStyle.ROUNDED -> Icons.Rounded.GridView; IconStyle.TWO_TONE -> Icons.TwoTone.GridView }
    "apps" -> when (s) { IconStyle.FILLED -> Icons.Filled.Apps; IconStyle.OUTLINED -> Icons.Outlined.Apps; IconStyle.ROUNDED -> Icons.Rounded.Apps; IconStyle.TWO_TONE -> Icons.TwoTone.Apps }
    "more" -> when (s) { IconStyle.FILLED -> Icons.Filled.MoreHoriz; IconStyle.OUTLINED -> Icons.Outlined.MoreHoriz; IconStyle.ROUNDED -> Icons.Rounded.MoreHoriz; IconStyle.TWO_TONE -> Icons.TwoTone.MoreHoriz }
    "menu" -> when (s) { IconStyle.FILLED -> Icons.Filled.Menu; IconStyle.OUTLINED -> Icons.Outlined.Menu; IconStyle.ROUNDED -> Icons.Rounded.Menu; IconStyle.TWO_TONE -> Icons.TwoTone.Menu }
    "disconnect" -> when (s) { IconStyle.FILLED -> Icons.Filled.PowerSettingsNew; IconStyle.OUTLINED -> Icons.Outlined.PowerSettingsNew; IconStyle.ROUNDED -> Icons.Rounded.PowerSettingsNew; IconStyle.TWO_TONE -> Icons.TwoTone.PowerSettingsNew }
    "logout" -> when (s) { IconStyle.FILLED -> Icons.AutoMirrored.Filled.Logout; IconStyle.OUTLINED -> Icons.AutoMirrored.Outlined.Logout; IconStyle.ROUNDED -> Icons.AutoMirrored.Rounded.Logout; IconStyle.TWO_TONE -> Icons.AutoMirrored.TwoTone.Logout }
    else -> null
}
