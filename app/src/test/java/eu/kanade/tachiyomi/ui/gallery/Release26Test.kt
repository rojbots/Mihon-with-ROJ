package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi
import mihon.feature.support.reportSummary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.util.Locale

class Release26Test {
    @Test fun regionalCatalogsAndLegacyCodes() {
        for ((tag, resource) in listOf(
            "zh-Hant" to "zh-TW", "zh-Hans-CN" to "zh-CN", "zh-HK" to "zh-TW",
            "ar-IQ" to "ar", "id-ID" to "in", "he-IL" to "he", "pt-BR" to "pt-BR",
            "nb" to "nb-NO", "ka" to "ka-GE", "pt-PT" to "pt",
        )) assertEquals(resource, RojUi.resourceTag(Locale.forLanguageTag(tag)))
    }

    @Test fun reportsAreMinimalByDefault() {
        assertEquals("Mihon with ROJ v" + eu.kanade.tachiyomi.BuildConfig.VERSION_NAME, reportSummary(false))
    }

    @Test fun restrictedFeedsAreRemovedFromNewShelves() {
        assertFalse(Shelf().visible(true).any { it.nsfw })
    }
}
