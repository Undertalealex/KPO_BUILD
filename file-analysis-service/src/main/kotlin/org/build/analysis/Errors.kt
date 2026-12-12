package org.build.analysis

import io.ktor.http.HttpStatusCode

open class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
) : RuntimeException(message)

class NotFoundException(message: String) : ApiException(HttpStatusCode.NotFound, "NOT_FOUND", message)

class BadRequestException(message: String) : ApiException(HttpStatusCode.BadRequest, "BAD_REQUEST", message)
