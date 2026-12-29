package com.yeshuwahane.fairsplit.ai.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class GeminiAiServiceTest {

    @Test
    fun `resolveExplicitModelOverride returns null unless GEMINI_MODEL is explicitly set`() {
        val withoutOverride = GeminiAiService(envLookup = { null })
        assertNull(withoutOverride.resolveExplicitModelOverride())

        val withBlank = GeminiAiService(envLookup = { "   " })
        assertNull(withBlank.resolveExplicitModelOverride())

        val withOverride = GeminiAiService(envLookup = { key ->
            if (key == "GEMINI_MODEL") "gemini-2.5-flash" else null
        })
        assertEquals("gemini-2.5-flash", withOverride.resolveExplicitModelOverride())
    }

    @Test
    fun `rankDiscoveredModels filters unsupported and non-receipt models and sorts newest Flash first`() {
        val service = GeminiAiService()
        val rawModels = listOf(
            GeminiModelInfo("models/gemini-2.5-pro", listOf("generateContent")),
            GeminiModelInfo("models/gemini-2.0-flash", listOf("generateContent")),
            GeminiModelInfo("models/gemini-2.5-flash-tts", listOf("generateContent")),
            GeminiModelInfo("models/gemini-2.5-flash-image", listOf("generateContent")),
            GeminiModelInfo("models/gemini-2.0-flash-live-001", listOf("bidiGenerateContent")),
            GeminiModelInfo("models/gemini-2.5-flash-lite", listOf("generateContent")),
            GeminiModelInfo("models/text-embedding-004", listOf("embedContent")),
            GeminiModelInfo("models/gemini-2.5-flash", listOf("generateContent")),
            GeminiModelInfo("models/gemini-3.0-flash-preview", listOf("generateContent")),
            GeminiModelInfo("models/gemini-robotics-er-1.5", listOf("generateContent")),
            GeminiModelInfo("models/gemini-deep-research-pro", listOf("generateContent")),
            GeminiModelInfo("models/nano-banana-pro", listOf("generateContent")),
            GeminiModelInfo("models/gemini-1.5-flash", listOf("generateContent"))
        )

        val ranked = service.rankDiscoveredModels(rawModels)

        // Excludes tts, image, live, embedding, robotics, deep-research, nano-banana, non-generateContent
        assertFalse(ranked.any { it.contains("tts") || it.contains("image") || it.contains("live") || it.contains("embedding") })
        assertFalse(ranked.any { it.contains("robotics") || it.contains("deep-research") || it.contains("nano-banana") })

        // Stable newest Flash -> older stable Flash -> Flash-Lite -> preview Flash -> Pro
        assertEquals(
            listOf(
                "gemini-2.5-flash",
                "gemini-2.0-flash",
                "gemini-1.5-flash",
                "gemini-2.5-flash-lite",
                "gemini-3.0-flash-preview",
                "gemini-2.5-pro"
            ),
            ranked
        )
    }
}
