package cn.kindyear.kwatermarkcam.core.enterprise

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/** Versioned Haar/DCT-QIM adaptation of MIT invisible-watermark; not upstream wire compatible.
 * CRC detects bit errors only. The server authenticates the opaque HMAC-bound payload.
 */
object HiddenWatermarkCodec {
    const val ALGORITHM = "kwc-dwtdct-qim-v1"
    const val FRAME_BYTES = 37
    private const val BITS = FRAME_BYTES * 8
    private const val SCALE = 36.0
    private val basis = Array(4) { k -> DoubleArray(4) { n -> (if (k == 0) .5 else sqrt(.5)) * cos(kotlin.math.PI * (2 * n + 1) * k / 8) } }

    fun requireEmbeddingSize(width: Int, height: Int) {
        require(width > 0 && height > 0 && width / 8L * (height / 8L) >= BITS * 5) { "照片尺寸太小，无法可靠嵌入企业隐藏水印" }
    }

    private fun crc16(bytes: ByteArray, length: Int): Int {
        var crc = 0xffff
        for (index in 0 until length) {
            crc = crc xor ((bytes[index].toInt() and 255) shl 8)
            repeat(8) { crc = (if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1) and 0xffff }
        }
        return crc
    }

    private fun frame(payload: String): ByteArray {
        require(Regex("[a-fA-F0-9]{64}").matches(payload)) { "隐藏水印载荷无效" }
        return ByteArray(FRAME_BYTES).apply {
            this[0] = 0x4b; this[1] = 0x57; this[2] = 1
            repeat(32) { this[it + 3] = payload.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            val crc = crc16(this, 35); this[35] = (crc ushr 8).toByte(); this[36] = crc.toByte()
        }
    }

    private class Transform {
        val ll = DoubleArray(16)
        val coeff = DoubleArray(16)
        val next = DoubleArray(16)
        private val temp = DoubleArray(16)
        fun apply(input: DoubleArray, output: DoubleArray, inverse: Boolean = false) {
            temp.fill(0.0); output.fill(0.0)
            if (!inverse) {
                for (r in 0..3) for (k in 0..3) for (n in 0..3) temp[r * 4 + k] += input[r * 4 + n] * basis[k][n]
                for (k in 0..3) for (c in 0..3) for (n in 0..3) output[k * 4 + c] += basis[k][n] * temp[n * 4 + c]
            } else {
                for (r in 0..3) for (n in 0..3) for (k in 0..3) temp[r * 4 + n] += input[r * 4 + k] * basis[k][n]
                for (n in 0..3) for (c in 0..3) for (k in 0..3) output[n * 4 + c] += basis[k][n] * temp[k * 4 + c]
            }
        }
        private fun luma(color: Int) = .299 * ((color ushr 16) and 255) + .587 * ((color ushr 8) and 255) + .114 * (color and 255)
        fun load(pixels: IntArray, stride: Int, x: Int) {
            for (row in 0..3) for (col in 0..3) {
                val i = row * 2 * stride + x + col * 2
                ll[row * 4 + col] = (luma(pixels[i]) + luma(pixels[i + 1]) + luma(pixels[i + stride]) + luma(pixels[i + stride + 1])) / 2
            }
            apply(ll, coeff)
        }
    }

    /** A band is exactly eight scanlines. Workspace is O(width), not another full photo bitmap. */
    class Encoder(payload: String) {
        private val bytes = frame(payload)
        private val transform = Transform()
        private var block = 0
        fun embedBand(pixels: IntArray, width: Int) {
            require(pixels.size >= width * 8)
            for (x in 0..width - 8 step 8) {
                transform.load(pixels, width, x)
                val bitIndex = block % BITS
                val bit = ((bytes[bitIndex / 8].toInt() and 255) ushr (7 - bitIndex % 8)) and 1
                val value = transform.coeff[1]
                transform.coeff[1] = (if (value < 0) -1 else 1) * (floor(abs(value) / SCALE) + .25 + .5 * bit) * SCALE
                transform.apply(transform.coeff, transform.next, inverse = true)
                for (row in 0..3) for (col in 0..3) {
                    val delta = (transform.next[row * 4 + col] - transform.ll[row * 4 + col]) / 2
                    for (dy in 0..1) for (dx in 0..1) {
                        val i = (row * 2 + dy) * width + x + col * 2 + dx
                        val original = pixels[i]
                        fun adjusted(shift: Int) = floor(((original ushr shift) and 255) + delta + .5).toInt().coerceIn(0, 255)
                        pixels[i] = (original and -0x1000000) or (adjusted(16) shl 16) or (adjusted(8) shl 8) or adjusted(0)
                    }
                }
                block++
            }
        }
    }

    class Decoder {
        private val transform = Transform()
        private val ones = IntArray(BITS)
        private val counts = IntArray(BITS)
        private var block = 0
        fun readBand(pixels: IntArray, width: Int) {
            require(pixels.size >= width * 8)
            for (x in 0..width - 8 step 8) {
                transform.load(pixels, width, x)
                val index = block % BITS
                if (abs(transform.coeff[1]) % SCALE > SCALE / 2) ones[index]++
                counts[index]++; block++
            }
        }
        fun payload(): String? {
            if (block < BITS * 3) return null
            val bytes = ByteArray(FRAME_BYTES)
            for (i in 0 until BITS) if (ones[i] * 2 > counts[i]) bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
            if (bytes[0] != 0x4b.toByte() || bytes[1] != 0x57.toByte() || bytes[2] != 1.toByte()) return null
            val expected = ((bytes[35].toInt() and 255) shl 8) or (bytes[36].toInt() and 255)
            if (crc16(bytes, 35) != expected) return null
            return bytes.sliceArray(3..34).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        }
    }

    fun embedRgb(rgb: ByteArray, width: Int, height: Int, payload: String) {
        require(rgb.size.toLong() == width.toLong() * height * 3)
        requireEmbeddingSize(width, height)
        val encoder = Encoder(payload)
        bands(rgb, width, height) { pixels -> encoder.embedBand(pixels, width) }
    }

    fun extractRgb(rgb: ByteArray, width: Int, height: Int): String? {
        if (rgb.size.toLong() != width.toLong() * height * 3) return null
        val decoder = Decoder()
        bands(rgb, width, height, writeBack = false) { pixels -> decoder.readBand(pixels, width) }
        return decoder.payload()
    }

    private inline fun bands(rgb: ByteArray, width: Int, height: Int, writeBack: Boolean = true, operation: (IntArray) -> Unit) {
        val pixels = IntArray(width * 8)
        for (y in 0..height - 8 step 8) {
            val start = y * width * 3
            for (i in pixels.indices) { val p = start + i * 3; pixels[i] = -0x1000000 or ((rgb[p].toInt() and 255) shl 16) or ((rgb[p + 1].toInt() and 255) shl 8) or (rgb[p + 2].toInt() and 255) }
            operation(pixels)
            if (writeBack) for (i in pixels.indices) { val p = start + i * 3; rgb[p] = (pixels[i] ushr 16).toByte(); rgb[p + 1] = (pixels[i] ushr 8).toByte(); rgb[p + 2] = pixels[i].toByte() }
        }
    }
}
