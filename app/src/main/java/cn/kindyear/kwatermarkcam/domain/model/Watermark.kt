package cn.kindyear.kwatermarkcam.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class WatermarkPreset(
    val id: String, val templateId: String, val name: String,
    val fieldValues: Map<String, String>, val hiddenFields: Set<String> = emptySet(),
    val isPinned: Boolean = false, val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(), val updatedAt: Long = createdAt,
    val folderId: String? = null,
    val customFields: List<CustomWatermarkField> = emptyList(),
)
data class LocationSnapshot(
    val status: LocationStatus = LocationStatus.DISABLED,
    val latitude: Double? = null, val longitude: Double? = null,
    val address: String? = null, val measuredAt: Long? = null, val accuracy: Float? = null, val mocked: Boolean = false,
) {
    fun coordinates(): String? = latitude?.let { lat -> longitude?.let { lon -> String.format(Locale.ROOT, "%.5f, %.5f", lat, lon) } }
}
/** Immutable capture-time input. Async updates can never alter an existing snapshot. */
data class WatermarkContext(val timestamp: Long, val location: LocationSnapshot, val zone: ZoneId = ZoneId.systemDefault(), val locationDisplay: LocationDisplay = LocationDisplay.NEARBY_NAME)
/** Deterministic formatter shared by preview and capture. */
object FieldFormatter {
    fun resolve(field: WatermarkField, preset: WatermarkPreset, context: WatermarkContext, unavailable: String): String {
        val instant = Instant.ofEpochMilli(context.timestamp).atZone(context.zone)
        val manual = preset.fieldValues[field.id].orEmpty()
        return when (field.type) {
            FieldType.DATE_TIME -> instant.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT))
            FieldType.DATE -> instant.format(DateTimeFormatter.ISO_LOCAL_DATE)
            FieldType.TIME -> instant.format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT))
            FieldType.ADDRESS -> manual.ifBlank { if (context.locationDisplay == LocationDisplay.COORDINATES) context.location.coordinates() ?: unavailable else context.location.address?.takeIf { it.isNotBlank() } ?: context.location.coordinates() ?: unavailable }
            FieldType.COORDINATES -> context.location.coordinates() ?: unavailable
            else -> preset.fieldValues[field.id] ?: field.defaultValue
        }
    }
}
