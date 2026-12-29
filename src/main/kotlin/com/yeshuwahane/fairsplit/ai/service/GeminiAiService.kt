package com.yeshuwahane.fairsplit.ai.service

import com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseRequest
import com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseResponse
import com.yeshuwahane.fairsplit.ai.dto.AiSplitItemDto
import com.yeshuwahane.fairsplit.common.error.AppException
import com.yeshuwahane.fairsplit.common.error.ErrorCode
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.*
import org.slf4j.LoggerFactory

class GeminiAiService(
    private val client: HttpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000L
            connectTimeoutMillis = 30_000L
            socketTimeoutMillis = 60_000L
        }
    }
) {
    private val logger = LoggerFactory.getLogger(GeminiAiService::class.java)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal fun resolveModel(): String {
        return com.yeshuwahane.fairsplit.config.EnvResolver.get("GEMINI_MODEL")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_GEMINI_MODEL
    }

    internal fun candidateModelsFor(primaryModel: String = resolveModel()): List<String> {
        return listOf(primaryModel, DEFAULT_GEMINI_MODEL, "gemini-2.0-flash", "gemini-flash-latest").distinct()
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
    }

    private fun resolveApiKey(): String? {
        return com.yeshuwahane.fairsplit.config.EnvResolver.get("GEMINI_API_KEY")
    }

    suspend fun parseExpense(request: AiParseExpenseRequest): AiParseExpenseResponse {
        val apiKey = resolveApiKey()
        if (apiKey.isNullOrBlank()) {
            throw AppException.ServiceUnavailable(
                message = "GEMINI_API_KEY environment variable is not configured on the server",
                code = ErrorCode.INTERNAL_ERROR
            )
        }

        val membersPrompt = if (request.memberNames.isNotEmpty()) {
            "Valid group member names: [${request.memberNames.joinToString(", ")}]"
        } else {
            "No member list provided. Infer names if mentioned or use 'You'."
        }

        val systemPrompt = """
            You are FairSplit's AI expense assistant. Your task is to extract expense information from receipt images or user speech/text.
            Rules:
            1. description: A clear, concise title of the expense (e.g., 'Groceries at Whole Foods', 'Dinner at Trattoria', 'Uber ride').
            2. totalAmountPaise: Total amount in integer minor units (paise, where ₹1.00 = 100 paise; e.g., ₹120.50 = 12050, $15.00 = 1500). Must be a positive integer.
            3. paidByName: The name of the person who paid if explicitly stated or inferred, or null. Match against the provided group member names if possible.
            4. splits: An array of splits for members. Each object has:
               - memberName: String matching one of the provided member names strictly.
               - amountPaise: Integer paise allocated to this member.
               If specific splits are mentioned, follow them. If not mentioned or split equally, divide totalAmountPaise equally among the provided member names, ensuring the sum of all amountPaise equals totalAmountPaise exactly.
            $membersPrompt

            You MUST respond with valid JSON strictly conforming to this format:
            {
              "description": "Dinner at Mario's",
              "totalAmountPaise": 120000,
              "paidByName": "Alice",
              "splits": [
                { "memberName": "Alice", "amountPaise": 60000 },
                { "memberName": "Bob", "amountPaise": 60000 }
              ]
            }
        """.trimIndent()

        val partsList = mutableListOf<JsonObject>()

        val userText = buildString {
            if (!request.rawText.isNullOrBlank()) {
                val typeLabel = if (request.sourceType.equals("VOICE", ignoreCase = true)) "voice transcription" else "on-device OCR receipt text"
                append("Extracted $typeLabel: \"${request.rawText}\"\n")
            }
            if (!request.promptText.isNullOrBlank()) {
                append("User input / transcription: \"${request.promptText}\"\n")
            }
            if (!request.imageBase64.isNullOrBlank()) {
                append("Please analyze the attached receipt image and extract expense details.\n")
            }
            append(membersPrompt)
        }
        partsList.add(buildJsonObject { put("text", userText) })

        if (!request.imageBase64.isNullOrBlank()) {
            val rawBase64 = request.imageBase64
            val cleanBase64 = if (rawBase64.contains(",")) {
                rawBase64.substringAfter(",")
            } else {
                rawBase64
            }.trim().replace("\n", "").replace("\r", "")

            val mime = request.mimeType?.ifBlank { "image/jpeg" } ?: "image/jpeg"
            partsList.add(buildJsonObject {
                putJsonObject("inlineData") {
                    put("mimeType", mime)
                    put("data", cleanBase64)
                }
            })
        }

        val requestPayload = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", systemPrompt) })
                }
            }
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        partsList.forEach { add(it) }
                    }
                })
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
            }
        }

        val primaryModel = resolveModel()
        val candidateModels = candidateModelsFor(primaryModel)

        var lastError: Exception? = null
        val errorDetails = mutableListOf<String>()
        var responseJsonString: String? = null

        for (model in candidateModels) {
            val endpointUrl = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            logger.info("Calling Gemini API: POST {} (model={})", endpointUrl, model)

            try {
                val response = client.post(endpointUrl) {
                    timeout {
                        requestTimeoutMillis = 35_000L
                        socketTimeoutMillis = 35_000L
                    }
                    header("x-goog-api-key", apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(requestPayload)
                }

                if (response.status.isSuccess()) {
                    responseJsonString = response.bodyAsText()
                    logger.info("Successfully received Gemini response from model: {}", model)
                    break
                } else {
                    val errorBody = response.bodyAsText()
                    logger.error(
                        "Gemini API non-200 error [model={}, url={}, status={} {}]: {}",
                        model,
                        endpointUrl,
                        response.status.value,
                        response.status.description,
                        errorBody
                    )
                    val summary = "$model -> ${response.status.value} ${response.status.description}: ${errorBody.take(300)}"
                    errorDetails.add(summary)
                    lastError = AppException.Internal("Gemini API error ($summary)")
                }
            } catch (e: Exception) {
                logger.error("Gemini API request exception [model={}, url={}]: {}", model, endpointUrl, e.message, e)
                errorDetails.add("$model -> ${e::class.simpleName}: ${e.message}")
                lastError = e
            }
        }

        if (responseJsonString == null) {
            val combinedErrors = errorDetails.joinToString(" | ").ifBlank { lastError?.message ?: "All candidate models failed" }
            throw AppException.Internal(
                "Failed to communicate with AI parsing service: $combinedErrors",
                cause = lastError
            )
        }

        return try {
            val root = json.parseToJsonElement(responseJsonString).jsonObject
            val candidates = root["candidates"]?.jsonArray
            val firstCandidate = candidates?.firstOrNull()?.jsonObject
            val content = firstCandidate?.get("content")?.jsonObject
            val parts = content?.get("parts")?.jsonArray
            val rawText = parts?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.content
                ?: throw AppException.Internal("Empty response from AI parsing service")

            val cleanedJson = rawText.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val jsonBody = if (cleanedJson.startsWith("{")) {
                cleanedJson
            } else {
                val start = cleanedJson.indexOf('{')
                val end = cleanedJson.lastIndexOf('}')
                if (start >= 0 && end > start) cleanedJson.substring(start, end + 1) else cleanedJson
            }

            val parsedResponse = json.decodeFromString<AiParseExpenseResponse>(jsonBody)

            // Normalize and balance splits so sum equals totalAmountPaise exactly
            val normalizedSplits = if (parsedResponse.splits.isEmpty() && request.memberNames.isNotEmpty()) {
                val perPerson = parsedResponse.totalAmountPaise / request.memberNames.size
                var remainder = (parsedResponse.totalAmountPaise % request.memberNames.size).toInt()
                request.memberNames.map { member ->
                    val extra = if (remainder > 0) { remainder--; 1L } else 0L
                    AiSplitItemDto(memberName = member, amountPaise = perPerson + extra)
                }
            } else if (parsedResponse.splits.isNotEmpty()) {
                val currentSum = parsedResponse.splits.sumOf { it.amountPaise }
                val diff = parsedResponse.totalAmountPaise - currentSum
                if (diff != 0L) {
                    val first = parsedResponse.splits[0]
                    val adjusted = parsedResponse.splits.toMutableList()
                    adjusted[0] = first.copy(amountPaise = first.amountPaise + diff)
                    adjusted
                } else {
                    parsedResponse.splits
                }
            } else {
                parsedResponse.splits
            }

            parsedResponse.copy(splits = normalizedSplits)
        } catch (e: Exception) {
            logger.error("Failed to parse Gemini output: {}", e.message, e)
            throw AppException.Internal("Could not interpret AI response: ${e.message}", cause = e)
        }
    }
}
