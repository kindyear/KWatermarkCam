package cn.kindyear.kwatermarkcam

import cn.kindyear.kwatermarkcam.core.enterprise.*
import org.junit.Assert.*
import org.junit.Test

class EnterpriseAuthorizationGateTest {
    private class Persisted : EnterpriseAuthorizationStore {
        val values = mutableMapOf("enabled" to true)
        override fun boolean(key: String) = values[key] ?: false
        override fun commit(values: Map<String, Boolean>) { this.values.putAll(values) }
    }

    @Test fun knownDenialSurvivesRepositoryRecreationUntilValidatedConfigurationArrives() {
        val disk = Persisted()
        EnterpriseAuthorizationGate(disk).reject()
        val afterRestart = EnterpriseAuthorizationGate(disk)
        assertTrue(afterRestart.blocked)
        assertFalse(disk.boolean("enabled"))
        // A transport outage has no acceptance event and cannot clear the persisted decision.
        assertTrue(EnterpriseAuthorizationGate(disk).blocked)
        afterRestart.configurationAccepted(canEnable = true)
        assertFalse(afterRestart.blocked)
        assertTrue(disk.boolean("enabled"))
    }

    @Test fun repeatedDenialDoesNotLoseThePreviouslyEnabledMode() {
        val disk = Persisted(); val gate = EnterpriseAuthorizationGate(disk)
        gate.reject(); gate.reject()
        gate.configurationAccepted(canEnable = true)
        assertTrue(disk.boolean("enabled"))
    }

    @Test fun explicitExitAndMissingLocationDoNotReenableModeDuringRefresh() {
        val disk = Persisted(); val gate = EnterpriseAuthorizationGate(disk)
        gate.reject(); gate.disable(); gate.configurationAccepted(canEnable = true)
        assertFalse(disk.boolean("enabled"))
        disk.commit(mapOf("enabled" to true))
        gate.reject(); gate.configurationAccepted(canEnable = false)
        assertFalse(disk.boolean("enabled"))
        assertFalse(gate.blocked)
    }

    @Test fun bindingResetDoesNotCarryPreviousIdentityResumePreference() {
        val disk = Persisted(); val gate = EnterpriseAuthorizationGate(disk)
        gate.reject(); gate.reset(); gate.configurationAccepted(canEnable = true)
        assertFalse(gate.blocked)
        assertFalse(disk.boolean("enabled"))
    }
}
