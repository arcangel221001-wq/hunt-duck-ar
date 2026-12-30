package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Entre los Bitmap de Android y los píxeles del motor (RGBA premultiplicado, fila 0 arriba, uno a continuación del otro). */
object Images {
    fun buffer(w: Int, h: Int): ByteBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())

    /** Las tabletas guardan los colores de un Bitmap en RGBA; el simulador donde se prueba la app, en BGRA. */
    private val bgra by lazy {
        val b = buffer(1, 1)
        Bitmap.createBitmap(intArrayOf(Color.RED), 1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(b)
        b.get(0).toInt() == 0
    }
    private fun swap(px: ByteBuffer) { for (i in 0 until px.limit() step 4) { val r = px.get(i); px.put(i, px.get(i + 2)); px.put(i + 2, r) } }

    fun bitmap(px: ByteBuffer, w: Int, h: Int): Bitmap {
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        px.position(0)
        if (bgra) swap(px)
        bm.copyPixelsFromBuffer(px)
        px.position(0)
        if (bgra) swap(px)
        return bm
    }

    /** Los píxeles de [src] estirada a [w] × [h]; con [fit], sin deformarla: al centro, y achicada solo si no entra. */
    fun pixels(src: Bitmap, w: Int, h: Int, fit: Boolean = false): ByteBuffer {
        val ready = src.width == w && src.height == h && src.config == Bitmap.Config.ARGB_8888
        val bm = if (ready) src else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { c ->
            val dst = if (fit) {
                val k = min(1f, min(w.toFloat() / src.width, h.toFloat() / src.height))
                val dw = max(1, (src.width * k).roundToInt()); val dh = max(1, (src.height * k).roundToInt())
                val x = (w - dw) / 2; val y = (h - dh) / 2
                Rect(x, y, x + dw, y + dh)
            } else Rect(0, 0, w, h)
            Canvas(c).drawBitmap(src, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val px = buffer(w, h)
        bm.copyPixelsToBuffer(px)
        px.position(0)
        if (bgra) swap(px)
        if (bm !== src) bm.recycle()
        return px
    }

    /** Todo opaco y blanco (una máscara que deja ver toda la capa). */
    fun solid(w: Int, h: Int): ByteBuffer { val b = buffer(w, h); while (b.hasRemaining()) b.putInt(-1); b.position(0); return b }

    /**
     * Una imagen elegida (de la galería, la cámara, la nube…), derecha según su EXIF. Se copia a la tableta y se lee de ahí: el
     * archivo puede pesar lo que sea. Si mide mucho más de [maxSide] px por lado se achica al leerla.
     */
    fun read(input: InputStream, dir: File, maxSide: Int): Bitmap {
        val f = input.use { ImportFiles.copyTo(it, dir) } ?: throw Problem("No hay espacio en la tableta para abrir esa imagen")
        try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) throw Problem("No se pudo abrir esa imagen")
            var sample = 1
            while (o.outWidth / sample > maxSide * 2 || o.outHeight / sample > maxSide * 2) sample *= 2
            val bm = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false })
                ?: throw Problem("No se pudo abrir esa imagen")
            val orientation = runCatching { ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
            return upright(bm, orientation)
        } finally { f.delete() }
    }

    /** Gira la foto como dice su EXIF (las de la cámara suelen venir de costado). */
    private fun upright(bm: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            else -> return bm
        }
        val r = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
        if (r !== bm) bm.recycle()
        return r
    }
}
