package cn.kindyear.kwatermarkcam

import androidx.test.core.app.ApplicationProvider
import cn.kindyear.kwatermarkcam.core.enterprise.UploadIndex
import java.io.File
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UploadIndexTest {
    @Test fun legacyJournalRebuildAndInterruptedUpdate() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        check(context.packageName.endsWith(".verification"))
        val name = "test-${UUID.randomUUID()}"
        val dir = File(context.cacheDir, name).apply { mkdir() }
        val file = File(dir, "a.json")
        val row = JSONObject().put("id","a").put("server","s").put("userId","u").put("deviceId","d").put("status","pending")
        file.writeText(row.toString())
        File(dir,"bad.json").writeText("{")
        try {
            val index = UploadIndex(context, dir, name)
            assertEquals(2, index.ready().waiting().size)
            assertEquals("damaged", index.ready().get("bad")?.status)
            index.close()
            file.writeText(row.put("status","synced").toString())
            val reopened = UploadIndex(context, dir, name)
            assertEquals(1, reopened.ready().synced(reopened.owner(row)))
            assertEquals(1, reopened.ready().waiting().size)
            assertEquals(0, reopened.ready().synced("other"))
            reopened.close()
            assertTrue(file.exists())
        } finally { dir.deleteRecursively(); context.deleteDatabase(name) }
    }
}
