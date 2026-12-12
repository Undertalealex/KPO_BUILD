package org.build.storing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

// Сценарии работы с отправками: сохранение артефакта и записи, затем синхронный запрос анализа.
class SubmissionService(
    private val repository: SubmissionRepository,
    private val storage: ArtifactStorage,
    private val analysisClient: AnalysisClient,
) {
    private val log = LoggerFactory.getLogger(SubmissionService::class.java)

    // Последовательное создание отправок сохраняет уникальность номеров попыток студента по заданию.
    private val createLock = Mutex()

    data class Upload(
        val student: String,
        val assignment: String,
        val fileName: String,
        val contentType: String,
        val bytes: ByteArray,
    )

    // Шаг 1: сохранить артефакт и отправку. Шаг 2: синхронно выполнить анализ.
    suspend fun submit(upload: Upload): SubmitResponse {
        val submission = createLock.withLock {
            withContext(Dispatchers.IO) {
                val artifactId = UUID.randomUUID().toString()
                val submissionId = UUID.randomUUID().toString()
                val now = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString()
                val saved = storage.save(artifactId, upload.bytes)
                repository.create(
                    submissionId = submissionId,
                    student = upload.student,
                    assignment = upload.assignment,
                    submittedAt = now,
                    artifact = SubmissionRepository.StoredArtifact(
                        id = artifactId,
                        fileName = upload.fileName,
                        contentType = upload.contentType,
                        sizeBytes = upload.bytes.size.toLong(),
                        sha256 = saved.sha256,
                        storagePath = saved.path.toString(),
                        createdAt = now,
                    ),
                )
            }
        }
        log.info(
            "Сохранена отправка {} (студент={}, задание={}, попытка={})",
            submission.submissionId, submission.student, submission.assignment, submission.attempt,
        )
        return analyze(submission)
    }

    // Повторно анализирует сохранённую отправку, например после восстановления сервиса анализа файлов.
    suspend fun reanalyze(submissionId: String): SubmitResponse {
        val submission = get(submissionId)
        return analyze(submission)
    }

    suspend fun get(submissionId: String): SubmissionDto = withContext(Dispatchers.IO) {
        repository.findById(submissionId) ?: throw NotFoundException("Отправка '$submissionId' не найдена")
    }

    suspend fun list(student: String?, assignment: String?): List<SubmissionDto> = withContext(Dispatchers.IO) {
        repository.find(student, assignment)
    }

    suspend fun artifact(artifactId: String): Pair<SubmissionRepository.StoredArtifact, ByteArray> =
        withContext(Dispatchers.IO) {
            val meta = repository.findArtifact(artifactId) ?: throw NotFoundException("Артефакт '$artifactId' не найден")
            val bytes = storage.read(meta.storagePath)
                ?: throw ApiException(
                    io.ktor.http.HttpStatusCode.Gone, "ARTIFACT_LOST",
                    "Артефакт '$artifactId' зарегистрирован, но его файл отсутствует на диске",
                )
            meta to bytes
        }

    private suspend fun analyze(submission: SubmissionDto): SubmitResponse {
        val request = AnalysisRequest(
            submissionId = submission.submissionId,
            student = submission.student,
            assignment = submission.assignment,
            attempt = submission.attempt,
            submittedAt = submission.submittedAt,
            artifactId = submission.artifact.artifactId,
            fileName = submission.artifact.fileName,
        )
        return try {
            val report = analysisClient.analyze(request)
            val updated = withContext(Dispatchers.IO) {
                repository.updateAnalysisStatus(submission.submissionId, AnalysisStatus.COMPLETED, null)
            }
            SubmitResponse(updated, report)
        } catch (e: RuntimeException) {
            if (e !is DownstreamUnavailableException && e !is DownstreamErrorException) throw e
            log.warn("Анализ отправки {} завершился ошибкой: {}", submission.submissionId, e.message)
            val updated = withContext(Dispatchers.IO) {
                repository.updateAnalysisStatus(submission.submissionId, AnalysisStatus.FAILED, e.message)
            }
            throw AnalysisFailedException(updated, e)
        }
    }
}
