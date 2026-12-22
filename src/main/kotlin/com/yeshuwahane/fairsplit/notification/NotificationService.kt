package com.yeshuwahane.fairsplit.notification

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.MulticastMessage
import com.google.firebase.messaging.Notification
import com.yeshuwahane.fairsplit.config.EnvResolver
import com.yeshuwahane.fairsplit.user.repository.UserDeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.util.UUID

class NotificationService(
    private val userDeviceRepository: UserDeviceRepository
) {
    private val logger = LoggerFactory.getLogger(NotificationService::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false

    fun initFirebase() {
        val rawJson = EnvResolver.get("FIREBASE_SERVICE_ACCOUNT_JSON")
        if (rawJson.isNullOrBlank()) {
            logger.warn("FIREBASE_SERVICE_ACCOUNT_JSON is not set — FCM push notifications are skipped locally")
            initialized = false
            return
        }

        try {
            if (FirebaseApp.getApps().isEmpty()) {
                val credentials = ByteArrayInputStream(rawJson.toByteArray(Charsets.UTF_8)).use { stream ->
                    GoogleCredentials.fromStream(stream)
                }
                val options = FirebaseOptions.builder()
                    .setCredentials(credentials)
                    .build()
                FirebaseApp.initializeApp(options)
            }
            initialized = true
            logger.info("FirebaseApp initialized successfully for FCM push notifications")
        } catch (e: Exception) {
            initialized = false
            logger.error("Failed to initialize FirebaseApp from FIREBASE_SERVICE_ACCOUNT_JSON: {}", e.message)
        }
    }

    fun notifyExpenseCreated(
        actorId: UUID,
        epicId: UUID,
        epicTitle: String,
        expenseTitle: String,
        paidByName: String,
        amountMinor: Long,
        participantIds: Collection<UUID>
    ) {
        if (!initialized) return
        val recipients = participantIds.filter { it != actorId }.distinct()
        if (recipients.isEmpty()) return

        val amountDisplay = formatInr(amountMinor)
        val title = "New expense in $epicTitle"
        val body = "$paidByName added \"$expenseTitle\" ($amountDisplay)"

        sendToUsersAsync(
            userIds = recipients,
            title = title,
            body = body,
            channelId = "fairsplit_expenses",
            data = mapOf(
                "type" to "expense_created",
                "epicId" to epicId.toString(),
                "channel_id" to "expenses"
            )
        )
    }

    fun notifySettlementRecorded(
        actorId: UUID,
        epicId: UUID,
        epicTitle: String,
        fromName: String,
        toUserId: UUID,
        amountMinor: Long
    ) {
        if (!initialized) return
        if (toUserId == actorId) return

        val amountDisplay = formatInr(amountMinor)
        val title = "Settlement recorded in $epicTitle"
        val body = "$fromName recorded a payment of $amountDisplay to you"

        sendToUsersAsync(
            userIds = listOf(toUserId),
            title = title,
            body = body,
            channelId = "fairsplit_settlements",
            data = mapOf(
                "type" to "settlement_recorded",
                "epicId" to epicId.toString(),
                "channel_id" to "settlements"
            )
        )
    }

    private fun sendToUsersAsync(
        userIds: Collection<UUID>,
        title: String,
        body: String,
        channelId: String,
        data: Map<String, String>
    ) {
        scope.launch {
            try {
                val tokens = userDeviceRepository.findActiveTokensForUsers(userIds)
                if (tokens.isEmpty()) return@launch

                val message = MulticastMessage.builder()
                    .addAllTokens(tokens)
                    .setNotification(
                        Notification.builder()
                            .setTitle(title)
                            .setBody(body)
                            .build()
                    )
                    .setAndroidConfig(
                        AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH)
                            .setNotification(
                                AndroidNotification.builder()
                                    .setChannelId(channelId)
                                    .build()
                            )
                            .build()
                    )
                    .putAllData(data + mapOf("title" to title, "body" to body))
                    .build()

                val response = FirebaseMessaging.getInstance().sendEachForMulticast(message)
                logger.info(
                    "Dispatched FCM multicast: successCount={}, failureCount={}",
                    response.successCount,
                    response.failureCount
                )

                response.responses.forEachIndexed { index, sendResponse ->
                    val errCode = sendResponse.exception?.messagingErrorCode
                    if (!sendResponse.isSuccessful &&
                        (errCode == MessagingErrorCode.UNREGISTERED || errCode == MessagingErrorCode.INVALID_ARGUMENT)
                    ) {
                        userDeviceRepository.deleteByToken(tokens[index])
                    }
                }
            } catch (e: Exception) {
                logger.warn("Failed dispatching FCM push notification: {}", e.message)
            }
        }
    }

    private fun formatInr(amountMinor: Long): String {
        val whole = amountMinor / 100L
        val paise = kotlin.math.abs(amountMinor % 100L)
        return if (paise == 0L) "₹$whole" else "₹$whole.${paise.toString().padStart(2, '0')}"
    }
}
