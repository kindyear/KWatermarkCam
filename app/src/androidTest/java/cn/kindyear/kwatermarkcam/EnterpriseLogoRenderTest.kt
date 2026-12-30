package cn.kindyear.kwatermarkcam

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseScene
import org.json.JSONObject
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Test
import org.junit.Assert.*

/** Same 1000x1200 / x=1,y=0,width=.2 vector as tests/watermark-logo.test.ts. */
class EnterpriseLogoRenderTest {
    @Test fun independentLogoDrawnOutsideCardAndRejectsExternalResources() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(context.packageName.endsWith(".verification"))
        val source = Bitmap.createBitmap(100,50,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val bytes = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.PNG,100,it) }.toByteArray()
        val logo = JSONObject().put("dataUrl","data:image/png;base64,"+Base64.encodeToString(bytes,Base64.NO_WRAP))
            .put("pixelWidth",100).put("pixelHeight",50).put("widthFraction",.2).put("x",1).put("y",0).put("opacity",1)
        fun scene(value: JSONObject?) = EnterpriseScene(JSONObject().put("width",1000).put("height",1200).put("items",JSONArray()).put("logo",value))
        val output = Bitmap.createBitmap(1000,1200,Bitmap.Config.ARGB_8888)
        scene(logo).draw(Canvas(output),1000,1200)
        assertEquals(Color.RED,output.getPixel(900,20))
        assertEquals(Color.TRANSPARENT,output.getPixel(700,20))
        val directory = File(context.getExternalFilesDir(null),"logo-verification").apply{mkdirs()}
        File(directory,"logo-outside-card.png").outputStream().use { output.compress(Bitmap.CompressFormat.PNG,100,it) }
        output.eraseColor(Color.TRANSPARENT)
        scene(null).draw(Canvas(output),1000,1200)
        assertEquals(Color.TRANSPARENT,output.getPixel(900,20))
        try { scene(JSONObject(logo.toString()).put("dataUrl","https://bad.invalid/logo.png")); fail("External Logo URL must be rejected") } catch (_:IllegalArgumentException) { }
        try { scene(JSONObject(logo.toString()).put("pixelWidth",10000)); fail("Invalid dimensions must be rejected") } catch (_:IllegalArgumentException) { }
        output.eraseColor(Color.TRANSPARENT)
        scene(JSONObject(logo.toString()).put("opacity",.5)).draw(Canvas(output),1000,1200)
        assertEquals(128,Color.alpha(output.getPixel(900,20)))
        source.recycle();output.recycle()
    }
}
