package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.designsystem.LensMotion
import cn.kindyear.kwatermarkcam.core.designsystem.pushFraction
import org.junit.Assert.*
import org.junit.Test

class LensMotionTest {
    @Test
    fun pageArrivesWithoutOvershoot() {
        val values = (0..100).map { pushFraction(it / 100f) }
        assertEquals(0f, values.first())
        assertEquals(1f, values.last())
        assertTrue(values.zipWithNext().all { (a, b) -> a <= b })
        assertTrue(values[20] in 0.62f..0.72f)
    }

    @Test
    fun shortAndLongSlidesStopScheduling() {
        for (hz in listOf(60, 90, 120)) for (width in listOf(36f, 106f, 180f)) {
            val m = LensMotion(0f)
            val settled = (1..hz * 2).any { !m.advance(2f, false, width, 1f / hz) }
            assertTrue(settled)
            assertEquals(2f, m.x)
            assertEquals(0f, m.stretch)
            assertEquals(0f, m.lift)
        }
    }

    @Test
    fun reverseBeforeSettlingKeepsVelocity() {
        val m = LensMotion(0f)
        repeat(3) { m.advance(2f, true, 108f, 1f / 60) }
        val x = m.x
        m.advance(0f, false, 108f, .001f)
        assertTrue(m.x > x)
        assertTrue(m.x - x < .04f)
        repeat(180) { m.advance(0f, false, 108f, 1f / 90) }
        assertEquals(0f, m.x)
    }

    @Test
    fun stationaryFingerSleepsAndReleaseLands() {
        val m = LensMotion(0f)
        assertTrue((1..240).any { !m.advance(.7f, true, 104f, .016f) })
        assertEquals(1f, m.lift)
        assertEquals(.7f, m.x)
        assertTrue((1..240).any { !m.advance(1f, false, 104f, .016f) })
        assertEquals(0f, m.lift)
    }

    @Test
    fun longFrameAndDisabledMotionRemainBounded() {
        val m = LensMotion(0f)
        m.advance(2f, false, 150f, 1.2f)
        assertTrue(m.x in 0f..1f)
        m.reset(1f)
        assertEquals(1f, m.x)
        assertFalse(m.advance(1f, false, 150f, .016f))
    }
}
