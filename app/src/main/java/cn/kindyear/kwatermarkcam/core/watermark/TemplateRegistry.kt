package cn.kindyear.kwatermarkcam.core.watermark

import android.content.Context
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.domain.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Stable template/field IDs keep existing presets compatible as the catalog grows. */
@Singleton
class TemplateRegistry @Inject constructor(@param:ApplicationContext private val context: Context) {
    val templates = PersonalCatalog(
        resource = { it.androidId() },
        textOf = { context.getString(it.androidId()) },
    ).templates

    fun template(id: String) = templates.firstOrNull { it.id == id } ?: templates.first()
    fun defaults(id: String) = template(id).fields.associate { it.id to it.defaultValue }
    fun snapshot(preset: WatermarkPreset, context: WatermarkContext, visible: Boolean): WatermarkSnapshot {
        val template = template(preset.templateId)
        return WatermarkSnapshot(template.id, preset.id, if (template.showTitle) this.context.getString(template.nameRes) else "",
            template.fields.sortedBy { it.order }.filterNot { it.id in preset.hiddenFields }.map { field ->
                var value = FieldFormatter.resolve(field, preset, context, this.context.getString(R.string.position_unavailable))
                val coordinateLabel = field.type == FieldType.COORDINATES || field.type == FieldType.ADDRESS && preset.fieldValues[field.id].isNullOrBlank() && context.locationDisplay == LocationDisplay.COORDINATES
                WatermarkRow(this.context.getString(if (coordinateLabel) R.string.location_coordinates else field.labelRes), value)
            }.filter { it.value.isNotBlank() } + preset.customFields.visibleRows(), visible, context.timestamp, template.layout)
    }
}

private fun CatalogText.androidId(): Int = when (this) {
    CatalogText.default_company -> R.string.default_company
    CatalogText.default_note -> R.string.default_note
    CatalogText.default_project -> R.string.default_project
    CatalogText.description_attendance -> R.string.description_attendance
    CatalogText.description_construction -> R.string.description_construction
    CatalogText.description_daily -> R.string.description_daily
    CatalogText.description_delivery -> R.string.description_delivery
    CatalogText.description_inspection -> R.string.description_inspection
    CatalogText.description_property -> R.string.description_property
    CatalogText.description_safety -> R.string.description_safety
    CatalogText.description_travel -> R.string.description_travel
    CatalogText.description_work -> R.string.description_work
    CatalogText.field_address -> R.string.field_address
    CatalogText.field_asset -> R.string.field_asset
    CatalogText.field_caption -> R.string.field_caption
    CatalogText.field_check_area -> R.string.field_check_area
    CatalogText.field_company -> R.string.field_company
    CatalogText.field_construction_company -> R.string.field_construction_company
    CatalogText.field_delivery_no -> R.string.field_delivery_no
    CatalogText.field_delivery_status -> R.string.field_delivery_status
    CatalogText.field_design_company -> R.string.field_design_company
    CatalogText.field_destination -> R.string.field_destination
    CatalogText.field_employee -> R.string.field_employee
    CatalogText.field_handover_status -> R.string.field_handover_status
    CatalogText.field_inspector -> R.string.field_inspector
    CatalogText.field_moment -> R.string.field_moment
    CatalogText.field_note -> R.string.field_note
    CatalogText.field_photographer -> R.string.field_photographer
    CatalogText.field_progress -> R.string.field_progress
    CatalogText.field_project -> R.string.field_project
    CatalogText.field_property -> R.string.field_property
    CatalogText.field_receiver -> R.string.field_receiver
    CatalogText.field_safety_status -> R.string.field_safety_status
    CatalogText.field_status -> R.string.field_status
    CatalogText.field_supervision_company -> R.string.field_supervision_company
    CatalogText.field_task -> R.string.field_task
    CatalogText.field_team -> R.string.field_team
    CatalogText.field_time -> R.string.field_time
    CatalogText.template_attendance -> R.string.template_attendance
    CatalogText.template_construction -> R.string.template_construction
    CatalogText.template_daily -> R.string.template_daily
    CatalogText.template_delivery -> R.string.template_delivery
    CatalogText.template_inspection -> R.string.template_inspection
    CatalogText.template_property -> R.string.template_property
    CatalogText.template_safety -> R.string.template_safety
    CatalogText.template_travel -> R.string.template_travel
    CatalogText.template_work -> R.string.template_work
}
