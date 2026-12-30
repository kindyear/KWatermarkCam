package cn.kindyear.kwatermarkcam

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import cn.kindyear.kwatermarkcam.feature.settings.EnterpriseScreen
import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import cn.kindyear.kwatermarkcam.core.enterprise.*
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanOptions
import dagger.hilt.android.EntryPointAccessors
import java.net.URL
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EnterpriseK40Test {
    @get:Rule
    val permissions: GrantPermissionRule =
        GrantPermissionRule.grant(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun foregroundDebugApp() {
        assumeTrue(context.packageName.endsWith(".verification"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .executeShellCommand(
                "am start -n ${context.packageName}/${MainActivity::class.java.name}"
            )
            .use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().use {
                    reader ->
                    reader.readText()
                }
            }
    }

    private fun screenshot(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val values =
            android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    "Pictures/KWatermarkCamVerification",
                )
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
        val uri =
            context.contentResolver.insert(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values,
            )!!
        context.contentResolver.openOutputStream(uri)!!.use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        context.contentResolver.update(
            uri,
            android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
            },
            null,
            null,
        )
        bitmap.recycle()
    }

    private fun decodeBinding(code: String): String {
        val matrix = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 512, 512)
        val pixels = IntArray(512 * 512) { i ->
            if (matrix[i % 512, i / 512]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        val decoded = MultiFormatReader()
            .decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(512, 512, pixels)))).text
        assertEquals(code, decoded)
        return decoded
    }

    @Test
    fun qrDecoderSingleUseBindingAndDarkEnterpriseControls() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        val code =
            JSONObject(URL("http://127.0.0.1:8788/test/binding").readText()).getString("code")
        val decoded = decodeBinding(code)
        val repository =
            EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        assertEquals("http://127.0.0.1:8788", repository.bindingServer(decoded))
        repository.activateBinding(decoded)
        assertTrue(repository.state.value.enabled)
        val scenario = DeviceActivitySession.launch(MainActivity::class.java)
        lateinit var model: CameraViewModel
        scenario.onActivity { model = ViewModelProvider(it)[CameraViewModel::class.java] }
        try {
            withContext(Dispatchers.Main) { model.text("theme", "dark") }
            withTimeout(30000) {
                while (
                    model.ui.value.settings.theme != "dark" ||
                        !model.camera.state.value.ready ||
                        model.cloudWatermark.value == null
                ) delay(100)
            }
            delay(1000)
            screenshot("k40-dark-enterprise")
            val previous = model.ui.value.settings.watermark
            withContext(Dispatchers.Main) { model.bool("watermark", !previous) }
            delay(100)
            assertEquals(previous, model.ui.value.settings.watermark)
            repository.setEnabled(false)
            delay(300)
            screenshot("k40-dark-personal")
        } finally {
            scenario.close()
        }
        assertTrue(runCatching { repository.activateBinding(decoded) }.isFailure)
        assertTrue(
            runCatching { repository.bindingServer("https://example.com/password") }.isFailure
        )
    }

    @Test
    fun bindingFeedbackAndInlineSync() = runBlocking<Unit> {
        val code = JSONObject(URL("http://127.0.0.1:8788/test/binding").readText()).getString("code")
        val screen = DeviceActivitySession.launch(MainActivity::class.java)
        try {
            lateinit var vm: CameraViewModel
            val decoded = decodeBinding(code)
            screen.onActivity {
                vm = ViewModelProvider(it)[CameraViewModel::class.java]
                vm.bindEnterprise(decoded)
            }
            VerificationUi.find { it.text?.toString()?.contains("扫码绑定成功") == true }
            val account = vm.enterpriseState.value
            assertEquals("企业管理员", account.displayName)
            assertEquals("owner", account.role)
            assertTrue(account.accountExpiry.isNotBlank())
            VerificationUi.clickText("企业模式")
            VerificationUi.find { it.text?.toString()?.contains("企业管理员 · 未分配部门 · 企业所有者") == true }
            VerificationUi.find { it.text?.toString()?.startsWith("账号有效期") == true }
            VerificationUi.find { it.text?.toString() == "照片同步" }
        } finally {
            screen.close()
        }
    }

    @Test
    fun scannerCameraPreviewOpensOnK40() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        val intent =
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("扫描企业激活二维码")
                .setBeepEnabled(false)
                .setCaptureActivity(EnterpriseScanActivity::class.java)
                .createScanIntent(context)
        val repository = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        assertEquals(0, repository.state.value.pending)
        if (repository.state.value.activated) repository.unbind()
        // Match the real settings flow: dispose the CameraScreen before opening ZXing.
        val settings = DeviceActivitySession.launch(MainActivity::class.java)
        settings.onActivity { activity ->
            val vm = ViewModelProvider(activity)[CameraViewModel::class.java]
            activity.setContent { MaterialTheme { EnterpriseScreen(vm) {} } }
        }
        VerificationUi.clickText("扫码绑定")
        VerificationUi.find { it.text?.toString()?.contains("扫描企业后台中的绑定二维码") == true }
        val scenario = DeviceActivitySession.launch<EnterpriseScanActivity>(intent)
        try {
            var ready = false
            withTimeout(15000) {
                while (!ready) {
                    scenario.onActivity { activity ->
                        val view =
                            activity.findViewById<
                                com.journeyapps.barcodescanner.DecoratedBarcodeView
                            >(
                                com.google.zxing.client.android.R.id.zxing_barcode_scanner
                            )
                        ready = view.barcodeView.isPreviewActive
                    }
                    delay(100)
                }
            }
            screenshot("k40-binding-scanner")
        } finally {
            scenario.close()
            settings.close()
        }
    }
}
