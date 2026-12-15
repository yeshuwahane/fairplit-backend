package com.yeshuwahane.fairsplit.ai.route

import com.yeshuwahane.fairsplit.ai.dto.AiParseExpenseRequest
import com.yeshuwahane.fairsplit.ai.service.GeminiAiService
import com.yeshuwahane.fairsplit.common.api.ApiResponse
import com.yeshuwahane.fairsplit.infrastructure.auth.FairSplitPrincipal
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Application.configureAiRoutes(geminiAiService: GeminiAiService) {
    routing {
        fun Route.aiEndpoints() {
            route("/ai") {
                authenticate("auth-jwt", optional = true) {
                    post("/parse-expense") {
                        val principal = call.principal<FairSplitPrincipal>()
                        val headerUserId = call.request.headers["X-User-Id"]
                        if (principal == null && headerUserId.isNullOrBlank()) {
                            return@post call.respond(
                                HttpStatusCode.Unauthorized,
                                ApiResponse.error("UNAUTHORIZED", "Authentication required to parse expenses with AI")
                            )
                        }

                        val request = call.receive<AiParseExpenseRequest>()
                        val result = geminiAiService.parseExpense(request)
                        call.respond(HttpStatusCode.OK, ApiResponse.success(result))
                    }
                }
            }
        }

        route("/api/v1") {
            aiEndpoints()
        }
        aiEndpoints()
    }
}
