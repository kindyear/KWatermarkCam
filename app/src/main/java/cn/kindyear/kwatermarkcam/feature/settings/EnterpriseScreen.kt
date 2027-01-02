package cn.kindyear.kwatermarkcam.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseScanActivity
import cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseState
import cn.kindyear.kwatermarkcam.core.enterprise.objects
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
private fun EnterpriseWatermarkSection(vm: CameraViewModel, state: EnterpriseState) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val scene by vm.cloudWatermark.collectAsStateWithLifecycle()
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(scene?.let { it.width.toFloat() / it.height } ?: .75f)
                .clip(MaterialTheme.shapes.large)
        ) {
            Image(
                painterResource(Art.site_preview),
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Canvas(Modifier.fillMaxSize()) {
                scene?.let { cloud ->
                    drawIntoCanvas {
                        cloud.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt())
                    }
                }
            }
        }
        EnterpriseTemplatePicker(state) { vm.enterpriseAction { vm.enterprise.chooseTemplate(it) } }
        if (state.templates.isEmpty())
            Text(
                stringResource(R.string.journal_enterprise_no_watermarks),
                color = MaterialTheme.colorScheme.error,
            )
        val editableFields =
            objects(vm.enterprise.selectedDocument()?.optJSONArray("fields")).filter {
                it.optBoolean("visible", true) &&
                    !it.optBoolean("locked") &&
                    it.optString("source", "value") == "value" &&
                    it.optString("type") in setOf("TEXT", "NUMBER", "ADDRESS")
            }
        editableFields.forEach { field ->
            val id = field.getString("id")
            val value = state.values[id] ?: field.optString("value")
            val missing = field.optBoolean("required") && value.isBlank()
            OutlinedTextField(
                value,
                { vm.enterprise.field(id, it) },
                label = {
                    Text(field.optString("label") + if (field.optBoolean("required")) " *" else "")
                },
                enabled = !state.busy,
                isError = missing,
                supportingText =
                    if (missing) ({ Text(stringResource(R.string.field_missing)) }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            stringResource(R.string.journal_enterprise_fields_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val httpRisk = "连接不安全。HTTP 不加密，绑定码、密码、照片和位置可能被截获或篡改。仅在可信局域网内继续。"

private fun String.isHttpAddress() = trim().startsWith("http:", ignoreCase = true)

@Composable
fun EnterpriseScreen(
    vm: CameraViewModel,
    page: String = "enterprise",
    navigate: (String) -> Unit = {},
    back: () -> Unit,
) {
    val state by vm.enterpriseState.collectAsStateWithLifecycle()
    EnterpriseVersionDialog(state)
    var locationGranted by remember { mutableStateOf(vm.enterprise.hasLocationPermission()) }
    var preciseLocationGranted by remember {
        mutableStateOf(vm.enterprise.hasPreciseLocationPermission())
    }
    val locationPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            locationGranted = vm.enterprise.hasLocationPermission()
            preciseLocationGranted = vm.enterprise.hasPreciseLocationPermission()
            if (locationGranted) vm.bool("location", true)
        }
    LifecycleResumeEffect(Unit) {
        locationGranted = vm.enterprise.hasLocationPermission()
        preciseLocationGranted = vm.enterprise.hasPreciseLocationPermission()
        vm.enterprise.checkLocationPermission()
        onPauseOrDispose {}
    }
    var server by remember { mutableStateOf(state.server) }
    var username by remember { mutableStateOf(state.username) }
    var password by remember { mutableStateOf("") }
    var scanned by remember { mutableStateOf<String?>(null) }
    var scanError by remember { mutableStateOf("") }
    var confirmHttp by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }

    val prompt = stringResource(R.string.scan_prompt)
    val invalid = stringResource(R.string.invalid_code)
    val scanner =
        rememberLauncherForActivityResult(ScanContract()) { result ->
            result.contents?.let { value ->
                try {
                    vm.enterprise.bindingServer(value)
                    scanned = value
                    scanError = ""
                } catch (e: Exception) {
                    scanError = e.message ?: invalid
                }
            }
        }
    LaunchedEffect(page) {
        if (state.activated && page == "enterprise")
            vm.enterpriseAction {
                vm.enterprise.syncAndUpload()
            }
    }
    // Field/project changes prepare offline capacity automatically after the user stops typing.
    LaunchedEffect(state.projectId, state.templateId, state.values, state.enabled, state.busy) {
        if (state.enabled && !state.busy && page == "enterprise/watermark") {
            delay(600)
            vm.enterpriseAction { vm.enterprise.replenish() }
        }
    }
    if (scanned != null)
        AlertDialog(
            onDismissRequest = { scanned = null },
            title = { Text(stringResource(R.string.journal_enterprise_confirm_server)) },
            text = {
                val address = vm.enterprise.bindingServer(scanned!!)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.journal_enterprise_server_notice, address))
                    if (address.isHttpAddress()) Text(httpRisk, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val code = scanned!!
                        scanned = null
                        vm.bindEnterprise(code)
                    }
                ) {
                    Text(stringResource(R.string.journal_enterprise_confirm_bind))
                }
            },
            dismissButton = {
                TextButton(onClick = { scanned = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    if (confirmUnbind && state.pending > 0) {
        AlertDialog(
            onDismissRequest = { confirmUnbind = false },
            title = { Text("还有 ${state.pending} 张照片未同步") },
            text = {
                Text(state.pendingWindow.describe() +
                    "\n\n其中 ${state.blocked} 张异常。解绑会中断补传，卸载应用或清除数据可能丢失本机原片。已为你保留绑定，请联网完成同步后再解绑。")
            },
            dismissButton = {
                TextButton(onClick = { confirmUnbind = false }) { Text("保留绑定") }
            },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = {
                    confirmUnbind = false
                    vm.enterpriseAction {
                        vm.enterprise.syncAndUpload()
                    }
                }) { Text("立即同步") }
            },
        )
    } else if (confirmUnbind)
        Confirm(
            stringResource(R.string.journal_enterprise_unbind_title),
            stringResource(R.string.journal_enterprise_unbind_body),
            stringResource(R.string.journal_enterprise_confirm_unbind),
            { confirmUnbind = false },
            Art.lucide_log_out,
        ) {
            confirmUnbind = false
            vm.enterpriseAction { vm.enterprise.unbind() }
        }
    val project = state.projects.firstOrNull { it.optString("id") == state.projectId }
    val precise = project?.optJSONObject("geofence") != null
    fun grant() {
        locationPermission.launch(
            arrayOf(
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
                android.Manifest.permission.ACCESS_FINE_LOCATION,
            )
        )
    }
    fun login() {
        val secret = password
        password = ""
        if (state.activated) vm.enterpriseAction { vm.enterprise.restoreAccount(secret) }
        else vm.enterpriseAction { vm.enterprise.activate(server, username, secret) }
    }
    val address = if (state.activated) state.server else server
    if (confirmHttp) {
        AlertDialog(
            onDismissRequest = { confirmHttp = false },
            title = { Text("连接不安全") },
            text = { Text("$address\n$httpRisk") },
            confirmButton = {
                TextButton(onClick = { confirmHttp = false; login() }) { Text("仍然连接") }
            },
            dismissButton = {
                TextButton(onClick = { confirmHttp = false }) { Text("取消") }
            },
        )
    }
    fun sync() {
        vm.enterpriseAction {
            vm.enterprise.syncAndUpload()
        }
    }
    val title =
        when {
            page == "enterprise/checks" -> stringResource(R.string.journal_enterprise_checks)
            !state.activated -> stringResource(R.string.journal_enterprise_bind)
            page == "enterprise/projects" -> stringResource(R.string.journal_camera_project)
            page == "enterprise/watermark" -> stringResource(R.string.journal_enterprise_watermark)
            else -> stringResource(R.string.enterprise_service)
        }
    JournalPage(
        title,
        back,
        actions = {
            if (page == "enterprise")
                IconButton(onClick = { navigate("enterprise/checks") }) {
                    Glyph(
                        Art.lucide_circle_help,
                        stringResource(R.string.journal_enterprise_checks),
                    )
                }
        },
    ) {
        if (state.busy && !state.activated) {
            Entry(
                Art.lucide_cloud_upload,
                stringResource(R.string.preparing),
                stringResource(R.string.preparing_hint),
                hero = true,
            )
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (!state.activated && state.message.isNotBlank())
            Text(state.message, style = MaterialTheme.typography.bodySmall)
        when {
            page == "enterprise/checks" -> {
                Entry(
                    Art.lucide_locate_fixed,
                    stringResource(R.string.journal_enterprise_precision),
                    stringResource(R.string.journal_enterprise_precision_hint),
                ) {
                    navigate("privacy")
                }
                Entry(
                    Art.lucide_wifi_off,
                    stringResource(R.string.about_offline),
                    stringResource(R.string.journal_enterprise_offline_hint),
                )
                Entry(
                    Art.lucide_lock_keyhole,
                    stringResource(R.string.journal_enterprise_revoked),
                    stringResource(R.string.journal_enterprise_revoked_hint),
                )
                Entry(
                    Art.lucide_cloud_upload,
                    stringResource(R.string.journal_enterprise_failed),
                    stringResource(R.string.journal_enterprise_receipt_hint),
                )
                Entry(
                    Art.lucide_scan_qr_code,
                    stringResource(R.string.invalid_code),
                    stringResource(R.string.journal_enterprise_qr_hint),
                )
                if (state.activated)
                    Action(
                        stringResource(R.string.journal_enterprise_resync),
                        enabled = !state.busy,
                    ) {
                        sync()
                    }
            }
            !state.activated -> {
                Entry(
                    Art.lucide_building_2,
                    if (locationGranted) stringResource(R.string.journal_enterprise_connect)
                    else stringResource(R.string.journal_enterprise_requires_grant),
                    stringResource(R.string.journal_enterprise_connect_hint),
                    hero = true,
                )
                Entry(
                    Art.lucide_locate_fixed,
                    stringResource(R.string.journal_enterprise_permission),
                    stringResource(R.string.journal_enterprise_fence_grant),
                    end = {
                        Text(
                            if (locationGranted) stringResource(R.string.journal_enterprise_granted)
                            else stringResource(R.string.journal_enterprise_grant)
                        )
                    },
                ) {
                    if (locationGranted) navigate("privacy") else grant()
                }
                if (!locationGranted) {
                    Entry(
                        Art.lucide_shield_check,
                        stringResource(R.string.journal_enterprise_foreground),
                        stringResource(R.string.journal_enterprise_foreground_hint),
                    ) {
                        navigate("privacy")
                    }
                    Action(stringResource(R.string.journal_enterprise_grant_location)) { grant() }
                } else {
                    Action(stringResource(R.string.scan_title), enabled = !state.busy) {
                        vm.camera.unbind()
                        scanner.launch(
                            ScanOptions()
                                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt(prompt)
                                .setBeepEnabled(false)
                                .setOrientationLocked(true)
                                .setCaptureActivity(EnterpriseScanActivity::class.java)
                        )
                    }
                    if (scanError.isNotBlank())
                        Text(scanError, color = MaterialTheme.colorScheme.error)
                    SectionLabel(stringResource(R.string.journal_enterprise_password_signin))
                    OutlinedTextField(
                        server,
                        { server = it },
                        Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.journal_enterprise_server)) },
                        placeholder = { Text("https://camera.example.com") },
                        singleLine = true,
                        enabled = !state.busy,
                    )
                    OutlinedTextField(
                        username,
                        { username = it },
                        Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.journal_enterprise_account)) },
                        singleLine = true,
                        enabled = !state.busy,
                    )
                    OutlinedTextField(
                        password,
                        { password = it },
                        Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.journal_enterprise_password)) },
                        singleLine = true,
                        enabled = !state.busy,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Text(
                        stringResource(R.string.journal_enterprise_password_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Action(
                        stringResource(R.string.journal_enterprise_bind),
                        enabled =
                            !state.busy &&
                                password.isNotBlank() &&
                                username.isNotBlank() &&
                                server.isNotBlank(),
                        fill = Ink,
                        ink = Color.White,
                    ) {
                        if (server.isHttpAddress()) confirmHttp = true else login()
                    }
                }
            }
            page == "enterprise/projects" -> {
                Entry(
                    Art.lucide_hard_hat,
                    state.company,
                    stringResource(R.string.journal_enterprise_project_count) + state.projects.size,
                    hero = true,
                )
                SectionLabel(
                    if (state.forced) stringResource(R.string.journal_enterprise_fixed)
                    else stringResource(R.string.journal_enterprise_select)
                )
                if (state.projects.isEmpty())
                    Entry(
                        Art.lucide_lock_keyhole,
                        stringResource(R.string.journal_enterprise_empty_project),
                        stringResource(R.string.journal_enterprise_request_project),
                    )
                state.projects.forEach { option ->
                    val id = option.getString("id")
                    Entry(
                        Art.lucide_building_2,
                        option.optString("name"),
                        if (option.optJSONObject("geofence") != null)
                            stringResource(R.string.journal_enterprise_fence)
                        else stringResource(R.string.journal_enterprise_unfenced),
                        end = {
                            if (state.projectId == id)
                                Glyph(
                                    Art.lucide_check,
                                    stringResource(R.string.journal_enterprise_current_project),
                                )
                        },
                        click =
                            if (state.forced || state.busy) null
                            else
                                ({
                                    vm.enterpriseAction {
                                        vm.enterprise.chooseProject(id)
                                        vm.enterprise.replenish()
                                    }
                                }),
                    )
                }
                if (state.templates.isEmpty())
                    Entry(
                        Art.lucide_lock_keyhole,
                        stringResource(R.string.journal_enterprise_unavailable),
                        stringResource(R.string.journal_enterprise_assign),
                    )
                Action(stringResource(R.string.journal_enterprise_resync), enabled = !state.busy) {
                    sync()
                }
            }
            page == "enterprise/watermark" && state.enabled -> {
                EnterpriseWatermarkSection(vm, state)
                Action(stringResource(R.string.journal_enterprise_return_camera)) {
                    navigate("camera")
                }
            }
            else -> {
                if (state.denied) {
                    Entry(
                        Art.lucide_lock_keyhole,
                        stringResource(cn.kindyear.kwatermarkcam.R.string.enterprise_denied),
                        stringResource(cn.kindyear.kwatermarkcam.R.string.enterprise_denied_info),
                    )
                    Action(
                        stringResource(R.string.journal_enterprise_resync),
                        enabled = !state.busy,
                    ) {
                        sync()
                    }
                }
                EnterpriseAccountCard(state)
                if (state.denied && state.username.isNotBlank()) {
                    Text("账号到期后，新版编号的历史照片仍可按授权补传。恢复企业拍摄需联系管理员续期并重新登录。",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        password, { password = it }, Modifier.fillMaxWidth(),
                        label = { Text("原账号密码") }, singleLine = true,
                        enabled = !state.busy, visualTransformation = PasswordVisualTransformation(),
                    )
                    Action("重新登录并同步", enabled = !state.busy && password.isNotBlank()) {
                        if (!locationGranted) grant()
                        else if (state.server.isHttpAddress()) confirmHttp = true else login()
                    }
                }
                if (!state.enabled)
                    ToggleEntry(
                        Art.lucide_cloud_check,
                        stringResource(R.string.journal_enterprise_mode),
                        if (state.enabled) stringResource(R.string.journal_enterprise_mode_hint)
                        else stringResource(R.string.journal_enterprise_disabled),
                        state.enabled,
                        !state.busy && !state.denied,
                    ) { enabled ->
                        if (enabled && !locationGranted) grant()
                        else vm.enterpriseAction { vm.enterprise.setEnabled(enabled) }
                    }
                if (!locationGranted || precise && !preciseLocationGranted) {
                    Entry(
                        Art.lucide_locate_fixed,
                        if (locationGranted)
                            stringResource(R.string.journal_enterprise_precise_required)
                        else stringResource(R.string.journal_enterprise_location_required),
                        stringResource(R.string.journal_enterprise_check_permissions),
                    ) {
                        navigate("privacy")
                    }
                    Action(stringResource(R.string.journal_enterprise_grant_location)) { grant() }
                }
                SectionLabel(stringResource(R.string.journal_enterprise_capture))
                if (state.enabled) {
                    Entry(
                        Art.lucide_hard_hat,
                        project?.optString("name")
                            ?: stringResource(R.string.journal_enterprise_empty_project),
                        if (state.forced) stringResource(R.string.journal_enterprise_forced)
                        else if (precise) stringResource(R.string.journal_enterprise_current_fence)
                        else stringResource(R.string.journal_enterprise_current_project),
                    ) {
                        navigate("enterprise/projects")
                    }
                    Entry(
                        Art.lucide_layers,
                        vm.enterprise.selectedTemplate()?.optString("name")
                            ?: stringResource(R.string.journal_enterprise_unavailable),
                        stringResource(R.string.journal_enterprise_watermark),
                    ) {
                        navigate("enterprise/watermark")
                    }
                }
                if (state.enabled)
                    Action(stringResource(R.string.journal_enterprise_enter)) { navigate("camera") }
                EnterprisePhotoSync(vm, state, ::sync)
                if (state.pending > 0)
                    Entry(
                        Art.lucide_triangle_alert,
                        stringResource(R.string.journal_enterprise_pending, state.pending),
                        state.pendingWindow.describe() + "\n" + stringResource(R.string.journal_enterprise_pending_hint),
                    )
                TextButton(
                    onClick = { confirmUnbind = true },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(R.string.journal_enterprise_unbind),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun EnterpriseAccountCard(state: EnterpriseState) {
    val role = when (state.role) {
        "owner" -> "企业所有者"
        "admin" -> "管理员"
        "auditor" -> "审计员"
        "member" -> "企业成员"
        else -> "未提供角色"
    }
    val expiry = remember(state.accountExpiry) {
        if (state.accountExpiry.isBlank()) "未提供"
        else runCatching {
            java.time.Instant.parse(state.accountExpiry).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        }.getOrDefault(state.accountExpiry)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(Art.lucide_building_2, size = 22)
                Text(state.company.ifBlank { stringResource(R.string.journal_enterprise_bound) },
                    style = MaterialTheme.typography.titleMedium)
            }
            Text(listOf(state.displayName, state.department.ifBlank { "未分配部门" }, role)
                .filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            Text("账号有效期  $expiry", style = MaterialTheme.typography.bodySmall)
            if (state.server.isHttpAddress())
                Text("连接不安全 · HTTP 明文传输", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            Text(state.server, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    if (state.busy) CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = 2.dp)
                    else Glyph(Art.lucide_cloud_upload, size = 18)
                }
                Text(state.message.ifBlank { "已绑定企业服务" }, minLines = 1, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun EnterprisePhotoSync(vm: CameraViewModel, state: EnterpriseState, sync: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.journal_enterprise_sync), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = sync, enabled = !state.busy) {
            Text(stringResource(R.string.journal_enterprise_retry))
        }
    }
    Row(
        Modifier.fillMaxWidth()
            .background(Ink, MaterialTheme.shapes.large)
            .padding(vertical = 24.dp)
    ) {
        listOf(
                stringResource(R.string.journal_enterprise_captured) to state.captured,
                stringResource(R.string.journal_enterprise_uploaded) to state.uploaded,
                stringResource(R.string.journal_enterprise_waiting) to
                    state.pending - state.blocked,
                stringResource(R.string.journal_enterprise_error) to state.blocked,
            )
            .forEachIndexed { i, (label, count) ->
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.headlineMedium,
                        color =
                            when (i) {
                                2 -> LocalAccent.current
                                3 -> Color(0xffff9189)
                                else -> Color.White
                            },
                    )
                    Text(
                        label,
                        color = Color.LightGray,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
    }
    if (state.uploadGraceDays > 0)
        Text("离线授权最长 ${state.leaseHours} 小时 · 每批 ${state.reserveCount} 个编号 · 补传宽限 ${state.uploadGraceDays} 天",
            style = MaterialTheme.typography.bodySmall)
    if (state.awaitingReview > 0)
        Text("${state.awaitingReview} 张待传照片正在等待审批，批准后请在 24 小时内联网同步。",
            style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.journal_enterprise_private_hint), style = MaterialTheme.typography.bodySmall)
    if (state.captured > 0) {
        TextButton(onClick = { vm.enterpriseAction { vm.enterprise.releaseCopies() } }, enabled = state.uploaded > 0) { Text("释放已同步上传缓存") }
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "收起最近记录" else stringResource(R.string.journal_enterprise_queue))
        }
    }
    if (expanded) {
        val queue by
            produceState<List<JSONObject>>(
                emptyList(),
                state.captured,
                state.uploaded,
                state.pending,
                state.blocked,
                state.awaitingReview,
                state.message,
            ) {
                value =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        vm.enterprise.queueSummary(30)
                    }
            }
        queue.take(30).forEach { record ->
            val status =
                when (record.optString("status")) {
                    "synced" -> stringResource(R.string.journal_enterprise_uploaded)
                    "review" -> "等待补传审批"
                    "blocked" -> stringResource(R.string.journal_enterprise_error)
                    else -> stringResource(R.string.journal_enterprise_waiting)
                }
            Entry(
                if (record.optString("status") == "blocked") Art.lucide_triangle_alert
                else Art.lucide_cloud_upload,
                status,
                record.optString("capturedAt") + " " + record.optString("error"),
            )
        }
    }
}
