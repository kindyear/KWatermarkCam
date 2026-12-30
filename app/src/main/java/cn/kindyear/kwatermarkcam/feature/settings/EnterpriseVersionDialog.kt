package cn.kindyear.kwatermarkcam.feature.settings

import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import cn.kindyear.kwatermarkcam.BuildConfig
import cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseState

@Composable
fun EnterpriseVersionDialog(state: EnterpriseState) {
    if (!state.enabled) return
    val notice = state.versionNotice ?: return
    var visible by remember(notice) { mutableStateOf(true) }
    val context = LocalContext.current
    if (visible) AlertDialog(
        onDismissRequest = { visible = false },
        title = { Text("企业客户端需要${notice.action}") },
        text = {
            Text("当前版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}），当前企业服务兼容的版本号为 ${notice.range}。企业拍摄已暂停，待传照片可继续同步，个人模式不受影响。" +
                (if (notice.url == null) "请联系企业管理员获取安装包。" else "") +
                if (notice.action == "降级") "请勿卸载或清除数据。若系统拒绝降级，请联系管理员提供兼容安装包。" else "")
        },
        confirmButton = {
            notice.url?.let { url ->
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                        .onFailure { Toast.makeText(context, "链接无法打开，请联系企业管理员", Toast.LENGTH_LONG).show() }
                }) { Text("前往${notice.action}") }
            }
        },
        dismissButton = { TextButton(onClick = { visible = false }) { Text("稍后处理") } }
    )
}
