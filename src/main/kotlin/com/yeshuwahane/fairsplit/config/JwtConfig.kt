package com.yeshuwahane.fairsplit.config

import io.ktor.server.config.*

data class JwtConfig(
    val secret: String = DEV_PLACEHOLDER_SECRET,
    val issuer: String = "fairsplit",
    val audience: String = "fairsplit-api",
    val accessTtlDays: Long = 30,
    val refreshTtlDays: Long = 90
) {
    fun isDefaultOrWeakSecret(): Boolean =
        secret.isBlank() ||
            secret.length < 32 ||
            secret == DEV_PLACEHOLDER_SECRET ||
            secret == "fairsplit-development-secret-key-32-chars-minimum"

    companion object {
        const val DEV_PLACEHOLDER_SECRET = "change-me-in-production-long-secret-key-32-chars-min"

        fun fromConfig(config: ApplicationConfig): JwtConfig {
            val secret = System.getenv("JWT_SECRET")?.takeIf { it.isNotBlank() }
                ?: config.propertyOrNull("jwt.secret")?.getString()
                ?: DEV_PLACEHOLDER_SECRET
            val issuer = config.propertyOrNull("jwt.issuer")?.getString() ?: "fairsplit"
            val audience = config.propertyOrNull("jwt.audience")?.getString() ?: "fairsplit-api"
            val accessTtl = config.propertyOrNull("jwt.accessTtlDays")?.getString()?.toLongOrNull() ?: 30L
            val refreshTtl = config.propertyOrNull("jwt.refreshTtlDays")?.getString()?.toLongOrNull() ?: 90L
            return JwtConfig(
                secret = secret,
                issuer = issuer,
                audience = audience,
                accessTtlDays = accessTtl,
                refreshTtlDays = refreshTtl
            )
        }
    }
}
