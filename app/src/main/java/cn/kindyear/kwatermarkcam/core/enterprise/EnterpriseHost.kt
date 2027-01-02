package cn.kindyear.kwatermarkcam.core.enterprise

internal fun isLocalEnterpriseHost(host: String?): Boolean {
    if (host == "localhost" || host == "127.0.0.1") return true
    val parts = host?.split('.') ?: return false
    return parts.size == 4 && parts.all { it.toUByteOrNull()?.toString() == it } &&
        (parts[0] == "10" || (parts[0] == "192" && parts[1] == "168"))
}
