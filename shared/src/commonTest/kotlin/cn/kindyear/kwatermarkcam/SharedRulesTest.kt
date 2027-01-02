package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.*
import cn.kindyear.kwatermarkcam.domain.model.*
import kotlin.test.*

class SharedRulesTest {
    @Test fun visibleFieldsKeepOrderAndExcludeHiddenOrBlank() {
        val fields = listOf(
            CustomWatermarkField("1", "位置", "B 区"),
            CustomWatermarkField("2", "员工", "张三", false),
            CustomWatermarkField("3", "说明", "  "),
            CustomWatermarkField("4", "状态", "验收"),
        )
        assertEquals(listOf(WatermarkRow("位置", "B 区"), WatermarkRow("状态", "验收")), fields.visibleRows())
    }

    @Test fun signedPayloadCarrierRoundTrips() {
        val pixels = ByteArray(640 * 480 * 3) { 120 }
        val payload = "ab09".repeat(16)
        HiddenWatermarkCodec.embedRgb(pixels, 640, 480, payload)
        assertEquals(payload, HiddenWatermarkCodec.extractRgb(pixels, 640, 480))
    }

    @Test fun projectAndFolderMustBothBeAvailable() {
        val entry = EnterpriseTemplateEntry("a", "配电", "f", setOf("site"))
        val folder = EnterpriseTemplateFolder("f", null, "巡检")
        val catalog = EnterpriseTemplateCatalog(listOf(folder), listOf(entry))
        assertEquals(listOf(entry), catalog.search(catalog.forProject("site"), "巡检"))
        assertTrue(catalog.forProject("other").isEmpty())
        assertTrue(EnterpriseTemplateCatalog(listOf(folder.copy(archived = true)), listOf(entry)).forProject("site").isEmpty())
    }

    @Test fun rejectionSurvivesRestartAndManualExitPreventsAutoResume() {
        val state = mutableMapOf("enabled" to true)
        val store = object : EnterpriseAuthorizationStore {
            override fun boolean(key: String) = state[key] == true
            override fun commit(values: Map<String, Boolean>) { state.putAll(values) }
        }
        EnterpriseAuthorizationGate(store).reject()
        val restored = EnterpriseAuthorizationGate(store)
        assertTrue(restored.blocked)
        assertFalse(store.boolean("enabled"))
        restored.disable()
        restored.configurationAccepted(canEnable = true)
        assertFalse(restored.blocked)
        assertFalse(store.boolean("enabled"))
    }

    @Test fun fenceUsesConvertedCoordinatesAndRejectsMalformedPolygon() {
        val center = EnterpriseGeofence.toGcj02(116.4, 39.9)
        val circle = EnterpriseFence("circle", center, radius = 60.0)
        assertTrue(EnterpriseGeofence.contains(circle, 116.4, 39.9))
        assertFalse(EnterpriseGeofence.contains(circle, 116.41, 39.9))
        assertFalse(EnterpriseGeofence.contains(EnterpriseFence("polygon"), 116.4, 39.9))
    }

    @Test fun catalogHasStableIdsAndOrderedDistinctFields() {
        val templates = PersonalCatalog().templates
        assertEquals(listOf("construction-default", "attendance-clock", "inspection-record",
            "work-log", "travel-postcard", "property-handover", "safety-patrol",
            "delivery-receipt", "daily-moment"), templates.map { it.id })
        for (template in templates) {
            assertEquals(template.fields.indices.toList(), template.fields.map { it.order })
            assertEquals(template.fields.size, template.fields.distinctBy { it.id }.size)
            assertEquals(1, template.fields.count { it.type == FieldType.DATE_TIME })
            assertTrue(template.fields.all { CatalogText.entries[it.labelRes].chinese.isNotBlank() })
        }
    }
}
