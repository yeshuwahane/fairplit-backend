# FairSplit — Ktor Backend Architecture Blueprint & Starter Guide

A production-ready Ktor + Exposed + PostgreSQL + Koin backend blueprint extracted directly from the FairSplit backend repository (`build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `Dockerfile`, `src/main/resources/application.conf`, and `src/main/kotlin`).

---

## 1. Exact Backend Tech Stack & Gradle Setup

### 1.1 Libraries, Plugins & Versions

Sources: [`gradle/libs.versions.toml`](gradle/libs.versions.toml), [`settings.gradle.kts`](settings.gradle.kts), [`build.gradle.kts`](build.gradle.kts)

| Layer | Library / Plugin | Version | Artifact / Coordinate |
|---|---|---|---|
| Language & Toolchain | Kotlin JVM + Serialization | `2.4.0` (JVM Toolchain `21`) | `org.jetbrains.kotlin.jvm`, `org.jetbrains.kotlin.plugin.serialization` |
| Ktor Catalog / BOM | Ktor Version Catalog (`ktorLibs`) | `3.6.0` | `io.ktor:ktor-version-catalog:3.6.0` |
| HTTP Server | `ktor-server-core`, `ktor-server-netty`, `ktor-server-config-yaml`, `ktor-server-call-logging`, `ktor-server-status-pages`, `ktor-server-auth`, `ktor-server-websockets`, `ktor-server-content-negotiation` | `3.6.0` (via `ktorLibs`) | `io.ktor:ktor-server-*` |
| External HTTP Client | `ktor-client-core`, `ktor-client-cio`, `ktor-client-content-negotiation` | `3.6.0` (via `ktorLibs`) | `io.ktor:ktor-client-*` |
| Serialization | `ktor-serialization-kotlinx-json` | `3.6.0` (via `ktorLibs`) | `io.ktor:ktor-serialization-kotlinx-json` |
| Database ORM | `exposed-core`, `exposed-jdbc`, `exposed-java-time` | `0.58.0` | `org.jetbrains.exposed:exposed-*` |
| Connection Pool | `HikariCP` | `5.1.0` | `com.zaxxer:HikariCP:5.1.0` |
| Database Drivers | `postgresql` (prod), `h2` (dev fallback) | `42.7.4` / `2.3.232` | `org.postgresql:postgresql`, `com.h2database:h2` |
| Migrations | `flyway-core`, `flyway-database-postgresql` | `10.20.0` | `org.flywaydb:flyway-*` |
| Dependency Injection | `koin-ktor`, `koin-logger-slf4j` | `4.0.2` | `io.insert-koin:koin-*` |
| JWT Auth | `jjwt-api`, `jjwt-impl`, `jjwt-jackson` | `0.12.6` | `io.jsonwebtoken:jjwt-*` |
| Logging | `logback-classic` | `1.5.37` | `ch.qos.logback:logback-classic:1.5.37` |
| Testing | `kotlin("test")`, `ktor-server-test-host`, `testcontainers`, `testcontainers:postgresql` | `2.4.0` / `3.6.0` / `1.20.4` | `org.testcontainers:*`, `ktorLibs.server.testHost` |

> Note: CORS is not installed in `Application.kt` (mobile native clients connect directly without browser CORS preflight). Add `io.ktor:ktor-server-cors` only if a web frontend is added.

---

### 1.2 Full `settings.gradle.kts`, `gradle/libs.versions.toml`, and `build.gradle.kts`

#### `settings.gradle.kts`
```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    versionCatalogs {
        create("ktorLibs").from("io.ktor:ktor-version-catalog:3.6.0")
    }
}

rootProject.name = "Fair Split"
```

#### `gradle/libs.versions.toml`
```toml
[versions]
kotlin = "2.4.0"
logback = "1.5.37"
exposed = "0.58.0"
hikaricp = "5.1.0"
postgresql = "42.7.4"
flyway = "10.20.0"
h2 = "2.3.232"
koin = "4.0.2"
jjwt = "0.12.6"
testcontainers = "1.20.4"

[libraries]
logback-classic = { module = "ch.qos.logback:logback-classic", version.ref = "logback" }

