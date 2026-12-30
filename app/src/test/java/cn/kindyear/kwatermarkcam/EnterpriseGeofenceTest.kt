package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.*
import org.junit.Test
import org.junit.Assert.*

class EnterpriseGeofenceTest {
    @Test fun coordinateReferenceMatchesServer() {
        val (lng,lat) = EnterpriseGeofence.toGcj02(116.397128,39.916527)
        assertEquals(116.40337249402477,lng,1e-10)
        assertEquals(39.91793074924595,lat,1e-10)
    }
    @Test fun circlesUseMetersAndPolygonsIncludeEdges() {
        val circle = EnterpriseFence("circle", 0.0 to 0.0, 100.0)
        assertTrue(EnterpriseGeofence.contains(circle,0.0,0.0))
        assertFalse(EnterpriseGeofence.contains(circle,.01,0.0))
        val polygon = EnterpriseFence("polygon", points=listOf(-1.0 to -1.0,1.0 to -1.0,1.0 to 1.0,-1.0 to 1.0))
        assertTrue(EnterpriseGeofence.contains(polygon,0.0,0.0))
        assertTrue(EnterpriseGeofence.contains(polygon,1.0,0.0))
        assertTrue(EnterpriseGeofence.contains(polygon,1.0,1.0))
        assertFalse(EnterpriseGeofence.contains(polygon,2.0,0.0))
    }
}
