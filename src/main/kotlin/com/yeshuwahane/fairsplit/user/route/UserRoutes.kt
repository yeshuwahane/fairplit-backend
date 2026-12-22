package com.yeshuwahane.fairsplit.user.route

import com.yeshuwahane.fairsplit.common.api.ApiResponse
import com.yeshuwahane.fairsplit.infrastructure.auth.FairSplitPrincipal
import com.yeshuwahane.fairsplit.user.dto.UpdateProfileRequest
import com.yeshuwahane.fairsplit.user.repository.UserDeviceRepository
import com.yeshuwahane.fairsplit.user.service.UserService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable

@Serializable
data class RegisterFcmTokenRequest(
    val fcmToken: String? = null,
    val token: String? = null,
    val platform: String = "android"
)

fun Application.configureUserRoutes(
    userService: UserService,
    userDeviceRepository: UserDeviceRepository? = null
) {
    routing {
        fun Route.userEndpoints() {
            route("/users/me") {
                authenticate("auth-jwt") {
                    get {
                        val principal = call.principal<FairSplitPrincipal>()
                            ?: return@get call.respond(HttpStatusCode.Unauthorized, ApiResponse.error("UNAUTHORIZED", "Not authenticated"))
                        val profile = userService.getProfile(principal.userId)
                        call.respond(HttpStatusCode.OK, ApiResponse.success(profile))
                    }

                    put {
                        val principal = call.principal<FairSplitPrincipal>()
                            ?: return@put call.respond(HttpStatusCode.Unauthorized, ApiResponse.error("UNAUTHORIZED", "Not authenticated"))
                        val req = call.receive<UpdateProfileRequest>()
                        val updated = userService.updateProfile(principal.userId, req)
                        call.respond(HttpStatusCode.OK, ApiResponse.success(updated))
                    }
                }
            }

            // Also support PUT /users/profile as alias
            route("/users/profile") {
                authenticate("auth-jwt") {
                    put {
                        val principal = call.principal<FairSplitPrincipal>()
                            ?: return@put call.respond(HttpStatusCode.Unauthorized, ApiResponse.error("UNAUTHORIZED", "Not authenticated"))
                        val req = call.receive<UpdateProfileRequest>()
                        val updated = userService.updateProfile(principal.userId, req)
                        call.respond(HttpStatusCode.OK, ApiResponse.success(updated))
                    }
                }
            }

            route("/users/fcm-token") {
                authenticate("auth-jwt") {
                    post {
                        val principal = call.principal<FairSplitPrincipal>()
                            ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiResponse.error("UNAUTHORIZED", "Not authenticated"))
                        val req = call.receive<RegisterFcmTokenRequest>()
                        val resolvedToken = (req.fcmToken ?: req.token)?.trim().orEmpty()
                        if (resolvedToken.isBlank()) {
                            return@post call.respond(
                                HttpStatusCode.BadRequest,
                                ApiResponse.error("INVALID_TOKEN", "FCM token must not be blank")
                            )
                        }
                        userDeviceRepository?.upsertToken(
                            userId = principal.userId,
                            fcmToken = resolvedToken,
                            platform = req.platform
                        )
                        call.respond(HttpStatusCode.OK, ApiResponse.success(true))
                    }
                }
            }
        }

        route("/api/v1") {
            userEndpoints()
        }
        userEndpoints()
    }
}