# Database
exposed-core = { module = "org.jetbrains.exposed:exposed-core", version.ref = "exposed" }
exposed-jdbc = { module = "org.jetbrains.exposed:exposed-jdbc", version.ref = "exposed" }
exposed-java-time = { module = "org.jetbrains.exposed:exposed-java-time", version.ref = "exposed" }
hikaricp = { module = "com.zaxxer:HikariCP", version.ref = "hikaricp" }
postgresql = { module = "org.postgresql:postgresql", version.ref = "postgresql" }
h2 = { module = "com.h2database:h2", version.ref = "h2" }
flyway-core = { module = "org.flywaydb:flyway-core", version.ref = "flyway" }
flyway-postgres = { module = "org.flywaydb:flyway-database-postgresql", version.ref = "flyway" }

# DI
koin-ktor = { module = "io.insert-koin:koin-ktor", version.ref = "koin" }
koin-logger-slf4j = { module = "io.insert-koin:koin-logger-slf4j", version.ref = "koin" }

# JWT
jjwt-api = { module = "io.jsonwebtoken:jjwt-api", version.ref = "jjwt" }
jjwt-impl = { module = "io.jsonwebtoken:jjwt-impl", version.ref = "jjwt" }
jjwt-jackson = { module = "io.jsonwebtoken:jjwt-jackson", version.ref = "jjwt" }

# Testcontainers
testcontainers-core = { module = "org.testcontainers:testcontainers", version.ref = "testcontainers" }
testcontainers-postgresql = { module = "org.testcontainers:postgresql", version.ref = "testcontainers" }

[plugins]
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
kotlin-multiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
```

#### `build.gradle.kts`
```kotlin
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(ktorLibs.plugins.ktor)
}

group = "com.yeshuwahane.fairsplit"
version = "1.0.0-SNAPSHOT"

application {
    mainClass.set("io.ktor.server.netty.EngineMain")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Ktor Server Core & Plugins
    implementation(ktorLibs.server.core)
    implementation(ktorLibs.server.netty)
    implementation(ktorLibs.server.config.yaml)
    implementation(ktorLibs.server.contentNegotiation)
    implementation(ktorLibs.serialization.kotlinx.json)
    implementation(ktorLibs.server.callLogging)
    implementation(ktorLibs.server.statusPages)
    implementation(ktorLibs.server.auth)
    implementation(ktorLibs.server.websockets)

    // Ktor Client for external integrations (Gemini AI)
    implementation(ktorLibs.client.core)
    implementation(ktorLibs.client.cio)
    implementation(ktorLibs.client.contentNegotiation)

    // Logging
    implementation(libs.logback.classic)

    // Database & Migrations
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.exposed.java.time)
    implementation(libs.hikaricp)
    implementation(libs.postgresql)
    implementation(libs.h2)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgres)

    // Koin DI
    implementation(libs.koin.ktor)
    implementation(libs.koin.logger.slf4j)

    // JWT
    implementation(libs.jjwt.api)
    runtimeOnly(libs.jjwt.impl)
    runtimeOnly(libs.jjwt.jackson)

    // Testing
    testImplementation(kotlin("test"))
    testImplementation(ktorLibs.server.testHost)
    testImplementation(libs.testcontainers.core)
    testImplementation(libs.testcontainers.postgresql)
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
    archiveFileName.set("fairsplit-backend.jar")
}
```

---

### 1.3 Deployment & Configuration (`Dockerfile`, `application.conf`, `logback.xml`)

> Railway deploys directly from the multi-stage `Dockerfile` (no separate `railway.toml` or `Procfile` is needed).

#### `Dockerfile`
```dockerfile
# Stage 1: Build fat JAR
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app

COPY gradle/ gradle/
COPY gradlew gradlew
COPY gradle.properties gradle.properties
COPY build.gradle.kts build.gradle.kts
COPY settings.gradle.kts settings.gradle.kts

RUN chmod +x ./gradlew
RUN ./gradlew --no-daemon dependencies || true

COPY src/ src/
RUN ./gradlew --no-daemon buildFatJar

