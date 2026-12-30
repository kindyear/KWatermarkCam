package cn.kindyear.kwatermarkcam.core.enterprise

internal data class QueueObservation(
    val status: String,
    val hasError: Boolean,
    val capturedAt: String,
    val deadline: String?,
)

internal data class SyncHealth(
    val pending: Int,
    val blocked: Int,
    val reviewing: Int,
    val failed: Int,
    val window: PendingWindow,
) {
    companion object {
        fun summarize(entries: List<QueueObservation>): SyncHealth {
            val waiting = entries.filter { it.status != "synced" }
            return SyncHealth(
                pending = waiting.size,
                blocked = waiting.count { it.status == "blocked" },
                reviewing = waiting.count { it.status == "review" },
                failed = waiting.count { it.status == "pending" && it.hasError },
                window = PendingWindow.from(waiting.map { it.capturedAt to it.deadline }),
            )
        }
    }
}
