package org.build.storing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

const val SERVICE_NAME = "file-storing-service"

// Показывает, создал ли сервис анализа файлов отчёт о сборке для отправки.
@Serializable
enum class AnalysisStatus { PENDING, COMPLETED, FAILED }

// Артефакт — сохранённый файл.
@Serializable
data class ArtifactDto(
    val artifactId: String,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val sha256: String,
    // Ссылка на файл через API Gateway.
    val downloadUrl: String,
)

// Отправка — факт сдачи работы: кто, когда, на какое задание и ссылка на артефакт.
@Serializable
data class SubmissionDto(
    val submissionId: String,
    val student: String,
    val assignment: String,
    // Номер попытки студента по этому заданию, начиная с 1.
    val attempt: Int,
    val submittedAt: String,
    val artifact: ArtifactDto,
    val analysisStatus: AnalysisStatus,
    val analysisError: String? = null,
)

// Ответ на успешную отправку: запись и отчёт о сборке без изменений.
@Serializable
data class SubmitResponse(
    val submission: SubmissionDto,
    val report: JsonObject,
)

// Запрос, синхронно отправляемый сервису анализа файлов.
@Serializable
data class AnalysisRequest(
    val submissionId: String,
    val student: String,
    val assignment: String,
    val attempt: Int,
    val submittedAt: String,
    val artifactId: String,
    val fileName: String,
)

@Serializable
data class ErrorResponse(
    val error: String,
    val message: String,
    val service: String = SERVICE_NAME,
    // Заполняется, если отправка сохранена, но последующий шаг завершился ошибкой.
    val submission: SubmissionDto? = null,
    // Подсказка для повторного запроса.
    val retry: String? = null,
)

@Serializable
data class HealthResponse(val service: String, val status: String)
