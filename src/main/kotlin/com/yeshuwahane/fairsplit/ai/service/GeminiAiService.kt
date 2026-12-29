package com.yeshuwahane.fairsplit.ai.service

import com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseRequest
import com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseResponse
import com.yeshuwahane.fairsplit.ai.dto.AiSplitItemDto
import com.yeshuwahane.fairsplit.common.error.AppException
import com.yeshuwahane.fairsplit.common.error.ErrorCode
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import org.slf4j.LoggerFactory

@Serializable
internal data class GeminiModelListResponse(
    val models: List<GeminiModelInfo> = emptyList(),
    val nextPageToken: String? = null
)

@Serializable
internal data class GeminiModelInfo(
    val name: String = "",
    val supportedGenerationMethods: List<String> = emptyList()
)

class GeminiAiService(
    private val client: HttpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 15_000L
            connectTimeoutMillis = 10_000L
            socketTimeoutMillis = 15_000L
        }
    },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val envLookup: (String) -> String? = { com.yeshuwahane.fairsplit.config.EnvResolver.get(it) },
    private val apiBaseUrl: String = "https://generativelanguage.googleapis.com"
) {
    private val logger = LoggerFactory.getLogger(GeminiAiService::class.java)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val modelCacheMutex = Mutex()
    private var cachedModels: List<String> = emptyList()
    private var cacheUpdatedAtMs: Long = 0L
    private val deadModels: MutableSet<String> = mutableSetOf()

    internal fun resolveExplicitModelOverride(): String? {
        return envLookup("GEMINI_MODEL")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun resolveApiKey(): String? {
        return envLookup("GEMINI_API_KEY")
    }

    internal suspend fun getCandidateModels(
        apiKey: String,
        forceRefresh: Boolean = false
    ): List<String> {
        val explicitOverride = resolveExplicitModelOverride()
        val now = clockMs()
        val (currentCached, deadSnapshot) = modelCacheMutex.withLock {
            val cached = if (!forceRefresh &&
                cachedModels.isNotEmpty() &&
                (now - cacheUpdatedAtMs) < MODEL_CACHE_TTL_MS
            ) {
                cachedModels
            } else {
                null
            }
            cached to deadModels.toSet()
        }

        if (currentCached != null) {
            return filterDeadAndDeprecated(prioritizeExplicitOverride(currentCached, explicitOverride), deadSnapshot)
        }

        val discovered = discoverModelsFromApi(apiKey)
        val ranked = if (discovered.isNotEmpty()) {
            rankDiscoveredModels(discovered)
        } else {
            emptyList()
        }

        if (ranked.isNotEmpty()) {
            modelCacheMutex.withLock {
                cachedModels = ranked
                cacheUpdatedAtMs = clockMs()
            }
            logger.info("Discovered {} eligible Gemini models: {}", ranked.size, ranked.joinToString(", "))
            return filterDeadAndDeprecated(prioritizeExplicitOverride(ranked, explicitOverride), deadSnapshot)
        }

        // Only if discovery itself fails, retain prior cached models or explicit override (no hardcoded model lists)
        val fallback = modelCacheMutex.withLock { cachedModels }
        return filterDeadAndDeprecated(prioritizeExplicitOverride(fallback, explicitOverride), deadSnapshot)
    }

    private suspend fun discoverModelsFromApi(apiKey: String): List<GeminiModelInfo> {
        val collected = mutableListOf<GeminiModelInfo>()
        var pageToken: String? = null
        var pageCount = 0

        try {
            do {
                pageCount++
                val listUrl = buildString {
                    append("$apiBaseUrl/v1beta/models?key=")
                    append(apiKey)
                    if (!pageToken.isNullOrBlank()) {
                        append("&pageToken=")
                        append(pageToken)
                    }
                }
                val response = client.get(listUrl) {
                    timeout {
                        requestTimeoutMillis = 7_000L
                        connectTimeoutMillis = 5_000L
                        socketTimeoutMillis = 7_000L
                    }
                }
                if (!response.status.isSuccess()) {
                    val body = response.bodyAsText()
                    logger.error(
                        "Gemini model discovery failed [status={} {}]: {}",
                        response.status.value,
                        response.status.description,
                        body
                    )
                    break
                }
                val payload = json.decodeFromString<GeminiModelListResponse>(response.bodyAsText())
                collected.addAll(payload.models)
                pageToken = payload.nextPageToken?.takeIf { it.isNotBlank() }
            } while (pageToken != null && pageCount < 5)
        } catch (e: Exception) {
            logger.warn("Gemini model discovery request failed: {}", e.message)
        }

        return collected
    }

    internal fun rankDiscoveredModels(models: List<GeminiModelInfo>): List<String> {
        return models
            .asSequence()
            .filter { model ->
                model.supportedGenerationMethods.any { it.equals("generateContent", ignoreCase = true) }
            }
            .map { model -> model.name.removePrefix("models/").trim() }
            .filter { id ->
                val lower = id.lowercase()
                id.isNotBlank() &&
                    lower.contains("gemini") &&
                    lower !in DEPRECATED_SKIPPED_MODELS &&
                    EXCLUDED_KEYWORDS.none { excluded -> lower.contains(excluded) }
            }
            .distinct()
            .sortedWith(modelPreferenceComparator())
            .toList()
    }

    private fun filterDeadAndDeprecated(
        models: List<String>,
        deadSnapshot: Set<String>
    ): List<String> {
        return models.filter { model ->
            val lower = model.lowercase()
            lower !in DEPRECATED_SKIPPED_MODELS && lower !in deadSnapshot
        }
    }

    private fun prioritizeExplicitOverride(
        rankedModels: List<String>,
        explicitOverride: String?
    ): List<String> {
        if (explicitOverride.isNullOrBlank()) return rankedModels
        return (listOf(explicitOverride) + rankedModels).distinct()
    }

    private fun modelPreferenceComparator(): Comparator<String> = Comparator { a, b ->
        val prefA = PREFERRED_FRONT_MODELS.indexOf(a.lowercase())
        val prefB = PREFERRED_FRONT_MODELS.indexOf(b.lowercase())
        if (prefA >= 0 || prefB >= 0) {
            return@Comparator when {
                prefA >= 0 && prefB >= 0 -> prefA.compareTo(prefB)
                prefA >= 0 -> -1
                else -> 1
            }
        }

        val tierA = modelTier(a)
        val tierB = modelTier(b)
        if (tierA != tierB) return@Comparator tierA.compareTo(tierB)

        val verA = parseVersionTuple(a)
        val verB = parseVersionTuple(b)
        for (i in 0 until 3) {
            if (verA[i] != verB[i]) {
                return@Comparator verB[i].compareTo(verA[i]) // Newest version first
            }
        }

        val stableA = isStableModelId(a)
        val stableB = isStableModelId(b)
        if (stableA != stableB) return@Comparator if (stableA) -1 else 1

        a.compareTo(b)
    }

    private fun modelTier(id: String): Int {
        val lower = id.lowercase()
        val isFlash = lower.contains("flash")
        val isLite = lower.contains("lite")
        val isExpOrPreview = lower.contains("-exp") || lower.contains("preview") || lower.contains("thinking")
        return when {
            isFlash && !isLite && !isExpOrPreview -> 0 // Active stable Flash (newest -> oldest)
            isFlash && isLite && !isExpOrPreview -> 1  // Active stable Flash-Lite
            isFlash && !isLite -> 2                    // Preview/exp Flash
            isFlash -> 3                               // Preview/exp Flash-Lite
            else -> 4                                  // Pro / other text models as fallback
        }
    }

    private fun parseVersionTuple(id: String): IntArray {
        val match = VERSION_REGEX.find(id.lowercase()) ?: return intArrayOf(0, 0, 0)
        val major = match.groupValues[1].toIntOrNull() ?: 0
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        val patch = match.groupValues[3].toIntOrNull() ?: 0
        return intArrayOf(major, minor, patch)
    }

    private fun isStableModelId(id: String): Boolean {
        val lower = id.lowercase()
        return !lower.contains("exp") && !lower.contains("preview") && !lower.contains("thinking")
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

        val requestStartedAtMs = clockMs()
        val initialCandidates = getCandidateModels(apiKey, forceRefresh = false)
        val attemptedModels = mutableSetOf<String>()
        val errorDetails = mutableListOf<String>()
        var lastError: Exception? = null
        var sawNotFound = false
        var responseJsonString: String? = null

        suspend fun tryCandidates(candidates: List<String>) {
            for (model in candidates) {
                if (attemptedModels.size >= MAX_MODELS_PER_REQUEST) {
                    logger.info("Reached MAX_MODELS_PER_REQUEST ({}), stopping failover loop", MAX_MODELS_PER_REQUEST)
                    break
                }
                val remainingBudgetMs = TOTAL_AI_BUDGET_MS - (clockMs() - requestStartedAtMs)
                if (remainingBudgetMs <= 1_500L) {
                    logger.warn("Reached TOTAL_AI_BUDGET_MS ({}ms), stopping failover loop early", TOTAL_AI_BUDGET_MS)
                    break
                }
                if (!attemptedModels.add(model)) continue
                val callTimeoutMs = minOf(PER_MODEL_TIMEOUT_MS, remainingBudgetMs)
                val connectTimeoutMs = minOf(5_000L, callTimeoutMs)
                val endpointUrl = "$apiBaseUrl/v1beta/models/$model:generateContent"
                logger.info("Calling Gemini API: POST {} (model={}, timeout={}ms)", endpointUrl, model, callTimeoutMs)

                try {
                    val response = client.post(endpointUrl) {
                        timeout {
                            requestTimeoutMillis = callTimeoutMs
                            connectTimeoutMillis = connectTimeoutMs
                            socketTimeoutMillis = callTimeoutMs
                        }
                        header("x-goog-api-key", apiKey)
                        contentType(ContentType.Application.Json)
                        setBody(requestPayload)
                    }

                    if (response.status.isSuccess()) {
                        responseJsonString = response.bodyAsText()
                        logger.info("Successfully received Gemini response from model: {}", model)
                        return
                    }

                    val errorBody = response.bodyAsText()
                    if (response.status == HttpStatusCode.NotFound) {
                        sawNotFound = true
                        modelCacheMutex.withLock {
                            deadModels.add(model.lowercase())
                        }
                        logger.warn("Marked Gemini model '{}' as dead (404) so future requests skip it", model)
                    }
                    logger.error(
                        "Gemini API non-200 error [model={}, url={}, status={} {}]: {}",
                        model,
                        endpointUrl,
                        response.status.value,
                        response.status.description,
                        errorBody
                    )
                    val summary = "$model -> ${response.status.value} ${response.status.description}: ${errorBody.take(250)}"
                    errorDetails.add(summary)
                    lastError = AppException.Internal("Gemini API error ($summary)")

                    // Advance on 404, 429, 503 (or any other 5xx / transient error)
                    if (response.status.value !in RETRYABLE_OR_UNAVAILABLE_STATUSES && response.status.value < 500) {
                        // Still continue trying other candidates if 400 was model-specific (e.g. responseMimeType unsupported)
                        continue
                    }
                } catch (e: Exception) {
                    logger.warn("Gemini API request failed [model={}, error={}]: {}", model, e::class.simpleName, e.message)
                    errorDetails.add("$model -> ${e::class.simpleName}: ${e.message}")
                    lastError = e
                }
            }
        }

        tryCandidates(initialCandidates)

        // If all cached candidates failed and we encountered a 404, force-refresh discovery once if budget & retries allow
        val remainingAfterFirstPass = TOTAL_AI_BUDGET_MS - (clockMs() - requestStartedAtMs)
        if (responseJsonString == null && sawNotFound && attemptedModels.size < MAX_MODELS_PER_REQUEST && remainingAfterFirstPass > 3_000L) {
            logger.warn("All cached Gemini candidates failed with 404 encountered; refreshing model discovery cache...")
            val refreshedCandidates = getCandidateModels(apiKey, forceRefresh = true)
            tryCandidates(refreshedCandidates)
        }

        if (responseJsonString == null) {
            val combinedErrors = errorDetails.joinToString(" | ").ifBlank {
                lastError?.message ?: "Unable to discover or reach any eligible Gemini models"
            }
            throw AppException.Internal(
                "Failed to communicate with AI parsing service: $combinedErrors",
                cause = lastError
            )
        }

        val rawResponseJson = checkNotNull(responseJsonString)

        return try {
            val root = json.parseToJsonElement(rawResponseJson).jsonObject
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

    companion object {
        internal const val MODEL_CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
        internal const val PER_MODEL_TIMEOUT_MS = 9_000L // 8s-10s fast failover per model
        internal const val MAX_MODELS_PER_REQUEST = 3
        internal const val TOTAL_AI_BUDGET_MS = 22_000L // finishes cleanly under client timeout

        private val DEPRECATED_SKIPPED_MODELS = setOf(
            "gemini-2.5-flash"
        )

        private val PREFERRED_FRONT_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash"
        )

        private val EXCLUDED_KEYWORDS = listOf(
            "tts",
            "image",
            "live",
            "transcribe",
            "audio",
            "embedding",
            "robotics",
            "computer-use",
            "deep-research",
            "nano-banana"
        )

        private val RETRYABLE_OR_UNAVAILABLE_STATUSES = setOf(404, 429, 503)
        private val VERSION_REGEX = Regex("""gemini-(\d+)(?:\.(\d+))?(?:\.(\d+))?""")
    }
}
