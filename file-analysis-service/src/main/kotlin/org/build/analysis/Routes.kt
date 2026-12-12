package org.build.analysis

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

private val ASSIGNMENT_REGEX = Regex("^[a-z0-9._-]{1,64}$")
private val UUID_REGEX = Regex("^[0-9a-fA-F-]{36}$")

private fun assignmentParam(raw: String?): String {
    val value = raw?.trim()?.lowercase().orEmpty()
    if (!ASSIGNMENT_REGEX.matches(value)) {
        throw BadRequestException("Некорректный идентификатор задания: '$raw' (например, hw-1)")
    }
    return value
}

private fun uuidParam(raw: String?, what: String): String {
    if (raw == null || !UUID_REGEX.matches(raw)) throw BadRequestException("Некорректный идентификатор $what: '$raw'")
    return raw.lowercase()
}

fun Route.analysisRoutes(service: AnalysisService, views: HtmlViews) {
    get("/health") {
        call.respond(HealthResponse(SERVICE_NAME, "UP"))
    }

    // Внутренний endpoint: сервис хранения вызывает его синхронно сразу после сохранения отправки.
    post("/analyses") {
        val request = call.receive<AnalysisRequest>()
        uuidParam(request.submissionId, "отправки")
        uuidParam(request.artifactId, "артефакта")
        val normalized = request.copy(assignment = assignmentParam(request.assignment))
        call.respond(HttpStatusCode.Created, service.analyze(normalized))
    }

    route("/reports") {
        get {
            val q = call.request.queryParameters
            call.respond(
                service.reports(
                    student = q["student"]?.trim()?.takeIf { it.isNotEmpty() },
                    assignment = q["assignment"]?.let(::assignmentParam),
                    submissionId = q["submissionId"]?.let { uuidParam(it, "отправки") },
                )
            )
        }
        get("/{reportId}") {
            call.respond(service.report(uuidParam(call.parameters["reportId"], "отчёта")))
        }
        get("/{reportId}/view") {
            val report = service.report(uuidParam(call.parameters["reportId"], "отчёта"))
            val history = service.reports(report.student, report.assignment, null)
            call.respondText(views.reportPage(report, history), ContentType.Text.Html)
        }
    }

    route("/assignments") {
        get {
            call.respond(service.assignments())
        }
        get("/view") {
            call.respondText(views.assignmentsPage(service.assignments()), ContentType.Text.Html)
        }
        // Аналитика преподавателя: статусы последней попытки каждого студента и признак «все приняты».
        get("/{assignment}/report") {
            call.respond(service.assignmentReport(assignmentParam(call.parameters["assignment"])))
        }
        get("/{assignment}/report/view") {
            val report = service.assignmentReport(assignmentParam(call.parameters["assignment"]))
            call.respondText(views.assignmentPage(report), ContentType.Text.Html)
        }
    }
}
