package cn.kindyear.kwatermarkcam.core.enterprise

import android.content.Context
import androidx.room.*
import java.io.File
import org.json.JSONObject

// Rebuildable index. Atomic JSON remains the journal for recovery and downgrade.
@Entity(indices = [Index("status"), Index("owner", "capturedAt")])
internal data class UploadEntry(
    @PrimaryKey val id: String, val owner: String, val status: String,
    val capturedAt: String, val deadline: String?, val failed: Boolean,
    val modified: Long, val bytes: Long, val retryAt: Long,
)

@Dao
internal interface UploadDao {
    @Upsert fun put(row: UploadEntry)
    @Query("SELECT * FROM UploadEntry WHERE id=:id") fun get(id: String): UploadEntry?
    @Query("SELECT COUNT(*) FROM UploadEntry WHERE owner=:owner AND status='synced'") fun synced(owner: String): Int
    @Query("SELECT * FROM UploadEntry WHERE status!='synced' ORDER BY capturedAt") fun waiting(): List<UploadEntry>
    @Query("SELECT id FROM UploadEntry WHERE (:owner='' OR owner=:owner) ORDER BY capturedAt DESC LIMIT :limit")
    fun recent(owner: String, limit: Int): List<String>
    @Query("SELECT id FROM UploadEntry WHERE owner=:owner AND status='synced' AND id>:after ORDER BY id LIMIT 100")
    fun confirmed(owner: String, after: String): List<String>
    @Query("SELECT id FROM UploadEntry") fun ids(): List<String>
    @Query("DELETE FROM UploadEntry WHERE id=:id") fun forget(id: String)
}

@Database(entities = [UploadEntry::class], version = 1, exportSchema = true)
internal abstract class UploadDatabase : RoomDatabase() {
    abstract fun entries(): UploadDao
}

internal class UploadIndex(context: Context, private val folder: File, name: String = "enterprise-queue.db") {
    private val db = Room.databaseBuilder(context.applicationContext, UploadDatabase::class.java, name).build()
    private val dao = db.entries()
    private var initialized = false

    fun owner(value: JSONObject) = ownerKey(value.optString("server"), value.optString("userId"), value.optString("deviceId"))
    private fun ownerKey(vararg fields: String) = org.json.JSONArray(fields.toList()).toString()

    private fun index(file: File) {
        val value = runCatching { JSONObject(file.readText()).also { require(it.getString("id") == file.nameWithoutExtension) } }.getOrNull()
        dao.put(UploadEntry(file.nameWithoutExtension, value?.let(::owner).orEmpty(),
            value?.optString("status") ?: "damaged", value?.optString("capturedAt").orEmpty(),
            value?.optJSONObject("ticket")?.optString("syncBefore"), !value?.optString("error").isNullOrBlank(),
            file.lastModified(), file.length(), value?.optLong("retryAt") ?: 0))
    }

    @Synchronized fun ready(): UploadDao {
        if (!initialized) {
            val files = checkNotNull(folder.listFiles()) { "无法读取同步目录" }.filter { it.extension == "json" }
            db.runInTransaction {
                val stale = dao.ids().toMutableSet()
                for (file in files) {
                    stale.remove(file.nameWithoutExtension)
                    val row = dao.get(file.nameWithoutExtension)
                    if (row == null || row.modified != file.lastModified() || row.bytes != file.length() || row.status != "synced") index(file)
                }
                stale.forEach(dao::forget)
            }
            initialized = true
        }
        return dao
    }

    @Synchronized fun write(file: File, value: JSONObject) {
        atomicJson(file, value)
        // A committed receipt must not be rewritten as a failure if indexing fails.
        try { index(file) } catch (_: android.database.sqlite.SQLiteException) { initialized = false }
    }

    fun close() = db.close()
}