# Stage 2: Production JRE runtime
FROM eclipse-temurin:21-jre
WORKDIR /app

RUN groupadd -r fairsplit && useradd -r -g fairsplit fairsplit && \
    mkdir -p /app/data /app/uploads && \
    chown -R fairsplit:fairsplit /app

COPY --from=build --chown=fairsplit:fairsplit /app/build/libs/fairsplit-backend.jar /app/app.jar

USER fairsplit

ENV PORT=8080
ENV HOST=0.0.0.0
ENV APP_ENV=prod

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
  CMD java -version || exit 1

ENTRYPOINT ["java", "-XX:+UseG1GC", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
```

#### `src/main/resources/application.conf` & Environment Variables
```hocon
ktor {
    deployment {
        port = 8080
        port = ${?PORT}
        host = "0.0.0.0"
        host = ${?HOST}
    }
    application {
        modules = [ com.yeshuwahane.fairsplit.ApplicationKt.module ]
    }
}

app {
    environment = "dev"
    environment = ${?APP_ENV}
}

database {
    url = ""
    url = ${?DATABASE_URL}
    user = ""
    user = ${?DATABASE_USER}
    password = ""
    password = ${?DATABASE_PASSWORD}
    maxPoolSize = 10
    maxPoolSize = ${?DATABASE_MAX_POOL_SIZE}
}

jwt {
    secret = "fairsplit-development-secret-key-32-chars-minimum"
    secret = ${?JWT_SECRET}
    issuer = "fairsplit"
    issuer = ${?JWT_ISSUER}
    audience = "fairsplit-api"
    audience = ${?JWT_AUDIENCE}
    accessTtlDays = 30
    accessTtlDays = ${?JWT_ACCESS_TTL_DAYS}
    refreshTtlDays = 90
    refreshTtlDays = ${?JWT_REFRESH_TTL_DAYS}
}

storage {
    uploadDir = "uploads"
    uploadDir = ${?UPLOAD_DIRECTORY}
    uploadDir = ${?UPLOAD_DIR}
}
```

Additional runtime environment variables read directly in services:
- `GEMINI_API_KEY` (required for `/api/v1/ai/parse-expense`)
- `GEMINI_MODEL` (optional override, defaults to `"gemini-3.5-flash-lite"` with model fallback chain)

---

## 2. Package & Modular Clean Architecture Directory Structure

Root package: `com.yeshuwahane.fairsplit`

```text
Fair Split/
├── build.gradle.kts, settings.gradle.kts, Dockerfile
├── gradle/libs.versions.toml
└── src/
    ├── main/
    │   ├── resources/
    │   │   ├── application.conf                 # HOCON config with ${?ENV_VAR} overrides
    │   │   ├── logback.xml                      # Console STDOUT logger pattern
    │   │   └── db/migration/                    # Flyway SQL migrations (V1..V10)
    │   └── kotlin/com/yeshuwahane/fairsplit/
    │       ├── Application.kt                   # Ktor EngineMain entry + plugins + route mounting
    │       ├── di/AppModule.kt                  # Koin module wiring configs, DB, repos, services, AI, WS
    │       ├── config/                          # Typed HOCON config wrappers (*Config.kt)
    │       │   ├── AppConfig.kt
    │       │   ├── DatabaseConfig.kt            # Parses postgres://, postgresql://, jdbc:postgresql://, H2 fallback
    │       │   ├── JwtConfig.kt
    │       │   └── StorageConfig.kt
    │       ├── infrastructure/
    │       │   ├── auth/                        # JWT provider, Ktor bearer AuthPlugin, FairSplitPrincipal
    │       │   └── database/                    # DatabaseFactory (HikariCP), DbTransaction (dbQuery), FlywayRunner
    │       ├── common/
    │       │   ├── api/                         # ApiResponse<T>, ApiError envelopes
    │       │   ├── error/                       # AppException sealed hierarchy, ErrorCode enum, StatusPagesConfig
    │       │   ├── logging/SafeLogger.kt        # Sensitive data masking logger helpers
    │       │   ├── money/Money.kt               # Integer minor-unit (paise) math
    │       │   ├── pagination/Pagination.kt
    │       │   └── validation/Validators.kt
    │       ├── plugins/HealthRoutes.kt          # GET /health
    │       ├── auth/                            # Phone OTP + Google/refresh auth feature slice
    │       │   ├── dto/, model/, table/, repository/, service/, route/, util/
    │       ├── user/                            # User profile feature slice
    │       │   ├── dto/, model/, table/, repository/, service/, route/
    │       ├── data/
    │       │   ├── table/DomainTables.kt        # Exposed Tables (Epics, Expenses, Splits, Settlements, Devices, Idempotency)
    │       │   └── repository/DomainRepositoriesImpl.kt
    │       ├── domain/
    │       │   ├── model/DomainModels.kt
    │       │   ├── repository/DomainRepositories.kt
    │       │   └── service/                     # DomainServices, BalanceCalculator, DebtSimplificationEngine, IdempotencyService
    │       ├── sync/route/SyncRoutes.kt         # Offline-first mobile sync REST API (/api/v1/sync/*)
    │       ├── realtime/
    │       │   ├── model/RealtimeEvent.kt
    │       │   ├── broadcaster/EpicRealtimeBroadcaster.kt
    │       │   └── route/RealtimeRoutes.kt      # WebSocket rooms (/api/v1/ws/epics/{epicId})
    │       └── ai/                              # Gemini AI proxy feature slice
    │           ├── dto/AiDtos.kt
    │           ├── service/GeminiAiService.kt
    │           └── route/AiRoutes.kt
    └── test/kotlin/com/yeshuwahane/fairsplit/   # Ktor testApplication + Testcontainers PostgreSQL suite
```

### Layering & Naming Conventions
- **Flow**: `Route` (HTTP/WS parsing + auth principal + DTO mapping) → `Service` (business invariants + `dbQuery` transaction + domain events) → `Repository` (interface in `domain/repository/`, Exposed SQL in `data/repository/` or `<feature>/repository/`) → `Table` (`*Table` Exposed objects).
- **Package-by-Feature + Shared Core**:
  - Cross-cutting concerns live in `config/`, `infrastructure/`, `common/`, and `di/`.
  - Feature slices (`auth`, `user`, `ai`, `realtime`) group their own `dto/`, `model/`, `table/`, `repository/`, `service/`, `route/`.
  - Routes mount both `/api/v1/...` and unprefixed `/...` via nested `fun Route.<feature>Endpoints()` builders for backward compatibility.

---

## 3. Core Server Plugins, Database & Reusable Patterns (Verbatim Code)

### 3.1 `Application.kt` & Plugin Configuration

Source: [`Application.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/Application.kt)

