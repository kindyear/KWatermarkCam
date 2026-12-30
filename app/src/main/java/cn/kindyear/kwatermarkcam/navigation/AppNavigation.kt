package cn.kindyear.kwatermarkcam.navigation

import androidx.compose.animation.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.navigation.compose.*
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.core.designsystem.pageSlide
import cn.kindyear.kwatermarkcam.core.designsystem.returnEnter
import cn.kindyear.kwatermarkcam.core.designsystem.returnExit
import cn.kindyear.kwatermarkcam.feature.about.AboutScreen
import cn.kindyear.kwatermarkcam.feature.camera.*
import cn.kindyear.kwatermarkcam.feature.gallery.GalleryScreen
import cn.kindyear.kwatermarkcam.feature.preset.*
import cn.kindyear.kwatermarkcam.feature.settings.SettingsScreen
import cn.kindyear.kwatermarkcam.feature.watermark.TemplateScreen
import kotlinx.coroutines.launch

@Composable
fun AppNavigation(vm: CameraViewModel) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(vm, resources) {
        vm.events.collect { event ->
            when (event) {
                is UiEvent.TextMessage ->
                    launch { snackbar.showSnackbar(event.text, withDismissAction = true) }
                UiEvent.EditorSaved ->
                    if (nav.currentDestination?.route == "editor") nav.popBackStack()
                is UiEvent.Message ->
                    launch {
                        val result =
                            snackbar.showSnackbar(
                                resources.getString(event.resource),
                                if (event.retrySave) resources.getString(R.string.retry) else null,
                                withDismissAction = true,
                            )
                        if (result == SnackbarResult.ActionPerformed && event.retrySave)
                            vm.retrySave()
                    }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        val entry by nav.currentBackStackEntryAsState()
        LaunchedEffect(entry) { snackbar.currentSnackbarData?.dismiss() }
        val navigate: (String) -> Unit = { route ->
            if (route == "camera") nav.popBackStack("camera", false)
            else nav.navigate(route) { launchSingleTop = true }
        }
        NavHost(
            navController = nav,
            startDestination = "camera",
            enterTransition = { slideInHorizontally(pageSlide) { it } },
            exitTransition = { slideOutHorizontally(pageSlide) { -it * 3 / 10 } },
            popEnterTransition = { returnEnter },
            popExitTransition = { returnExit },
            predictivePopEnterTransition = { returnEnter },
            predictivePopExitTransition = { returnExit },
        ) {
            composable("camera") { Surface(Modifier.fillMaxSize()) { CameraScreen(vm, navigate) } }
            composable("presets") {
                PresetScreen(vm, { nav.popBackStack() }, { nav.navigate("editor") })
            }
            composable("preset-picker") {
                PresetScreen(
                    vm,
                    { nav.popBackStack() },
                    { nav.navigate("editor") },
                    selecting = true,
                    manage = { nav.navigate("presets") },
                )
            }
            composable("editor") { PresetEditorScreen(vm) { nav.popBackStack() } }
            composable("templates") { TemplateScreen(vm) { nav.popBackStack() } }
            listOf(
                    "enterprise",
                    "enterprise/watermark",
                    "enterprise/projects",
                    "enterprise/checks",
                )
                .forEach { page ->
                    composable(page) {
                        cn.kindyear.kwatermarkcam.feature.settings.EnterpriseScreen(
                            vm,
                            page,
                            navigate,
                        ) {
                            nav.popBackStack()
                        }
                    }
                }
            listOf("about", "licenses", "license-text").forEach { page ->
                composable(page) { AboutScreen(page, navigate) { nav.popBackStack() } }
            }
            composable("settings") {
                cn.kindyear.kwatermarkcam.feature.settings.SettingsStack(
                    vm,
                    { nav.popBackStack() },
                    navigate,
                )
            }
            listOf("appearance", "camera-options", "location", "privacy").forEach { page ->
                composable(page) {
                    SettingsScreen(vm, { nav.popBackStack() }, page, navigate = navigate)
                }
            }
            composable("gallery/latest") {
                GalleryScreen(vm, { nav.popBackStack() }, openLatest = true)
            }
            composable("gallery") {
                GalleryScreen(vm, back = { nav.popBackStack() }, camera = { navigate("camera") })
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}
