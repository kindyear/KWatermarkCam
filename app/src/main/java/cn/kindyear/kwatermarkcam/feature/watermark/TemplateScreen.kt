package cn.kindyear.kwatermarkcam.feature.watermark

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.domain.model.*
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateScreen(vm: CameraViewModel, back: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var inspecting by rememberSaveable { mutableStateOf<String?>(null) }

    val timestamp = remember { System.currentTimeMillis() }
    val address = stringResource(R.string.sample_address)
    val sampleValues =
        mapOf(
            "photographer" to stringResource(R.string.sample_person),
            "asset" to stringResource(R.string.sample_asset),
            "project" to stringResource(R.string.sample_task),
            "place" to stringResource(R.string.sample_place),
            "note" to stringResource(R.string.sample_caption),
            "team" to stringResource(R.string.sample_team),
            "status" to stringResource(R.string.sample_status),
        )
    val scenarioValues =
        mapOf(
            "construction-default" to mapOf("project" to stringResource(R.string.sample_project)),
            "property-handover" to
                mapOf(
                    "project" to stringResource(R.string.sample_property),
                    "status" to stringResource(R.string.sample_completed),
                ),
            "safety-patrol" to
                mapOf(
                    "place" to stringResource(R.string.sample_check_area),
                    "status" to stringResource(R.string.sample_completed),
                ),
            "delivery-receipt" to
                mapOf(
                    "asset" to stringResource(R.string.sample_delivery),
                    "status" to stringResource(R.string.sample_completed),
                ),
            "daily-moment" to mapOf("place" to stringResource(R.string.sample_daily)),
        )
    fun sample(template: WatermarkTemplate) =
        vm.registry.snapshot(
            WatermarkPreset(
                "sample",
                template.id,
                "",
                vm.registry.defaults(template.id) +
                    sampleValues +
                    scenarioValues[template.id].orEmpty(),
            ),
            WatermarkContext(
                timestamp,
                LocationSnapshot(LocationStatus.SUCCESS, address = address),
            ),
            true,
        )
    val filtered = vm.registry.templates.filter { category == null || it.category.name == category }
    val pages = pageTransition(inspecting, null, inspecting != null) { inspecting = null }
    pages.AnimatedContent(transitionSpec = { pageChange(targetState != null) }) { id ->
        if (id != null) {
            val template = vm.registry.template(id)
            val options = ui.presets.filter { it.templateId == id }
            var chosen by
                rememberSaveable(id) {
                    mutableStateOf(
                        options.firstOrNull { it.id == ui.settings.presetId }?.id
                            ?: options.firstOrNull()?.id
                    )
                }
            val preset = options.firstOrNull { it.id == chosen }
            var pick by remember { mutableStateOf(false) }
            JournalPage(stringResource(R.string.journal_template_confirm), { inspecting = null }) {
                WatermarkSample(
                    vm.renderer,
                    preset?.let {
                        vm.registry.snapshot(
                            it,
                            WatermarkContext(
                                timestamp,
                                LocationSnapshot(LocationStatus.SUCCESS, address = address),
                                locationDisplay = ui.settings.locationDisplay,
                            ),
                            true,
                        )
                    } ?: sample(template),
                    Modifier.fillMaxWidth().aspectRatio(.88f).clip(MaterialTheme.shapes.large),
                )
                Text(
                    stringResource(template.nameRes),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(template.descriptionRes),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Entry(
                    Art.lucide_folder_open,
                    stringResource(R.string.content_preset_label),
                    preset?.name ?: stringResource(R.string.journal_template_auto_create),
                    click = if (options.isEmpty()) null else ({ pick = true }),
                )
                Action(
                    stringResource(R.string.journal_settings_app) + stringResource(template.nameRes)
                ) {
                    vm.applyTemplate(id, preset?.id)
                    back()
                }
            }
            if (pick)
                ModalBottomSheet(onDismissRequest = { pick = false }) {
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 440.dp)
                    ) {
                        items(options.size) { i ->
                            Entry(Art.lucide_file_text, options[i].name) {
                                chosen = options[i].id
                                pick = false
                            }
                        }
                    }
                }
        } else
            PageScaffold(stringResource(R.string.templates), back) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    LazyRow(
                        contentPadding = PaddingValues(16.dp, 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val choices =
                            listOf(
                                null to R.string.template_all,
                                TemplateCategory.CONSTRUCTION.name to
                                    R.string.template_category_construction,
                                TemplateCategory.WORK.name to R.string.template_category_work,
                                TemplateCategory.LIFE.name to R.string.template_category_life,
                            )
                        choices.forEach { (key, label) ->
                            item {
                                val c = MaterialTheme.colorScheme
                                Surface(
                                    onClick = { category = key },
                                    shape = CircleShape,
                                    color = if (category == key) c.onSurface else c.surface,
                                    contentColor =
                                        if (category == key) c.surface else c.onSurfaceVariant,
                                ) {
                                    Text(
                                        stringResource(label),
                                        Modifier.padding(12.dp, 9.dp),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                            }
                        }
                    }
                    LazyVerticalGrid(
                        GridCells.Adaptive(148.dp),
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(filtered, key = { it.id }) { template ->
                            val current = template.id == ui.settings.templateId
                            Surface(
                                onClick = { inspecting = template.id },
                                modifier = Modifier.animateItem(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border =
                                    if (current)
                                        BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)
                                    else null,
                            ) {
                                Column {
                                    WatermarkSample(
                                        vm.renderer,
                                        sample(template),
                                        Modifier.fillMaxWidth().aspectRatio(1.27f),
                                    )
                                    Row(
                                        Modifier.padding(13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            stringResource(template.nameRes),
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        if (current)
                                            Glyph(
                                                Art.lucide_circle_check,
                                                stringResource(R.string.preset_selected_state),
                                                18,
                                            )
                                        else Glyph(Art.lucide_chevron_right, size = 16)
                                    }
                                }
                            }
                        }
                    }
                }
            }
    }
}
