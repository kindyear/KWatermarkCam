@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.*
import kotlinx.cinterop.*
import platform.Foundation.NSMutableData
import platform.posix.memcpy

/** BGRA pixels from an opaque sRGB CGContext. Copy one band, never bridge individual pixels. */
object EnterpriseBridge {
    fun watermark(data: NSMutableData, width: Int, height: Int, payload: String?): String? {
        if (width !in 8..12000 || height !in 8..12000 ||
            data.length.toLong() != width.toLong() * height * 4) return null
        if (payload != null && (width / 8 * (height / 8) < 1480 ||
                !Regex("[a-f0-9]{64}").matches(payload))) return null
        val encoder = payload?.let { HiddenWatermarkCodec.Encoder(it) }
        val decoder = HiddenWatermarkCodec.Decoder()
        val band = IntArray(width * 8)
        val bytes = data.mutableBytes?.reinterpret<ByteVar>() ?: return null
        band.usePinned { pinned ->
            for (y in 0..height - 8 step 8) {
                val row = bytes + y * width * 4
                memcpy(pinned.addressOf(0), row, (band.size * 4).toULong())
                if (encoder == null) decoder.readBand(band, width) else {
                    encoder.embedBand(band, width)
                    memcpy(row, pinned.addressOf(0), (band.size * 4).toULong())
                }
            }
        }
        return payload ?: decoder.payload()
    }

    fun contains(type: String, coordinates: List<Double>, radius: Double, lng: Double, lat: Double): Boolean {
        if (coordinates.isEmpty() || coordinates.size % 2 != 0) return false
        val points = coordinates.chunked(2).map { it[0] to it[1] }
        return EnterpriseGeofence.contains(EnterpriseFence(type, points.first(), radius, points), lng, lat)
    }
}
