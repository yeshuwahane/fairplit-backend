package com.yeshuwahane.fairsplit.sync.service

import com.yeshuwahane.fairsplit.common.error.AppException
import com.yeshuwahane.fairsplit.common.error.ErrorCode
import com.yeshuwahane.fairsplit.config.StorageConfig
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import org.slf4j.LoggerFactory
import java.io.File
import java.util.UUID

data class SupabaseUploadResult(
    val publicUrl: String,
    val fileName: String
)

class SupabaseStorageService(
    private val storageConfig: StorageConfig,
    private val client: HttpClient = HttpClient(CIO) {
        install(HttpTimeout) {
            connectTimeoutMillis = 20_000L
            requestTimeoutMillis = 60_000L
            socketTimeoutMillis = 60_000L
        }
    }
) {
    private val logger = LoggerFactory.getLogger(SupabaseStorageService::class.java)

    suspend fun uploadImage(
        bytes: ByteArray,
        originalFileName: String,
        mimeType: String = "image/jpeg",
        folder: String = "receipts"
    ): SupabaseUploadResult {
        if (!storageConfig.isSupabaseConfigured) {
            throw AppException.ServiceUnavailable(
                message = "Supabase Storage is not configured (set SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, SUPABASE_BUCKET)",
                code = ErrorCode.INTERNAL_ERROR
            )
        }

        if (bytes.size > 15 * 1024 * 1024) {
            throw AppException.Validation(
                message = "Image exceeds 15MB limit",
                code = ErrorCode.VALIDATION_ERROR
            )
        }

        val rawExt = File(originalFileName).name
            .substringAfterLast('.', "jpg")
            .lowercase()
            .filter { it.isLetterOrDigit() }
        val safeExt = when (rawExt) {
            "png", "webp", "gif", "jpg" -> rawExt
            "jpeg" -> "jpg"
            else -> "jpg"
        }

        val safeFolder = folder.trim().lowercase()
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .ifBlank { "receipts" }

        val objectName = "${UUID.randomUUID()}.$safeExt"
        val objectPath = "$safeFolder/$objectName"
        val uploadUrl = "${storageConfig.supabaseUrl}/storage/v1/object/${storageConfig.supabaseBucket}/$objectPath"
        val publicUrl = "${storageConfig.supabaseUrl}/storage/v1/object/public/${storageConfig.supabaseBucket}/$objectPath"

        val resolvedContentType = when (safeExt) {
            "png" -> ContentType.Image.PNG
            "gif" -> ContentType.Image.GIF
            "webp" -> ContentType.parse("image/webp")
            else -> ContentType.Image.JPEG
        }

        val response = client.post(uploadUrl) {
            header(HttpHeaders.Authorization, "Bearer ${storageConfig.supabaseServiceRoleKey}")
            header("apikey", storageConfig.supabaseServiceRoleKey)
            header("x-upsert", "true")
            contentType(resolvedContentType)
            setBody(bytes)
        }

        if (!response.status.isSuccess()) {
            val errText = try { response.bodyAsText() } catch (_: Exception) { "" }
            logger.error("Supabase Storage upload failed ({}): {}", response.status.value, errText)
            throw AppException.Internal("Failed to upload image to Supabase Storage (${response.status.value})")
        }

        logger.info("Uploaded image to Supabase Storage bucket={} path={}", storageConfig.supabaseBucket, objectPath)
        return SupabaseUploadResult(publicUrl = publicUrl, fileName = objectName)
    }
}
