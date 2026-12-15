package com.yeshuwahane.fairsplit.config

import java.io.File
import java.util.Properties

/**
 * Resolves configuration values from process environment variables first (Render/cloud),
 * then JVM system properties, then local.properties for local development.
 * Placeholder values starting with "PASTE_" are treated as unset.
 */
object EnvResolver {
    private val localProperties: Properties by lazy {
        val props = Properties()
        val file = File("local.properties")
        if (file.exists() && file.isFile) {
            try {
                file.inputStream().use { props.load(it) }
            } catch (_: Exception) {}
        }
        props
    }

    fun get(key: String): String? {
        val env = System.getenv(key)?.trim()
        if (!env.isNullOrBlank() && !isPlaceholder(env)) return env

        val sysProp = System.getProperty(key)?.trim()
        if (!sysProp.isNullOrBlank() && !isPlaceholder(sysProp)) return sysProp

        val local = localProperties.getProperty(key)?.trim()
        if (!local.isNullOrBlank() && !isPlaceholder(local)) return local

        return null
    }

    private fun isPlaceholder(value: String): Boolean =
        value.startsWith("PASTE_", ignoreCase = true)
}
