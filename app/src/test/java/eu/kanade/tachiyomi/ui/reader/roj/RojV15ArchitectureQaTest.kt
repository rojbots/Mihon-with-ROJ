package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class RojV15ArchitectureQaTest {

    @Test
    fun `dynamic inpainter spec normalization and host compatibility work accurately`() {
        val spec = RojInpainterSpec(
            modelFileName = "migan_768.onnx",
            engine = "onnx",
            inputSize = 768,
            imageInputName = "img_in",
            maskInputName = "mask_in",
            outputName = "restored_out",
            inputNormalization = RojInputNorm.MINUS_ONE_ONE,
            outputScale = RojOutputScale.ZERO_ONE,
            invertMask = true,
            maskThreshold = 0.4f,
            blendFeatherPx = 2,
        )
        val manifest = RojAiPackManifest(
            schemaVersion = 1,
            packVersion = "2.1.0",
            packVersionCode = 210,
            minHostVersionCode = 1500,
            changelog = "Upgraded MI-GAN 768px inpainter",
            inpainterSpec = spec,
            files = listOf(
                RojAiPackFileEntry(
                    role = "inpainter",
                    fileName = "migan_768.onnx",
                    url = "https://example.com/migan_768.onnx",
                    sizeBytes = 42_000_000L,
                    sha256 = "abc123",
                    required = true,
                    label = "MI-GAN 768",
                ),
            ),
        )

        assertTrue(manifest.isCompatibleWithHost(1500))
        assertFalse(manifest.isCompatibleWithHost(1400))
        assertEquals("migan_768.onnx", manifest.fileForRole("inpainter")?.fileName)
        assertEquals(42_000_000L, manifest.totalBytes)

        // Normalization & denormalization math verification across all modes
        assertEquals(0f, RojInputNorm.ZERO_ONE.normalizeChannel(0), 0.001f)
        assertEquals(1f, RojInputNorm.ZERO_ONE.normalizeChannel(255), 0.001f)
        assertEquals(-1f, RojInputNorm.MINUS_ONE_ONE.normalizeChannel(0), 0.001f)
        assertEquals(1f, RojInputNorm.MINUS_ONE_ONE.normalizeChannel(255), 0.001f)
        assertEquals(128f, RojInputNorm.ZERO_255.normalizeChannel(128), 0.001f)

        assertEquals(0, RojOutputScale.ZERO_ONE.denormalizeToByte(0f))
        assertEquals(255, RojOutputScale.ZERO_ONE.denormalizeToByte(1f))
        assertEquals(128, RojOutputScale.MINUS_ONE_ONE.denormalizeToByte(0f))
        assertEquals(255, RojOutputScale.ZERO_255.denormalizeToByte(260f))
    }

    @Test
    fun `manifest sha256 verifier accepts exact digest and rejects mismatch`() {
        val tmp = File.createTempFile("roj_v15_sha_", ".bin")
        try {
            tmp.writeText("roj-v15-neural-pack-test", Charsets.UTF_8)
            assertTrue(RojAiPackManifest.verifyFileSha256(tmp, ""))
            assertFalse(
                RojAiPackManifest.verifyFileSha256(
                    tmp,
                    "0000000000000000000000000000000000000000000000000000000000000000",
                ),
            )
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `source health store classifies cloudflare and picks fastest healthy fallback`() {
        RojSourceHealthStore.clearAll()

        RojSourceHealthStore.recordFailure(10L, RuntimeException("HTTP 403 Cloudflare challenge"))
        RojSourceHealthStore.recordSuccess(20L, latencyMs = 3_200L) // SLOW
        RojSourceHealthStore.recordSuccess(30L, latencyMs = 450L) // HEALTHY fast
        RojSourceHealthStore.recordSuccess(40L, latencyMs = 950L) // HEALTHY slower

        assertEquals(RojSourceHealthStatus.CLOUDFLARE, RojSourceHealthStore.get(10L)?.status)
        assertEquals(RojSourceHealthStatus.SLOW, RojSourceHealthStore.get(20L)?.status)
        assertEquals(RojSourceHealthStatus.HEALTHY, RojSourceHealthStore.get(30L)?.status)

        val best = RojSourceHealthStore.pickBestHealthyFallback(listOf(10L, 20L, 40L, 30L), excludeSourceId = 10L)
        assertEquals(30L, best)

        assertNull(RojSourceHealthStore.pickBestHealthyFallback(listOf(10L), excludeSourceId = 10L))
        RojSourceHealthStore.clearAll()
    }

    @Test
    fun `page cache lru eviction selects oldest folders until within budget`() {
        val entries = listOf(
            Triple("page_oldest", 40L, 1000L),
            Triple("page_mid", 50L, 2000L),
            Triple("page_newest", 60L, 3000L),
        )
        val evicted = RojPageCache.selectFoldersToEvict(entries, maxBytes = 100L)
        assertEquals(listOf("page_oldest", "page_mid"), evicted)
        assertTrue(RojPageCache.selectFoldersToEvict(entries, maxBytes = 200L).isEmpty())
    }

    @Test
    fun `source health ranking orders healthy before unknown slow cloudflare and error`() {
        RojSourceHealthStore.clearAll()
        RojSourceHealthStore.recordFailure(1L, RuntimeException("Connection reset"))
        RojSourceHealthStore.recordFailure(2L, RuntimeException("Cloudflare 503"))
        RojSourceHealthStore.recordSuccess(3L, latencyMs = 4_000L)
        RojSourceHealthStore.recordSuccess(5L, latencyMs = 300L)

        val ranked = RojSourceHealthStore.rankSourcesByHealth(listOf(1L, 2L, 3L, 4L, 5L))
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), ranked)
        RojSourceHealthStore.clearAll()
    }
}
