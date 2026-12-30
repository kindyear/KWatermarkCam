package cn.kindyear.kwatermarkcam

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import cn.kindyear.kwatermarkcam.core.enterprise.*
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue

/** Isolated app ID only: never switches the user's bound debug installation. */
class CameraLayoutVerificationTest {
    @get:Rule val permissions = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun foreground() {
        assumeTrue(context.packageName.endsWith(".verification"))
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("am start -n ${context.packageName}/${MainActivity::class.java.name}").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().use { reader -> reader.readText() }
        }
    }
    private fun preview(view: View): PreviewView? {
        if (view is PreviewView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) preview(view.getChildAt(i))?.let { return it }
        return null
    }
    @Test fun cameraViewportAndWatermarkNavigation() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("layoutPhase") ?: "after"
        val repository = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        repository.activate("http://127.0.0.1:8788", "android-test", "Android-test-only-2026!")
        val scenario = DeviceActivitySession.launch(MainActivity::class.java)
        lateinit var model: CameraViewModel
        scenario.onActivity { model = ViewModelProvider(it)[CameraViewModel::class.java] }
        val metrics = JSONObject()
        try {
            withTimeout(30000) { while (model.ui.value.loading || !model.camera.state.value.ready) delay(100) }
            for ((mode, enabled) in listOf("personal" to false, "enterprise" to true)) {
                repository.setEnabled(enabled)
                for ((aspect, wide) in listOf("4x3" to false, "16x9" to true)) {
                    withContext(Dispatchers.Main) { model.bool("wide", wide) }
                    delay(1200)
                    val name = "$mode-$aspect"
                    var width = 0; var height = 0
                    scenario.onActivity { val v = requireNotNull(preview(it.window.decorView)); width=v.width; height=v.height }
                    assertTrue(width > 0 && height > 0)
                    assertEquals(if (wide) 9.0/16 else 3.0/4, width.toDouble()/height, .015)
                    metrics.put(name, JSONObject().put("width",width).put("height",height))
                    val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                    File(context.getExternalFilesDir(null), "camera-$phase-$name.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG,100,it) }
                    screen.recycle()
                }
            }
            val directory = context.getExternalFilesDir(null)!!
            if (phase == "after") {
                val before = JSONObject(File(directory,"camera-layout-before.json").readText())
                var gains = 0
                for (key in metrics.keys()) {
                    val w=metrics.getJSONObject(key).getInt("width"); val h=metrics.getJSONObject(key).getInt("height")
                    val bw=before.getJSONObject(key).getInt("width"); val bh=before.getJSONObject(key).getInt("height")
                    assertTrue("$key preview must not shrink", w>=bw-2 && h>=bh-2)
                    if (w>bw+2 || h>bh+2) gains++
                }
                assertTrue("At least one camera mode must gain viewfinder area", gains > 0)
            }
            File(directory,"camera-layout-$phase.json").writeText(metrics.toString(2))
            withContext(Dispatchers.Main) { model.bool("wide", false) }
            if (phase == "after" || phase == "regression") {
                delay(800)
                val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
                fun find(node: android.view.accessibility.AccessibilityNodeInfo?, match: (android.view.accessibility.AccessibilityNodeInfo) -> Boolean): android.view.accessibility.AccessibilityNodeInfo? {
                    if (node == null) return null
                    if (match(node)) return node
                    for (i in 0 until node.childCount) find(node.getChild(i), match)?.let { return it }
                    return null
                }
                var button = requireNotNull(find(automation.rootInActiveWindow) { it.contentDescription?.toString() == "企业水印设置" })
                while (!button.isClickable && button.parent != null) button = button.parent
                assertTrue(button.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                delay(800)
                assertNotNull(find(automation.rootInActiveWindow) { it.text?.toString() == "企业水印" })
                assertNotNull(find(automation.rootInActiveWindow) { it.text?.toString()?.contains("Android 共享水印") == true })
                assertTrue(repository.state.value.enabled)
                val screen = automation.takeScreenshot()
                File(directory, "enterprise-watermark-navigation.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG,100,it) }
                screen.recycle()
            }
        } finally { scenario.close() }
    }
}
