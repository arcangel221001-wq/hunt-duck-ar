package io.github.arcangel221001wq.trazo

import io.github.arcangel221001wq.trazo.engine.BrushKind
import io.github.arcangel221001wq.trazo.engine.Brushes

/** Una herramienta de la rueda: id (el mismo de la versión completa), nombre e ícono. */
class ToolDef(val id: String, val name: String, val icon: String)

object Tools {
    val all = listOf(
        ToolDef("pincel", "Pincel", "brush"), ToolDef("pluma", "Pluma G", "nib"), ToolDef("lapiz", "Lápiz", "pencil"),
        ToolDef("rotulador", "Rotulador", "marker"), ToolDef("aero", "Aerógrafo", "air"), ToolDef("borrador", "Borrador", "eraser"),
        ToolDef("dedo", "Difuminar", "smudge"), ToolDef("cubeta", "Bote de pintura", "bucket"), ToolDef("gotero", "Cuentagotas", "picker"),
        ToolDef("vertices", "Vértices", "vtx"), ToolDef("frect", "Rectángulo", "frect"), ToolDef("fell", "Elipse", "fell"),
        ToolDef("flinea", "Línea", "fline"), ToolDef("fpoli", "Polígono", "fpoli"),
        ToolDef("mano", "Mano", "hand"), ToolDef("rotvista", "Girar la vista", "rotview"), ToolDef("zoom", "Zoom", "zoom"),
    )
    private val byId = all.associateBy { it.id }
    fun def(id: String) = byId[id] ?: all[1]

    /** Formas que se dibujan arrastrando de un punto a otro. */
    val shapes = setOf("frect", "fell", "flinea", "fpoli")
    /** Herramientas que trabajan con un pincel de la biblioteca. */
    val brushes = setOf("paint", "smudge", "erase")
    /** Las que cambian la capa en vivo: lo que hacen entra al dibujo al terminar (o al elegir otra). */
    val live = setOf("transform", "adjust", "liquify")
    /** Las de paso: no se recuerdan, se vuelve a la de antes. */
    private val passing = live + setOf("pick", "gotero")

    /** La herramienta que usa los pinceles de esa clase, y al revés. */
    fun of(k: BrushKind) = when (k) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; BrushKind.PAINT -> "paint" }
    fun kindOf(tool: String) = when (tool) { "erase" -> BrushKind.ERASE; "smudge" -> BrushKind.SMUDGE; else -> BrushKind.PAINT }

    /** Con cuál se empieza si la última vez quedó [t] (en las versiones viejas, cada pincel era una herramienta). */
    fun atStart(t: String): String = when {
        Brushes.isBrush(t) -> of(Brushes.def(t).kind)
        // al volver a abrir la app no se sigue seleccionando, sino pintando
        t in passing || t == "select" -> "paint"
        t in brushes || t in byId -> t
        else -> "paint"
    }
    /** Se recuerda para la próxima vez. */
    fun lasting(t: String) = t !in passing
}

enum class Screen { GALLERY, CANVAS }
