package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

class RojV18QaTest {
    @Test fun chapterTotals() {
        assertEquals("20%",RojStats(10,20,100).label)
        assertEquals("20.478%",RojStats(8,20478,100000).label)
        assertEquals("—",RojStats().label)
        assertEquals("100%",RojStats(1,1,1).label)
    }
    @Test fun localCounts() {
        assertEquals(1200L,RojMangaMetadataParser.parseFlexibleCount("1,2k"))
        assertEquals(1234L,RojMangaMetadataParser.parse("Likes: ١٬٢٣٤").likesCount)
    }
    @Test fun mappings() {
        val sort=object:Filter.Select<String>("Language",arrayOf("English","Arabic")){}
        val preset=RojFilterPreset("id","src_1","title",1L,mapOf("3:Language" to 0,"4:Other" to true),options=mapOf("3:Language" to "Arabic"))
        val fields=FilterList(sort)
        val converted=RojFilterPresetStore.compatible(preset,fields)
        assertEquals(mapOf("0:Language" to 1),converted)
        assertTrue(RojFilterPresetStore.compatible(preset.copy(options=emptyMap()),fields).isEmpty())
    }
    @Test fun retryHeader() {
        val gate=eu.kanade.tachiyomi.network.RojRetryWindow
        gate.record("roj.invalid","120")
        gate.record("roj.invalid","1")
        assertTrue(gate.remaining("roj.invalid")>110000)
        assertEquals(0L,gate.remaining("other.invalid"))
    }
}
