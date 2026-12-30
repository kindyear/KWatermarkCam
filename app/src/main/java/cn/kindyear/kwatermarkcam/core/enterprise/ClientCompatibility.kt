package cn.kindyear.kwatermarkcam.core.enterprise

import java.net.URI

data class VersionNotice(val action: String, val range: String, val url: String?) {
    val message get() = "企业拍摄需要$action，支持版本号 $range"
}

fun versionNotice(current: Int, min: Int, max: Int, upgrade: String, downgrade: String): VersionNotice? {
    if (min <= 0 || max < min) return VersionNotice("联系管理员检查版本配置", "未知", null)
    if (current in min..max) return null
    val older = current < min
    val url = (if (older) upgrade else downgrade).takeIf {
        runCatching {
            val uri = URI(it)
            uri.scheme.equals("https", true) && uri.host != null && uri.userInfo == null
        }.getOrDefault(false)
    }
    return VersionNotice(if (older) "更新" else "降级", if (min == max) "$min" else "$min–$max", url)
}
