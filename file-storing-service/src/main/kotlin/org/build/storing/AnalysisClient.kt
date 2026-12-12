package org.build.storing

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val ANALYSIS_SERVICE = "file-analysis-service"

// Синхронный HTTP-клиент сервиса анализа файлов.
class AnalysisClient(private val http: HttpClient, private val baseUrl: String) {

    // Запускает анализ и возвращает отчёт о сборке в формате JSON.
    suspend fun analyze(request: AnalysisRequest): JsonObject {
        val response = try {
            http.post("$baseUrl/analyses") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw DownstreamUnavailableException(ANALYSIS_SERVICE, describeConnectionError(e, baseUrl))
        }
        if (!response.status.isSuccess()) {
            val text = response.bodyAsText()
            throw DownstreamErrorException(ANALYSIS_SERVICE, response.status.value, extractMessage(text))
        }
        return response.body()
    }
}

// Возвращает понятную причину неудачного HTTP-вызова.
fun describeConnectionError(e: Throwable, url: String): String {
    val chain = generateSequence(e) { it.cause }.toList()
    val names = chain.map { it::class.simpleName.orEmpty() }
    return when {
        names.any { it == "UnresolvedAddressException" || it == "UnknownHostException" } ->
            "не удалось определить хост $url (возможно, контейнер сервиса не запущен)"
        names.any { it == "ConnectException" || it == "ClosedChannelException" } ->
            "соединение с $url отклонено (сервис остановлен или ещё запускается)"
        names.any { it.contains("Timeout", ignoreCase = true) } ->
            "$url не ответил вовремя (превышено время ожидания)"
        else -> "${e::class.simpleName}: ${e.message ?: "неизвестная ошибка ввода-вывода"} ($url)"
    }
}

// Извлекает поле `message` из JSON-ошибки, а при неудаче возвращает исходный текст.
fun extractMessage(body: String): String = try {
    Json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.content ?: body
} catch (_: Exception) {
    body.ifBlank { "<пустое тело ответа>" }
}.take(1000)