```kotlin
fun main(args: Array<String>) {
    EngineMain.main(args)
}

fun Application.module() {
    val logger = LoggerFactory.getLogger("com.yeshuwahane.fairsplit.Application")

    // 1. Koin DI
    install(Koin) {
        slf4jLogger()
        modules(appModule(environment.config))
    }

    val appConfig = get<AppConfig>()
    get<DatabaseFactory>() // Eagerly initialized via Koin single { DatabaseFactory(get()).init() }
    val jwtProvider = get<JwtProvider>()

    logger.info("Initializing FairSplit Backend [Environment: {}]", appConfig.environment)

    // 2. Global Exception Handling
    configureStatusPages()

    // 3. JSON Serialization
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = true
            isLenient = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        })
    }

    // 4. Request Logging
    install(CallLogging)

    // 5. WebSockets
    install(io.ktor.server.websocket.WebSockets) {
        pingPeriodMillis = 15_000L
        timeoutMillis = 30_000L
        maxFrameSize = Long.MAX_VALUE
        masking = false
    }

    // 6. JWT Bearer Authentication
    configureAuthPlugin(jwtProvider)

    // 7. Register Feature Routes
    configureHealthRoutes()
    configureAuthRoutes(get(), get(), appConfig, get(), get())
    configureUserRoutes(get())
    configureAiRoutes(get())
    configureRealtimeRoutes(get(), get(), jwtProvider)
    configureSyncRoutes(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get())
}
```

