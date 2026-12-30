package tech.shaffersoftworks.remotescreens.server.data.pictures

import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageEncoderTest {
    @Test
    fun aLargePictureIsReadSmaller() {
        assertEquals(500 to 500, sizeRead(width = 3000, height = 3000, shownAt = 240))
        assertEquals(750 to 500, sizeRead(width = 1500, height = 1000, shownAt = 240))
    }

    @Test
    fun aPictureNearItsSizeIsReadWhole() {
        assertEquals(900 to 900, sizeRead(width = 900, height = 900, shownAt = 240))
        assertEquals(64 to 64, sizeRead(width = 64, height = 64, shownAt = 240))
    }

    @Test
    fun whatIsNoPictureGivesNone() {
        assertNull(ImageEncoder.read(bytes = "<html>".toByteArray(), width = 240, height = 240))
    }

    private fun sizeRead(width: Int, height: Int, shownAt: Int): Pair<Int, Int>? {
        val bytes = ByteArrayOutputStream()

        ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpg", bytes)

        return ImageEncoder.read(bytes = bytes.toByteArray(), width = shownAt, height = shownAt)
            ?.let { it.width to it.height }
    }
}
