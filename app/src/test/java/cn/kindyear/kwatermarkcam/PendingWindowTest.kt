package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.PendingWindow
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class PendingWindowTest {
    @Test fun rangeUsesCaptureTimesAndEarliestLeaseInLocalTime() {
        val window = PendingWindow.from(listOf(
            "2026-01-03T04:00:00Z" to "2026-01-08T05:00:00Z",
            "2026-01-01T18:00:00Z" to "2026-01-09T05:00:00Z",
        ))
        assertEquals("拍摄时间从 2026-01-02 02:00 至 2026-01-03 12:00\n最早补传截止时间 2026-01-08 13:00",
            window.describe(ZoneOffset.ofHours(8)))
    }

    @Test fun missingMetadataDoesNotInventDates() {
        assertEquals(PendingWindow(), PendingWindow.from(emptyList()))
        assertEquals(PendingWindow(), PendingWindow.from(listOf("bad" to null)))
        val one = PendingWindow.from(listOf("2026-01-01T18:00:00Z" to null))
        assertEquals("拍摄于 2026-01-01 18:00", one.describe(ZoneOffset.UTC))
    }
}
