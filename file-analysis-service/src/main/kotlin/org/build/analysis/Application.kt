package org.build.analysis

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import io.ktor.server.plugins.BadRequestException as KtorBadRequestException

val AppJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun main() {
    val config = AnalysisConfig.fromEnv()
    val db = Database(config.dbUrl)
    val http = HttpClient(CIO) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 3_000
            requestTimeoutMillis = 60_000
        }
    }
    val service = AnalysisService(
        repository = ReportRepository(db, config.publicBasePath),
        storingClient = StoringClient(http, config.storingServiceUrl),
        publicBasePath = config.publicBasePath,
    )
    LoggerFactory.getLogger("org.build.analysis").info(
        "Запуск $SERVICE_NAME на порту {} (сервис хранения: {})", config.port, config.storingServiceUrl,
    )
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        analysisModule(service, HtmlViews(config.publicBasePath))
    }.start(wait = true)
}

fun Application.analysisModule(service: AnalysisService, views: HtmlViews) {
    val log = LoggerFactory.getLogger("org.build.analysis.Errors")
    install(CallLogging)
    install(ContentNegotiation) { json(AppJson) }
    install(StatusPages) {
        exception<ApiException> { call, e ->
            call.respond(e.status, ErrorResponse(e.code, e.message))
        }
        exception<KtorBadRequestException> { call, e ->
            val reason = generateSequence<Throwable>(e) { it.cause }.last().message ?: e.message
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("BAD_REQUEST", "Некорректный запрос: $reason"))
        }
        exception<Throwable> { call, e ->
            log.error("Необработанная ошибка при {} {}", call.request.httpMethod.value, call.request.path(), e)
            call.respond(
                HttpStatusCode.InternalServerError,
                ErrorResponse("INTERNAL_ERROR", "Непредвиденная ошибка: ${e::class.simpleName}: ${e.message}"),
            )
        }
    }
    routing {
        analysisRoutes(service, views)
    }
}
