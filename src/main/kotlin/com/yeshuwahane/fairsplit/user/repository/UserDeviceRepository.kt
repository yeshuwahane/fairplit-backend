package com.yeshuwahane.fairsplit.user.repository

import com.yeshuwahane.fairsplit.data.table.UserDevicesTable
import com.yeshuwahane.fairsplit.data.table.UserPreferencesTable
import com.yeshuwahane.fairsplit.infrastructure.database.dbQuery
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.util.UUID

interface UserDeviceRepository {
    suspend fun upsertToken(userId: UUID, fcmToken: String, platform: String = "android")
    suspend fun findActiveTokensForUsers(userIds: Collection<UUID>): List<String>
    suspend fun deleteByToken(fcmToken: String)
}

class UserDeviceRepositoryImpl : UserDeviceRepository {

    override suspend fun upsertToken(userId: UUID, fcmToken: String, platform: String) {
        val cleanToken = fcmToken.trim()
        if (cleanToken.isBlank()) return
        val safePlatform = platform.trim().lowercase().take(10).ifBlank { "android" }

        dbQuery {
            val now = Instant.now()
            val existing = UserDevicesTable.selectAll()
                .where { UserDevicesTable.fcmToken eq cleanToken }
                .singleOrNull()

            if (existing != null) {
                UserDevicesTable.update({ UserDevicesTable.fcmToken eq cleanToken }) {
                    it[UserDevicesTable.userId] = userId
                    it[UserDevicesTable.platform] = safePlatform
                    it[updatedAt] = now
                }
            } else {
                UserDevicesTable.insert {
                    it[id] = UUID.randomUUID()
                    it[UserDevicesTable.userId] = userId
                    it[UserDevicesTable.fcmToken] = cleanToken
                    it[UserDevicesTable.platform] = safePlatform
                    it[createdAt] = now
                    it[updatedAt] = now
                }
            }
        }
    }

    override suspend fun findActiveTokensForUsers(userIds: Collection<UUID>): List<String> {
        if (userIds.isEmpty()) return emptyList()
        return dbQuery {
            val optedOutUsers = UserPreferencesTable.selectAll()
                .where { UserPreferencesTable.userId inList userIds }
                .filter { !it[UserPreferencesTable.pushEnabled] }
                .map { it[UserPreferencesTable.userId] }
                .toSet()

            val eligibleUsers = userIds.filter { it !in optedOutUsers }
            if (eligibleUsers.isEmpty()) return@dbQuery emptyList()

            UserDevicesTable.selectAll()
                .where { UserDevicesTable.userId inList eligibleUsers }
                .map { it[UserDevicesTable.fcmToken] }
                .distinct()
        }
    }

    override suspend fun deleteByToken(fcmToken: String) {
        val clean = fcmToken.trim()
        if (clean.isBlank()) return
        dbQuery {
            UserDevicesTable.deleteWhere { UserDevicesTable.fcmToken eq clean }
        }
    }
}
