package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GlSmokeTest {
    @Test fun contextoYFramebuffer() {
        val gl = TestGL.gl
        println("GL: " + TestGL.info)
        val tex = gl.genTexture()
        gl.bindTexture(GL.TEXTURE_2D, tex)
        gl.texImage2D(GL.TEXTURE_2D, 0, GL.RGBA8, 8, 8, GL.RGBA, GL.UNSIGNED_BYTE, null)
        val fb = gl.genFramebuffer()
        gl.bindFramebuffer(GL.FRAMEBUFFER, fb)
        gl.framebufferTexture2D(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, tex, 0)
        assertEquals(GL.FRAMEBUFFER_COMPLETE, gl.checkFramebufferStatus(GL.FRAMEBUFFER))
        gl.viewport(0, 0, 8, 8); gl.clearColor(1f, 0f, 0f, 1f); gl.clear(GL.COLOR_BUFFER_BIT)
        val px = ByteBuffer.allocateDirect(8 * 8 * 4).order(ByteOrder.nativeOrder())
        gl.readPixels(0, 0, 8, 8, GL.RGBA, GL.UNSIGNED_BYTE, px)
        assertEquals(255, px.get(0).toInt() and 255)
        assertEquals(0, px.get(1).toInt() and 255)
        assertEquals(255, px.get(3).toInt() and 255)
        println("extensiones con color_buffer: " + (gl.getString(GL.EXTENSIONS) ?: "").split(' ').filter { "color_buffer" in it })
    }
}
