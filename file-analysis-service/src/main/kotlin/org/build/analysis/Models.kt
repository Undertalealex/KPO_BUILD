package org.build.analysis

import kotlinx.serialization.Serializable

const val SERVICE_NAME = "file-analysis-service"

// COMPLETED: все проверки выполнены. INVALID_ARCHIVE: файл не удалось прочитать как ZIP.
@Serializable
enum class ReportStatus { COMPLETED, INVALID_ARCHIVE }

@Serializable
enum class Verdict { PASSED, REJECTED }

// Результат одной проверки готовности к сборке.
@Serializable
data class CheckResult(val name: String, val passed: Boolean, val details: String)

// Отчёт о сборке — результат анализа одной отправки.
@Serializable
data class BuildReport(
    val reportId: String,
    val submissionId: String,
    val student: String,
    val assignment: String,
    val attempt: Int,
    val submittedAt: String,
    val analyzedAt: String,
    val artifactId: String,
    val fileName: String,
    val fileUrl: String,
    val status: ReportStatus,
    val verdict: Verdict,
    // Признак прохождения всех проверок.
    val passed: Boolean,
    val summary: String,
    val checks: List<CheckResult>,
)

// Тело POST /analyses, которое отправляет сервис хранения файлов.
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

// Результат одного студента в задании для преподавателя: учитывается последняя попытка.
@Serializable
data class StudentResult(
    val student: String,
    val attempts: Int,
    val verdict: Verdict,
    val passed: Boolean,
    val failedChecks: List<String>,
    val latest: BuildReport,
)

// Аналитика преподавателя по заданию.
@Serializable
data class AssignmentReport(
    val assignment: String,
    val generatedAt: String,
    val totalStudents: Int,
    val passedStudents: Int,
    val rejectedStudents: Int,
    val totalSubmissions: Int,
    // true, если последняя попытка каждого студента прошла все проверки.
    val allPassed: Boolean,
    val students: List<StudentResult>,
)

@Serializable
data class AssignmentSummary(
    val assignment: String,
    val students: Int,
    val submissions: Int,
    val passedStudents: Int,
    val reportUrl: String,
    val viewUrl: String,
)

@Serializable
data class ErrorResponse(val error: String, val message: String, val service: String = SERVICE_NAME)

@Serializable
data class HealthResponse(val service: String, val status: String)
