package com.yeshuwahane.fairsplit.config

import io.ktor.server.config.*

data class StorageConfig(
    val supabaseUrl: String = "",
    val supabaseServiceRoleKey: String = "",
    val supabaseBucket: String = "fairsplit-media",
    val uploadDir: String = "uploads"
) {
    val isSupabaseConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && supabaseServiceRoleKey.isNotBlank() && supabaseBucket.isNotBlank()

    companion object {
        fun fromConfig(config: ApplicationConfig): StorageConfig {
            val supabaseUrl = EnvResolver.get("SUPABASE_URL")
                ?.trimEnd('/')
                ?: config.propertyOrNull("storage.supabaseUrl")?.getString()?.trimEnd('/')
                ?: ""
            val supabaseKey = EnvResolver.get("SUPABASE_SERVICE_ROLE_KEY")
                ?: config.propertyOrNull("storage.supabaseServiceRoleKey")?.getString()
                ?: ""
            val supabaseBucket = EnvResolver.get("SUPABASE_BUCKET")
                ?: config.propertyOrNull("storage.supabaseBucket")?.getString()
                ?: "fairsplit-media"
            val uploadDir = EnvResolver.get("UPLOAD_DIRECTORY")
                ?: EnvResolver.get("UPLOAD_DIR")
                ?: config.propertyOrNull("storage.uploadDir")?.getString()
                ?: "uploads"

            return StorageConfig(
                supabaseUrl = supabaseUrl,
                supabaseServiceRoleKey = supabaseKey,
                supabaseBucket = supabaseBucket,
                uploadDir = uploadDir
            )
        }
    }
}