#### `StatusPagesConfig.kt` & `ApiResponse.kt`
Sources: [`StatusPagesConfig.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/common/error/StatusPagesConfig.kt), [`ApiResponse.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/common/api/ApiResponse.kt)

```kotlin
fun Application.configureStatusPages() {
    val logger = LoggerFactory.getLogger("com.yeshuwahane.fairsplit.StatusPages")

    install(StatusPages) {
        exception<AppException> { call, cause ->
            val correlationId = call.request.headers["X-Correlation-Id"] ?: UUID.randomUUID().toString()
            logger.warn("AppException [{}]: {} (code: {}, status: {})", correlationId, cause.message, cause.errorCode, cause.httpStatus)
            call.respond(
                cause.httpStatus,
                ApiResponse.error(
                    code = cause.errorCode.name,
                    message = cause.message,
                    details = cause.details,
                    correlationId = correlationId
                )
            )
        }

        exception<Throwable> { call, cause ->
            val correlationId = call.request.headers["X-Correlation-Id"] ?: UUID.randomUUID().toString()
            logger.error("Unhandled Exception [{}]: {}", correlationId, cause.message, cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiResponse.error(
                    code = ErrorCode.INTERNAL_ERROR.name,
                    message = "An unexpected error occurred. Please try again later.",
                    details = null,
                    correlationId = correlationId
                )
            )
        }
    }
}
```

```kotlin
@Serializable
data class ApiResponse<T>(
    val success: Boolean,
    val data: T? = null,
    val error: ApiError? = null,
    val timestamp: Long = System.currentTimeMillis()
) {
    companion object {
        fun <T> success(data: T): ApiResponse<T> = ApiResponse(success = true, data = data, error = null)

        fun error(code: String, message: String, details: String? = null, correlationId: String? = null): ApiResponse<Unit> =
            ApiResponse(success = false, data = null, error = ApiError(code, message, details, correlationId))
    }
}
```

---

### 3.2 `DatabaseFactory.kt`, `dbQuery`, `FlywayRunner` & Exposed Tables

