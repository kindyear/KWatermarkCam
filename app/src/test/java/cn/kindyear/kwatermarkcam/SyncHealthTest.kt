package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.QueueObservation
import cn.kindyear.kwatermarkcam.core.enterprise.SyncHealth
import org.junit.Assert.*
import org.junit.Test

class SyncHealthTest {
    @Test fun reviewAndBlockedAreNotCountedTwice() {
        val inputs = listOf("synced", "pending", "pending", "review", "blocked").mapIndexed { i, status ->
            QueueObservation(status, i != 1, "2026-01-0${i+1}T00:00:00Z", "2026-03-0${i+1}T00:00:00Z")
        }
        val result = SyncHealth.summarize(inputs)
        assertEquals(4, result.pending)
        assertEquals(1, result.failed)
        assertEquals(1, result.blocked)
        assertEquals(1, result.reviewing)
        assertEquals("2026-01-02T00:00:00Z", result.window.first.toString())
        assertEquals("2026-03-02T00:00:00Z", result.window.deadline.toString())
    }

    @Test fun noPendingHasNoDeadline() {
        val result = SyncHealth.summarize(emptyList())
        assertEquals(0, result.pending)
        assertNull(result.window.deadline)
    }
}
