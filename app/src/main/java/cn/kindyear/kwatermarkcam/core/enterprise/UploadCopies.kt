package cn.kindyear.kwatermarkcam.core.enterprise

import android.content.Context
import androidx.core.net.toUri
import cn.kindyear.kwatermarkcam.core.database.PhotoDao
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

internal fun sha256(file: File): String = file.inputStream().use(::hashStream)

private fun hashStream(input: java.io.InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    run {
        val bytes = ByteArray(65536)
        while (true) {
            val count = input.read(bytes)
            if (count < 0) break
            digest.update(bytes, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal class UploadCopies(
    private val context: Context,
    private val queue: File,
    private val index: UploadIndex,
) {
    suspend fun releaseOne(id: String, owner: String, photos: PhotoDao): Long {
        val file = File(queue, "$id.jpg")
        if (!file.exists()) return 0
        val record = photos.get(id) ?: return 0
        val uri = record.uri.toUri()
        if (uri.authority != "media") return 0
        val entry = JSONObject(File(queue, "$id.json").readText())
        if (entry.optString("status") != "synced" || !entry.optBoolean("syncAcknowledged") ||
            index.owner(entry) != owner || entry.optString("id") != id) return 0
        val digest = entry.getString("sha256")
        val album = runCatching { context.contentResolver.openInputStream(uri)?.use { hashStream(it) } }.getOrNull()
        if (album != digest || sha256(file) != digest) return 0
        val size = file.length()
        return if (file.delete()) size else 0
    }

}
