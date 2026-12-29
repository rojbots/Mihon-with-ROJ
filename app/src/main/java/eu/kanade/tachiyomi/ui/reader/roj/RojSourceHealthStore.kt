// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

enum class RojSourceHealthStatus(private val labelKey: String) {
    UNKNOWN("غير مفحوص"),
    HEALTHY("سريع ومستقر"),
    SLOW("بطيء"),
    CLOUDFLARE("يحتاج تحقق Cloudflare"),
    ERROR("معطّل مؤقتاً"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

}

data class RojSourceHealthRecord(
    val sourceId: Long,
    val status: RojSourceHealthStatus = RojSourceHealthStatus.UNKNOWN,
    val lastLatencyMs: Long = 0L,
    val consecutiveFailures: Int = 0,
    val lastErrorSummary: String = "",
    val lastCheckedAt: Long = 0L,
)

/**
 * ROJ Studio v15.0.0 — Passive Source Health Telemetry & Smart Merged-Manga Auto-Failover.
 *
 * - Zero background network overhead: observes real fetch/refresh outcomes passively.
 * - Classifies sources as HEALTHY (<2.5s), SLOW (>=2.5s), CLOUDFLARE (403/503/CF challenge),
 *   or ERROR so Sources list, Action Sheet, and Merged Manga failover stay instantaneously informed.
 */
object RojSourceHealthStore {

    private const val SLOW_THRESHOLD_MS = 2_500L

    private val records = ConcurrentHashMap<Long, RojSourceHealthRecord>()
    private val _healthMap = MutableStateFlow<Map<Long, RojSourceHealthRecord>>(emptyMap())
    val healthMap: StateFlow<Map<Long, RojSourceHealthRecord>> = _healthMap.asStateFlow()

    fun get(sourceId: Long): RojSourceHealthRecord? = records[sourceId]

    fun recordSuccess(sourceId: Long, latencyMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val status = if (latencyMs >= SLOW_THRESHOLD_MS) {
            RojSourceHealthStatus.SLOW
        } else {
            RojSourceHealthStatus.HEALTHY
        }
        records[sourceId] = RojSourceHealthRecord(
            sourceId = sourceId,
            status = status,
            lastLatencyMs = latencyMs.coerceAtLeast(1L),
            consecutiveFailures = 0,
            lastErrorSummary = "",
            lastCheckedAt = nowMs,
        )
        _healthMap.value = HashMap(records)
    }

    fun recordFailure(sourceId: Long, error: Throwable?, nowMs: Long = System.currentTimeMillis()) {
        val prev = records[sourceId]
        val isCf = isCloudflareError(error)
        val status = if (isCf) RojSourceHealthStatus.CLOUDFLARE else RojSourceHealthStatus.ERROR
        val summary = error?.message?.take(120).orEmpty()
        records[sourceId] = RojSourceHealthRecord(
            sourceId = sourceId,
            status = status,
            lastLatencyMs = prev?.lastLatencyMs ?: 0L,
            consecutiveFailures = (prev?.consecutiveFailures ?: 0) + 1,
            lastErrorSummary = summary,
            lastCheckedAt = nowMs,
        )
        _healthMap.value = HashMap(records)
    }

    fun isCloudflareError(error: Throwable?): Boolean {
        if (error == null) return false
        val chain = generateSequence(error) { it.cause }
            .map { "${it.javaClass.simpleName} ${it.message.orEmpty()}".lowercase() }
            .joinToString(" ")
        return chain.contains("cloudflare") ||
            chain.contains("cf-ray") ||
            chain.contains("http 403") ||
            chain.contains("http 503") ||
            chain.contains("bypass")
    }

    /**
     * Ranks candidate sources for Merged Manga Auto-Failover:
     * HEALTHY (fastest first) > UNKNOWN > SLOW > CLOUDFLARE > ERROR (fewest failures first).
     */
    fun pickBestHealthyFallback(
        candidateSourceIds: List<Long>,
        excludeSourceId: Long,
    ): Long? {
        return rankSourcesByHealth(candidateSourceIds.filter { it != excludeSourceId }).firstOrNull()
    }

    fun rankSourcesByHealth(sourceIds: List<Long>): List<Long> {
        fun priorityOf(rec: RojSourceHealthRecord?): Int = when (rec?.status) {
            RojSourceHealthStatus.HEALTHY -> 0
            null, RojSourceHealthStatus.UNKNOWN -> 1
            RojSourceHealthStatus.SLOW -> 2
            RojSourceHealthStatus.CLOUDFLARE -> 3
            RojSourceHealthStatus.ERROR -> 4
        }
        return sourceIds.sortedWith(
            compareBy<Long> { priorityOf(records[it]) }
                .thenBy { records[it]?.consecutiveFailures ?: 0 }
                .thenBy { records[it]?.lastLatencyMs?.takeIf { ms -> ms > 0L } ?: Long.MAX_VALUE },
        )
    }

    fun clearAll() {
        records.clear()
        _healthMap.value = emptyMap()
    }
}
