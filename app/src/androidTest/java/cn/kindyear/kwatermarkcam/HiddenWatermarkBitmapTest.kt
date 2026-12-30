package cn.kindyear.kwatermarkcam

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import cn.kindyear.kwatermarkcam.core.enterprise.HiddenWatermarkBitmap
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** No Activity, camera or system permission prompt; synthetic pixels in a disposable test app. */
class HiddenWatermarkBitmapTest {
    @Test fun nativeJpegRoundtripAndGeneratedEvidence() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue("Only run against isolated verification app", context.packageName.endsWith(".verification"))
        val payload = "0123456789abcdef0123456789abcdef40fecb1c056155c2cc50244f7c1a10fe"
        val width = 1080; val height = 1440
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val row = IntArray(width)
        for (y in 0 until height) {
            for (x in 0 until width) row[x] = android.graphics.Color.rgb(70 + x % 160, 80 + y % 140, 90 + (x + y) % 120)
            bitmap.setPixels(row, 0, width, 0, y, width, 1)
        }
        assertNull(HiddenWatermarkBitmap.extract(bitmap))
        val before = SystemClock.elapsedRealtimeNanos()
        HiddenWatermarkBitmap.embed(bitmap, payload)
        val embedMillis = (SystemClock.elapsedRealtimeNanos() - before) / 1000000.0
        val directory = File(context.getExternalFilesDir(null), "architecture-watermark").apply { mkdirs() }
        val jpeg = File(directory, "android-hidden-jpeg95.jpg")
        jpeg.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        File(directory, "android-hidden.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        val decoded = BitmapFactory.decodeFile(jpeg.path)
        val extractStart = SystemClock.elapsedRealtimeNanos()
        assertEquals(payload, HiddenWatermarkBitmap.extract(decoded))
        val extractMillis = (SystemClock.elapsedRealtimeNanos() - extractStart) / 1000000.0
        val recompressed = File(directory, "android-hidden-jpeg80.jpg")
        recompressed.outputStream().use { assertTrue(decoded.compress(Bitmap.CompressFormat.JPEG, 80, it)) }
        decoded.recycle()
        val reduced = BitmapFactory.decodeFile(recompressed.path)
        assertEquals(payload, HiddenWatermarkBitmap.extract(reduced))
        reduced.recycle()
        File(directory, "performance.json").writeText(JSONObject().put("width", width).put("height", height).put("payload", payload).put("embedMillis", embedMillis).put("extractMillis", extractMillis).put("extraArgbBandBytes", width * 8 * 4).put("device", android.os.Build.MODEL).put("androidSdk", android.os.Build.VERSION.SDK_INT).toString(2))
    }
    @Test fun nativeCameraResolutionPerformance() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue(context.packageName.endsWith(".verification"))
        val payload = "0123456789abcdef0123456789abcdef40fecb1c056155c2cc50244f7c1a10fe"
        val results = org.json.JSONArray()
        for ((width, height) in listOf(1440 to 1920, 3000 to 4000)) {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val row = IntArray(width)
            for (y in 0 until height) {
                for (x in 0 until width) row[x] = android.graphics.Color.rgb(70 + x % 160, 80 + y % 140, 90 + (x + y) % 120)
                bitmap.setPixels(row, 0, width, 0, y, width, 1)
            }
            val heapBefore = android.os.Debug.getNativeHeapAllocatedSize()
            val start = SystemClock.elapsedRealtimeNanos()
            HiddenWatermarkBitmap.embed(bitmap, payload)
            val embedMillis = (SystemClock.elapsedRealtimeNanos() - start) / 1000000.0
            val directory = File(context.getExternalFilesDir(null), "architecture-watermark").apply { mkdirs() }
            val jpeg = File(directory, "performance-$width-$height.jpg")
            jpeg.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            bitmap.recycle()
            val decoded = BitmapFactory.decodeFile(jpeg.path)
            val extractStart = SystemClock.elapsedRealtimeNanos()
            assertEquals(payload, HiddenWatermarkBitmap.extract(decoded))
            val extractMillis = (SystemClock.elapsedRealtimeNanos() - extractStart) / 1000000.0
            val heapAfter = android.os.Debug.getNativeHeapAllocatedSize()
            decoded.recycle()
            results.put(JSONObject().put("width", width).put("height", height).put("embedMillis", embedMillis)
                .put("extractMillis", extractMillis).put("extraArgbBandBytes", width * 8 * 4)
                .put("nativeHeapBefore", heapBefore).put("nativeHeapAfter", heapAfter)
                .put("sampleCount", 1).put("note", "Single synthetic run; heap snapshots are not a peak-memory measurement"))
        }
        File(context.getExternalFilesDir(null), "architecture-watermark/resolution-performance.json").writeText(results.toString(2))
    }

}