Sources: [`DatabaseFactory.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/infrastructure/database/DatabaseFactory.kt), [`DbTransaction.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/infrastructure/database/DbTransaction.kt), [`DomainTables.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/data/table/DomainTables.kt)

- Uses **HikariCP** + **Flyway** migrations in PostgreSQL mode (`DATABASE_URL` set) and automatically falls back to **H2 in PostgreSQL compatibility mode** with `SchemaUtils.create(...)` for local dev / zero-config startup.
- `dbQuery { ... }` reuses an active Exposed transaction if nested across multiple services/repositories, or starts a `newSuspendedTransaction(Dispatchers.IO, db)`.

```kotlin
// DatabaseFactory.kt
class DatabaseFactory(private val config: DatabaseConfig) : Closeable {
    private val logger = LoggerFactory.getLogger(DatabaseFactory::class.java)
    private var dataSource: HikariDataSource? = null
    var database: Database? = null
        private set

    fun init(): DatabaseFactory {
        val isPostgres = config.isPostgreSql
        val hikariConfig = HikariConfig().apply {
            jdbcUrl = config.effectiveJdbcUrl
            if (config.effectiveUser.isNotBlank()) username = config.effectiveUser
            if (config.effectivePassword.isNotBlank()) password = config.effectivePassword
            maximumPoolSize = config.maxPoolSize
            minimumIdle = config.minIdle
            connectionTimeout = config.connectionTimeoutMs
            driverClassName = config.driverClassName
            isAutoCommit = false
            transactionIsolation = if (isPostgres) "TRANSACTION_REPEATABLE_READ" else "TRANSACTION_READ_COMMITTED"
            validate()
        }

        val ds = HikariDataSource(hikariConfig)
        dataSource = ds

        if (isPostgres) {
            FlywayRunner(ds).migrate()
        }

        database = Database.connect(ds)

        if (!isPostgres) {
            transaction(database!!) {
                SchemaUtils.create(
                    UsersTable, AuthIdentitiesTable, PhoneOtpChallengesTable, RefreshSessionsTable,
                    EpicsTable, EpicMembersTable, ExpensesTable, ExpenseSplitsTable,
                    SettlementsTable, ActivityLogsTable, UserDevicesTable, UserPreferencesTable, IdempotencyKeysTable
                )
            }
        }
        return this
    }

    override fun close() { dataSource?.close() }
}
```

```kotlin
// DbTransaction.kt
suspend fun <T> dbQuery(db: Database? = null, block: suspend Transaction.() -> T): T {
    val currentTx = TransactionManager.currentOrNull()
    return if (currentTx != null) {
        currentTx.block()
    } else {
        newSuspendedTransaction(Dispatchers.IO, db) {
            block()
        }
    }
}
```

```kotlin
// Exposed Table Pattern (DomainTables.kt)
object EpicsTable : Table("epics") {
    val id = uuid("id")
    val title = varchar("title", 255)
    val description = text("description").nullable()
    val iconUrl = text("icon_url").nullable()
    val createdBy = uuid("created_by").references(UsersTable.id, onDelete = ReferenceOption.RESTRICT)
    val currency = char("currency", 3).default("INR")
    val inviteCode = varchar("invite_code", 32).uniqueIndex()
    val createdAt = timestamp("created_at")
    val updatedAt = timestamp("updated_at")
    val deletedAt = timestamp("deleted_at").nullable()

    override val primaryKey = PrimaryKey(id)
}

object IdempotencyKeysTable : Table("idempotency_keys") {
    val id = uuid("id")
    val userId = uuid("user_id").references(UsersTable.id, onDelete = ReferenceOption.CASCADE)
    val key = varchar("key", 64)
    val endpoint = varchar("endpoint", 128)
    val requestHash = varchar("request_hash", 64)
    val responseStatus = integer("response_status")
    val responseBody = text("response_body")
    val createdAt = timestamp("created_at")
    val expiresAt = timestamp("expires_at")

    override val primaryKey = PrimaryKey(id)
    init { uniqueIndex(userId, key, endpoint) }
}
```

---

### 3.3 Reusable Feature Patterns

#### A. JWT Generation, Verification & Principal Extraction
Sources: [`JwtProvider.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/infrastructure/auth/JwtProvider.kt), [`AuthPlugin.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/infrastructure/auth/AuthPlugin.kt), [`UserRoutes.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/user/route/UserRoutes.kt)

```kotlin
// JwtProvider.kt
class JwtProvider(private val config: JwtConfig) {
    private val key: SecretKey by lazy {
        val secretBytes = config.secret.toByteArray(StandardCharsets.UTF_8)
        val validBytes = if (secretBytes.size < 32) secretBytes.copyOf(32) else secretBytes
        Keys.hmacShaKeyFor(validBytes)
    }

    fun createAccessToken(userId: UUID): String {
        val now = Instant.now()
        val expiry = now.plus(config.accessTtlDays, ChronoUnit.DAYS)
        return Jwts.builder()
            .subject(userId.toString())
            .issuer(config.issuer)
            .audience().add(config.audience).and()
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiry))
            .signWith(key)
            .compact()
    }

    fun verifyAccessToken(token: String): UUID {
        try {
            val claims: Claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(config.issuer)
                .build()
                .parseSignedClaims(token)
                .payload
            val subject = claims.subject ?: throw AppException.Unauthorized("JWT subject is missing", ErrorCode.INVALID_TOKEN)
            return UUID.fromString(subject)
        } catch (e: ExpiredJwtException) {
            throw AppException.Unauthorized("Access token has expired", ErrorCode.TOKEN_EXPIRED, cause = e)
        } catch (e: JwtException) {
            throw AppException.Unauthorized("Invalid access token: ${e.message}", ErrorCode.INVALID_TOKEN, cause = e)
        } catch (e: IllegalArgumentException) {
            throw AppException.Unauthorized("Invalid user UUID in token", ErrorCode.INVALID_TOKEN, cause = e)
        }
    }
}

// AuthPlugin.kt
data class FairSplitPrincipal(val userId: UUID)

fun Application.configureAuthPlugin(jwtProvider: JwtProvider) {
    install(Authentication) {
        bearer("auth-jwt") {
            authenticate { credential ->
                try {
                    FairSplitPrincipal(jwtProvider.verifyAccessToken(credential.token))
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}

// Route principal extraction helper pattern (UserRoutes.kt)
authenticate("auth-jwt") {
    get {
        val principal = call.principal<FairSplitPrincipal>()
            ?: return@get call.respond(HttpStatusCode.Unauthorized, ApiResponse.error("UNAUTHORIZED", "Not authenticated"))
        val profile = userService.getProfile(principal.userId)
        call.respond(HttpStatusCode.OK, ApiResponse.success(profile))
    }
}
```

