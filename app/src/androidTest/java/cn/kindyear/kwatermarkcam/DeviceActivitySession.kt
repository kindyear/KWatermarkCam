package cn.kindyear.kwatermarkcam

import android.app.Activity
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage

/**
 * Use Android's direct instrumentation launch instead of ActivityScenario's cross-package
 * BootstrapActivity. MIUI asks for a persistent inter-app start grant for that trampoline.
 * This helper neither accepts that prompt nor changes security settings.
 */
class DeviceActivitySession<A : Activity> private constructor(private val activity: A) : AutoCloseable {
    fun onActivity(action: (A) -> Unit): DeviceActivitySession<A> {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { action(activity) }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        return this
    }
    override fun close() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { activity.finish() }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }
    companion object {
        fun <A : Activity> launch(type: Class<A>): DeviceActivitySession<A> {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            return launch(Intent(context, type))
        }
        fun <A : Activity> launch(intent: Intent): DeviceActivitySession<A> {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            check(context.packageName.endsWith(".verification")) { "Only isolated verification app" }
            check(intent.component?.packageName == context.packageName) { "Only launch own test app activities" }
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            // A foreground launch from @Before can already own the camera. Reuse it rather
            // than waiting for a second launch while CameraX/Compose continuously repaint.
            var existing: Activity? = null
            instrumentation.runOnMainSync {
                existing = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .firstOrNull { it.javaClass.name == intent.component?.className && !it.isFinishing }
            }
            if (existing == null && intent.component?.className == MainActivity::class.java.name) {
                // Standard debugger shell launch permits foregrounding the app on MIUI;
                // do not ask a background instrumentation Activity to start another app.
                instrumentation.uiAutomation.executeShellCommand("am start -W -n ${intent.component!!.flattenToShortString()}").use {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().use { reader -> reader.readText() }
                }
                val deadline = android.os.SystemClock.elapsedRealtime() + 10000
                while (existing == null && android.os.SystemClock.elapsedRealtime() < deadline) {
                    instrumentation.runOnMainSync {
                        existing = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                            .firstOrNull { it.javaClass.name == intent.component?.className && !it.isFinishing }
                    }
                    if (existing == null) Thread.sleep(100)
                }
                check(existing != null) { "Own Activity did not resume; no system confirmation is automated" }
            }
            val activity = existing ?: instrumentation.startActivitySync(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            instrumentation.waitForIdleSync()
            @Suppress("UNCHECKED_CAST") // The explicitly supplied target Activity class owns the returned instance.
            return DeviceActivitySession(activity as A)
        }
    }
}
