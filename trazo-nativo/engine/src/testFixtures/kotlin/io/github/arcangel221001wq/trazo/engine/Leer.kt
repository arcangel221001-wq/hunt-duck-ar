package io.github.arcangel221001wq.trazo.engine

import org.w3c.dom.Node
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/** Una imagen leída con otro programa (los lectores de Java): 0xAARRGGBB. */
class Picture(val w: Int, val h: Int, val px: IntArray) {
    fun at(x: Int, y: Int) = px[y * w + x]
}
fun readImage(b: ByteArray): Picture = ImageIO.read(ByteArrayInputStream(b)).let { Picture(it.width, it.height, it.getRGB(0, 0, it.width, it.height, null, 0, it.width)) }

/** Un GIF, con cada cuadro como lo mostraría un navegador, y cuánto dura (centésimas de segundo). */
class GifFrames(val w: Int, val h: Int, val shots: List<Shot>, val forever: Boolean) {
    class Shot(val px: IntArray, val cs: Int)

    companion object {
        fun read(b: ByteArray): GifFrames {
            val r = ImageIO.getImageReadersByFormatName("gif").next(); r.input = ImageIO.createImageInputStream(ByteArrayInputStream(b))
            fun Node.kid(n: String): Node? = (0 until childNodes.length).map { childNodes.item(it) }.firstOrNull { it.nodeName == n }
            fun Node.at(n: String) = attributes.getNamedItem(n).nodeValue
            val screen = r.streamMetadata.getAsTree("javax_imageio_gif_stream_1.0").kid("LogicalScreenDescriptor")!!
            val w = screen.at("logicalScreenWidth").toInt(); val h = screen.at("logicalScreenHeight").toInt()
            val c = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            var forever = false
            val out = ArrayList<Shot>()
            for (i in 0 until r.getNumImages(true)) {
                val t = r.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0")
                val d = t.kid("ImageDescriptor")!!; val g = t.kid("GraphicControlExtension")!!
                if (t.kid("ApplicationExtensions") != null) forever = true
                val x = d.at("imageLeftPosition").toInt(); val y = d.at("imageTopPosition").toInt()
                val im = r.read(i)
                c.createGraphics().run { drawImage(im, x, y, null); dispose() }
                out.add(Shot(c.getRGB(0, 0, w, h, null, 0, w), g.at("delayTime").toInt()))
                if (g.at("disposalMethod") == "restoreToBackgroundColor") for (v in y until y + im.height) for (u in x until x + im.width) c.setRGB(u, v, 0)
            }
            return GifFrames(w, h, out, forever)
        }
    }
}
