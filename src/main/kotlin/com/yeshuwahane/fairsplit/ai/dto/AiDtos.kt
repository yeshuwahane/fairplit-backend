package com.yeshuwahane.fairsplit.ai.dto

import kotlinx.serialization.Serializable

@Serializable
data class AiParseExpenseRequest(
    val rawText: String? = null,
    val sourceType: String = "RECEIPT", // "RECEIPT" | "VOICE"
    val promptText: String? = null,
    val imageBase64: String? = null,
    val mimeType: String? = null,
    val memberNames: List<String> = emptyList()
)

@Serializable
data class AiSplitItemDto(
    val memberName: String,
    val amountPaise: Long
)

@Serializable
data class AiParseExpenseResponse(
    val description: String,
    val totalAmountPaise: Long,
    val paidByName: String? = null,
    val splits: List<AiSplitItemDto> = emptyList()
)
