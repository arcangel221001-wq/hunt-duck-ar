package io.github.arcangel221001wq.trazo

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Archivos que la página manda en trozos (base64) hasta cerrarlos. Cada uno vive en
 * su propia carpeta dentro de [carpeta]. Se puede usar desde varios hilos.
 */
class Salidas(private val carpeta: File) {

    class Listo(val archivo: File, val modo: String)

    private class Abierto(val archivo: File, val modo: String, val flujo: FileOutputStream)

    private val abiertos = ConcurrentHashMap<String, Abierto>()

    /** Empieza un archivo y devuelve su id, o "" si no se pudo crear. */
    fun abrir(nombre: String, modo: String): String {
        val id = UUID.randomUUID().toString()
        val dir = File(carpeta, id)
        return try {
            if (!dir.mkdirs()) throw IOException("No se pudo crear $dir")
            val archivo = File(dir, Archivos.nombreSeguro(nombre))
            abiertos[id] = Abierto(archivo, modo, FileOutputStream(archivo))
            id
        } catch (e: IOException) {
            dir.deleteRecursively()
            ""
        }
    }

    /** Agrega un trozo. Si el id no existe o los datos no sirven devuelve false (y descarta el archivo). */
    fun escribir(id: String, base64: String): Boolean {
        val abierto = abiertos[id] ?: return false
        return try {
            abierto.flujo.write(Base64.getDecoder().decode(base64))
            true
        } catch (e: IllegalArgumentException) {
            descartar(id)
            false
        } catch (e: IOException) {
            descartar(id)
            false
        }
    }

    /** Cierra el archivo y lo entrega; null si el id no existe o no se pudo cerrar. */
    fun cerrar(id: String): Listo? {
        val abierto = abiertos.remove(id) ?: return null
        return try {
            abierto.flujo.close()
            Listo(abierto.archivo, abierto.modo)
        } catch (e: IOException) {
            abierto.archivo.parentFile?.deleteRecursively()
            null
        }
    }

    fun descartar(id: String) {
        val abierto = abiertos.remove(id) ?: return
        try {
            abierto.flujo.close()
        } catch (e: IOException) {
            // Se borra igual.
        }
        abierto.archivo.parentFile?.deleteRecursively()
    }

    /** Borra lo que quedó de antes de [antesDe] (milisegundos), salvo lo que sigue abierto. */
    fun limpiar(antesDe: Long) {
        carpeta.listFiles()?.forEach {
            if (!abiertos.containsKey(it.name) && it.lastModified() < antesDe) it.deleteRecursively()
        }
    }
}
