package cn.kindyear.kwatermarkcam

import android.animation.ValueAnimator
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.kindyear.kwatermarkcam.core.designsystem.WatermarkTheme
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import cn.kindyear.kwatermarkcam.navigation.AppNavigation
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val startedAt = SystemClock.uptimeMillis()
        var startupDataLoading = true
        super.onCreate(savedInstanceState)
        val warmCamera = checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        var startupCamera: cn.kindyear.kwatermarkcam.core.camera.CameraController? = null
        // Overlap camera opening with the launch screen, without delaying permission prompts.
        splashScreen.setKeepOnScreenCondition {
            val elapsed = SystemClock.uptimeMillis() - startedAt
            val camera = startupCamera?.state?.value
            (startupDataLoading && elapsed < STARTUP_HANDOFF_LIMIT_MS) ||
                (warmCamera && elapsed < 900L && camera?.ready != true && camera?.error != true)
        }
        splashScreen.setOnExitAnimationListener { screen ->
            if (!ValueAnimator.areAnimatorsEnabled()) screen.remove()
            else screen.view.animate().alpha(0f).setDuration(180L).withEndAction { screen.remove() }.start()
        }
        if (warmCamera) {
            // Prime CameraX in parallel with settings and first layout.
            androidx.camera.lifecycle.ProcessCameraProvider.getInstance(applicationContext)
        }
        enableEdgeToEdge()
        setContent {
            val model: CameraViewModel = viewModel()
            val state = model.ui.collectAsStateWithLifecycle().value
            SideEffect { startupDataLoading = state.loading; startupCamera = model.camera }
            val settings = state.settings
            WatermarkTheme(settings.theme, settings.dynamicColor, settings.accent) {
                cn.kindyear.kwatermarkcam.feature.permissions.InitialPermissions(model) { AppNavigation(model) }
            }
        }
    }

    private companion object {
        const val STARTUP_HANDOFF_LIMIT_MS = 2_000L
    }
}
