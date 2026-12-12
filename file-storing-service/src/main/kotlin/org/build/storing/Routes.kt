package org.build.storing

import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray

// Идентификатор задания: hw-1, hw-2 и т. д. (латинские буквы, цифры, '.', '_', '-'). Хранится в нижнем регистре.
private val ASSIGNMENT_REGEX = Regex("^[a-z0-9._-]{1,64}$")
private val UUID_REGEX = Regex("^[0-9a-fA-F-]{36}$")

fun normalizeAssignment(raw: String?): String {
    val value = raw?.trim()?.lowercase().orEmpty()
    if (value.isEmpty()) throw BadRequestException("Поле 'assignment' обязательно (например, hw-1)")
    if (!ASSIGNMENT_REGEX.matches(value)) {
        throw BadRequestException(
            "Поле 'assignment' может содержать только латинские буквы, цифры, '.', '_', '-' " +
                "(не более 64 символов), получено '$raw'"
        )
    }
    return value
}

fun normalizeStudent(raw: String?): String {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) throw BadRequestException("Поле 'student' обязательно (кто отправляет работу)")
    if (value.length > 100) throw BadRequestException("Поле 'student' должно содержать не более 100 символов")
    return value
}

private fun requireUuid(value: String?, what: String): String {
    if (value == null || !UUID_REGEX.matches(value)) throw BadRequestException("Некорректный идентификатор $what: '$value'")
    return value.lowercase()
}

fun Route.storingRoutes(service: SubmissionService, maxUploadBytes: Long) {
    get("/health") {
        call.respond(HealthResponse(SERVICE_NAME, "UP"))
    }

    route("/submissions") {
        // Студент отправляет работу: multipart/form-data с полями student, assignment и file.
        post {
            var student: String? = null
            var assignment: String? = null
            var fileName: String? = null
            var contentType: String? = null
            var bytes: ByteArray? = null

            call.receiveMultipart(formFieldLimit = maxUploadBytes + 1).forEachPart { part ->
                try {
                    when (part) {
                        is PartData.FormItem -> when (part.name) {
                            "student" -> student = part.value
                            "assignment" -> assignment = part.value
                        }

                        is PartData.FileItem -> if (part.name == "file") {
                            fileName = part.originalFileName?.substringAfterLast('/')?.substringAfterLast('\\')
                            contentType = part.contentType?.toString()
                            val data = part.provider().readRemaining(maxUploadBytes + 1).readByteArray()
                            if (data.size > maxUploadBytes) {
                                throw ApiException(
                                    HttpStatusCode.PayloadTooLarge, "FILE_TOO_LARGE",
                                    "Размер файла превышает ${maxUploadBytes / 1024 / 1024} МБ",
                                )
                            }
                            bytes = data
                        }

                        else -> Unit
                    }
                } finally {
                    part.dispose()
                }
            }

            val upload = SubmissionService.Upload(
                student = normalizeStudent(student),
                assignment = normalizeAssignment(assignment),
                fileName = fileName?.takeIf { it.isNotBlank() } ?: "submission.zip",
                contentType = contentType ?: ContentType.Application.OctetStream.toString(),
                bytes = bytes?.takeIf { it.isNotEmpty() }
                    ?: throw BadRequestException("Часть 'file' обязательна и не должна быть пустой (ZIP-архив с проектом)"),
            )
            call.respond(HttpStatusCode.Created, service.submit(upload))
        }

        // Записи об отправках с необязательной фильтрацией.
        get {
            val student = call.request.queryParameters["student"]?.let(::normalizeStudent)
            val assignment = call.request.queryParameters["assignment"]?.let(::normalizeAssignment)
            call.respond(service.list(student, assignment))
        }

        get("/{id}") {
            call.respond(service.get(requireUuid(call.parameters["id"], "отправки")))
        }

        // Повторный анализ, если сервис анализа файлов был недоступен во время отправки.
        post("/{id}/analyze") {
            call.respond(service.reanalyze(requireUuid(call.parameters["id"], "отправки")))
        }
    }

    // Выдача артефактов.
    get("/files/{artifactId}") {
        val (meta, bytes) = service.artifact(requireUuid(call.parameters["artifactId"], "артефакта"))
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, meta.fileName).toString(),
        )
        val type = runCatching { ContentType.parse(meta.contentType) }.getOrDefault(ContentType.Application.OctetStream)
        call.respondBytes(bytes, type)
    }
}
