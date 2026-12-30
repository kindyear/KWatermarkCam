package cn.kindyear.kwatermarkcam.core.enterprise

/** Persisted separately from transport: offline is not evidence that a known denial vanished. */
internal interface EnterpriseAuthorizationStore {
    fun boolean(key: String): Boolean
    fun commit(values: Map<String, Boolean>)
}

internal class EnterpriseAuthorizationGate(private val store: EnterpriseAuthorizationStore) {
    val blocked: Boolean get() = store.boolean("authorizationBlocked")

    fun reject() {
        val resume = store.boolean("resumeAfterAuthorization") || store.boolean("enabled")
        store.commit(mapOf("authorizationBlocked" to true, "resumeAfterAuthorization" to resume, "enabled" to false))
    }

    /** Only a fully downloaded/validated package can restore an explicitly rejected lease. */
    fun configurationAccepted(canEnable: Boolean) {
        val resume = blocked && store.boolean("resumeAfterAuthorization") && canEnable
        val changes = mutableMapOf("authorizationBlocked" to false, "resumeAfterAuthorization" to false)
        if (resume) changes["enabled"] = true
        store.commit(changes)
    }

    fun disable() = store.commit(mapOf("enabled" to false, "resumeAfterAuthorization" to false))
    fun reset() = store.commit(mapOf("enabled" to false, "authorizationBlocked" to false, "resumeAfterAuthorization" to false))
}
