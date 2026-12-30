package cn.kindyear.kwatermarkcam.core.enterprise

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class PendingWindow(
    val first: Instant? = null,
    val last: Instant? = null,
    val deadline: Instant? = null,
) {
    companion object {
        fun from(records: List<Pair<String, String?>>): PendingWindow {
            fun parse(value: String?) = value?.let { runCatching { Instant.parse(it) }.getOrNull() }
            val times = records.mapNotNull { parse(it.first) }
            val deadlines = records.mapNotNull { parse(it.second) }
            return PendingWindow(
                times.minOrNull().takeIf { times.size == records.size },
                times.maxOrNull().takeIf { times.size == records.size },
                deadlines.minOrNull().takeIf { deadlines.size == records.size },
            )
        }
    }

    fun describe(zone: ZoneId = ZoneId.systemDefault()): String {
        val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
        val range = when {
            first == null || last == null -> "部分照片缺少拍摄时间"
            first == last -> "拍摄于 ${format.format(first)}"
            else -> "拍摄时间从 ${format.format(first)} 至 ${format.format(last)}"
        }
        return range + (deadline?.let { "\n最早补传截止时间 ${format.format(it)}" } ?: "")
    }
}
