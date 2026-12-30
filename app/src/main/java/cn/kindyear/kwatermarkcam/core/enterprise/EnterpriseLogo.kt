package cn.kindyear.kwatermarkcam.core.enterprise

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import org.json.JSONObject
import kotlin.math.roundToInt

/** Embedded, bounded PNG only. No URL or external resource is ever resolved. */
internal class EnterpriseLogo private constructor(private val bitmap: Bitmap, private val x: Double, private val y: Double, private val fraction: Double, private val opacity: Double) {
    fun draw(canvas: Canvas, width: Int, height: Int) {
        val w = minOf(width * fraction, height * .5 * bitmap.width / bitmap.height)
        val h = w * bitmap.height / bitmap.width
        val left = (width-w)*x; val top = (height-h)*y
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = (opacity*255).roundToInt() }
        canvas.drawBitmap(bitmap, null, RectF(left.toFloat(),top.toFloat(),(left+w).toFloat(),(top+h).toFloat()),paint)
    }
    companion object {
        fun parse(value: JSONObject?): EnterpriseLogo? {
            if(value == null) return null
            val uri = value.getString("dataUrl")
            require(uri.length <= 46000 && uri.matches(Regex("data:image/png;base64,[A-Za-z0-9+/]+={0,2}"))) { "Logo 格式无效" }
            val bytes = Base64.decode(uri.substring(22),Base64.DEFAULT)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
            require(bounds.outMimeType == "image/png" && bounds.outWidth in 1..256 && bounds.outHeight in 1..256 && bounds.outWidth == value.getInt("pixelWidth") && bounds.outHeight == value.getInt("pixelHeight")) { "Logo 尺寸无效" }
            fun number(key: String, min: Double, max: Double): Double = value.getDouble(key).also { require(it.isFinite() && it in min..max) { "Logo 位置或样式无效" } }
            val x=number("x",0.0,1.0); val y=number("y",0.0,1.0); val fraction=number("widthFraction",.03,.5); val opacity=number("opacity",.05,1.0)
            val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))
            return EnterpriseLogo(bitmap,x,y,fraction,opacity)
        }
    }
}
