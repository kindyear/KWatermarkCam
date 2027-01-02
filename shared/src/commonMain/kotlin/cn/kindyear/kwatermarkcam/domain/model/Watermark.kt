package cn.kindyear.kwatermarkcam.domain.model

/** Stable field types. IDs, rather than translated labels, are persisted. */
enum class FieldType { TEXT, DATE, TIME, DATE_TIME, ADDRESS, COORDINATES, NUMBER }
data class WatermarkField(
    val id: String, val labelRes: Int, val type: FieldType,
    val defaultValue: String = "", val editable: Boolean = true,
    val hideable: Boolean = true, val order: Int,
)
enum class WatermarkStyle { CONSTRUCTION, ATTENDANCE, INSPECTION, WORK_LOG, TRAVEL, PROPERTY, SAFETY, DELIVERY, MINIMAL }

/** Template-owned normalized geometry; future layouts can extend this schema without changing presets. */
data class WatermarkLayoutSpec(
    val widthFraction: Float = .76f, val maxWidthOn1080: Float = 850f,
    val marginOn1080: Float = 32f, val paddingOn1080: Float = 24f,
    val fontOn1080: Float = 32f, val maxHeightFraction: Float = .48f, val maxLines: Int = 3,
    val style: WatermarkStyle = WatermarkStyle.CONSTRUCTION,
)
enum class TemplateCategory { CONSTRUCTION, WORK, LIFE }
data class WatermarkTemplate(val id: String, val nameRes: Int, val fields: List<WatermarkField>, val layout: WatermarkLayoutSpec = WatermarkLayoutSpec(), val descriptionRes: Int = 0, val showTitle: Boolean = false, val category: TemplateCategory = TemplateCategory.WORK)
/** User fields are owned by the preset; IDs remain stable across rename, copy and sort. */
data class CustomWatermarkField(val id: String, val name: String, val value: String = "", val visible: Boolean = true) { companion object { const val MAX_COUNT = 12 } }
enum class LocationDisplay { NEARBY_NAME, COORDINATES }
/** Folders organize presets across templates; null parent represents the library root. */
data class PresetFolder(val id: String, val name: String, val parentId: String? = null, val createdAt: Long)
enum class LocationStatus { DISABLED, PERMISSION_REQUIRED, SERVICES_OFF, ACQUIRING, SUCCESS, CACHED, TIMEOUT, FAILED, GEOCODING_FAILED }
data class WatermarkRow(val label: String, val value: String)
data class WatermarkSnapshot(val templateId: String, val presetId: String, val title: String, val rows: List<WatermarkRow>, val visible: Boolean, val timestamp: Long, val layout: WatermarkLayoutSpec = WatermarkLayoutSpec())

fun List<CustomWatermarkField>.visibleRows(): List<WatermarkRow> =
    filter { it.visible && it.value.isNotBlank() }.map { WatermarkRow(it.name, it.value) }
