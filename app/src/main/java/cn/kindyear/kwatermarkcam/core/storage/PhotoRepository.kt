package cn.kindyear.kwatermarkcam.core.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import cn.kindyear.kwatermarkcam.core.database.AppDatabase
import cn.kindyear.kwatermarkcam.core.database.PhotoRecordEntity
import cn.kindyear.kwatermarkcam.core.watermark.WatermarkRenderer
import cn.kindyear.kwatermarkcam.core.enterprise.*
import cn.kindyear.kwatermarkcam.domain.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Durable capture journal: original JPEG + frozen snapshot survive saving failures and process death. */
data class PendingPhoto(val id: String, val directory: File, val snapshot: WatermarkSnapshot) {
    val original get() = File(directory, "original.jpg")
    val rendered get() = File(directory, "rendered.jpg")
    val journal get() = File(directory, "capture.json")
}
data class SaveResult(val record: PhotoRecord, val recordWritten: Boolean)
class PhotoMemoryException : Exception("Insufficient memory for full-resolution photo")

@Singleton
class PhotoRepository internal constructor(
    private val context: Context, private val db: AppDatabase,
    private val renderer: WatermarkRenderer, private val journalRoot: File,
    private val enterprise: EnterpriseRepository? = null, private val enterpriseRenderer: EnterpriseRenderer? = null,
) {
    @Inject constructor(@ApplicationContext context: Context, db: AppDatabase, renderer: WatermarkRenderer, enterprise: EnterpriseRepository, enterpriseRenderer: EnterpriseRenderer) :
        this(context, db, renderer, File(context.filesDir, "pending_photos"), enterprise, enterpriseRenderer)
    private companion object {
        val SAFE_EXIF_TAGS = listOf(ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_WHITE_BALANCE)
    }
    private val root get() = journalRoot.apply { mkdirs() }
    val photos = db.photos().observe().map { list -> list.map { PhotoRecord(it.id, it.uri, it.createdAt, it.templateId, it.presetId, it.width, it.height) } }

    suspend fun create(snapshot: WatermarkSnapshot): PendingPhoto = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val pending = PendingPhoto(id, File(root, id).apply { check(mkdirs()) }, snapshot)
        writeJournal(pending, null)
        pending
    }
    suspend fun attachEnterprise(pending: PendingPhoto, payload: JSONObject) = withContext(Dispatchers.IO) {
        atomicJson(File(pending.directory, "enterprise.json"), payload)
    }
    /** Decode only a finished JPEG. Never expose an unmarked enterprise input. */
    suspend fun pendingPreview(pending:PendingPhoto):Bitmap?=withContext(Dispatchers.IO){
        val source=when{
            pending.rendered.length()>0->pending.rendered
            pending.snapshot.templateId.startsWith("enterprise:")->return@withContext null
            else->pending.original
        }
        try{
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)){decoder,info,_->
                val max=maxOf(info.size.width,info.size.height)
                if(max>720)decoder.setTargetSampleSize((max+719)/720)
            }
        }catch(e:Exception){Log.w("PhotoRepository","Pending preview unavailable",e);null}
    }
    fun canDiscard(pending: PendingPhoto): Boolean = !File(pending.directory, "enterprise.json").exists() || pending.original.length() == 0L
    fun isEnterprise(id: String) = enterprise?.isEnterprisePhoto(id) == true
    suspend fun recover(): PendingPhoto? = withContext(Dispatchers.IO) {
        root.listFiles()?.filter { it.isDirectory }?.sortedBy { it.lastModified() }?.firstNotNullOfOrNull { directory ->
            val journal = File(directory, "capture.json")
            if (!journal.exists()) return@firstNotNullOfOrNull null
            val doc = JSONObject(journal.readText())
            require(doc.getInt("version") == 1) { "Unsupported capture journal" }
            val rows = doc.getJSONArray("rows")
            val layout = doc.optJSONObject("layout")?.let { spec -> WatermarkLayoutSpec(
                spec.getDouble("width").toFloat(), spec.getDouble("maxWidth").toFloat(),
                spec.getDouble("margin").toFloat(), spec.getDouble("padding").toFloat(),
                spec.getDouble("font").toFloat(), spec.getDouble("maxHeight").toFloat(), spec.getInt("maxLines"),
                WatermarkStyle.valueOf(spec.optString("style", WatermarkStyle.CONSTRUCTION.name)),
            ) } ?: WatermarkLayoutSpec()
            val snapshot = WatermarkSnapshot(doc.getString("template"), doc.getString("preset"), doc.getString("title"),
                (0 until rows.length()).map { index -> rows.getJSONObject(index).let { WatermarkRow(it.getString("label"), it.getString("value")) } },
                doc.getBoolean("visible"), doc.getLong("time"), layout)
            val pending = PendingPhoto(directory.name, directory, snapshot)
            if (pending.original.length() > 0 || pending.rendered.length() > 0) pending else { directory.deleteRecursively(); null }
        }
    }
    suspend fun discard(pending: PendingPhoto) = withContext(Dispatchers.IO) {
        check(canDiscard(pending)) { "企业照片必须完成保存与云端同步，不能丢弃" }
        val uri = JSONObject(pending.journal.readText()).optString("uri").takeIf { it.isNotBlank() }
        // A published MediaStore entry is never deleted here; journal only owns pending entries.
        uri?.let { value ->
            context.contentResolver.query(Uri.parse(value), arrayOf(MediaStore.Images.Media.IS_PENDING), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && cursor.getInt(0) == 1) context.contentResolver.delete(Uri.parse(value), null, null)
            }
        }
        check(pending.directory.deleteRecursively())
    }

    /** Compose off-main at original dimensions; no screenshot or silent resolution reduction. */
    suspend fun save(pending: PendingPhoto): SaveResult = withContext(Dispatchers.IO) {
        if (!pending.rendered.exists()) render(pending)
        val enterpriseFile = File(pending.directory, "enterprise.json")
        if (enterpriseFile.exists()) requireNotNull(enterprise).stage(pending.rendered, JSONObject(enterpriseFile.readText()), pending.id)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(pending.rendered.path, bounds)
        check(bounds.outWidth > 0 && bounds.outHeight > 0)
        val resolver = context.contentResolver
        val document = JSONObject(pending.journal.readText())
        var uri = document.optString("uri").takeIf { it.isNotBlank() }?.let(Uri::parse)
        var published = false
        if (uri != null) {
            resolver.query(uri, arrayOf(MediaStore.Images.Media.IS_PENDING), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) published = cursor.getInt(0) == 0 else uri = null
            } ?: run { uri = null }
        }
        if (uri == null) {
            val time = Instant.ofEpochMilli(pending.snapshot.timestamp).atZone(ZoneId.systemDefault())
            val name = "WM_${time.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"))}_${pending.id.take(8)}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/WatermarkCamera/")
                put(MediaStore.Images.Media.DATE_TAKEN, pending.snapshot.timestamp)
                put(MediaStore.Images.Media.WIDTH, bounds.outWidth); put(MediaStore.Images.Media.HEIGHT, bounds.outHeight)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            try { writeJournal(pending, uri.toString()) }
            catch (e: Exception) {
                try { resolver.delete(requireNotNull(uri), null, null) } catch (cleanup: Exception) { Log.e("PhotoRepository", "Could not remove orphan pending URI", cleanup) }
                throw e
            }
        }
        val destination = requireNotNull(uri)
        if (!published) {
            resolver.openOutputStream(destination, "w")?.use { output -> pending.rendered.inputStream().use { it.copyTo(output, 128 * 1024) }; output.flush() }
                ?: error("Cannot open MediaStore output")
            check(resolver.update(destination, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1)
        }
        val record = PhotoRecord(pending.id, destination.toString(), pending.snapshot.timestamp,
            pending.snapshot.templateId, pending.snapshot.presetId, bounds.outWidth, bounds.outHeight)
        val recorded = try {
            db.photos().save(PhotoRecordEntity(record.id, record.uri, record.createdAt, record.templateId, record.presetId, record.width, record.height)); true
        } catch (e: Exception) { Log.e("PhotoRepository", "Photo published but record write failed", e); false }
        // Retain journal on record failure: retry writes the same URI, never publishes duplicates.
        if (recorded) pending.directory.deleteRecursively()
        SaveResult(record, recorded)
    }
    private suspend fun render(pending: PendingPhoto) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(pending.original.path, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid captured image" }
        val runtime = Runtime.getRuntime()
        val available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        val required = bounds.outWidth.toLong() * bounds.outHeight * 4
        if (required > available * .65 || required > runtime.maxMemory() * .55) throw PhotoMemoryException()
        var bitmap: Bitmap? = null
        val temporary = File(pending.directory, "rendered.tmp")
        try {
            // ImageDecoder applies all eight EXIF orientations, including front-camera reflection.
            bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(pending.original)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
            val metadata = File(pending.directory, "enterprise.json")
            if (metadata.exists()) {
                val payload = JSONObject(metadata.readText())
                requireNotNull(enterpriseRenderer).compile(payload.getJSONObject("document"), payload.getJSONObject("context"), bitmap.width, bitmap.height).draw(Canvas(bitmap), bitmap.width, bitmap.height)
                payload.optJSONObject("ticket")?.optJSONObject("hiddenWatermark")?.let { hidden ->
                    require(hidden.getInt("version") == 1 && hidden.getString("algorithm") == HiddenWatermarkCodec.ALGORITHM) { "隐藏水印协议不兼容，请升级客户端" }
                    HiddenWatermarkBitmap.embed(bitmap, hidden.getString("payload"))
                }
            } else renderer.draw(Canvas(bitmap), bitmap.width, bitmap.height, pending.snapshot)
            val rendered = bitmap
            FileOutputStream(temporary).use { output ->
                val buffered = output.buffered(128 * 1024)
                check(rendered.compress(Bitmap.CompressFormat.JPEG, 95, buffered))
                buffered.flush()
            }
            val width = bitmap.width
            val height = bitmap.height
            bitmap.recycle()
            bitmap = null
            val old = ExifInterface(pending.original)
            val final = ExifInterface(temporary)
            // Explicit allowlist excludes GPS, device serial numbers and MakerNote.
            SAFE_EXIF_TAGS.forEach { tag -> old.getAttribute(tag)?.let { final.setAttribute(tag, it) } }
            final.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            final.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, width.toString())
            final.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, height.toString())
            final.setAttribute(ExifInterface.TAG_SOFTWARE, "KWatermarkCam")
            final.saveAttributes()
            // The EXIF writer rewrites the file. Sync the final bytes before atomic publication.
            FileOutputStream(temporary, true).use { it.fd.sync() }
            check(temporary.renameTo(pending.rendered))
        } catch (e: OutOfMemoryError) {
            Log.e("PhotoRepository", "Image allocation failed", e)
            throw PhotoMemoryException()
        } finally { bitmap?.recycle(); temporary.delete() }
    }
    private fun writeJournal(pending: PendingPhoto, uri: String?) {
        val s = pending.snapshot
        val doc = JSONObject().apply {
            put("layout", JSONObject().apply {
                put("width", s.layout.widthFraction); put("maxWidth", s.layout.maxWidthOn1080)
                put("margin", s.layout.marginOn1080); put("padding", s.layout.paddingOn1080)
                put("font", s.layout.fontOn1080); put("maxHeight", s.layout.maxHeightFraction); put("maxLines", s.layout.maxLines)
                put("style", s.layout.style.name)
            })
            put("version", 1); put("template", s.templateId); put("preset", s.presetId); put("title", s.title)
            put("time", s.timestamp); put("visible", s.visible); put("uri", uri ?: "")
            put("rows", JSONArray(s.rows.map { JSONObject().put("label", it.label).put("value", it.value) }))
        }
        val temporary = File(pending.directory, "journal.tmp")
        FileOutputStream(temporary).use { stream -> stream.write(doc.toString().toByteArray()); stream.fd.sync() }
        check(temporary.renameTo(pending.journal))
    }
    /** Renders an edit to a recoverable new-photo journal. The source URI is never overwritten. */
    suspend fun prepareEdit(photo: PhotoRecord, edits: PhotoEdits): PendingPhoto = withContext(Dispatchers.IO) {
        check(!photo.templateId.startsWith("enterprise:")&&!isEnterprise(photo.id)) { "企业原片已绑定防伪码，不能修改" }
        val snapshot = WatermarkSnapshot(photo.templateId, photo.presetId, "", emptyList(), false, System.currentTimeMillis(), WatermarkLayoutSpec())
        val pending = create(snapshot)
        var source: Bitmap? = null
        var edited: Bitmap? = null
        val temporary = File(pending.directory, "edit.tmp")
        try {
            val resolver = context.contentResolver
            val uri = Uri.parse(photo.uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            requireNotNull(resolver.openInputStream(uri)) { "Photo inaccessible" }.use { BitmapFactory.decodeStream(it, null, bounds) }
            require(bounds.outWidth > 0 && bounds.outHeight > 0)
            val runtime = Runtime.getRuntime()
            val available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
            val required = bounds.outWidth.toLong() * bounds.outHeight * 8
            if (required > available * .65 || required > runtime.maxMemory() * .55) throw PhotoMemoryException()
            source = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
            edited = PhotoEditEngine.render(source, edits)
            FileOutputStream(temporary).use { output ->
                check(edited.compress(Bitmap.CompressFormat.JPEG, 95, output)); output.flush(); output.fd.sync()
            }
            val originalExif = requireNotNull(resolver.openInputStream(uri)).use { ExifInterface(it) }
            ExifInterface(temporary).apply {
                // Retain capture metadata without copying GPS, serial numbers or MakerNote.
                SAFE_EXIF_TAGS.forEach { tag -> originalExif.getAttribute(tag)?.let { setAttribute(tag, it) } }
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                setAttribute(ExifInterface.TAG_IMAGE_WIDTH, edited.width.toString())
                setAttribute(ExifInterface.TAG_IMAGE_LENGTH, edited.height.toString())
                setAttribute(ExifInterface.TAG_SOFTWARE, "KWatermarkCam")
                saveAttributes()
            }
            check(temporary.renameTo(pending.rendered))
            pending
        } catch (error: OutOfMemoryError) {
            pending.directory.deleteRecursively()
            throw PhotoMemoryException()
        } catch (error: Exception) {
            pending.directory.deleteRecursively()
            throw error
        } finally { source?.recycle(); edited?.recycle(); temporary.delete() }
    }

    /** Removes a local record only; it never deletes a user's system photo. */
    suspend fun canDeleteLocal(photo: PhotoRecord): Boolean = withContext(Dispatchers.IO) {
        val marked = photo.templateId.startsWith("enterprise:")
        try { enterprise?.canDeleteLocal(photo.id, marked) ?: !marked }
        catch (e: Exception) { Log.w("PhotoRepository", "Delete policy unavailable", e); false }
    }

    suspend fun deleteLocal(photo: PhotoRecord) = withContext(Dispatchers.IO) {
        val stored = requireNotNull(db.photos().get(photo.id))
        check(stored.uri == photo.uri && stored.templateId == photo.templateId)
        val uri = Uri.parse(stored.uri)
        val item = android.content.ContentUris.parseId(uri)
        check(item > 0 && uri == android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, item))
        check(canDeleteLocal(photo))
        val resolver = context.contentResolver
        val count = resolver.delete(uri, null, null)
        if (count != 1) {
            // A photo may already have been removed from the system gallery.
            check(resolver.query(uri, arrayOf(MediaStore.Images.Media._ID), null, null, null)?.use { !it.moveToFirst() } == true)
        }
        db.photos().delete(photo.id)
    }

    suspend fun forgetRecord(id: String) { check(enterprise?.mayDiscard(id) != false) { "没有删除企业照片的权限，或照片尚未同步" }; db.photos().delete(id) }
    suspend fun isReadable(uri: String): Boolean = withContext(Dispatchers.IO) {
        try { context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false }
        catch (error: Exception) { Log.w("PhotoRepository", "Photo inaccessible", error); false }
    }
    suspend fun thumbnail(uri: String, size: Int = 256): Bitmap? = withContext(Dispatchers.IO) {
        try { context.contentResolver.loadThumbnail(Uri.parse(uri), android.util.Size(size, size), null) }
        catch (e: Exception) { Log.w("PhotoRepository", "Owned photo is unavailable", e); null }
    }
    suspend fun preview(uri: String, maximum: Int = 1600): Bitmap? = withContext(Dispatchers.IO) {
        try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sample = (maxOf(info.size.width, info.size.height) + maximum - 1) / maximum
                decoder.setTargetSampleSize(sample.coerceAtLeast(1))
            }
        } catch (e: Exception) { Log.w("PhotoRepository", "Photo preview failed", e); null }
        catch (e: OutOfMemoryError) { Log.w("PhotoRepository", "Preview memory exhausted", e); null }
    }
}
