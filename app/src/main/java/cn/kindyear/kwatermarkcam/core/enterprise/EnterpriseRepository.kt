package cn.kindyear.kwatermarkcam.core.enterprise

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import cn.kindyear.kwatermarkcam.BuildConfig
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal fun atomicJson(file: File, value: JSONObject) {
    file.parentFile?.mkdirs()
    val atomic = AtomicFile(file)
    val output = atomic.startWrite()
    try {
        output.write(value.toString().toByteArray())
        atomic.finishWrite(output)
    } catch (error: Exception) {
        atomic.failWrite(output)
        throw error
    }
}

internal fun objects(array: JSONArray?): List<JSONObject> =
    if (array == null) emptyList() else (0 until array.length()).map { array.getJSONObject(it) }

class EnterpriseFailure(val status: Int, message: String) : Exception(message)

data class EnterpriseState(
    val versionNotice: VersionNotice? = null,
    val enabled: Boolean = false,
    val activated: Boolean = false,
    val denied:Boolean=false,
    val busy: Boolean = false,
    val server: String = "",
    val company: String = "",
    val department: String = "",
    val templateFolders: List<EnterpriseTemplateFolder> = emptyList(),
    val username: String = "",
    val displayName: String = "",
    val role: String = "",
    val accountExpiry: String = "",
    val projects: List<JSONObject> = emptyList(),
    val templates: List<JSONObject> = emptyList(),
    val projectId: String = "",
    val templateId: String = "",
    val forced: Boolean = false,
    val canDeleteOwn: Boolean = false,
    val captured: Int = 0,
    val uploaded: Int = 0,
    val pending: Int = 0,
    val awaitingReview: Int = 0,
    val uploadGraceDays: Int = 0,
    val reserveCount: Int = 10,
    val leaseHours: Int = 0,
    val pendingWindow: PendingWindow = PendingWindow(),
    val blocked: Int = 0,
    val message: String = "",
    val values: Map<String, String> = emptyMap(),
)

