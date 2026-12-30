package cn.kindyear.kwatermarkcam

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.kindyear.kwatermarkcam.core.enterprise.*
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith

/** Run separately after revoking both runtime location permissions on the debug app. */
@RunWith(AndroidJUnit4::class)
class EnterpriseLocationPermissionTest {
    @Test fun cannotActivateOrEnableWithoutLocationPermission() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("noLocationPermission") == "true")
        val context: Context = ApplicationProvider.getApplicationContext()
        val repository = EntryPointAccessors.fromApplication(context, EnterpriseAccess::class.java).enterprise()
        assertFalse(repository.hasLocationPermission())
        val activate = runCatching { repository.activate("http://127.0.0.1:8788", "android-test", "Android-test-only-2026!") }.exceptionOrNull()
        assertTrue(activate?.message.orEmpty().contains("定位权限"))
        val enable = runCatching { repository.setEnabled(true) }.exceptionOrNull()
        assertTrue(enable?.message.orEmpty().contains("定位权限"))
        assertFalse(repository.state.value.enabled)
    }
}
