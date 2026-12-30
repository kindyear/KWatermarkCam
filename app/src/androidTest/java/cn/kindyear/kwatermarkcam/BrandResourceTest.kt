package cn.kindyear.kwatermarkcam

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Render actual Android resources without opening an Activity or requesting permissions. */
class BrandResourceTest {
    @Test fun renderLauncherAboutAndBothSplashThemes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("Only use the isolated verification package", context.packageName.endsWith(".verification"))
        val output = File(context.getExternalFilesDir(null), "brand-verification").apply { mkdirs() }
        fun render(name: String, resource: Int, night: Boolean = false) {
            val config = Configuration(context.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            val themed = context.createConfigurationContext(config)
            val image = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            canvas.drawColor(if (night) android.graphics.Color.rgb(17,17,17) else android.graphics.Color.WHITE)
            val drawable = requireNotNull(themed.getDrawable(resource))
            drawable.setBounds(0,0,432,432)
            drawable.draw(canvas)
            assertNotEquals("Center mark must contrast with its surround", image.getPixel(216,216), image.getPixel(216,152))
            File(output, "$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
            image.recycle()
        }
        render("about-logo", R.drawable.ic_app)
        render("splash-light", R.drawable.splash_brand)
        render("splash-dark", R.drawable.splash_brand, true)
        render("launcher", R.mipmap.ic_launcher)
    }
}