#### B. Idempotent Offline-First Sync Pattern (`IdempotencyService` + `SyncRoutes`)
Sources: [`IdempotencyService.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/domain/service/IdempotencyService.kt), [`SyncRoutes.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/sync/route/SyncRoutes.kt)

```kotlin
// IdempotencyService.kt
class IdempotencyService(private val idempotencyRepository: IdempotencyRepository) {
    suspend fun <T> executeWithIdempotency(
        userId: UUID,
        key: String?,
        endpoint: String,
        requestBody: String,
        serializer: (T) -> String,
        deserializer: (String) -> T,
        operation: suspend () -> T
    ): Pair<T, Boolean> = dbQuery {
        if (key.isNullOrBlank()) return@dbQuery Pair(operation(), false)

        val cleanKey = key.trim()
        val requestHash = SecurityUtils.sha256(requestBody)

        val existing = idempotencyRepository.find(userId, cleanKey, endpoint)
        if (existing != null) {
            if (existing.requestHash != requestHash) {
                throw AppException.Validation(
                    "Idempotency key '$cleanKey' was previously used with a different request payload",
                    ErrorCode.VALIDATION_ERROR
                )
            }
            return@dbQuery Pair(deserializer(existing.responseBody), true)
        }

        val result = operation()
        try {
            idempotencyRepository.save(
                IdempotencyRecord(
                    id = UUID.randomUUID(),
                    userId = userId,
                    key = cleanKey,
                    endpoint = endpoint,
                    requestHash = requestHash,
                    responseStatus = 200,
                    responseBody = serializer(result),
                    createdAt = Instant.now(),
                    expiresAt = Instant.now().plus(24, ChronoUnit.HOURS)
                )
            )
        } catch (_: Exception) {}

        Pair(result, false)
    }
}
```

Natural-key deduplication & safe UUID path parsing in `SyncRoutes.kt`:
```kotlin
// Guard path UUID params cleanly (400 Bad Request instead of 500)
val epicId = try { UUID.fromString(idStr) } catch (_: Exception) {
    return@post call.respond(HttpStatusCode.BadRequest, ApiResponse.error("INVALID_ID", "Invalid epic ID"))
}

// Natural-key idempotency on POST /api/v1/sync/epics
val existingByCode = if (req.inviteCode.isNotBlank()) {
    try { epicService.getEpicByInviteCode(req.inviteCode) } catch (_: Exception) { null }
} else null
val existingById = if (req.id.isNotBlank()) {
    try { epicRepository.findById(parseOrGenerateUuid(req.id)) } catch (_: Exception) { null }
} else null
val existing = existingByCode ?: existingById
if (existing != null) {
    return@post call.respond(HttpStatusCode.OK, ApiResponse.success(buildSyncEpicDto(existing, callerId)))
}
```

#### C. Real-Time WebSocket Room Broadcaster Pattern
Sources: [`EpicRealtimeBroadcaster.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/realtime/broadcaster/EpicRealtimeBroadcaster.kt), [`RealtimeRoutes.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/realtime/route/RealtimeRoutes.kt)

- Uses `ConcurrentHashMap<UUID, MutableMap<WebSocketSession, UUID>>` + per-room `Mutex`.
- Authenticates JWT via `?token=...` query param or `Authorization: Bearer ...` header, verifies membership, sends `CONNECTED` handshake, and cleans up dead sessions on `publish(...)` *after* database commits succeed.

