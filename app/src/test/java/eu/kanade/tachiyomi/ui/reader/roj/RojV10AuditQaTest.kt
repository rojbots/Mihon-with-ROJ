package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojJsonCodec
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ROJ v10.0.0 — Stability Audit & Regression Verification Suite.
 */
class RojV10AuditQaTest {

    @Suppress("UNCHECKED_CAST")
    @Test
    fun v10_01_mangaInfoJsonExtractionHandlesThinkTagsFencesAndNoise() {
        val raw1 = "<think>analyzing title...</think>\n```json\n{\"title\":\"عنوان مترجم\",\"description\":\"وصف نظيف\",\"tags\":{\"action\":\"أكشن\"}}\n```"
        val json1 = RojMangaInfoTranslator.extractJsonStringSafe(raw1)
        assertNotNull(json1, "Should extract JSON wrapped in <think> + markdown fences")
        val obj1 = RojJsonCodec.parseObject(json1!!)
        assertNotNull(obj1)
        assertEquals("عنوان مترجم", obj1!!["title"])
        val tags = obj1["tags"] as? Map<String, Any?>
        assertEquals("أكشن", tags?.get("action"))

        val raw2 = "Here is the translation: {\"title\":\"اختبار\",\"description\":\"تجربة\"}"
        val json2 = RojMangaInfoTranslator.extractJsonStringSafe(raw2)
        assertNotNull(json2, "Should extract JSON with leading prose")
        val obj2 = RojJsonCodec.parseObject(json2!!)
        assertEquals("اختبار", obj2?.get("title"))

        assertNull(RojMangaInfoTranslator.extractJsonStringSafe("I cannot translate this content."), "Should return null on refusal text")
        assertNull(RojMangaInfoTranslator.extractJsonStringSafe(""), "Should return null on blank text")
    }

    @Test
    fun v10_02_structuredTitleParsingPreservesBracketsCleanly() {
        val parsed = RojMangaInfoTranslator.parseStructuredTitle("(C93) [Amagami Honpo] My Secret Story [English]")
        assertEquals("(C93) [Amagami Honpo]", parsed.leadingMeta)
        assertEquals("My Secret Story", parsed.coreTitle)
        assertEquals("[English]", parsed.trailingMeta)
    }
}
