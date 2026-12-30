package cn.kindyear.kwatermarkcam.core.enterprise

import android.graphics.Bitmap

/** Runs off-main on the already normalized, mutable sRGB photo before its only JPEG encoding. */
object HiddenWatermarkBitmap {
    fun embed(bitmap: Bitmap, payload: String) {
        require(bitmap.isMutable) { "隐藏水印需要可编辑图片" }
        HiddenWatermarkCodec.requireEmbeddingSize(bitmap.width, bitmap.height)
        val encoder = HiddenWatermarkCodec.Encoder(payload)
        val band = IntArray(bitmap.width * 8)
        for (y in 0..bitmap.height - 8 step 8) {
            bitmap.getPixels(band, 0, bitmap.width, 0, y, bitmap.width, 8)
            encoder.embedBand(band, bitmap.width)
            bitmap.setPixels(band, 0, bitmap.width, 0, y, bitmap.width, 8)
        }
    }

    fun extract(bitmap: Bitmap): String? {
        val decoder = HiddenWatermarkCodec.Decoder()
        val band = IntArray(bitmap.width * 8)
        for (y in 0..bitmap.height - 8 step 8) {
            bitmap.getPixels(band, 0, bitmap.width, 0, y, bitmap.width, 8)
            decoder.readBand(band, bitmap.width)
        }
        return decoder.payload()
    }
}
