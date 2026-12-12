package org.build.storing

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoringApiTest {
    private var analysisUp = true

    private fun ApplicationTestBuilder.setup() {
        val engine = MockEngine { _ ->
            if (!analysisUp) throw java.net.ConnectException("В соединении отказано")
            respond(
                """{"verdict":"PASSED","passed":true}""",
                HttpStatusCode.Created,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val http = HttpClient(engine) { install(ContentNegotiation) { json(AppJson) } }
        val db = Database("jdbc:h2:mem:${UUID.randomUUID()};DB_CLOSE_DELAY=-1")
        val service = SubmissionService(
            SubmissionRepository(db, "/api"),
            ArtifactStorage(Files.createTempDirectory("artifacts")),
            AnalysisClient(http, "http://analysis"),
        )
        application { storingModule(service, 1024 * 1024) }
    }

    private suspend fun ApplicationTestBuilder.submit(
        student: String? = "Иванов",
        assignment: String? = "HW-1",
        file: ByteArray? = "байты-архива".toByteArray(),
    ): HttpResponse = client.submitFormWithBinaryData(
        url = "/submissions",
        formData = formData {
            student?.let { append("student", it) }
            assignment?.let { append("assignment", it) }
            file?.let {
                append("file", it, Headers.build {
                    append(HttpHeaders.ContentDisposition, "filename=\"hw.zip\"")
                    append(HttpHeaders.ContentType, "application/zip")
                })
            }
        },
    )

    private fun json(text: String): JsonObject = AppJson.parseToJsonElement(text).jsonObject

    @Test
    fun `отправка сохраняется и анализируется, а номера попыток увеличиваются`() = testApplication {
        setup()
        val first = submit()
        assertEquals(HttpStatusCode.Created, first.status, first.bodyAsText())
        val body = json(first.bodyAsText())
        val submission = body["submission"]!!.jsonObject
        assertEquals("hw-1", submission["assignment"]!!.jsonPrimitive.content)
        assertEquals("COMPLETED", submission["analysisStatus"]!!.jsonPrimitive.content)
        assertEquals("PASSED", body["report"]!!.jsonObject["verdict"]!!.jsonPrimitive.content)

        val second = json(submit().bodyAsText())["submission"]!!.jsonObject
        assertEquals(2, second["attempt"]!!.jsonPrimitive.int)

        val list = AppJson.parseToJsonElement(client.get("/submissions?student=Иванов&assignment=hw-1").bodyAsText()).jsonArray
        assertEquals(2, list.size)

        val downloadUrl = submission["artifact"]!!.jsonObject["downloadUrl"]!!.jsonPrimitive.content
        val file = client.get(downloadUrl.removePrefix("/api"))
        assertContentEquals("байты-архива".toByteArray(), file.bodyAsBytes())
    }

    @Test
    fun `при недоступном анализе файл сохраняется, клиент получает понятную 503, повтор работает`() = testApplication {
        setup()
        analysisUp = false
        val response = submit()
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        val body = json(response.bodyAsText())
        assertEquals("ANALYSIS_SERVICE_UNAVAILABLE", body["error"]!!.jsonPrimitive.content)
        assertTrue(body["message"]!!.jsonPrimitive.content.contains("file-analysis-service"))
        val id = body["submission"]!!.jsonObject["submissionId"]!!.jsonPrimitive.content
        assertEquals("FAILED", json(client.get("/submissions/$id").bodyAsText())["analysisStatus"]!!.jsonPrimitive.content)

        analysisUp = true
        val retry = client.post("/submissions/$id/analyze")
        assertEquals(HttpStatusCode.OK, retry.status)
        assertEquals("COMPLETED", json(retry.bodyAsText())["submission"]!!.jsonObject["analysisStatus"]!!.jsonPrimitive.content)
    }

    @Test
    fun `ошибки валидации возвращают 400`() = testApplication {
        setup()
        assertEquals(HttpStatusCode.BadRequest, submit(student = null).status)
        assertEquals(HttpStatusCode.BadRequest, submit(assignment = "hw 1/../x").status)
        assertEquals(HttpStatusCode.BadRequest, submit(file = null).status)
        assertEquals(HttpStatusCode.NotFound, client.get("/submissions/${UUID.randomUUID()}").status)
    }
}
