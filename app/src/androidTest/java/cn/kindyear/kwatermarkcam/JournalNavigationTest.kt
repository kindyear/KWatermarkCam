package cn.kindyear.kwatermarkcam

import android.Manifest
import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.rule.GrantPermissionRule
import cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseScanActivity
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/**
 * Run on the isolated app after the first-use choice. No enterprise activation. Restore appearance
 * and clean up only newly generated test images.
 */
class JournalNavigationTest {
    @get:Rule val camera = GrantPermissionRule.grant(Manifest.permission.CAMERA)
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun themeAutoSavesAndResetDialogCanBeCancelled() =
        runBlocking<Unit> {
            DeviceActivitySession.launch(MainActivity::class.java).use { session ->
                lateinit var vm: CameraViewModel
                session.onActivity { vm = ViewModelProvider(it)[CameraViewModel::class.java] }
                withTimeout(15000) {
                    while (!vm.camera.state.value.ready || vm.ui.value.loading) delay(50)
                }
                val binding = vm.camera.bindingGeneration
                VerificationUi.clickText("设置")
                VerificationUi.find { it.text?.toString() == "相机偏好" }
                delay(500)
                val original = vm.ui.value.settings
                VerificationUi.clickText("外观与主题")
                try {
                    VerificationUi.find { it.text?.toString() == "显示模式" }
                    delay(500)
                    VerificationUi.clickText("雾紫")
                    VerificationUi.clickText(if (original.theme == "dark") "浅色" else "深色")
                    val expected =
                        original.copy(
                            accent = 4,
                            dynamicColor = false,
                            theme = if (original.theme == "dark") "light" else "dark",
                        )
                    withTimeout(5000) { while (vm.ui.value.settings != expected) delay(50) }
                    VerificationUi.clickText("返回")
                    VerificationUi.find { it.text?.toString() == "相机偏好" }
                    assertEquals(expected, vm.ui.value.settings)
                } finally {
                    session.onActivity {
                        vm.appearance(original.theme, original.dynamicColor, original.accent)
                    }
                    withTimeout(5000) { while (vm.ui.value.settings != original) delay(50) }
                }
                assertEquals(original, vm.ui.value.settings)
                Thread.sleep(450)
                VerificationUi.clickText("返回")
                VerificationUi.find {
                    it.contentDescription?.toString() == context.getString(R.string.shutter)
                }
                withTimeout(5000) { while (!vm.camera.streaming) delay(30) }
                assertEquals(binding, vm.camera.bindingGeneration)
                assertTrue(vm.camera.state.value.ready)
                VerificationUi.clickText("编辑水印")
                VerificationUi.clickText("重置")
                VerificationUi.clickText("取消")
                Thread.sleep(450)
                VerificationUi.find { it.text?.toString() == "保存并使用" }
                assertFalse(vm.editor.value.dirty)
                assertEquals(original, vm.ui.value.settings)
            }
        }

    @Test
    fun twoShuttersPublishInOrder() =
        runBlocking<Unit> {
            DeviceActivitySession.launch(MainActivity::class.java).use { session ->
                lateinit var vm: CameraViewModel
                session.onActivity { vm = ViewModelProvider(it)[CameraViewModel::class.java] }
                withTimeout(20000) {
                    while (
                        !vm.camera.state.value.ready || vm.ui.value.loading || vm.capture.value.busy
                    ) delay(30)
                }
                check(!vm.enterpriseState.value.enabled && vm.capture.value.pending == null)
                if (vm.camera.state.value.maxZoom >= 1.6f && vm.camera.state.value.minZoom <= 1f) {
                    session.onActivity { vm.camera.zoom(1.6f) }
                    VerificationUi.find { it.text?.toString() == "1.6×" }
                    session.onActivity { vm.camera.zoom(1f) }
                    VerificationUi.find { it.text?.toString() == "1×" }
                }
                val originals = vm.ui.value.photos.map { it.id }.toSet()
                val events =
                    async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        vm.camera.shutterEvents.take(2).count()
                    }
                val start = android.os.SystemClock.elapsedRealtime()
                session.onActivity { vm.shoot() }
                withTimeout(10000) { while (!vm.capture.value.canShoot(false)) delay(15) }
                val next = android.os.SystemClock.elapsedRealtime() - start
                session.onActivity { vm.shoot() }
                withTimeout(30000) {
                    while (
                        vm.capture.value.busy ||
                            vm.ui.value.photos.count { it.id !in originals } < 2
                    ) delay(50)
                }
                val photos = vm.ui.value.photos.filter { it.id !in originals }
                android.util.Log.i(
                    "JournalCapture",
                    "nextMs=$next pairMs=${android.os.SystemClock.elapsedRealtime() - start}",
                )
                assertEquals(2, photos.size)
                assertEquals(photos.maxBy { it.createdAt }.id, vm.capture.value.lastPhoto?.id)
                assertNull(vm.capture.value.pending)
                photos.forEach {
                    assertTrue(it.width > 0 && it.height > 0)
                    assertTrue(vm.photoRepository.isReadable(it.uri))
                }
                assertEquals(2, withTimeout(3000) { events.await() })
                try {
                    VerificationUi.clickText("最近照片")
                    VerificationUi.find { it.text?.toString() == "系统查看" }
                    delay(500)
                    VerificationUi.clickText("删除")
                    VerificationUi.find { it.text?.toString() == "删除 1 张照片？" }
                    VerificationUi.clickText("取消")
                    delay(450)
                    assertTrue(photos.all { vm.photoRepository.isReadable(it.uri) })
                    VerificationUi.clickText("返回")
                    delay(550)
                    VerificationUi.clickText("管理")
                    VerificationUi.find { it.text?.toString() == "已选 0 张" }
                } finally {
                    // Only remove the two test outputs from this isolated run.
                    session.onActivity { vm.deletePhotos(photos) }
                    withTimeout(5000) {
                        while (
                            vm.deletingPhotos.value ||
                                vm.ui.value.photos.any { it.id !in originals }
                        ) delay(50)
                    }
                    assertNull(vm.capture.value.lastPhoto)
                    photos.forEach { assertFalse(vm.photoRepository.isReadable(it.uri)) }
                }
            }
        }

    @Test
    fun scanFrameShowsCameraWithoutConsumingBindingCodes() =
        runBlocking<Unit> {
            DeviceActivitySession.launch(MainActivity::class.java).use { main ->
                VerificationUi.clickText("设置")
                Thread.sleep(600)
                val intent =
                    ScanOptions()
                        .setCaptureActivity(EnterpriseScanActivity::class.java)
                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setBeepEnabled(false)
                        .setPrompt(context.getString(R.string.scan_prompt))
                        .createScanIntent(context)
                main.onActivity { it.startActivity(intent) }
                VerificationUi.find {
                    it.text?.toString() == context.getString(R.string.scan_prompt)
                }
                DeviceActivitySession.launch<EnterpriseScanActivity>(intent).use { session ->
                    var active = false
                    withTimeout(15000) {
                        while (!active) {
                            session.onActivity {
                                val camera =
                                    it.findViewById<DecoratedBarcodeView>(
                                            com.google.zxing.client.android.R.id
                                                .zxing_barcode_scanner
                                        )
                                        .barcodeView
                                active = camera.isPreviewActive
                                if (active)
                                    assertEquals(
                                        camera.framingRectSize.width,
                                        camera.framingRectSize.height,
                                    )
                            }
                            delay(120)
                        }
                    }
                }
            }
        }
}