/** Optional enterprise state; built-in templates and preset storage are never overwritten. */
@Singleton
class EnterpriseRepository
@Inject
constructor(@param:ApplicationContext private val context: Context) {
    private val root = File(context.filesDir, "enterprise").apply { mkdirs() }
    val assets = File(root, "assets").apply { mkdirs() }
    private val queue = File(root, "queue").apply { mkdirs() }
    private val index = UploadIndex(context, queue)
    private val copies = UploadCopies(context, queue, index)
    private val tickets = File(root, "tickets").apply { mkdirs() }
    private val preferences = context.getSharedPreferences("enterprise", Context.MODE_PRIVATE)
    private val authorization = EnterpriseAuthorizationGate(object : EnterpriseAuthorizationStore {
        override fun boolean(key: String) = preferences.getBoolean(key, false)
        override fun commit(values: Map<String, Boolean>) {
            val edit = preferences.edit()
            values.forEach { (key, value) -> edit.putBoolean(key, value) }
            check(edit.commit()) { "无法保存企业授权状态" }
        }
    })
    private val authMutex = Mutex()
    private val ticketMutex = Mutex()
    private val syncMutex = Mutex()
    private val packageMutex = Mutex()
    @Volatile private var configDirty = false
    @Volatile private var session = readSession()
    private val mutable = MutableStateFlow(EnterpriseState())
    val state = mutable.asStateFlow()

    init {
        refreshState()
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            refreshQueue()
            if (state.value.pending > 0) schedule()
        } else CoroutineScope(Dispatchers.IO).launch {
            try {
                refreshQueue()
                if (state.value.pending > 0) schedule()
            } catch (e: Exception) {
                mutable.value = state.value.copy(message = "队列索引不可用，请保留照片并重试")
            }
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val name = "kwc.enterprise.v1"
        return store.getKey(name, null) as? SecretKey
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                                name,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .build()
                    )
                }
                .generateKey()
    }

    private fun readSession(): JSONObject {
        return try {
            val encrypted = preferences.getString("session", null) ?: return JSONObject()
            val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size))))
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun persist() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(session.toString().toByteArray())
        check(
            preferences
                .edit()
                .putString("session", Base64.encodeToString(bytes, Base64.NO_WRAP))
                .commit()
        )
        refreshState()
    }

    private fun packageFile() = File(root, "package.json")

    fun packageData(): JSONObject =
        try {
            JSONObject(packageFile().readText())
        } catch (_: Exception) {
            JSONObject()
        }

    private fun boot() =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    fun trustedNow(): Long {
        check(session.optInt("boot", -2) == boot()) { "设备重启后，请先联网同步企业授权" }
        return session.getLong("serverMillis") + SystemClock.elapsedRealtime() -
            session.getLong("elapsed")
    }

    fun selectedTemplate(): JSONObject? =
        state.value.templates.firstOrNull { it.optString("id") == state.value.templateId }

    fun selectedDocument(): JSONObject? =
        selectedTemplate()?.optString("documentJson")?.takeIf { it.isNotBlank() }?.let(::JSONObject)

    private fun compatibility(policy: JSONObject): VersionNotice? {
        val rule = session.optJSONObject("requiredVersions") ?: policy.optJSONObject("clientVersions") ?: return null
        return versionNotice(BuildConfig.VERSION_CODE, rule.optInt("min"), rule.optInt("max"),
            rule.optString("upgradeUrl"), rule.optString("downgradeUrl"))
    }

    // Retain a newly observed restriction even if the renderer package cannot be installed.
    private fun rememberRestriction(data: JSONObject) {
        val rule = data.getJSONObject("policy").optJSONObject("clientVersions") ?: return
        if (BuildConfig.VERSION_CODE in rule.optInt("min")..rule.optInt("max")) return
        if (session.optJSONObject("requiredVersions")?.toString() == rule.toString()) return
        session.put("requiredVersions", rule)
        persist()
    }

    private fun refreshState() {
        val data = packageData()
        val user = data.optJSONObject("user")
        val policy = data.optJSONObject("policy") ?: JSONObject()
        val projects = objects(data.optJSONArray("projects"))
        var pid = preferences.getString("project", "").orEmpty()
        if (policy.optString("projectMode") == "forced") pid = policy.optString("forcedProject")
        if (projects.none { it.optString("id") == pid })
            pid = projects.firstOrNull()?.optString("id").orEmpty()
        val catalog = templateCatalog(data)
        val visibleTemplates = catalog.forProject(pid)
        val allowedIds = visibleTemplates.map { it.id }.toSet()
        val templates = objects(data.optJSONArray("templates")).filter { it.optString("id") in allowedIds }
        var tid = preferences.getString("template", "").orEmpty()
        if (templates.none { it.optString("id") == tid })
            tid = templates.firstOrNull()?.optString("id").orEmpty()
        val editableFields = templates.firstOrNull { it.optString("id") == tid }
            ?.optString("documentJson")?.takeIf { it.isNotBlank() }?.let(::JSONObject)
            ?.optJSONArray("fields")
        val allowedFields = objects(editableFields).filter {
            !it.optBoolean("locked") && it.optString("source", "value") == "value"
        }.map { it.optString("id") }.toSet()
        val values =
            try {
                val doc = JSONObject(preferences.getString("values:$tid", "{}")!!)
                doc.keys().asSequence().filter { it in allowedFields }.associateWith { doc.getString(it) }
            } catch (_: Exception) {
                emptyMap()
            }
        mutable.value =
            mutable.value.copy(
                enabled = preferences.getBoolean("enabled", false) && !authorization.blocked && session.has("accessToken") && hasLocationPermission(),
                versionNotice = compatibility(policy),
                denied=authorization.blocked,
                activated = session.has("accessToken"),
                server = session.optString("server"),
                username = session.optString("username"),
                displayName = user?.optString("name").orEmpty(),
                role = user?.optString("role").orEmpty(),
                accountExpiry = user?.optString("expiresAt").orEmpty().takeUnless { it == "null" }.orEmpty(),
                company = data.optJSONObject("organization")?.optString("name").orEmpty(),
                department = data.optJSONObject("department")?.optString("name").orEmpty(),
                templateFolders = catalog.foldersFor(visibleTemplates),
                projects = projects,
                templates = templates,
                projectId = pid,
                templateId = tid,
                forced = policy.optString("projectMode") == "forced",
                canDeleteOwn = policy.optBoolean("canDeleteOwn", false),
                reserveCount = policy.optInt("reserveCount", 10).coerceIn(1, 50),
                uploadGraceDays = policy.optInt("uploadGraceDays", 0),
                leaseHours = policy.optInt("leaseHours", 0),

                values = values,
            )
    }

    private fun refreshQueue(): SyncHealth {
        val dao = index.ready()
        val owner = index.owner(session)
        val health = SyncHealth.summarize(dao.waiting().map {
            QueueObservation(if (it.owner != owner || it.status == "damaged") "blocked" else it.status, it.failed, it.capturedAt, it.deadline)
        })
        val uploaded = dao.synced(owner)
        mutable.value = state.value.copy(captured = uploaded + health.pending, uploaded = uploaded,
            pending = health.pending, awaitingReview = health.reviewing, pendingWindow = health.window, blocked = health.blocked)
        return health
    }

    private fun templateCatalog(data: JSONObject): EnterpriseTemplateCatalog {
        fun nullableId(value: JSONObject, key: String) = value.optString(key).takeIf { it.isNotBlank() && it != "null" }
        val folders = objects(data.optJSONArray("templateFolders")).map { f ->
            EnterpriseTemplateFolder(f.getString("id"), nullableId(f, "parentId"), f.optString("name"), f.optInt("sortOrder"), f.optBoolean("archived"), nullableId(f, "deletedAt") != null)
        }
        val entries = objects(data.optJSONArray("templates")).map { t ->
            val targets = t.optJSONArray("projectIds") ?: JSONArray()
            EnterpriseTemplateEntry(t.getString("id"), t.optString("name"), nullableId(t, "folderId"), (0 until targets.length()).map { targets.optString(it) }.toSet(), t.optBoolean("enabled", true), t.optString("status", "published") == "published", nullableId(t, "deletedAt") != null, t.optInt("sortOrder"))
        }
        return EnterpriseTemplateCatalog(folders, entries, data.has("templateFolders"))
    }

    private fun rejectAuthorization() {
        authorization.reject()
        configDirty = true
        // Unconsumed allocations are disposable; already captured queue files remain intact.
        tickets.listFiles()?.filter { it.extension == "json" }?.forEach { it.delete() }
        refreshState()
        mutable.value = state.value.copy(message = "企业授权已变更，请联网同步后继续拍摄")
    }

    fun hasLocationPermission(): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun hasPreciseLocationPermission(): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun requireLocationPermission() {
        check(hasLocationPermission()) { "企业模式需要定位权限，请先在企业服务中授予定位权限" }
    }

    fun checkLocationPermission(): Boolean {
        if (preferences.getBoolean("enabled", false) && !hasLocationPermission()) {
            preferences.edit().putBoolean("enabled", false).commit()
            refreshState()
            mutable.value = state.value.copy(message = "定位权限未授予，企业模式未开启。请授予权限后重新启用。")
            return true
        }
        return false
    }

    fun setEnabled(enabled: Boolean) {
        if (enabled) requireLocationPermission()
        check(!enabled || session.has("accessToken")) { "请先激活企业服务" }
        check(!enabled || !authorization.blocked) {
            "企业权限已撤销，请先联网同步或重新绑定"
        }
        if (enabled) preferences.edit().putBoolean("enabled", true).apply() else authorization.disable()
        refreshState()
    }

    fun chooseProject(id: String) {
        check(!state.value.forced)
        check(state.value.projects.any { it.optString("id") == id })
        preferences.edit().putString("project", id).apply()
        refreshState()
    }

    fun chooseTemplate(id: String) {
        check(state.value.templates.any { it.optString("id") == id })
        preferences.edit().putString("template", id).apply()
        refreshState()
    }

    fun field(id: String, value: String) {
        val values = JSONObject(state.value.values.toMap()).put(id, value.take(500))
        preferences.edit().putString("values:${state.value.templateId}", values.toString()).apply()
        refreshState()
    }

    private fun normalizedServer(value: String): String {
        val uri = URI(value.trim().trimEnd('/'))
        require(
            uri.rawUserInfo == null &&
                uri.query == null &&
                uri.fragment == null &&
                (uri.path.isNullOrEmpty() || uri.path == "/")
        ) {
            "服务地址只填写域名与端口"
        }
        val debugLocal =
            BuildConfig.DEBUG &&
                uri.scheme == "http" &&
                isLocalEnterpriseHost(uri.host)
        require(uri.scheme == "https" || debugLocal) { "企业服务必须使用 HTTPS；调试版允许局域网 HTTP" }
        require(!uri.host.isNullOrBlank())
        return uri.toString().trimEnd('/')
    }

    private fun connection(server: String, path: String, token: String? = null, grant: String? = null): HttpURLConnection {
        require(path.startsWith("/api/") && !path.startsWith("//"))
        return (URI(server + path).toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = if (path == "/api/client/config" || path == "/api/client/sync-report") 1500 else 15000
            readTimeout = if (path == "/api/client/config" || path == "/api/client/sync-report") 3000 else 60000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            if (grant != null) setRequestProperty("Authorization", "Upload $grant")
            else if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }
    }

    private fun response(c: HttpURLConnection): JSONObject {
        val status = c.responseCode
        val stream = if (status in 200..299) c.inputStream else c.errorStream
        val value =
            stream
                ?.use {
                    val output = java.io.ByteArrayOutputStream()
                    val bytes = ByteArray(8192)
                    var count: Int
                    while (it.read(bytes).also { n -> count = n } > 0) {
                        require(output.size() + count <= 4 * 1024 * 1024) { "服务响应过大" }
                        output.write(bytes, 0, count)
                    }
                    output.toString("UTF-8")
                }
                .orEmpty()
        val json = runCatching { JSONObject(value) }.getOrDefault(JSONObject())
        if (status == 403 && c.url.path !in setOf("/api/activate", "/api/bindings/consume")) rejectAuthorization()
        if (status !in 200..299)
            throw EnterpriseFailure(status, json.optString("error", "企业服务请求失败（$status）"))
        val revision = c.getHeaderField("X-KWC-Config-Version")?.toLongOrNull()
        if (revision != null && revision != packageData().optJSONObject("policy")?.optLong("version"))
            configDirty = true
        return json
    }

    private fun request(
        server: String,
        path: String,
        body: JSONObject? = null,
        token: String? = null,
        grant: String? = null,
    ): JSONObject {
        val c = connection(server, path, token, grant)
        try {
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            return response(c)
        } finally {
            c.disconnect()
        }
    }

    private fun calibrate(data: JSONObject) {
        data
            .optString("serverTime")
            .takeIf { it.isNotBlank() }
            ?.let {
                session
                    .put("serverMillis", Instant.parse(it).toEpochMilli())
                    .put("elapsed", SystemClock.elapsedRealtime())
                    .put("boot", boot())
            }
    }

    suspend fun restoreAccount(password: String) {
        val account = state.value
        check(account.activated && account.denied && account.username.isNotBlank()) { "请先检查企业授权" }
        activate(account.server, account.username, password)
        uploadPending()
    }

    suspend fun activate(serverInput: String, username: String, password: String) =
        activateInternal(serverInput, username, password, null)

    fun bindingServer(value: String): String {
        val uri = android.net.Uri.parse(value)
        require(uri.scheme == "kwc-enterprise" && uri.host == "bind") { "不是企业激活二维码" }
        require(uri.getQueryParameter("ticket")?.length in 32..200) { "绑定码无效" }
        return normalizedServer(requireNotNull(uri.getQueryParameter("server")))
    }

    suspend fun activateBinding(value: String) {
        val server = bindingServer(value)
        val ticket = requireNotNull(android.net.Uri.parse(value).getQueryParameter("ticket"))
        activateInternal(server, "", "", ticket)
    }

    private suspend fun activateInternal(
        serverInput: String,
        username: String,
        password: String,
        bindingTicket: String?,
    ) =
        withContext(Dispatchers.IO) {
            mutable.value = state.value.copy(busy = true, message = "正在激活并下载企业水印资源…")
            try {
                requireLocationPermission()
                val server = normalizedServer(serverInput)
                refreshQueue()
                check(
                    state.value.pending == 0 ||
                        session.optString("server") == server &&
                            (bindingTicket != null || session.optString("username") == username)
                ) {
                    "仍有待同步照片，请先完成同步再切换企业账号"
                }
                val install =
                    preferences.getString("installation", null)
                        ?: UUID.randomUUID().toString().also {
                            check(preferences.edit().putString("installation", it).commit())
                        }
                preferences.edit().putBoolean("enabled", false).commit()
                refreshState()
                val activated =
                    request(
                        server,
                        if (bindingTicket == null) "/api/activate" else "/api/bindings/consume",
                        JSONObject()
                            .put("username", username)
                            .put("password", password)
                            .apply { if (bindingTicket != null) put("ticket", bindingTicket) }
                            .put("installationId", install)
                            .put(
                                "deviceName",
                                "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                            ),
                    )
                check(
                    state.value.pending == 0 ||
                        activated.getString("deviceId") == session.optString("deviceId")
                ) {
                    "仍有待同步照片，不能切换到其他企业身份"
                }
                session =
                    JSONObject()
                        .put("server", server)
                        .put("username", activated.optString("username").ifBlank { username })
                        .put("accessToken", activated.getString("accessToken"))
                        .put("refreshToken", activated.getString("refreshToken"))
                        .put("expiresAt", activated.getString("expiresAt"))
                        .put("deviceId", activated.getString("deviceId"))
                        .put(
                            "userId",
                            activated.getJSONObject("config").getJSONObject("user").getString("id"),
                        )
                if (!authorization.blocked) authorization.reset()
                calibrate(activated.getJSONObject("config"))
                persist()
                downloadPackage()
                requireLocationPermission()
                preferences.edit().putBoolean("enabled", true).apply()
                refreshState()
                refreshQueue()
                runCatching { replenish() }
                runCatching { reportHealth(session) }
                if (state.value.pending > 0) schedule()
                mutable.value = state.value.copy(message = "企业服务已激活，云端模板已下载")
            } catch (e: Exception) {
                mutable.value = state.value.copy(message = e.message ?: "企业激活失败")
                throw e
            } finally {
                mutable.value = state.value.copy(busy = false)
            }
        }

    private suspend fun authorized(path: String, body: JSONObject? = null, owner: JSONObject? = null): JSONObject {
        try {
            val current = session
            check(owner == null || current === owner)
            check(current.has("accessToken")) { "请先激活企业服务" }
            val usedToken = current.getString("accessToken")
            val result = try {
                request(current.getString("server"), path, body, usedToken)
            } catch (e: EnterpriseFailure) {
                if (e.status != 401) throw e
                check(owner == null || session === owner)
                refreshToken(current, usedToken)
                check(session === current)
                request(current.getString("server"), path, body, current.getString("accessToken"))
            }
            if (configDirty && path !in setOf("/api/client/watermark-package", "/api/client/config", "/api/client/unbind")) downloadPackage()
            return result
        } catch (e: EnterpriseFailure) {
            if (e.status == 401 || e.status == 403) rejectAuthorization()
            throw e
        }
    }

    private suspend fun refreshToken(current: JSONObject, usedToken: String) = authMutex.withLock {
        check(current === session)
        // Another request may have rotated this pair while we waited for the mutex.
        if (current.getString("accessToken") != usedToken) return@withLock
        try {
            val r = request(
                current.getString("server"),
                "/api/client/refresh",
                JSONObject().put("refreshToken", current.getString("refreshToken")),
            )
            val config = r.getJSONObject("config")
            check(current === session && r.getString("deviceId") == current.getString("deviceId") &&
                config.getJSONObject("user").getString("id") == current.getString("userId"))
            val access = r.getString("accessToken")
            val refresh = r.getString("refreshToken")
            val expiry = r.getString("expiresAt")
            current.put("accessToken", access).put("refreshToken", refresh).put("expiresAt", expiry)
            calibrate(config)
            persist()
        } catch (e: EnterpriseFailure) {
            if (current === session && e.status in listOf(401, 403)) rejectAuthorization()
            throw e
        }
    }

    private suspend fun downloadPackage() = packageMutex.withLock {
        val data = authorized("/api/client/watermark-package")
        rememberRestriction(data)
        val protocol = data.getJSONObject("protocol")
        require(protocol.getString("engineVersion") == "kwc-vector-1.1.0") { "企业绘制协议不兼容，请升级客户端" }
        val pinned =
            JSONObject(
                context.assets.open("enterprise-sdk/manifest.json").bufferedReader().use {
                    it.readText()
                }
            )
        for (asset in objects(protocol.getJSONArray("assets"))) {
            val name = asset.getString("name")
            val expected =
                objects(pinned.getJSONArray("assets")).firstOrNull { it.getString("name") == name }
                    ?: error("不支持的企业绘制资源")
            require(asset.getString("sha256") == expected.getString("sha256")) {
                "绘制资源与客户端版本不一致，请升级客户端"
            }
            val file = File(assets, name)
            if (!file.exists() || sha256(file) != expected.getString("sha256")) {
                val c =
                    connection(
                        session.getString("server"),
                        asset.getString("url"),
                        session.getString("accessToken"),
                    )
                try {
                    if (c.responseCode != 200) throw EnterpriseFailure(c.responseCode, "企业绘制资源下载失败")
                    val temporary = File(assets, "$name.download")
                    c.inputStream.use { input ->
                        FileOutputStream(temporary).use { out ->
                            val bytes = ByteArray(65536)
                            var total = 0L
                            while (true) {
                                val n = input.read(bytes)
                                if (n < 0) break
                                total += n
                                require(total <= 20 * 1024 * 1024) { "绘制资源超出大小限制" }
                                out.write(bytes, 0, n)
                            }
                            out.fd.sync()
                        }
                    }
                    require(sha256(temporary) == expected.getString("sha256")) { "绘制资源校验失败" }
                    check(temporary.renameTo(file))
                } finally {
                    c.disconnect()
                }
            }
        }
        for (t in objects(data.getJSONArray("templates"))) {
            val bytes = t.getString("documentJson").toByteArray()
            require(
                MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                    "%02x".format(it)
                } == t.getString("documentSha256")
            ) {
                "水印模板数据校验失败"
            }
        }
        atomicJson(packageFile(), data)
        session.remove("requiredVersions")
        configDirty = false
        authorization.configurationAccepted(hasLocationPermission())
        calibrate(data)
        persist()
        refreshState()
    }

    suspend fun synchronize() =
        withContext(Dispatchers.IO) {
            mutable.value = state.value.copy(busy = true, message = "正在同步企业配置…")
            try {
                refreshConfiguration()
                runCatching { replenish() }
                mutable.value = state.value.copy(message = "企业模板与权限已同步")
            } catch (e: Exception) {
                mutable.value = state.value.copy(message = e.message ?: "同步失败，已保留缓存与照片")
                if (e is EnterpriseFailure && e.status in listOf(401, 403)) {
                    rejectAuthorization()
                    refreshState()
                }
                throw e
            } finally {
                mutable.value = state.value.copy(busy = false)
            }
        }

    private suspend fun refreshConfiguration() {
        val data = authorized("/api/client/config")
        val version = data.getJSONObject("policy").getLong("version")
        // Existing installations may have a pre-role package at the same policy version.
        val cached = packageData()
        val roleChanged = data.optJSONObject("user")?.optString("role").orEmpty() !=
            cached.optJSONObject("user")?.optString("role").orEmpty()
        val grantChanged = data.getJSONObject("policy").optInt("uploadGrantVersion") !=
            cached.optJSONObject("policy")?.optInt("uploadGrantVersion")
        val reportingChanged = data.optJSONObject("capabilities")?.optInt("syncReportVersion") !=
            cached.optJSONObject("capabilities")?.optInt("syncReportVersion")
        val versionReportingChanged = data.optJSONObject("capabilities")?.optBoolean("versionCodeReport") !=
            cached.optJSONObject("capabilities")?.optBoolean("versionCodeReport")
        // A server release can change compatibility without touching any tenant records.
        val releaseChanged = data.getJSONObject("policy").optJSONObject("clientVersions")?.toString() !=
            cached.optJSONObject("policy")?.optJSONObject("clientVersions")?.toString()
        if (releaseChanged || session.has("requiredVersions") || versionReportingChanged || reportingChanged || configDirty || grantChanged || roleChanged || version != cached.optJSONObject("policy")?.optLong("version") ||
            authorization.blocked) {
            rememberRestriction(data)
            downloadPackage()
        } else {
            calibrate(data)
            persist()
            refreshState()
        }
    }

    suspend fun unbind() = withContext(Dispatchers.IO) {
        val records = checkNotNull(queue.listFiles()) { "无法读取照片队列，请保留绑定" }
        check(records.filter { it.extension == "json" }.all {
            runCatching { JSONObject(it.readText()).optString("status") == "synced" }.getOrDefault(false)
        }) { "还有未上传的企业照片，请完成同步后再解绑" }
        // Server revocation must succeed before removing the local credentials.
        mutable.value = state.value.copy(busy = true)
        try {
            authorized("/api/client/unbind", JSONObject())
            session = JSONObject()
            authorization.reset()
            persist()
            preferences.edit().putBoolean("enabled", false).putString("project", "")
                .putString("template", "").commit()
            packageFile().delete()
            tickets.listFiles()?.forEach { it.delete() }
            refreshState()
            refreshQueue()
            mutable.value = state.value.copy(message = "已解绑企业账号，历史照片保留")
        } finally {
            mutable.value = state.value.copy(busy = false)
        }
    }

    private fun selectionKey() =
        session.optString("deviceId") +
            "_" + packageData().optJSONObject("policy")?.optLong("version").toString() +
            "_" +
            selectedTemplate()?.optString("documentSha256").orEmpty() +
            "_" +
            state.value.projectId +
            "_" +
            state.value.templateId +
            "_" +
            MessageDigest.getInstance("SHA-256")
                .digest(JSONObject(state.value.values.toSortedMap()).toString().toByteArray())
                .take(8)
                .joinToString("") { "%02x".format(it) }

    suspend fun replenish() =
        withContext(Dispatchers.IO) {
            ticketMutex.withLock {
                val s = state.value
                if (s.versionNotice != null || s.projectId.isBlank() || s.templateId.isBlank()) return@withLock
                val key = selectionKey()
                val ticketFile = File(tickets, "$key.json")
                val cached = runCatching {
                    JSONObject(ticketFile.readText())
                }
                    .getOrDefault(JSONObject().put("captures", JSONArray()))
                val valid =
                    objects(cached.optJSONArray("captures")).filter {
                        Instant.parse(it.getString("captureBefore")).toEpochMilli() > trustedNow()
                    }
                val count = s.reserveCount
                if (valid.size >= minOf(count, 3)) return@withLock
                val requestId =
                    cached.optString("requestId").ifBlank { UUID.randomUUID().toString() }
                atomicJson(
                    ticketFile,
                    JSONObject().put("captures", JSONArray(valid)).put("requestId", requestId),
                )
                val r =
                    authorized(
                        "/api/captures/reserve",
                        JSONObject()
                            .put("requestId", requestId)
                            .put("projectId", s.projectId)
                            .put("templateId", s.templateId)
                            .put("versionCode", BuildConfig.VERSION_CODE)
                            .put("count", count)
                            .put("capabilities", JSONObject().put("hiddenWatermarkVersion", 1).put("logoVersion", 1).put("uploadGrantVersion", 1))
                            .put("fields", JSONObject(s.values)),
                    )
                atomicJson(
                    ticketFile,
                    JSONObject()
                        .put("captures", JSONArray(valid + objects(r.getJSONArray("captures")))),
                )
                calibrate(r)
                persist()
            }
        }

    /** Informational count only. A capture always rechecks and consumes under ticketMutex. */
    suspend fun offlineRemaining():Int?=withContext(Dispatchers.IO){
        if(!state.value.enabled||authorization.blocked)return@withContext null
        val network=context.getSystemService(android.net.ConnectivityManager::class.java)
        val capabilities=network.getNetworkCapabilities(network.activeNetwork)
        if(capabilities!=null)return@withContext null
        ticketMutex.withLock {
            val now=try{trustedNow()}catch(e:Exception){return@withLock null}
            val file=File(tickets,selectionKey()+".json")
            if(!file.exists())return@withLock 0
            try{objects(JSONObject(file.readText()).optJSONArray("captures")).count{
                Instant.parse(it.getString("captureBefore")).toEpochMilli()>now
            }}catch(e:Exception){android.util.Log.w("Enterprise","Cannot inspect remaining allocation",e);null}
        }
    }

    /** Advisory UI status only. Capture repeats these checks after refreshing the policy. */
    fun captureIssue(s:EnterpriseState,position:cn.kindyear.kwatermarkcam.domain.model.LocationSnapshot):String? {
        if(!s.enabled)return null
        s.versionNotice?.let { return it.message }
        if(authorization.blocked)return "企业授权已变更，请联网同步"
        if(s.projectId.isBlank())return "尚未分配项目，请联系管理员"
        if(s.templateId.isBlank())return "本项目暂无可用水印"
        val project=s.projects.firstOrNull{it.optString("id")==s.projectId}
        return try {
            requireLocationPermission()
            trustedNow()
            validateFence(project?.optJSONObject("geofence"),position.latitude,position.longitude,position.accuracy,position.measuredAt,position.mocked)
            null
        }catch(e:Exception){e.message?:"请检查项目与定位"}
    }

    private fun validateFence(fence:JSONObject?,latitude:Double?,longitude:Double?,accuracy:Float?,measuredAt:Long?,mocked:Boolean){
                if (fence != null) {
                    check(hasPreciseLocationPermission()) { "该项目设有电子围栏，请在系统权限中开启精确位置" }
                    check(latitude!=null && longitude!=null && accuracy!=null && measuredAt!=null) { "项目启用了电子围栏，请等待获取定位后再拍摄" }
                    check(!mocked) { "电子围栏不接受模拟定位" }
                    check(accuracy > 0 && accuracy <= fence.optDouble("maxAccuracyMeters", 100.0)) { "定位精度不足，请到开阔位置重新定位" }
                    check(kotlin.math.abs(System.currentTimeMillis() - measuredAt) <= 120000) { "定位已过期，请重新定位" }
                    val center = fence.optJSONArray("center")
                    val points = fence.optJSONArray("points")
                    val spec = EnterpriseFence(fence.getString("type"),
                        if (center != null) center.getDouble(0) to center.getDouble(1) else 0.0 to 0.0,
                        fence.optDouble("radiusMeters", 0.0),
                        if (points == null) emptyList() else (0 until points.length()).map { points.getJSONArray(it).let { p -> p.getDouble(0) to p.getDouble(1) } })
                    check(EnterpriseGeofence.contains(spec, longitude, latitude)) { "当前位置不在项目电子围栏内，不能拍摄" }
                }
    }

    suspend fun prepareCapture(
        latitude: Double?,
        longitude: Double?,
        address: String?,
        coordinates: Boolean,
        accuracy: Float? = null,
        measuredAt: Long? = null,
        mocked: Boolean = false,
    ): JSONObject =
        withContext(Dispatchers.IO) {
            requireLocationPermission()
            // A fresh configuration is checked before freezing a new photo. Network failures
            // retain the server-allocated offline lease; explicit authorization failures never do.
            try {
                refreshConfiguration()
                replenish()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: EnterpriseFailure) {
                if (e.status in listOf(401, 403)) { rejectAuthorization(); throw e }
                if (e.status == 409) throw e
            } catch (_: java.io.IOException) {
                // Offline: consume the existing unexpired allocation below.
            }
            ticketMutex.withLock {
                val s = state.value
                check(!authorization.blocked) { "企业授权已变更，请先联网同步" }
                check(s.enabled) { "企业模式未启用" }
                s.versionNotice?.let { error(it.message) }
                check(s.projectId.isNotBlank()) { "暂无可用项目，请联系管理员分配或恢复项目" }
                check(s.templateId.isNotBlank()) { "当前项目暂无可用企业水印，请联系管理员分配" }
                requireLocationPermission()
                val timestamp = trustedNow()
                val project = s.projects.firstOrNull { it.optString("id") == s.projectId }
                val fence = project?.optJSONObject("geofence")
                val location = if (latitude != null && longitude != null && accuracy != null && measuredAt != null) {
                    JSONObject().put("latitude", latitude).put("longitude", longitude)
                        .put("accuracy", accuracy.toDouble()).put("coordinateSystem", "WGS84")
                        .put("mocked", mocked)
                        .put("measuredAt", Instant.ofEpochMilli(timestamp - (System.currentTimeMillis() - measuredAt)).toString())
                } else null
                validateFence(fence,latitude,longitude,accuracy,measuredAt,mocked)
                val file = File(tickets, selectionKey() + ".json")
                val document = runCatching {
                    JSONObject(file.readText())
                }
                    .getOrDefault(JSONObject())
                val valid =
                    objects(document.optJSONArray("captures")).filter {
                        Instant.parse(it.getString("captureBefore")).toEpochMilli() > timestamp
                    }
                val ticket = valid.firstOrNull() ?: error("离线拍摄额度已用完，请联网后重试")
                atomicJson(
                    file,
                    JSONObject()
                        .put("captures", JSONArray(valid.drop(1)))
                        .put("requestId", document.optString("requestId")),
                )
                val snapshot = ticket.getJSONObject("snapshot")
                val template = snapshot.getJSONObject("template")
                val renderDocument = template.getJSONObject("document")
                require(renderDocument.getString("engineVersion") == "kwc-vector-1.1.0")
                val context =
                    JSONObject()
                        .put("timestamp", timestamp)
                        .put("timeZone", java.time.ZoneId.systemDefault().id)
                        .put("projectName", snapshot.getString("projectName"))
                        .put("photographer", snapshot.getString("userName"))
                        .put("fields", snapshot.getJSONObject("fields"))
                        .put("code", ticket.getString("id"))
                        .put("locationDisplay", if (coordinates) "COORDINATES" else "NEARBY_NAME")
                if (latitude != null) context.put("latitude", latitude)
                if (longitude != null) context.put("longitude", longitude)
                if (address != null) context.put("address", address)
                JSONObject()
                    .put("ticket", ticket)
                    .put("document", renderDocument)
                    .put("context", context)
                    .put("server", session.getString("server"))
                    .put("userId", session.getString("userId"))
                    .put("deviceId", session.getString("deviceId"))
                    .put("capturedAt", Instant.ofEpochMilli(timestamp).toString())
                    .apply { if (location != null) put("location", location) }
                    .put("canDeleteOwn", s.canDeleteOwn)
            }
        }

    fun previewContext(latitude: Double?, longitude: Double?, address: String?): JSONObject {
        val s = state.value
        val project = s.projects.firstOrNull { it.optString("id") == s.projectId }
        return JSONObject()
            .put("timestamp", runCatching { trustedNow() }.getOrDefault(System.currentTimeMillis()))
            .put("timeZone", java.time.ZoneId.systemDefault().id)
            .put("projectName", project?.optString("name").orEmpty())
            .put("photographer", packageData().optJSONObject("user")?.optString("name").orEmpty())
            .put("fields", JSONObject(s.values))
            .put("code", "KWC-00000000000000000000000000000000")
            .apply {
                if (latitude != null) put("latitude", latitude)
                if (longitude != null) put("longitude", longitude)
                if (address != null) put("address", address)
            }
    }

    fun stage(file: File, payload: JSONObject, id: String) {
        val data = File(queue, "$id.json")
        if (!data.exists()) {
            val privateCopy = File(queue, "$id.jpg")
            if (!privateCopy.exists()) {
                val temp = File(queue, "$id.tmp")
                file.inputStream().use { input ->
                    FileOutputStream(temp).use { out ->
                        input.copyTo(out)
                        out.fd.sync()
                    }
                }
                check(temp.renameTo(privateCopy))
            }
            val hidden = payload.optJSONObject("ticket")?.optJSONObject("hiddenWatermark")
            val dimensions = if (hidden != null) android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                android.graphics.BitmapFactory.decodeFile(privateCopy.path, this)
                require(outWidth > 0 && outHeight > 0)
            } else null
            index.write(
                data,
                JSONObject(payload.toString())
                    .put("id", id)
                    .put("sha256", sha256(privateCopy))
                    .put("status", "pending")
                    .apply { if (hidden != null) {
                        require(hidden.getInt("version") == 1 && hidden.getString("algorithm") == HiddenWatermarkCodec.ALGORITHM)
                        put("hiddenWatermarkVersion", 1); put("imageWidth", dimensions!!.outWidth); put("imageHeight", dimensions.outHeight)
                    } },
            )
        }
        refreshQueue()
        schedule()
    }

    fun isEnterprisePhoto(id: String) = File(queue, "$id.json").exists()

    /** The local gallery never removes the enterprise queue or its private upload copy. */
    fun canDeleteLocal(id: String, markedEnterprise: Boolean): Boolean {
        val current = state.value
        val policy = LocalPhotoPolicy(
            current.enabled, current.activated && !current.denied && !authorization.blocked, current.canDeleteOwn,
        )
        if (!isEnterprisePhoto(id)) return !markedEnterprise && policy.personalAllowed()
        val entry = JSONObject(File(queue, "$id.json").readText())
        return policy.enterpriseAllowed(
            synced = entry.optString("status") == "synced",
            permittedAtCapture = entry.optBoolean("canDeleteOwn", false),
            sameOwner = entry.optString("id") == id && listOf("server", "userId", "deviceId").all { key ->
                val owner = entry.optString(key)
                owner.isNotBlank() && owner == session.optString(key)
            },
        )
    }

    fun mayDiscard(id: String): Boolean {
        val file = File(queue, "$id.json")
        if (!file.exists()) return true
        val value = JSONObject(file.readText())
        return value.optString("status") == "synced" &&
            value.optBoolean("canDeleteOwn", false) &&
            state.value.canDeleteOwn
    }

    internal fun hasQueuedWork() = index.ready().waiting().isNotEmpty()

    fun schedule() = scheduleUploads(context)

    // A failed login refresh must not prevent independent ticket uploads.
    suspend fun syncAndUpload() {
        val failure = try {
            synchronize()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        uploadPending()
        if (failure != null && !authorization.blocked) throw failure
    }

    private fun uploadOriginal(file: File, metadata: JSONObject, code: String, grant: String?): JSONObject {
        val boundary = "KWC" + UUID.randomUUID().toString().replace("-", "")
        val c =
            connection(
                session.getString("server"),
                "/api/captures/$code/upload",
                if (grant == null) session.getString("accessToken") else null,
                grant,
            )
        return try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setChunkedStreamingMode(65536)
                c.setRequestProperty(
                    "Content-Type",
                    "multipart/form-data; boundary=$boundary",
                )
                c.outputStream.buffered().use { out ->
                    fun text(name: String, value: String) {
                        out.write(
                            "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
                                .toByteArray()
                        )
                    }
                    text("sha256", metadata.getString("sha256"))
                    text("capturedAt", metadata.getString("capturedAt"))
                    if (metadata.optInt("hiddenWatermarkVersion") == 1) {
                        text("hiddenWatermarkVersion", "1")
                        text("imageWidth", metadata.getInt("imageWidth").toString())
                        text("imageHeight", metadata.getInt("imageHeight").toString())
                    }
                    metadata.optJSONObject("location")?.let { text("location", it.toString()) }
                    out.write(
                        "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"
                            .toByteArray()
                    )
                    file.inputStream().use { it.copyTo(out) }
                    out.write("\r\n--$boundary--\r\n".toByteArray())
                }
                response(c)
            } finally {
                c.disconnect()
            }
    }

    suspend fun uploadPending(background: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            syncMutex.withLock {
                val owner = session
                var retry = false
                for (task in index.ready().waiting()) {
                    if (background && task.retryAt > System.currentTimeMillis()) { retry = true; continue }
                    val dataFile = File(queue, task.id + ".json")
                    val metadata =
                        runCatching { JSONObject(dataFile.readText()) }.getOrNull() ?: continue
                    if (metadata.optString("status") == "synced") continue
                    if (task.status == "damaged" || metadata.optString("id") != task.id) continue
                    val ticket = metadata.optJSONObject("ticket") ?: continue
                    val grant = ticket.optString("uploadGrant").takeIf { it.isNotBlank() }
                    if (authorization.blocked && grant == null) {
                        retry = true
                        continue
                    }
                    try {
                        check(
                            metadata.getString("server") == session.optString("server") &&
                                metadata.getString("userId") == session.optString("userId") &&
                                metadata.getString("deviceId") == session.optString("deviceId")
                        ) {
                            "待同步照片与当前企业身份不一致"
                        }
                        if (grant == null &&
                            Instant.parse(session.getString("expiresAt")).toEpochMilli() <
                                System.currentTimeMillis() + 60000
                        )
                            refreshToken(owner, owner.getString("accessToken"))
                        val file = File(queue, metadata.getString("id") + ".jpg")
                        val code = ticket.getString("id")
                        val review = if (grant != null || (state.value.uploadGraceDays > 0 &&
                            ticket.optString("syncBefore") <= Instant.now().toString())) {
                            request(
                                session.getString("server"), "/api/captures/$code/recovery",
                                JSONObject().put("sha256", metadata.getString("sha256"))
                                    .put("capturedAt", metadata.getString("capturedAt")),
                                if (grant == null) session.getString("accessToken") else null,
                                grant,
                            )
                        } else null
                        val result = when (review?.getString("status")) {
                            "synced" -> review
                            "pending", "rejected" -> {
                                val pending = review.getString("status") == "pending"
                                metadata.put("status", if (pending) "review" else "blocked")
                                    .put("error", if (pending) "补传申请已提交，等待管理员审批" else "补传申请已拒绝，原片保留在本机")
                                index.write(dataFile, metadata)
                                continue
                            }
                            "ready", "approved", null -> uploadOriginal(file, metadata, code, grant)
                            else -> error("无法确认补传权限")
                        }
                        check(
                            result.optBoolean("syncAcknowledged") &&
                                result.optString("id") == code &&
                                result.optString("sha256") == metadata.getString("sha256")
                        ) {
                            "未收到完整的云端入库确认"
                        }
                        // Keep the retry credential until the new journal entry is durable.
                        val confirmed = JSONObject(metadata.toString())
                        confirmed.getJSONObject("ticket").remove("uploadGrant")
                        confirmed.put("syncAcknowledged", true).remove("retryAt")
                        confirmed
                            .put("status", "synced")
                            .put("registeredAt", result.getString("registeredAt"))
                            .put("error", "")
                        index.write(dataFile, confirmed)
                        // Reclamation failure cannot invalidate an acknowledged receipt.
                        try {
                            copies.releaseOne(task.id, index.owner(owner), EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).database().photos())
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) { /* Manual reclamation can retry later. */ }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val attempts = metadata.optInt("attempts") + 1
                        metadata.put("attempts", attempts).put("retryAt", System.currentTimeMillis() + (30000L shl (attempts - 1).coerceIn(0, 7)))
                        val blocked =
                            e is EnterpriseFailure &&
                                e.status in listOf(400, 403, 409, 413, 415, 422)
                        metadata
                            .put("status", if (blocked) "blocked" else "pending")
                            .put("error", e.message ?: "同步失败")
                        index.write(dataFile, metadata)
                        if (!blocked) retry = true
                    }
                }
                if (configDirty && !authorization.blocked) runCatching { downloadPackage() }
                refreshState()
                // A failed health report must never invalidate a successful photo receipt.
                refreshQueue()
                runCatching { reportHealth(owner) }
                !retry
            }
        }

    private suspend fun reportHealth(owner: JSONObject) {
        if (owner !== session || !owner.has("accessToken") || authorization.blocked) return
        val config = packageData()
        if (config.optJSONObject("capabilities")?.optInt("syncReportVersion") != 1) return
        val health = SyncHealth.summarize(index.ready().waiting().filter { it.owner == index.owner(owner) }.map {
            QueueObservation(it.status, it.failed, it.capturedAt, it.deadline)
        })
        val payload = JSONObject()
            .put("pending", health.pending)
            .put("reviewing", health.reviewing)
            .put("blocked", health.blocked)
            .put("failed", health.failed)
            .put("oldest", health.window.first?.toString() ?: JSONObject.NULL)
            .put("deadline", health.window.deadline?.toString() ?: JSONObject.NULL)
            .put("clientVersion", BuildConfig.VERSION_NAME)
            .apply { if (config.optJSONObject("capabilities")?.optBoolean("versionCodeReport") == true) put("versionCode", BuildConfig.VERSION_CODE) }
            .put("configVersion", config.getJSONObject("policy").getLong("version"))
            .put("freeBytes", context.filesDir.usableSpace)
        if (owner === session && !authorization.blocked) authorized("/api/client/sync-report", payload, owner)
    }

    internal fun queueSummary(limit: Int = -1): List<JSONObject> =
        index.ready().recent(if (session.has("accessToken")) index.owner(session) else if(limit == -1) "" else "unbound", limit).mapNotNull { id ->
            runCatching { JSONObject(File(queue, "$id.json").readText()) }.getOrNull()
        }

    suspend fun releaseCopies(): Long = releaseCopies(EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).database().photos())

    internal suspend fun releaseCopies(photos: cn.kindyear.kwatermarkcam.core.database.PhotoDao): Long = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val owner = index.owner(session)
            var cursor = ""
            var freed = 0L
            while (true) {
                val ids = index.ready().confirmed(owner, cursor)
                if (ids.isEmpty()) break
                for (id in ids) {
                    cursor = id
                    freed += copies.releaseOne(id, owner, photos)
                }
            }
            mutable.value = state.value.copy(message = "已释放上传缓存 ${freed / 1024} KB")
            freed
        }
    }

}
