// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj.plugin

import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.more.stats.data.StatsData

/**
 * Generic, PIN-protected Stats Override Bridge for ROJ Plugins (`STATS_OVERRIDE` capability).
 *
 * When no `STATS_OVERRIDE` plugin is installed or enabled, `applyOverrides` returns the real
 * live `StatsScreenState.Success` 100% untouched. Disabling or uninstalling the plugin
 * immediately reverts every counter back to its real database value.
 */
object RojPluginStatsBridge {

    const val KEY_LIBRARY_COUNT = "stats_library_count"
    const val KEY_COMPLETED_COUNT = "stats_completed_count"
    const val KEY_READ_DAYS = "stats_read_days"
    const val KEY_READ_HOURS = "stats_read_hours"
    const val KEY_GLOBAL_UPDATE_COUNT = "stats_global_update_count"
    const val KEY_STARTED_COUNT = "stats_started_count"
    const val KEY_LOCAL_COUNT = "stats_local_count"
    const val KEY_TOTAL_CHAPTERS = "stats_total_chapters"
    const val KEY_READ_CHAPTERS = "stats_read_chapters"
    const val KEY_DOWNLOADED_CHAPTERS = "stats_downloaded_chapters"
    const val KEY_TRACKED_TITLES = "stats_tracked_titles"
    const val KEY_MEAN_SCORE = "stats_mean_score"
    const val KEY_TRACKER_COUNT = "stats_tracker_count"

    val ALL_KEYS = listOf(
        KEY_LIBRARY_COUNT,
        KEY_COMPLETED_COUNT,
        KEY_READ_DAYS,
        KEY_READ_HOURS,
        KEY_GLOBAL_UPDATE_COUNT,
        KEY_STARTED_COUNT,
        KEY_LOCAL_COUNT,
        KEY_TOTAL_CHAPTERS,
        KEY_READ_CHAPTERS,
        KEY_DOWNLOADED_CHAPTERS,
        KEY_TRACKED_TITLES,
        KEY_MEAN_SCORE,
        KEY_TRACKER_COUNT,
    )

    fun verifyPin(plugin: RojInstalledPlugin?, enteredPin: String): Boolean {
        val expected = plugin?.manifest?.pinCode?.trim()?.ifBlank { "91230" } ?: "91230"
        return enteredPin.trim() == expected
    }

    fun applyOverrides(
        real: StatsScreenState.Success,
        plugin: RojInstalledPlugin?,
    ): StatsScreenState.Success {
        if (plugin == null || !plugin.enabled) return real
        if (!plugin.manifest.capabilities.contains(RojPluginCapability.STATS_OVERRIDE)) return real

        val s = plugin.settings
        fun intOr(key: String, fallback: Int): Int =
            s[key]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: fallback

        val daysStr = s[KEY_READ_DAYS]?.trim().orEmpty()
        val hoursStr = s[KEY_READ_HOURS]?.trim().orEmpty()
        val durationMs = if (daysStr.isNotEmpty() || hoursStr.isNotEmpty()) {
            val d = daysStr.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val h = hoursStr.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            (d * 24L + h) * 3_600_000L
        } else {
            real.overview.totalReadDuration
        }

        val meanScoreStr = s[KEY_MEAN_SCORE]?.trim().orEmpty()
        val meanScore = if (meanScoreStr.isNotEmpty()) {
            meanScoreStr.replace(',', '.').toDoubleOrNull() ?: Double.NaN
        } else {
            real.trackers.meanScore
        }

        return StatsScreenState.Success(
            overview = StatsData.Overview(
                libraryMangaCount = intOr(KEY_LIBRARY_COUNT, real.overview.libraryMangaCount),
                completedMangaCount = intOr(KEY_COMPLETED_COUNT, real.overview.completedMangaCount),
                totalReadDuration = durationMs,
            ),
            titles = StatsData.Titles(
                globalUpdateItemCount = intOr(KEY_GLOBAL_UPDATE_COUNT, real.titles.globalUpdateItemCount),
                startedMangaCount = intOr(KEY_STARTED_COUNT, real.titles.startedMangaCount),
                localMangaCount = intOr(KEY_LOCAL_COUNT, real.titles.localMangaCount),
            ),
            chapters = StatsData.Chapters(
                totalChapterCount = intOr(KEY_TOTAL_CHAPTERS, real.chapters.totalChapterCount),
                readChapterCount = intOr(KEY_READ_CHAPTERS, real.chapters.readChapterCount),
                downloadCount = intOr(KEY_DOWNLOADED_CHAPTERS, real.chapters.downloadCount),
            ),
            trackers = StatsData.Trackers(
                trackedTitleCount = intOr(KEY_TRACKED_TITLES, real.trackers.trackedTitleCount),
                meanScore = meanScore,
                trackerCount = intOr(KEY_TRACKER_COUNT, real.trackers.trackerCount),
            ),
        )
    }

    fun clearAllOverrides(pluginId: String) {
        RojPluginManager.updatePluginSettingsBatch(
            pluginId,
            ALL_KEYS.associateWith { "" },
        )
    }
}
