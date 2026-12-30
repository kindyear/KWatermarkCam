package cn.kindyear.kwatermarkcam

import android.Manifest
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import cn.kindyear.kwatermarkcam.core.enterprise.*
import dagger.hilt.android.EntryPointAccessors
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Real isolated MySQL/API contract without opening a camera Activity or a system chooser. */
class EnterpriseAuthorizationContractTest {
    @get:Rule val permissions = GrantPermissionRule.grant(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
    @Test fun denialPersistsAcrossOfflineThenFreshConfigurationRestoresCapture() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assumeTrue(context.packageName.endsWith(".verification"))
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("enterpriseFixture") == "true")
        val server = arguments.getString("enterpriseServer") ?: "http://127.0.0.1:8789"
        var cookie = ""; var csrf = ""
        fun call(path: String, body: JSONObject? = null, authenticated: Boolean = false): JSONObject {
            val c = URL(server + path).openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 60000
            if (authenticated) { c.setRequestProperty("Cookie", cookie); c.setRequestProperty("X-CSRF-Token", csrf) }
            if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
            try {
                assertEquals("$path must succeed", 200, c.responseCode)
                if (path == "/api/auth/login") cookie = c.getHeaderField("Set-Cookie").substringBefore(';')
                return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            } finally { c.disconnect() }
        }
        val auth = call("/api/auth/login", JSONObject().put("username", "android-test").put("password", "Android-test-only-2026!"))
        csrf = auth.getString("csrf")
        val enterprise = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        call("/test/config/on", JSONObject())
        enterprise.activate(server, "android-test", "Android-test-only-2026!")
        val devices = call("/api/bootstrap", authenticated = true).getJSONArray("devices")
        val deviceId = (0 until devices.length()).map { devices.getJSONObject(it) }.first { it.optString("source") == "client" }.getString("id")
        try {
            assertTrue(enterprise.state.value.enabled)
            enterprise.prepareCapture(null, null, "隔离授权测试", false)
            call("/api/devices/$deviceId/revoke", JSONObject(), true)
            assertTrue(runCatching { enterprise.prepareCapture(null, null, null, false) }.isFailure)
            assertFalse(enterprise.state.value.enabled)
            val disk = context.getSharedPreferences("enterprise", Context.MODE_PRIVATE)
            assertTrue(disk.getBoolean("authorizationBlocked", false))
            call("/test/config/off", JSONObject())
            assertTrue(runCatching { enterprise.prepareCapture(null, null, null, false) }.isFailure)
            assertTrue(disk.getBoolean("authorizationBlocked", false))
            call("/test/config/on", JSONObject())
            call("/api/devices/$deviceId/restore", JSONObject(), true)
            enterprise.synchronize()
            assertTrue(enterprise.state.value.enabled)
            assertFalse(disk.getBoolean("authorizationBlocked", true))
            assertTrue(enterprise.prepareCapture(null, null, "恢复授权测试", false).has("ticket"))
        } finally {
            call("/test/config/on", JSONObject())
            call("/api/devices/$deviceId/restore", JSONObject(), true)
            if (enterprise.state.value.pending == 0) enterprise.unbind()
        }
    }
}
