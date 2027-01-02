package cn.kindyear.kwatermarkcam

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import cn.kindyear.kwatermarkcam.feature.settings.EnterpriseScreen
import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import cn.kindyear.kwatermarkcam.core.database.AppDatabase
import cn.kindyear.kwatermarkcam.core.enterprise.*
import cn.kindyear.kwatermarkcam.core.storage.*
import cn.kindyear.kwatermarkcam.core.watermark.WatermarkRenderer
import cn.kindyear.kwatermarkcam.domain.model.*
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run explicitly against scripts/android-fixture.ts; fixture uses isolated MySQL tables. */
@RunWith(AndroidJUnit4::class)
class EnterpriseIntegrationTest {
    @get:Rule
    val permissions: GrantPermissionRule =
        GrantPermissionRule.grant(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server: String get() = InstrumentationRegistry.getArguments().getString("enterpriseServer") ?: "http://127.0.0.1:8788"

    @Before
    fun foregroundDebugApp() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        assumeTrue(context.packageName.endsWith(".verification"))
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
            "am start -n ${context.packageName}/${MainActivity::class.java.name}"
        ).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().use { reader -> reader.readText() } }
    }

    private fun get(path: String, post: Boolean = false, body: JSONObject? = null): JSONObject {
        val connection = URL("$server$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 60000
        if (post) connection.requestMethod = "POST"
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        return try {
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun verificationBody(code: String): JSONObject {
        val answer = InstrumentationRegistry.getArguments().getString("fixtureCaptcha")
        require(answer == "TEST5") { "请仅对 KWC_FIXTURE_CAPTCHA=true 的隔离fixture运行公共校验测试" }
        return JSONObject().put("code", code).put("challengeId", get("/api/verify/challenge").getString("id")).put("answer", answer)
    }

    private fun writeTicketJpeg(file: File, payload: JSONObject) {
        val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val row = IntArray(640)
        for (y in 0 until 480) {
            for (x in 0 until 640) row[x] = Color.rgb(70 + x % 160, 80 + y % 140, 90 + (x + y) % 120)
            bitmap.setPixels(row, 0, 640, 0, y, 640, 1)
        }
        payload.getJSONObject("ticket").optJSONObject("hiddenWatermark")?.let { HiddenWatermarkBitmap.embed(bitmap, it.getString("payload")) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
    }

    private fun saveScreen(name: String) {
        val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/KWatermarkCamVerification")
            put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        context.contentResolver.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        screen.recycle()
    }

    @Test
    fun geofenceBlocksOutsideAndStaleLocationEvenOfflineAndUploadsInside() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        val enterprise = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        get("/test/project/original", true)
        get("/test/config/on", true)
        get("/test/fence/on", true)
        enterprise.activate(server, "android-test", "Android-test-only-2026!")
        try {
            assertTrue(enterprise.hasLocationPermission())
            val inside = enterprise.prepareCapture(39.916527, 116.397128, "围栏内", false, 20f, System.currentTimeMillis())
            assertTrue(inside.has("location"))
            get("/test/config/off", true)
            val outside = runCatching { enterprise.prepareCapture(39.916527, 120.0, "围栏外", false, 20f, System.currentTimeMillis()) }.exceptionOrNull()
            assertTrue(outside?.message.orEmpty().contains("电子围栏"))
            assertTrue(runCatching { enterprise.prepareCapture(39.916527, 116.397128, "过期", false, 20f, System.currentTimeMillis() - 300000) }.isFailure)
            assertTrue(runCatching { enterprise.prepareCapture(39.916527, 116.397128, "不精确", false, 500f, System.currentTimeMillis()) }.isFailure)
            assertTrue(runCatching { enterprise.prepareCapture(39.916527, 116.397128, "模拟", false, 20f, System.currentTimeMillis(), true) }.isFailure)
            val offline = enterprise.prepareCapture(39.916527, 116.397128, "离线围栏内", false, 20f, System.currentTimeMillis())
            assertEquals("WGS84", offline.getJSONObject("location").getString("coordinateSystem"))
            get("/test/config/on", true)
            val photo = File(context.cacheDir,"enterprise-fence.jpg")
            writeTicketJpeg(photo, inside)
            val photoId = UUID.randomUUID().toString()
            enterprise.stage(photo, inside, photoId)
            assertTrue(enterprise.uploadPending())
            val record = enterprise.queueSummary().first { it.getString("id") == photoId }
            assertEquals("synced", record.getString("status"))
            assertEquals(39.916527, record.getJSONObject("location").getDouble("latitude"), 1e-10)
            photo.delete()
        } finally {
            get("/test/config/on", true)
            get("/test/fence/off", true)
            enterprise.synchronize()
            if (enterprise.state.value.pending == 0) enterprise.unbind()
        }
    }

    @Test
    fun versionRulePreservesPendingUpload() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        val repo = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        assumeTrue(!repo.state.value.activated && repo.state.value.pending == 0)
        repo.activateBinding(get("/test/binding").getString("code"))
        val photo = File.createTempFile("version-test-", ".jpg", context.cacheDir)
        try {
            val capture = repo.prepareCapture(null, null, "切换版本", false)
            writeTicketJpeg(photo, capture)
            get("/test/versions/${BuildConfig.VERSION_CODE + 1}", true)
            repo.synchronize()
            assertEquals("https://example.org/up", repo.state.value.versionNotice?.url)
            assertTrue(runCatching { repo.prepareCapture(null, null, "", false) }.isFailure)
            val photoId = UUID.randomUUID().toString()
            repo.stage(photo, capture, photoId)
            repo.uploadPending()
            assertEquals("synced", repo.queueSummary().first { it.getString("id") == photoId }.getString("status"))
            get("/test/versions/${BuildConfig.VERSION_CODE - 1}", true)
            repo.synchronize()
            assertEquals("https://example.org/down", repo.state.value.versionNotice?.url)
            repo.setEnabled(false)
            assertFalse(repo.state.value.enabled)
            repo.setEnabled(true)
            get("/test/versions/${BuildConfig.VERSION_CODE}", true)
            repo.synchronize()
            assertNull(repo.state.value.versionNotice)
            repo.prepareCapture(null, null, "", false)
        } finally {
            get("/test/versions/0", true)
            if (repo.state.value.pending == 0) repo.unbind()
            photo.delete()
        }
    }

    @Test
    fun syncReportFollowsRetryAndReceipt() = runBlocking<Unit> {
        val repo = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        assumeTrue(!repo.state.value.activated && repo.state.value.pending == 0)
        repo.activateBinding(get("/test/binding").getString("code"))
        val photo = File.createTempFile("report-test-", ".jpg", context.cacheDir)
        try {
            assertEquals(0, get("/test/latest-report").getInt("pending"))
            get("/test/expire-access", true)
            repo.synchronize()
            assertTrue(repo.state.value.activated && !repo.state.value.denied)
            val capture = repo.prepareCapture(null, null, "队列统计", false)
            writeTicketJpeg(photo, capture)
            get("/test/uploads/off", true)
            repo.stage(photo, capture, UUID.randomUUID().toString())
            assertFalse(repo.uploadPending())
            val retry = get("/test/latest-report")
            assertEquals(1, retry.getInt("pending"))
            assertEquals(1, retry.getInt("failed"))
            assertEquals(BuildConfig.VERSION_NAME, retry.getString("clientVersion"))
            assertEquals(BuildConfig.VERSION_CODE, retry.getInt("versionCode"))
            get("/test/uploads/on", true)
            assertTrue(repo.uploadPending())
            assertEquals(0, get("/test/latest-report").getInt("pending"))
        } finally {
            get("/test/uploads/on", true)
            photo.delete()
            if (repo.state.value.pending > 0) repo.uploadPending()
            if (repo.state.value.pending == 0 && repo.state.value.activated) repo.unbind()
        }
    }

    @Test
    fun independentUploadAndReview() = runBlocking<Unit> {
        val repo = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        val password = "Android-test-only-2026!"
        repo.activate(server, "android-test", password)
        val args = InstrumentationRegistry.getArguments()
        assertEquals(args.getString("reserveCount", "10").toInt(), repo.state.value.reserveCount)
        assertEquals(args.getString("leaseHours", "24").toInt(), repo.state.value.leaseHours)
        assertEquals(args.getString("uploadGraceDays", "30").toInt(), repo.state.value.uploadGraceDays)
        val first = repo.prepareCapture(null, null, "宽限期", false)
        assertTrue(first.getJSONObject("ticket").has("uploadGrant"))
        val second = repo.prepareCapture(null, null, "审批", false)
        val code = second.getJSONObject("ticket").getString("id")
        val file = File(context.cacheDir, "grace-test.jpg")
        get("/test/uploads/off", true)
        try {
            writeTicketJpeg(file, first)
            repo.stage(file, first, UUID.randomUUID().toString())
            get("/test/deadline/$code", true)
            writeTicketJpeg(file, second)
            repo.stage(file, second, UUID.randomUUID().toString())
            delay(1500)
            get("/test/account/expired", true)
            assertTrue(runCatching { repo.synchronize() }.isFailure)
            assertTrue(repo.state.value.denied)
            get("/test/uploads/on", true)
            repo.uploadPending()
            assertEquals(1, repo.state.value.pending)
            assertEquals(1, repo.state.value.awaitingReview)
            assertFalse(repo.state.value.enabled)
            assertTrue(runCatching { repo.unbind() }.isFailure)
            get("/test/account/renewed", true)
            withTimeout(120000) {
                while (repo.state.value.pending > 0) {
                    delay(2500)
                    repo.uploadPending()
                }
            }
            assertEquals(0, repo.state.value.awaitingReview)
            assertEquals("synced", repo.queueSummary().first { it.getJSONObject("ticket").getString("id") == code }.getString("status"))
            repo.synchronize()
            repo.unbind()
        } finally {
            get("/test/account/renewed", true)
            get("/test/uploads/on", true)
            file.delete()
        }
    }

    @Test
    fun expiredAccountPreservesPendingUntilOriginalLogin() = runBlocking<Unit> {
        val enterprise = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        val password = "Android-test-only-2026!"
        enterprise.activate(server, "android-test", password)
        val payload = enterprise.prepareCapture(null, null, "离线到期测试", false)
        val photo = File(context.cacheDir, "expiry-test.jpg")
        val photoId = UUID.randomUUID().toString()
        get("/test/uploads/off", true)
        try {
            writeTicketJpeg(photo, payload)
            enterprise.stage(photo, payload, photoId)
            assertFalse(enterprise.uploadPending())
            val pending = enterprise.state.value
            assertEquals(1, pending.pending)
            assertEquals(java.time.Instant.parse(payload.getString("capturedAt")), pending.pendingWindow.first)
            assertNotNull(pending.pendingWindow.deadline)
            assertTrue(runCatching { enterprise.unbind() }.isFailure)
            delay(1200)
            get("/test/account/expired", true)
            assertTrue(runCatching { enterprise.synchronize() }.isFailure)
            assertTrue(enterprise.state.value.denied)
            assertFalse(enterprise.state.value.enabled)
            assertFalse(enterprise.uploadPending())
            assertEquals(1, enterprise.state.value.pending)
            get("/test/account/renewed", true)
            get("/test/uploads/on", true)
            enterprise.restoreAccount(password)
            assertEquals(0, enterprise.state.value.pending)
            assertEquals("synced", enterprise.queueSummary().first { it.getString("id") == photoId }.getString("status"))
            enterprise.unbind()
        } finally {
            get("/test/account/renewed", true)
            get("/test/uploads/on", true)
            photo.delete()
        }
    }

    @Test
    fun configurationRefreshAutomaticCaptureStatisticsAndUnbind() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        val enterprise = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        get("/test/project/original", true)
        enterprise.activate(server, "android-test", "Android-test-only-2026!")
        val originalProject = enterprise.state.value.projectId
        val changed = get("/test/project/new", true)
        val payload = enterprise.prepareCapture(null, null, "自动配置联调", false)
        assertNotEquals(originalProject, enterprise.state.value.projectId)
        assertEquals(changed.getString("id"), enterprise.state.value.projectId)
        assertEquals(changed.getString("name"), payload.getJSONObject("context").getString("projectName"))
        assertTrue(enterprise.state.value.activated)
        val before = enterprise.state.value
        get("/test/uploads/off", true)
        val photo = File(context.cacheDir, "enterprise-stats.jpg")
        writeTicketJpeg(photo, payload)
        val photoId = UUID.randomUUID().toString()
        enterprise.stage(photo, payload, photoId)
        assertEquals(before.captured + 1, enterprise.state.value.captured)
        assertTrue(enterprise.state.value.pending > 0)
        assertTrue(runCatching { enterprise.unbind() }.isFailure)
        get("/test/uploads/on", true)
        assertTrue(enterprise.uploadPending())
        assertEquals(before.uploaded + 1, enterprise.state.value.uploaded)
        assertEquals(0, enterprise.state.value.pending)
        val scenario = DeviceActivitySession.launch(MainActivity::class.java)
        try {
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[CameraViewModel::class.java]
                activity.setContent { MaterialTheme { EnterpriseScreen(vm) {} } }
            }
            delay(2000)
            saveScreen("enterprise-settings")
            enterprise.unbind()
            assertFalse(enterprise.state.value.activated)
            assertFalse(enterprise.state.value.enabled)
            assertTrue(enterprise.isEnterprisePhoto(photoId))
            assertEquals("synced", enterprise.queueSummary().first { it.getString("id") == photoId }.getString("status"))
        } finally {
            scenario.close()
            photo.delete()
            get("/test/project/original", true)
        }
    }

    @Test
    fun actualCameraCaptureUsesEnterpriseTemplateAndSyncs() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        val enterprise =
            EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        enterprise.activate(server, "android-test", "Android-test-only-2026!")
        get("/test/uploads/off", true)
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
        val scenario = DeviceActivitySession.launch(MainActivity::class.java)
        lateinit var model: CameraViewModel
        scenario.onActivity { model = ViewModelProvider(it)[CameraViewModel::class.java] }
        try {
            withTimeout(30000) {
                while (
                    !model.camera.state.value.ready ||
                        model.ui.value.loading ||
                        model.capture.value.recovering ||
                        model.cloudWatermark.value == null
                ) delay(100)
            }
            withContext(Dispatchers.Main) { model.shoot() }
            withTimeout(30000) { while (model.capture.value.lastPhoto == null) delay(100) }
            val photo = requireNotNull(model.capture.value.lastPhoto)
            assertTrue(photo.width > 1000 && photo.height > 1000)
            assertTrue(model.photoRepository.isEnterprise(photo.id))
            assertFalse(enterprise.mayDiscard(photo.id))
            get("/test/uploads/on", true)
            assertTrue(enterprise.uploadPending())
            val metadata = enterprise.queueSummary().first { it.getString("id") == photo.id }
            assertEquals("synced", metadata.getString("status"))
            val code = metadata.getJSONObject("ticket").getString("id")
            assertEquals(code, metadata.getJSONObject("context").getString("code"))
            assertEquals(
                "code_found",
                get("/api/verify", true, verificationBody(code)).getString("status"),
            )
        } finally {
            scenario.close()
            enterprise.setEnabled(false)
        }
    }

    @Test
    fun sharedRendererOfflineQueueAndUploadAcknowledgement() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("enterpriseFixture") == "true")
        val enterprise =
            EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        get("/test/uploads/off", true)
        enterprise.activate(server, "android-test", "Android-test-only-2026!")
        assertTrue(enterprise.state.value.enabled)
        assertTrue(enterprise.state.value.forced)
        assertFalse(enterprise.state.value.canDeleteOwn)
        assertEquals(1, enterprise.state.value.templates.size)
        val renderer = EnterpriseRenderer(context)
        val document = JSONObject(get("/test/document").getString("documentJson"))
        val scene =
            renderer.compile(
                document,
                JSONObject()
                    .put("timestamp", 1792800000000L)
                    .put("timeZone", "Asia/Shanghai")
                    .put("projectName", "Android 企业联调项目")
                    .put(
                        "photographer",
                        enterprise.packageData().getJSONObject("user").getString("name"),
                    )
                    .put("address", "测试地点")
                    .put("code", "KWC-0123456789ABCDEF0123456789ABCDEF"),
                1080,
                1440,
            )
        val expected = get("/test/scene")
        assertEquals(
            "Server and Android WebView must produce the same vector scene",
            expected.toString(),
            scene.data.toString(),
        )
        val bitmap = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(Color.rgb(90, 100, 110))
        scene.draw(Canvas(bitmap), 1080, 1440)
        assertNotEquals(
            Color.rgb(90, 100, 110),
            bitmap.getPixel(
                scene.data.getJSONObject("bounds").getDouble("x").toInt() + 8,
                scene.data.getJSONObject("bounds").getDouble("y").toInt() + 30,
            ),
        )
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val root = File(context.cacheDir, "enterprise-test-${UUID.randomUUID()}")
        val photos =
            PhotoRepository(context, database, WatermarkRenderer(), root, enterprise, renderer)
        var uri: Uri? = null
        try {
            val frozen = enterprise.prepareCapture(31.2, 121.5, "联调地点", false)
            val pending =
                photos.create(
                    WatermarkSnapshot(
                        "enterprise",
                        "cloud",
                        "",
                        emptyList(),
                        true,
                        System.currentTimeMillis(),
                    )
                )
            photos.attachEnterprise(pending, frozen)
            pending.original.outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
            assertFalse(photos.canDiscard(pending))
            assertTrue(runCatching { photos.discard(pending) }.isFailure)
            val saved = photos.save(pending)
            uri = Uri.parse(saved.record.uri)
            assertTrue(saved.recordWritten)
            assertTrue(enterprise.isEnterprisePhoto(saved.record.id))
            assertFalse(enterprise.mayDiscard(saved.record.id))
            assertTrue(runCatching { photos.forgetRecord(saved.record.id) }.isFailure)
            val copy = File(context.filesDir, "enterprise/queue/${saved.record.id}.jpg")
            assertTrue(copy.exists())
            assertEquals(0L, enterprise.releaseCopies(database.photos()))
            assertTrue(copy.exists())
            val restored = EnterpriseRepository(context)
            assertTrue(restored.state.value.pending > 0)
            assertFalse(restored.uploadPending())
            get("/test/uploads/on", true)
            assertTrue(enterprise.uploadPending())
            val metadata = enterprise.queueSummary().first { it.getString("id") == saved.record.id }
            assertEquals("synced", metadata.getString("status"))
            assertEquals(64, metadata.getString("sha256").length)
            assertTrue(enterprise.releaseCopies(database.photos()) > 0)
            assertFalse(copy.exists())
            assertTrue(context.contentResolver.openInputStream(uri)!!.use { it.read() >= 0 })
            val verified =
                get(
                    "/api/verify",
                    true,
                    verificationBody(frozen.getJSONObject("ticket").getString("id")),
                )
            assertEquals("code_found", verified.getString("status"))
            assertFalse(enterprise.mayDiscard(saved.record.id))
        } finally {
            if (enterprise.state.value.pending == 0 && enterprise.state.value.activated) enterprise.unbind()
            uri?.let { context.contentResolver.delete(it, null, null) }
            database.close()
            root.deleteRecursively()
            bitmap.recycle()
        }
    }
}
