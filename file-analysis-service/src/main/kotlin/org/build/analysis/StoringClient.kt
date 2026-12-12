package org.build.analysis

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Скачивает артефакты из сервиса хранения файлов.
// URL строится из конфигурации и идентификатора артефакта, а не из запроса, чтобы исключить SSRF.
class StoringClient(private val http: HttpClient, private val baseUrl: String) {

    suspend fun download(artifactId: String): ByteArray {
        val url = "$baseUrl/files/$artifactId"
        val response = try {
            http.get(url)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw ApiException(
                HttpStatusCode.ServiceUnavailable, "STORING_SERVICE_UNAVAILABLE",
                "Не удалось скачать артефакт $artifactId: сервис file-storing-service недоступен " +
                    "(${e::class.simpleName}: ${e.message})",
            )
        }
        return when {
            response.status.isSuccess() -> response.bodyAsBytes()
            response.status == HttpStatusCode.NotFound -> throw ApiException(
                HttpStatusCode.UnprocessableEntity, "ARTIFACT_NOT_FOUND",
                "Артефакт $artifactId отсутствует в file-storing-service",
            )
            else -> throw ApiException(
                HttpStatusCode.BadGateway, "STORING_SERVICE_ERROR",
                "Сервис file-storing-service вернул HTTP ${response.status.value} для артефакта $artifactId",
            )
        }
    }
}
