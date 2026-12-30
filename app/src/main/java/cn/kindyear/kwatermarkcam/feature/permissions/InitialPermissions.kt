package cn.kindyear.kwatermarkcam.feature.permissions

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.domain.model.*
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import cn.kindyear.kwatermarkcam.feature.watermark.WatermarkSample

import cn.kindyear.kwatermarkcam.core.permissions.LocalPermissionRefresh

/** A single introductory decision precedes the platform's grouped permission request. */
@Composable
fun InitialPermissions(vm: CameraViewModel, content: @Composable () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var revision by rememberSaveable { mutableIntStateOf(0) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val permissions = remember {
        arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            result ->
            revision++
            vm.bool("initial_permissions", true)
            if (
                result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                    result[Manifest.permission.ACCESS_FINE_LOCATION] == true
            )
                vm.bool("location", true)
            vm.refreshLocation()
        }

    val allGranted =
        permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    LaunchedEffect(ui.loading, ui.settings.initialPermissionsHandled, allGranted) {
        if (!ui.loading && !ui.settings.initialPermissionsHandled && allGranted)
            vm.bool("initial_permissions", true)
    }
    if (
        !ui.loading &&
            !ui.dataError &&
            !ui.settings.initialPermissionsHandled &&
            !submitted &&
            !allGranted
    ) {
        cn.kindyear.kwatermarkcam.core.designsystem.SystemBarContrast()
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val template = vm.registry.templates.first()
                val sample =
                    WatermarkPreset("sample", template.id, "", vm.registry.defaults(template.id))
                WatermarkSample(
                    vm.renderer,
                    vm.registry.snapshot(
                        sample,
                        WatermarkContext(
                            remember { System.currentTimeMillis() },
                            LocationSnapshot(address = stringResource(R.string.sample_address)),
                        ),
                        true,
                    ),
                    Modifier.fillMaxWidth()
                        .heightIn(max = 315.dp)
                        .aspectRatio(1.14f)
                        .clip(MaterialTheme.shapes.extraLarge),
                )
                Text(
                    stringResource(R.string.journal_initialpermissions_tagline),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Entry(
                    R.drawable.lucide_camera,
                    stringResource(R.string.journal_initialpermissions_camera),
                    stringResource(R.string.journal_initialpermissions_camera_hint),
                    end = { Text(stringResource(R.string.journal_initialpermissions_required)) },
                )
                Entry(
                    R.drawable.lucide_locate_fixed,
                    stringResource(R.string.journal_initialpermissions_location),
                    stringResource(R.string.journal_initialpermissions_location_hint),
                    end = { Text(stringResource(R.string.journal_initialpermissions_optional)) },
                )
                Text(
                    stringResource(R.string.journal_initialpermissions_note),
                    style = MaterialTheme.typography.bodySmall,
                )
                Action(stringResource(R.string.initial_permissions_allow)) {
                    submitted = true
                    vm.bool("initial_permissions", true)
                    launcher.launch(permissions)
                }
                TextButton(
                    onClick = {
                        submitted = true
                        vm.bool("initial_permissions", true)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.initial_permissions_later))
                }
            }
        }
    } else if (!ui.loading || ui.settings.initialPermissionsHandled)
        CompositionLocalProvider(LocalPermissionRefresh provides revision) { content() }
}
