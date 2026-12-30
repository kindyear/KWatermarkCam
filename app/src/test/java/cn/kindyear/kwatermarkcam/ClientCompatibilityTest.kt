package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.versionNotice
import org.junit.Assert.*
import org.junit.Test

class ClientCompatibilityTest {
    private fun notice(code: Int) = versionNotice(code, 6, 7, "https://example.org/new", "https://example.org/compatible")
    @Test fun bothBoundsAllowed() {
        assertNull(notice(6))
        assertNull(notice(7))
    }
    @Test fun linksMatchDirection() {
        assertEquals("https://example.org/new", notice(5)?.url)
        assertEquals("https://example.org/compatible", notice(8)?.url)
    }
    @Test fun invalidLinksCannotLaunch() {
        assertNull(versionNotice(6, 7, 7, "file:///x", "")!!.url)
        assertNull(versionNotice(6, 7, 7, "https://user@example.org", "")!!.url)
    }
}
