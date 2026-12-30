package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.datastore.locationDisplayFor
import cn.kindyear.kwatermarkcam.core.enterprise.LocalPhotoPolicy
import cn.kindyear.kwatermarkcam.domain.model.AppSettings
import cn.kindyear.kwatermarkcam.domain.model.LocationDisplay
import org.junit.Assert.*
import org.junit.Test

class LocalPhotoPolicyTest {
    @Test fun enterpriseDeletesRequireEveryGrantInEitherMode() {
        for (bits in 0..63) {
            fun flag(bit: Int) = (bits and bit) != 0
            val policy = LocalPhotoPolicy(flag(32), flag(16), flag(8))
            assertEquals(bits and 31 == 31, policy.enterpriseAllowed(flag(4), flag(2), flag(1)))
        }
    }

    @Test fun personalCopyHonorsActiveEnterprisePolicy() {
        assertTrue(LocalPhotoPolicy(false, false, false).personalAllowed())
        assertFalse(LocalPhotoPolicy(true, true, false).personalAllowed())
        assertFalse(LocalPhotoPolicy(true, false, true).personalAllowed())
        assertTrue(LocalPhotoPolicy(true, true, true).personalAllowed())
    }

    @Test fun newLocationDefaultPreservesExistingChoices() {
        assertEquals(LocationDisplay.COORDINATES, AppSettings().locationDisplay)
        assertEquals(LocationDisplay.COORDINATES, locationDisplayFor(null))
        for (choice in LocationDisplay.entries) assertEquals(choice, locationDisplayFor(choice.name))
        assertEquals(LocationDisplay.NEARBY_NAME, locationDisplayFor("future-mode"))
    }
}
