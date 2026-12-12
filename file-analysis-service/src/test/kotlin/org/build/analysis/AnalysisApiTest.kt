package org.build.analysis

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnalysisApiTest {
    private val good = zipOf(*validProject())
    private val bad = zipOf("README.md" to "x".toByteArray())

    // artifactId -> байты ZIP, которые выдаёт имитация сервиса хранения файлов.
    private val artifacts = mutableMapOf<String, ByteArray>()

    private fun ApplicationTestBuilder.setup(storingDown: Boolean = false) {
        val engine = MockEngine { request ->
            if (storingDown) throw java.net.ConnectException("В соединении отказано")
            val id = request.url.encodedPath.substringAfterLast('/')
            artifacts[id]?.let { respond(it) } ?: respondError(HttpStatusCode.NotFound)
        }
        val db = Database("jdbc:h2:mem:${UUID.randomUUID()};DB_CLOSE_DELAY=-1")
        val service = AnalysisService(ReportRepository(db, "/api"), StoringClient(HttpClient(engine), "http://store"), "/api")
        application { analysisModule(service, HtmlViews("/api")) }
    }

    private suspend fun ApplicationTestBuilder.analyze(student: String, attempt: Int, zip: ByteArray): String {
        val artifactId = UUID.randomUUID().toString()
        artifacts[artifactId] = zip
        val body = AppJson.encodeToString(
            AnalysisRequest.serializer(),
            AnalysisRequest(UUID.randomUUID().toString(), student, "hw-1", attempt, "2026-12-13T10:0$attempt:00Z", artifactId, "hw.zip"),
        )
        val response = client.post("/analyses") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        assertEquals(HttpStatusCode.Created, response.status, response.bodyAsText())
        return response.bodyAsText()
    }

    @Test
    fun `отчёт по заданию учитывает последнюю попытку каждого студента`() = testApplication {
        setup()
        analyze("Иванов", 1, bad)
        analyze("Иванов", 2, good)
        analyze("Петров", 1, good)
        analyze("Сидоров", 1, good)
        analyze("Сидоров", 2, bad)

        val report = AppJson.parseToJsonElement(client.get("/assignments/hw-1/report").bodyAsText()).jsonObject
        assertEquals(3, report["totalStudents"]!!.jsonPrimitive.int)
        assertEquals(2, report["passedStudents"]!!.jsonPrimitive.int)
        assertEquals(5, report["totalSubmissions"]!!.jsonPrimitive.int)
        assertFalse(report["allPassed"]!!.jsonPrimitive.boolean)
        val students = report["students"]!!.jsonArray.associate {
            it.jsonObject["student"]!!.jsonPrimitive.content to it.jsonObject["passed"]!!.jsonPrimitive.boolean
        }
        assertEquals(mapOf("Иванов" to true, "Петров" to true, "Сидоров" to false), students)

        val html = client.get("/assignments/hw-1/report/view")
        assertEquals(ContentType.Text.Html, html.contentType()?.withoutParameters())
        assertTrue(html.bodyAsText().contains("Сидоров"))
    }

    @Test
    fun `неизвестное задание возвращает 404`() = testApplication {
        setup()
        val response = client.get("/assignments/hw-42/report")
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `недоступный сервис хранения возвращает понятную 503`() = testApplication {
        setup(storingDown = true)
        val body = AppJson.encodeToString(
            AnalysisRequest.serializer(),
            AnalysisRequest(UUID.randomUUID().toString(), "Иванов", "hw-1", 1, "2026-12-13T10:00:00Z", UUID.randomUUID().toString(), "hw.zip"),
        )
        val response = client.post("/analyses") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertTrue(response.bodyAsText().contains("STORING_SERVICE_UNAVAILABLE"))
    }
}
