package cn.kindyear.kwatermarkcam

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cn.kindyear.kwatermarkcam.feature.settings.EnterpriseTemplatePicker
import android.Manifest
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import cn.kindyear.kwatermarkcam.core.enterprise.*
import dagger.hilt.android.EntryPointAccessors
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Real server policy changes must replace the device catalog, without account rebinding. */
class EnterpriseOrganizationContractTest {
    @get:Rule val permissions = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
    @Test fun departmentScopeDirectoryMoveAndDisableRefreshWithoutRebinding() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assumeTrue(context.packageName.endsWith(".verification"))
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("enterpriseFixture") == "true")
        val server = arguments.getString("enterpriseServer") ?: "http://127.0.0.1:8788"
        var cookie = ""; var csrf = ""
        fun call(path: String, method: String = "GET", body: JSONObject? = null): JSONObject {
            val c = URL(server + path).openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 60000; c.requestMethod = method
            if (cookie.isNotEmpty()) { c.setRequestProperty("Cookie", cookie); c.setRequestProperty("X-CSRF-Token", csrf) }
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
            try {
                val status = c.responseCode
                val text = (if (status < 400) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
                assertTrue("$path: $status $text", status in 200..299)
                if (path == "/api/auth/login") cookie = c.getHeaderField("Set-Cookie").substringBefore(';')
                return JSONObject(text)
            } finally { c.disconnect() }
        }
        csrf = call("/api/auth/login", "POST", JSONObject().put("username", "android-test").put("password", "Android-test-only-2026!")).getString("csrf")
        val bootstrap = call("/api/bootstrap")
        val user = bootstrap.getJSONArray("users").getJSONObject(0)
        val template = bootstrap.getJSONArray("templates").getJSONObject(0)
        val templateId = template.getString("id")
        val suffix = System.currentTimeMillis().toString()
        val department = call("/api/departments", "POST", JSONObject().put("name", "K40授权部门$suffix"))
        val child = call("/api/departments", "POST", JSONObject().put("name", "K40下级部门$suffix").put("parentId", department.getString("id")))
        val other = call("/api/departments", "POST", JSONObject().put("name", "K40其他部门$suffix"))
        val rootFolder = call("/api/template-folders", "POST", JSONObject().put("name", "K40水印目录$suffix"))
        val childFolder = call("/api/template-folders", "POST", JSONObject().put("name", "现场水印").put("parentId", rootFolder.getString("id")))
        val enterprise = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        fun assign(id: Any) { call("/api/users/departments", "PATCH", JSONObject().put("userIds", JSONArray().put(user.getString("id"))).put("departmentId", id)) }
        fun save(enabled: Boolean = true, folder: Any = childFolder.getString("id"), restricted: Boolean = true) {
            val input = JSONObject(template.toString()).put("enabled", enabled).put("folderId", folder)
                .put("access", JSONObject().put("mode", if (restricted) "restricted" else "organization")
                    .put("departmentIds", if (restricted) JSONArray().put(department.getString("id")) else JSONArray()).put("userIds", JSONArray()))
            call("/api/templates/$templateId", "PATCH", input)
        }
        try {
            assign(child.getString("id")); save()
            enterprise.activate(server, "android-test", "Android-test-only-2026!")
            val binding = context.getSharedPreferences("enterprise", Context.MODE_PRIVATE).getString("installation", null)
            assertEquals(child.getString("name"), enterprise.state.value.department)
            assertEquals(listOf(templateId), enterprise.state.value.templates.map { it.getString("id") })
            assertEquals(setOf(rootFolder.getString("id"), childFolder.getString("id")), enterprise.state.value.templateFolders.map { it.id }.toSet())
            // Render the real server-filtered catalog, then exercise its folder tree and search.
            val screen = DeviceActivitySession.launch(MainActivity::class.java)
            var chosen = ""
            try {
                screen.onActivity { activity -> activity.setContent { MaterialTheme {
                    val state by enterprise.state.collectAsState()
                    EnterpriseTemplatePicker(state) { chosen = it; enterprise.chooseTemplate(it) }
                } } }
                VerificationUi.clickText(template.getString("name"))
                VerificationUi.find { it.text?.toString() == "选择企业水印" }
                VerificationUi.clickText("全部水印")
                VerificationUi.clickText(rootFolder.getString("name"))
                VerificationUi.clickText("现场水印")
                VerificationUi.enterSearch("共享水印")
                VerificationUi.find { it.text?.toString() == template.getString("name") }
                val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                java.io.File(context.getExternalFilesDir(null), "authorized-template-picker.png").outputStream().use {
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                screenshot.recycle()
                VerificationUi.clickText(template.getString("name"))
                assertEquals(templateId, chosen)
            } finally { screen.close() }
            assign(other.getString("id")); enterprise.synchronize()
            assertTrue(enterprise.state.value.templates.isEmpty())
            assertTrue(runCatching { enterprise.prepareCapture(null, null, null, false) }.isFailure)
            assign(child.getString("id")); enterprise.synchronize()
            assertEquals(1, enterprise.state.value.templates.size)
            save(folder = rootFolder.getString("id")); enterprise.synchronize()
            assertEquals(listOf(rootFolder.getString("id")), enterprise.state.value.templateFolders.map { it.id })
            save(enabled = false); enterprise.synchronize()
            assertTrue(enterprise.state.value.templates.isEmpty())
            save(); call("/api/template-folders/${rootFolder.getString("id")}", "PATCH", JSONObject().put("archived", true))
            enterprise.synchronize(); assertTrue(enterprise.state.value.templates.isEmpty())
            call("/api/template-folders/${rootFolder.getString("id")}", "PATCH", JSONObject().put("archived", false))
            enterprise.synchronize(); assertEquals(1, enterprise.state.value.templates.size)
            assertEquals(binding, context.getSharedPreferences("enterprise", Context.MODE_PRIVATE).getString("installation", null))
            assertTrue(enterprise.prepareCapture(null, null, null, false).has("ticket"))
        } finally {
            call("/api/template-folders/${rootFolder.getString("id")}", "PATCH", JSONObject().put("archived", false))
            save(folder = JSONObject.NULL, restricted = false)
            assign(JSONObject.NULL)
            enterprise.synchronize()
            if (enterprise.state.value.pending == 0) enterprise.unbind()
            call("/api/template-folders/${childFolder.getString("id")}", "DELETE", JSONObject())
            call("/api/template-folders/${rootFolder.getString("id")}", "DELETE", JSONObject())
            for (d in listOf(child, department, other)) call("/api/departments/${d.getString("id")}", "DELETE", JSONObject())
        }
    }
}
