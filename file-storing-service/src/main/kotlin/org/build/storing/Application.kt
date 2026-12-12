package org.build.storing

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException as KtorBadRequestException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation as ClientContentNegotiation

val AppJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun main() {
    val config = StoringConfig.fromEnv()
    val db = Database(config.dbUrl)
    val http = createHttpClient()
    val service = SubmissionService(
        repository = SubmissionRepository(db, config.publicBasePath),
        storage = ArtifactStorage(config.storageDir),
        analysisClient = AnalysisClient(http, config.analysisServiceUrl),
    )
    LoggerFactory.getLogger("org.build.storing").info(
        "Запуск $SERVICE_NAME на порту {} (сервис анализа: {})", config.port, config.analysisServiceUrl,
    )
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        storingModule(service, config.maxUploadBytes)
    }.start(wait = true)
}

fun createHttpClient(): HttpClient = HttpClient(CIO) {
    expectSuccess = false
    install(ClientContentNegotiation) { json(AppJson) }
    install(HttpTimeout) {
        connectTimeoutMillis = 3_000
        requestTimeoutMillis = 60_000
    }
}

fun Application.storingModule(service: SubmissionService, maxUploadBytes: Long) {
    val log = LoggerFactory.getLogger("org.build.storing.Errors")
    install(CallLogging)
    install(ContentNegotiation) { json(AppJson) }
    install(StatusPages) {
        exception<ApiException> { call, e ->
            call.respond(e.status, ErrorResponse(e.code, e.message))
        }
        exception<KtorBadRequestException> { call, e ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("BAD_REQUEST", e.message ?: "Некорректный запрос"))
        }
        exception<AnalysisFailedException> { call, e ->
            val retry = "POST /api/submissions/${e.submission.submissionId}/analyze"
            val (status, code, message) = when (val cause = e.cause) {
                is DownstreamUnavailableException -> Triple(
                    HttpStatusCode.ServiceUnavailable,
                    "ANALYSIS_SERVICE_UNAVAILABLE",
                    "Файл сохранён (отправка ${e.submission.submissionId}), но отчёт о сборке НЕ создан: " +
                        "${cause.message}. Повторите попытку позже: $retry.",
                )
                is DownstreamErrorException -> Triple(
                    HttpStatusCode.BadGateway,
                    "ANALYSIS_FAILED",
                    "Файл сохранён (отправка ${e.submission.submissionId}), но отчёт о сборке НЕ создан: " +
                        "${cause.message}. Повторите попытку позже: $retry.",
                )
                else -> Triple(HttpStatusCode.InternalServerError, "INTERNAL_ERROR", cause.message ?: "Неизвестная ошибка")
            }
            call.respond(status, ErrorResponse(code, message, submission = e.submission, retry = retry))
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
        storingRoutes(service, maxUploadBytes)
    }
}
