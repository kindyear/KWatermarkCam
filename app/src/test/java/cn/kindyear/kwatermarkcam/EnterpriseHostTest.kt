package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.isLocalEnterpriseHost
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnterpriseHostTest {
    @Test fun localDebugHosts() {
        listOf("10.10.1.10", "192.168.0.1", "localhost", "127.0.0.1").forEach {
            assertTrue(isLocalEnterpriseHost(it))
        }
        listOf(null, "10.example.org", "10.0.0.1.example.org", "192.168.1.256", "10.01.0.1", "8.8.8.8").forEach {
            assertFalse(isLocalEnterpriseHost(it))
        }
    }
}
