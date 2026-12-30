package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.feature.camera.CaptureState
import org.junit.Assert.*
import org.junit.Test

class CaptureStateTest {
    private val ready = CaptureState(recovering = false)

    @Test fun onlyOneExposureAtATime() {
        assertTrue(ready.canShoot(false))
        assertFalse(CaptureState().canShoot(false))
        assertFalse(ready.copy(capturing = true).canShoot(false))
        assertFalse(ready.copy(saving = true).canShoot(false))
    }

    @Test fun personalQueueIsBoundedAndDoesNotLockControls() {
        val writing = ready.copy(backgroundSaves = 1)
        assertTrue(writing.busy)
        assertFalse(writing.controlsLocked)
        assertTrue(writing.canShoot(false))
        assertFalse(writing.copy(backgroundSaves = 2).canShoot(false))
    }

    @Test fun enterpriseWaitsForPreviousWrites() {
        assertTrue(ready.canShoot(true))
        assertFalse(ready.copy(backgroundSaves = 1).canShoot(true))
        assertFalse(ready.copy(saving = true).canShoot(true))
    }
}
