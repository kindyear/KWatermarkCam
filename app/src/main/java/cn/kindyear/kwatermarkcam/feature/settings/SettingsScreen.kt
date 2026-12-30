package cn.kindyear.kwatermarkcam.feature.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.*
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.domain.model.*
import cn.kindyear.kwatermarkcam.feature.camera.*

@Composable
fun SettingsScreen(
    vm: CameraViewModel,
    back: () -> Unit,
    page: String = "settings",
    navigate: (String) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val org by vm.enterpriseState.collectAsStateWithLifecycle()
    val s = ui.settings
    val context = LocalContext.current
    val enterprise = org.enabled
    val names = androidx.compose.ui.res.stringArrayResource(R.array.theme_colors).toList()
    val modes = listOf("system", "light", "dark")
    val modeNames =
        listOf(
            stringResource(R.string.theme_system),
            stringResource(R.string.theme_light),
            stringResource(R.string.theme_dark),
        )
    val system = Build.VERSION.SDK_INT >= 31
    when (page) {
        "settings" ->
            JournalPage(
                if (enterprise) stringResource(R.string.journal_settings_org_settings)
                else stringResource(R.string.settings),
                back,
            ) {
                SectionLabel(stringResource(R.string.mode_choice))
                Segments(
                    listOf(
                        stringResource(R.string.journal_settings_personal),
                        stringResource(R.string.journal_enterprise_mode),
                    ),
                    if (enterprise) 1 else 0,
                ) { choice ->
                    if (!org.busy && (choice == 1) != enterprise) {
                        if (
                            choice == 1 &&
                                (!org.activated ||
                                    org.denied ||
                                    !vm.enterprise.hasLocationPermission())
                        )
                            navigate("enterprise")
                        else vm.enterpriseAction { vm.enterprise.setEnabled(choice == 1) }
                    }
                }
                if (enterprise)
                    Entry(
                        Art.lucide_building_2,
                        org.company.ifBlank { stringResource(R.string.enterprise_service) },
                        listOf(org.department, org.displayName)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                            .ifBlank { stringResource(R.string.journal_enterprise_mode_hint) },
                    ) {
                        navigate("enterprise")
                    }
                SectionLabel(stringResource(R.string.journal_settings_capture_records))
                EntryGroup {
                    Entry(
                        Art.lucide_camera,
                        stringResource(R.string.journal_settings_preferences),
                        stringResource(R.string.journal_settings_preferences_hint),
                    ) {
                        navigate("camera-options")
                    }
                    if (enterprise) {
                        Entry(
                            Art.lucide_layers,
                            stringResource(R.string.journal_enterprise_watermark),
                            vm.enterprise.selectedTemplate()?.optString("name").orEmpty(),
                        ) {
                            navigate("enterprise/watermark")
                        }
                        Entry(
                            Art.lucide_cloud_upload,
                            stringResource(R.string.journal_enterprise_sync),
                            syncCounts(org),
                        ) {
                            navigate("enterprise")
                        }
                    } else
                        Entry(
                            Art.lucide_layers,
                            stringResource(R.string.journal_camera_location),
                            stringResource(R.string.journal_settings_location_hint),
                        ) {
                            navigate("location")
                        }
                    Entry(
                        Art.lucide_image,
                        stringResource(R.string.journal_camera_gallery),
                        stringResource(R.string.storage_path),
                    ) {
                        navigate("gallery")
                    }
                }
                SectionLabel(stringResource(R.string.journal_settings_app))
                EntryGroup {
                    Entry(
                        Art.lucide_palette,
                        stringResource(R.string.journal_settings_appearance),
                        modeNames[modes.indexOf(s.theme).coerceAtLeast(0)] +
                            " · " +
                            if (system && s.dynamicColor)
                                stringResource(R.string.journal_settings_dynamic)
                            else names.getOrElse(s.accent) { names.first() },
                        end = {
                            Box(Modifier.size(20.dp).background(LocalAccent.current, CircleShape))
                            Glyph(Art.lucide_chevron_right, size = 17)
                        },
                    ) {
                        navigate("appearance")
                    }
                    Entry(
                        Art.lucide_shield_check,
                        stringResource(R.string.journal_settings_privacy),
                        stringResource(R.string.journal_settings_privacy_hint),
                    ) {
                        navigate("privacy")
                    }
                    Entry(
                        Art.lucide_info,
                        stringResource(R.string.journal_settings_about),
                        stringResource(
                            R.string.version,
                            cn.kindyear.kwatermarkcam.BuildConfig.VERSION_NAME,
                        ),
                    ) {
                        navigate("about")
                    }
                }
            }
        "camera-options" ->
            JournalPage(stringResource(R.string.journal_settings_preferences), back) {
                SectionLabel(stringResource(R.string.journal_settings_lens))
                Segments(
                    listOf(
                        stringResource(R.string.camera_back),
                        stringResource(R.string.camera_front),
                    ),
                    if (s.frontCamera) 1 else 0,
                ) {
                    vm.bool("front", it == 1)
                }
                SectionLabel(stringResource(R.string.journal_settings_ratio))
                Segments(listOf("4:3", "16:9"), if (s.wideAspect) 1 else 0) {
                    vm.bool("wide", it == 1)
                }
                SectionLabel(stringResource(R.string.journal_settings_flash))
                val flash = listOf("off", "on", "auto")
                Segments(
                    listOf(
                        stringResource(R.string.journal_settings_off),
                        stringResource(R.string.journal_settings_on),
                        stringResource(R.string.journal_settings_auto),
                    ),
                    flash.indexOf(s.flash),
                ) {
                    vm.text("flash", flash[it])
                }
                Spacer(Modifier.height(12.dp))
                ToggleEntry(
                    Art.lucide_grid_3x3,
                    stringResource(R.string.journal_settings_grid),
                    stringResource(R.string.grid_hint),
                    s.grid,
                ) {
                    vm.bool("grid", it)
                }
                Entry(
                    Art.lucide_switch_camera,
                    stringResource(R.string.journal_settings_lens_more),
                    stringResource(R.string.journal_settings_lens_hint),
                )
            }
        "privacy" ->
            JournalPage(stringResource(R.string.journal_settings_privacy), back) {
                var permissions by remember { mutableStateOf(emptyList<Boolean>()) }
                LifecycleResumeEffect(Unit) {
                    permissions =
                        listOf(
                                Manifest.permission.CAMERA,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION,
                            )
                            .map {
                                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                            }
                    onPauseOrDispose {}
                }
                val open = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + context.packageName),
                        )
                    )
                }
                Entry(
                    Art.lucide_camera,
                    stringResource(R.string.journal_settings_camera),
                    stringResource(R.string.journal_settings_camera_reason),
                    end = {
                        Text(
                            if (permissions.firstOrNull() == true)
                                stringResource(R.string.journal_enterprise_granted)
                            else stringResource(R.string.journal_settings_denied)
                        )
                    },
                    click = open,
                )
                Entry(
                    Art.lucide_locate_fixed,
                    stringResource(R.string.journal_settings_position),
                    stringResource(R.string.journal_settings_foreground),
                    end = {
                        Text(
                            when {
                                permissions.getOrNull(2) == true ->
                                    stringResource(R.string.journal_settings_precise)
                                permissions.getOrNull(1) == true ->
                                    stringResource(R.string.journal_settings_coarse)
                                else -> stringResource(R.string.journal_settings_denied)
                            }
                        )
                    },
                    click = open,
                )
                Entry(
                    Art.lucide_smartphone,
                    stringResource(R.string.journal_settings_personal),
                    stringResource(R.string.journal_settings_personal_info),
                )
                Entry(
                    Art.lucide_building_2,
                    stringResource(R.string.journal_enterprise_mode),
                    stringResource(R.string.journal_settings_company_info),
                )
                Action(stringResource(R.string.open_settings), click = open)
            }
        "location" ->
            JournalPage(stringResource(R.string.journal_camera_location), back) {
                val launcher =
                    rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestMultiplePermissions()
                    ) { result ->
                        vm.bool("location", result.values.any { it })
                        vm.refreshLocation()
                    }
                fun request() {
                    launcher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION,
                        )
                    )
                }
                val position by vm.currentLocation.collectAsStateWithLifecycle()
                LifecycleResumeEffect(vm) {
                    vm.foreground(true)
                    onPauseOrDispose { vm.foreground(false) }
                }
                ToggleEntry(
                    Art.lucide_eye,
                    stringResource(R.string.journal_settings_show),
                    stringResource(R.string.journal_settings_personal_only),
                    s.watermark,
                    !enterprise,
                ) {
                    vm.bool("watermark", it)
                }
                if (!enterprise) {
                    Entry(
                        Art.lucide_layers,
                        stringResource(R.string.watermark_template_label),
                        stringResource(vm.registry.template(s.templateId).nameRes),
                    ) {
                        navigate("templates")
                    }
                    Entry(
                        Art.lucide_folder_open,
                        stringResource(R.string.content_preset_label),
                        ui.selectedPreset?.name.orEmpty(),
                    ) {
                        navigate("preset-picker")
                    }
                }
                SectionLabel(stringResource(R.string.journal_settings_position))
                ToggleEntry(
                    Art.lucide_locate_fixed,
                    stringResource(R.string.journal_presets_auto),
                    if (enterprise) stringResource(R.string.journal_settings_requires_location)
                    else stringResource(R.string.journal_settings_override),
                    s.location || enterprise,
                    !enterprise,
                ) {
                    if (it) request() else vm.bool("location", false)
                }
                Segments(
                    listOf(
                        stringResource(R.string.location_nearby_name),
                        stringResource(R.string.location_coordinates),
                    ),
                    if (s.locationDisplay == LocationDisplay.COORDINATES) 1 else 0,
                ) {
                    vm.text(
                        "location_display",
                        (if (it == 1) LocationDisplay.COORDINATES else LocationDisplay.NEARBY_NAME)
                            .name,
                    )
                }
                LocationLine(
                    position,
                    s.location || enterprise,
                    s.locationDisplay,
                    ::request,
                    vm::refreshLocation,
                )
                Entry(
                    Art.lucide_info,
                    stringResource(R.string.journal_settings_location_info),
                    stringResource(R.string.location_display_hint),
                ) {
                    navigate("privacy")
                }
            }
        "appearance" -> {
            val mode = s.theme
            val dynamic = system && s.dynamicColor
            val index = s.accent.coerceIn(names.indices)
            ThemePreviewTransition(mode, dynamic, index) {
                JournalPage(stringResource(R.string.journal_settings_appearance), back) {
                    SectionLabel(stringResource(R.string.journal_settings_mode))
                    Segments(modeNames, modes.indexOf(mode)) { vm.appearance(theme = modes[it]) }
                    ToggleEntry(
                        Art.lucide_palette,
                        stringResource(R.string.journal_settings_dynamic),
                        stringResource(R.string.journal_settings_dynamic_hint),
                        dynamic,
                        system,
                    ) {
                        vm.appearance(dynamic = it)
                    }
                    SectionLabel(stringResource(R.string.journal_settings_accent))
                    names.indices.chunked(3).forEach { group ->
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            group.forEach { i ->
                                val checked = !dynamic && i == index
                                Surface(
                                    onClick = { vm.appearance(dynamic = false, accent = i) },
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    border =
                                        if (checked)
                                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                        else null,
                                ) {
                                    Column(
                                        Modifier.padding(vertical = 11.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            Modifier.size(38.dp)
                                                .background(Accents[i], CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            androidx.compose.animation.AnimatedVisibility(
                                                visible = checked,
                                                enter =
                                                    fadeIn() +
                                                        scaleIn(
                                                            spring(.68f, 520f),
                                                            initialScale = .45f,
                                                        ),
                                                exit = fadeOut() + scaleOut(targetScale = .6f),
                                            ) {
                                                Glyph(Art.lucide_check, tint = Ink)
                                            }
                                        }
                                        Text(names[i], style = MaterialTheme.typography.titleSmall)
                                    }
                                }
                            }
                        }
                    }
                    SectionLabel(stringResource(R.string.journal_settings_sample))
                    Row(
                        Modifier.fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                                MaterialTheme.shapes.large,
                            )
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            stringResource(R.string.enterprise_service),
                            Modifier.background(
                                    MaterialTheme.colorScheme.surfaceContainer,
                                    CircleShape,
                                )
                                .padding(12.dp, 8.dp),
                            color = LocalAccent.current,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Box(
                            Modifier.size(60.dp)
                                .border(2.dp, LocalAccent.current, CircleShape)
                                .padding(5.dp)
                                .background(LocalAccent.current, CircleShape)
                        )
                        Glyph(Art.lucide_layers, tint = LocalAccent.current)
                        Text(
                            stringResource(R.string.journal_camera_mark),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        stringResource(R.string.journal_settings_theme_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun syncCounts(state: cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseState) =
    stringResource(
        R.string.journal_settings_sync_counts,
        state.captured,
        state.uploaded,
        state.pending - state.blocked,
        state.blocked,
    )
