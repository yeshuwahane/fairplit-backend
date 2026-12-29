package com.yeshuwahane.fairsplit.ai.service

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeminiAiServiceTest {

    @AfterTest
    fun tearDown() {
        System.clearProperty("GEMINI_MODEL")
    }

    @Test
    fun `resolveModel defaults to gemini-2_5-flash and respects GEMINI_MODEL`() {
        System.clearProperty("GEMINI_MODEL")
        val service = GeminiAiService()
        assertEquals("gemini-2.5-flash", service.resolveModel())

        System.setProperty("GEMINI_MODEL", "gemini-2.0-flash")
        assertEquals("gemini-2.0-flash", service.resolveModel())
    }

    @Test
    fun `candidateModelsFor excludes deprecated lite model and puts custom primary first`() {
        val service = GeminiAiService()
        val candidates = service.candidateModelsFor("gemini-2.5-pro")

        assertEquals("gemini-2.5-pro", candidates.first())
        assertTrue(candidates.contains("gemini-2.5-flash"))
        assertTrue(candidates.contains("gemini-2.0-flash"))
        assertFalse(candidates.contains("gemini-2.5-flash-lite"))
    }
}
