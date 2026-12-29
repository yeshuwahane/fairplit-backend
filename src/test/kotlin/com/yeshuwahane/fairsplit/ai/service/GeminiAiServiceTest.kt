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
    fun `rankDiscoveredModels filters deprecated and non-receipt models and puts gemini-3_5-flash-lite and gemini-3_8-flash first`() {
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
            GeminiModelInfo("models/gemini-3.8-flash", listOf("generateContent")),
            GeminiModelInfo("models/gemini-3.5-flash-lite", listOf("generateContent")),
            GeminiModelInfo("models/gemini-3.0-flash-preview", listOf("generateContent")),
            GeminiModelInfo("models/gemini-robotics-er-1.5", listOf("generateContent")),
            GeminiModelInfo("models/gemini-deep-research-pro", listOf("generateContent")),
            GeminiModelInfo("models/nano-banana-pro", listOf("generateContent")),
            GeminiModelInfo("models/gemini-1.5-flash", listOf("generateContent"))
        )

        val ranked = service.rankDiscoveredModels(rawModels)

        // Excludes deprecated gemini-2.5-flash, tts, image, live, embedding, robotics, deep-research, nano-banana, non-generateContent
        assertFalse(ranked.contains("gemini-2.5-flash"))
        assertFalse(ranked.any { it.contains("tts") || it.contains("image") || it.contains("live") || it.contains("embedding") })
        assertFalse(ranked.any { it.contains("robotics") || it.contains("deep-research") || it.contains("nano-banana") })

        // Prioritizes gemini-3.5-flash-lite & gemini-3.8-flash at front, then newest active Flash -> Flash-Lite -> preview -> Pro
        assertEquals(
            listOf(
                "gemini-3.5-flash-lite",
                "gemini-3.8-flash",
                "gemini-2.0-flash",
                "gemini-1.5-flash",
                "gemini-2.5-flash-lite",
                "gemini-3.0-flash-preview",
                "gemini-2.5-pro"
            ),
            ranked
        )
    }

    @Test
    fun `parseExpense caches 404 models as dead and skips them on subsequent requests`() = kotlinx.coroutines.runBlocking {
        val hitModels = mutableListOf<String>()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models") { exchange ->
            val path = exchange.requestURI.path
            if (path.endsWith("/models")) {
                val payload = """
                    {
                      "models": [
                        {"name":"models/gemini-3.5-flash-lite","supportedGenerationMethods":["generateContent"]},
                        {"name":"models/gemini-3.8-flash","supportedGenerationMethods":["generateContent"]}
                      ]
                    }
                """.trimIndent().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            } else {
                val modelName = path.substringAfter("/models/").substringBefore(":generateContent")
                hitModels.add(modelName)
                if (modelName == "gemini-3.5-flash-lite") {
                    val err = """{"error":{"message":"not found"}}""".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(404, err.size.toLong())
                    exchange.responseBody.use { it.write(err) }
                } else {
                    val ok = """
                        {
                          "candidates": [{
                            "content": {
                              "parts": [{
                                "text": "{\"description\":\"Lunch\",\"totalAmountPaise\":50500,\"paidByName\":\"Yeshu\",\"splits\":[{\"memberName\":\"Yeshu\",\"amountPaise\":50500}]}"
                              }]
                            }
                          }]
                        }
                    """.trimIndent().toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, ok.size.toLong())
                    exchange.responseBody.use { it.write(ok) }
                }
            }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val service = GeminiAiService(
                envLookup = { key -> if (key == "GEMINI_API_KEY") "test-key" else null },
                apiBaseUrl = baseUrl
            )
            // First request hits gemini-3.5-flash-lite (404), marks dead, falls back to gemini-3.8-flash (200)
            service.parseExpense(
                com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseRequest(
                    rawText = "Lunch 505.00",
                    sourceType = "RECEIPT",
                    memberNames = listOf("Yeshu")
                )
            )
            assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.8-flash"), hitModels)

            // Second request must skip the cached 404 model completely and go straight to gemini-3.8-flash
            hitModels.clear()
            val second = service.parseExpense(
                com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseRequest(
                    rawText = "Lunch 505.00",
                    sourceType = "RECEIPT",
                    memberNames = listOf("Yeshu")
                )
            )
            assertEquals(listOf("gemini-3.8-flash"), hitModels)
            assertEquals(50_500L, second.totalAmountPaise)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `getCandidateModels does not return hardcoded models when discovery fails without cache`() = kotlinx.coroutines.runBlocking {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val bytes = """{"error":"unavailable"}""".toByteArray()
            exchange.sendResponseHeaders(503, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val service = GeminiAiService(envLookup = { null }, apiBaseUrl = baseUrl)
            val candidates = service.getCandidateModels("fake-key", forceRefresh = true)
            assertEquals(emptyList(), candidates)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `parseExpense caps failover attempts at MAX_MODELS_PER_REQUEST`() = kotlinx.coroutines.runBlocking {
        val hitModels = mutableListOf<String>()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models") { exchange ->
            val path = exchange.requestURI.path
            if (path.endsWith("/models")) {
                val payload = """
                    {
                      "models": [
                        {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                        {"name":"models/gemini-2.0-flash","supportedGenerationMethods":["generateContent"]},
                        {"name":"models/gemini-1.5-flash","supportedGenerationMethods":["generateContent"]},
                        {"name":"models/gemini-2.5-flash-lite","supportedGenerationMethods":["generateContent"]},
                        {"name":"models/gemini-2.5-pro","supportedGenerationMethods":["generateContent"]}
                      ]
                    }
                """.trimIndent().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            } else {
                val modelName = path.substringAfter("/models/").substringBefore(":generateContent")
                hitModels.add(modelName)
                val err = """{"error":{"message":"overloaded"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(503, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
            }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val service = GeminiAiService(
                envLookup = { key -> if (key == "GEMINI_API_KEY") "test-key" else null },
                apiBaseUrl = baseUrl
            )
            val ex = kotlin.test.assertFailsWith<com.yeshuwahane.fairsplit.common.error.AppException.Internal> {
                service.parseExpense(
                    com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseRequest(
                        rawText = "Dinner 500",
                        sourceType = "VOICE",
                        memberNames = listOf("Yeshu")
                    )
                )
            }
            assertEquals(GeminiAiService.MAX_MODELS_PER_REQUEST, hitModels.size)
            kotlin.test.assertTrue(ex.message.contains("Failed to communicate with AI parsing service"))
        } finally {
            server.stop(0)
        }
    }
}