#### D. Ktor `HttpClient` External API Proxy (`GeminiAiService.kt`)
Source: [`GeminiAiService.kt`](src/main/kotlin/com/yeshuwahane/fairsplit/ai/service/GeminiAiService.kt)

```kotlin
class GeminiAiService(
    private val client: HttpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; isLenient = true })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000L
            connectTimeoutMillis = 30_000L
            socketTimeoutMillis = 60_000L
        }
    }
) {
    private fun resolveApiKey(): String? {
        System.getenv("GEMINI_API_KEY")?.takeIf { it.isNotBlank() }?.let { return it }
        System.getProperty("GEMINI_API_KEY")?.takeIf { it.isNotBlank() }?.let { return it }
        // Optional fallback to local.properties / .env during local dev
        return null
    }

    suspend fun parseExpense(request: AiParseExpenseRequest): AiParseExpenseResponse {
        val apiKey = resolveApiKey() ?: throw AppException.ServiceUnavailable(
            message = "GEMINI_API_KEY environment variable is not configured on the server",
            code = ErrorCode.INTERNAL_ERROR
        )
        // Post JSON payload to Gemini generateContent with per-request timeout + model fallback list
        // Parse candidate JSON text and enforce integer paise conservation
        ...
    }
}
```

---

## 4. New Backend Project Bootstrap Checklist (< 20 Minutes)

1. **Scaffold Gradle & Version Catalog (4 min)**
   - Copy `settings.gradle.kts` (`io.ktor:ktor-version-catalog:3.6.0`), `gradle/libs.versions.toml`, and `build.gradle.kts` (`jvmToolchain(21)`, `shadowJar` output name).
   - Add `src/main/resources/application.conf` (HOCON with `${?PORT}`, `${?DATABASE_URL}`, `${?JWT_SECRET}`) and `src/main/resources/logback.xml`.

2. **Wire Core Infrastructure (5 min)**
   - Add `config/*Config.kt` (including `DatabaseConfig` URI parser for `postgres://` and H2 fallback).
   - Copy `DatabaseFactory.kt`, `DbTransaction.kt` (`dbQuery`), `FlywayRunner.kt`.
   - Copy `common/api/ApiResponse.kt`, `ApiError.kt`, `common/error/AppException.kt`, `ErrorCode.kt`, `StatusPagesConfig.kt`.

3. **Add Auth & Koin DI (4 min)**
   - Add `JwtProvider.kt`, `FairSplitPrincipal.kt`, `AuthPlugin.kt` (`bearer("auth-jwt")`), `AuthTables.kt`, and `AuthRoutes.kt`.
   - Create `di/AppModule.kt` wiring configs, `DatabaseFactory(get()).init()`, `JwtProvider`, repositories, and services.
   - Copy `Application.kt` to install `Koin`, `StatusPages`, `ContentNegotiation`, `CallLogging`, `WebSockets`, `AuthPlugin`, and mount routes under `/api/v1`.

4. **Add Feature Slices, Idempotency & Realtime (4 min)**
   - Define Exposed `*Table` objects with `uuid("id")`, `long("*_minor")` money columns, and `db/migration/V1__*.sql` Flyway scripts.
   - Add `IdempotencyService.kt` + `IdempotencyKeysTable` for offline-first mobile retries, and `InMemoryEpicRealtimeBroadcaster` for post-commit WebSocket room broadcasts.
   - Add external proxy services (e.g., `GeminiAiService.kt`) using `HttpClient(CIO)` + `System.getenv(...)` secret resolution.

5. **Verify & Ship to Railway (3 min)**
   - Copy `Dockerfile` (multi-stage Temurin 21 JDK build -> non-root Temurin 21 JRE runtime running `buildFatJar`).
   - Run `./gradlew test` (`ktorLibs.server.testHost` + Testcontainers PostgreSQL) and `./gradlew buildFatJar`.
   - Push to GitHub / Railway and set environment variables: `DATABASE_URL` (Railway Postgres plugin), `JWT_SECRET`, `APP_ENV=prod`, and `GEMINI_API_KEY`.
