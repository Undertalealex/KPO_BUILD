package org.build.storing

import io.ktor.http.HttpStatusCode

// Ошибка, которая возвращается клиенту как ErrorResponse с указанным HTTP-статусом.
open class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
) : RuntimeException(message)

class NotFoundException(message: String) : ApiException(HttpStatusCode.NotFound, "NOT_FOUND", message)

class BadRequestException(message: String) : ApiException(HttpStatusCode.BadRequest, "BAD_REQUEST", message)

// Нижестоящий сервис недоступен: остановлен, его хост не определяется или истекло время ожидания.
class DownstreamUnavailableException(val serviceName: String, val reason: String) :
    RuntimeException("Сервис $serviceName недоступен: $reason")

// Нижестоящий сервис ответил ошибочным HTTP-статусом.
class DownstreamErrorException(val serviceName: String, val httpStatus: Int, val reason: String) :
    RuntimeException("Сервис $serviceName вернул HTTP $httpStatus: $reason")

// Отправка сохранена, но выполнить её анализ не удалось.
class AnalysisFailedException(
    val submission: SubmissionDto,
    override val cause: RuntimeException,
) : RuntimeException(cause.message, cause)
