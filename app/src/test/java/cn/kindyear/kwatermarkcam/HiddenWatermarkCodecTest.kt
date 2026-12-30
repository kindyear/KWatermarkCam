package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.HiddenWatermarkCodec
import java.security.MessageDigest
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import org.junit.Assert.*
import org.junit.Test

class HiddenWatermarkCodecTest {
    private val payload = "0123456789abcdef0123456789abcdef40fecb1c056155c2cc50244f7c1a10fe"
    private fun source(width: Int, height: Int): ByteArray = ByteArray(width * height * 3).apply {
        for (y in 0 until height) for (x in 0 until width) {
            val index = (y * width + x) * 3
            this[index] = (70 + x % 160).toByte()
            this[index + 1] = (80 + y % 140).toByte()
            this[index + 2] = (90 + (x + y) % 120).toByte()
        }
    }
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    @Test fun kotlinOutputIsByteIdenticalToNodeFixedVectorAndDecodesItsOpaquePayload() {
        val input = source(640, 480)
        assertEquals("829644cb372e5ee068266cbff6550e8c60ba988ad5d70d55da5d7baedd84b9eb", hash(input))
        HiddenWatermarkCodec.embedRgb(input, 640, 480, payload)
        assertEquals("b1e878ae1b3530d006b59be3700f175063d6670bf54b87dd548d21165f63a83b", hash(input))
        assertEquals(payload, HiddenWatermarkCodec.extractRgb(input, 640, 480))
    }

    @Test fun ignoresIncompleteEdgesAndRejectsUnmarkedOrInsufficientImages() {
        val input = source(643, 483)
        val last = input.copyOfRange(input.lastIndex - 8, input.size)
        assertNull(HiddenWatermarkCodec.extractRgb(input, 643, 483))
        HiddenWatermarkCodec.embedRgb(input, 643, 483, payload)
        assertArrayEquals(last, input.copyOfRange(input.lastIndex - 8, input.size))
        assertEquals(payload, HiddenWatermarkCodec.extractRgb(input, 643, 483))
        assertNull(HiddenWatermarkCodec.extractRgb(ByteArray(120 * 120 * 3), 120, 120))
        assertThrows(IllegalArgumentException::class.java) { HiddenWatermarkCodec.embedRgb(ByteArray(120 * 120 * 3), 120, 120, payload) }
        assertThrows(IllegalArgumentException::class.java) { HiddenWatermarkCodec.embedRgb(source(640, 480), 640, 480, "invalid") }
    }
    @Test fun jvmImageIoBridgePreservesPayloadAndOptionallyExportsCrossEndSamples() {
        val width = 640
        val height = 480
        val rgb = source(width, height)
        HiddenWatermarkCodec.embedRgb(rgb, width, height, payload)
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until height) for (x in 0 until width) {
            val index = (y * width + x) * 3
            image.setRGB(x, y, ((rgb[index].toInt() and 255) shl 16) or
                ((rgb[index + 1].toInt() and 255) shl 8) or (rgb[index + 2].toInt() and 255))
        }
        // ImageIO is a host-test bridge only; production uses Android Bitmap/JPEG.
        val exportDirectory = System.getenv("KWC_HIDDEN_VECTOR_DIR")?.let(::File)
        val directory = exportDirectory ?: java.nio.file.Files.createTempDirectory("kwc-jvm-watermark").toFile()
        directory.mkdirs()
        try {
            val png = File(directory, "kotlin-jvm-vector.png")
            val jpeg = File(directory, "kotlin-jvm-vector-jpeg95.jpg")
            assertTrue(ImageIO.write(image, "png", png))
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            try {
                ImageIO.createImageOutputStream(jpeg).use { output ->
                    writer.output = output
                    val parameters = writer.defaultWriteParam.apply {
                        compressionMode = ImageWriteParam.MODE_EXPLICIT
                        compressionQuality = 0.95f
                    }
                    writer.write(null, javax.imageio.IIOImage(image, null, null), parameters)
                }
            } finally { writer.dispose() }
            for (file in listOf(png, jpeg)) {
                val decoded = ImageIO.read(file)
                val decodedRgb = ByteArray(width * height * 3)
                for (y in 0 until height) for (x in 0 until width) {
                    val pixel = decoded.getRGB(x, y)
                    val index = (y * width + x) * 3
                    decodedRgb[index] = (pixel shr 16).toByte()
                    decodedRgb[index + 1] = (pixel shr 8).toByte()
                    decodedRgb[index + 2] = pixel.toByte()
                }
                assertEquals(file.name, payload, HiddenWatermarkCodec.extractRgb(decodedRgb, width, height))
            }
            if (exportDirectory != null) {
                File(directory, "kotlin-jvm-vector.rgb").writeBytes(rgb)
                File(directory, "kotlin-jvm-vector.json").writeText(
                    """{"bridge":"JVM ImageIO; not Android Bitmap","width":640,"height":480,"payload":"$payload","encodedRgbSha256":"${hash(rgb)}","pngSha256":"${hash(png.readBytes())}","jpeg95Sha256":"${hash(jpeg.readBytes())}"}"""
                )
            }
        } finally { if (exportDirectory == null) directory.deleteRecursively() }
    }

}
