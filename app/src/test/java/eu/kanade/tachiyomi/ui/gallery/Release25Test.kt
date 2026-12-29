package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojFloatBox
import eu.kanade.tachiyomi.ui.reader.roj.RojHitTest
import eu.kanade.tachiyomi.ui.reader.roj.RojLineBox
import eu.kanade.tachiyomi.ui.reader.roj.RojLineCluster
import eu.kanade.tachiyomi.ui.reader.roj.RojPanelPlacement
import eu.kanade.tachiyomi.ui.reader.roj.RojTapTrigger
import eu.kanade.tachiyomi.ui.reader.roj.RojTranslatorConfig
import eu.kanade.tachiyomi.ui.reader.roj.Wall
import eu.kanade.tachiyomi.ui.reader.roj.panelVisible
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Release25Test {
    private fun text(left: Float, right: Float, word: String) = RojLineCluster(
        listOf(RojLineBox(left, 50f, right, 80f, word)),
        RojFloatBox(left, 50f, right, 80f),
        word,
    )

    @Test fun touchResolvesNearestLineEdgeEvenWhenCentreIsFarAway() {
        val wide = text(0f, 260f, "A long line of dialogue")
        val short = text(280f, 310f, "Wait")
        for (groups in listOf(listOf(wide, short), listOf(short, wide))) {
            assertEquals(wide, RojHitTest.nearest(groups, 263f, 60f, 36f))
            assertEquals(short, RojHitTest.nearest(groups, 281f, 60f, 36f))
            assertNull(RojHitTest.nearest(groups, 264f, 200f, 36f))
        }
    }

    @Test fun rejectEmptyBoxesAndRespectTolerance() {
        val rows = listOf(text(10f, 40f, "  "), text(60f, 90f, "here"))
        fun result(level: Int) = RojHitTest.nearest(rows, 40f, 70f, RojHitTest.radius(800, 3000, level))
        assertNull(result(0))
        assertEquals("here", result(1)?.joinedText)
        assertEquals(5f, RojHitTest.distance(7f, 6f, 10f, 10f, 15f, 20f))
        assertTrue(RojHitTest.radius(800, 4000, 2) > RojHitTest.radius(800, 4000, 1))
    }

    @Test fun manualTranslationDefaultsToTemporaryStatus() {
        val cfg = RojTranslatorConfig()
        assertTrue(cfg.tapTrigger.hold)
        assertEquals("status", cfg.panelStyle)
        assertFalse(cfg.panelVisible(true, true, false))
        assertTrue(cfg.panelVisible(true, false, true))
        assertFalse(cfg.panelVisible(false, true, true))
        assertFalse(cfg.copy(showQuickBar = false).panelVisible(true, true, true))
        assertTrue(cfg.copy(panelVisibility = "smart").panelVisible(true, true, false))
        assertTrue(cfg.copy(panelVisibility = "always").panelVisible(true, false, false))
        assertFalse(cfg.copy(panelVisibility = "menu").panelVisible(true, false, true))
    }

    @Test fun oldAndNewPreferencesAreStable() {
        for (placement in RojPanelPlacement.entries) assertEquals(placement, RojPanelPlacement.fromId(placement.id))
        for (trigger in RojTapTrigger.entries) assertEquals(trigger, RojTapTrigger.fromId(trigger.id))
        assertTrue(RojTapTrigger.AIM.hold)
        assertFalse(RojTapTrigger.TWO_TAP.hold)
        assertEquals(RojTapTrigger.LONG_PRESS, RojTapTrigger.fromId(null))
        assertEquals(RojPanelPlacement.ABOVE_BOTTOM_BAR, RojPanelPlacement.fromId("above_bottom"))
        assertEquals(
            RojTranslatorConfig.ALL_PANEL_BUTTON_LABELS.map {
                it.first
            }.toSet(),
            RojTranslatorConfig().orderedPanelButtons().toSet(),
        )
    }

    @Test fun templateCanWrapVideoOrArtworkWithoutChangingItsCrop() {
        for (index in 0..3) {
            assertEquals(index, Wall(uri = "art:$index", alternate = true).design)
            val video = Wall(uri = "content://example", video = true, zoom = 2f, template = index)
            assertTrue(video.media)
            assertEquals(index, video.design)
            assertNull(video.illustration)
            assertEquals(2f, video.copy(template = null).zoom)
        }
        assertNull(Wall(uri = "art:4").design)
        assertNull(Wall(uri = "content://example", template = -1).design)
    }
}
