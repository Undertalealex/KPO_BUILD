package org.build.analysis

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class AnalysisService(
    private val repository: ReportRepository,
    private val storingClient: StoringClient,
    private val publicBasePath: String,
) {
    private val log = LoggerFactory.getLogger(AnalysisService::class.java)

    // Скачивает артефакт, анализирует его и сохраняет отчёт о сборке.
    suspend fun analyze(request: AnalysisRequest): BuildReport {
        val bytes = storingClient.download(request.artifactId)
        val outcome = withContext(Dispatchers.Default) { BuildAnalyzer.analyze(bytes) }
        val passedCount = outcome.checks.count { it.passed }
        val report = BuildReport(
            reportId = UUID.randomUUID().toString(),
            submissionId = request.submissionId,
            student = request.student,
            assignment = request.assignment,
            attempt = request.attempt,
            submittedAt = request.submittedAt,
            analyzedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString(),
            artifactId = request.artifactId,
            fileName = request.fileName,
            fileUrl = "$publicBasePath/files/${request.artifactId}",
            status = outcome.status,
            verdict = if (outcome.passed) Verdict.PASSED else Verdict.REJECTED,
            passed = outcome.passed,
            summary = "Пройдено проверок: $passedCount/${outcome.checks.size}",
            checks = outcome.checks,
        )
        withContext(Dispatchers.IO) { repository.save(report) }
        log.info(
            "Отчёт {} для отправки {} ({} / {}, попытка {}): {}",
            report.reportId, report.submissionId, report.student, report.assignment, report.attempt, report.verdict,
        )
        return report
    }

    suspend fun report(reportId: String): BuildReport = withContext(Dispatchers.IO) {
        repository.findById(reportId) ?: throw NotFoundException("Отчёт '$reportId' не найден")
    }

    suspend fun reports(student: String?, assignment: String?, submissionId: String?): List<BuildReport> =
        withContext(Dispatchers.IO) { repository.find(student, assignment, submissionId) }

    // Аналитика преподавателя: результат определяется по последней попытке каждого студента.
    suspend fun assignmentReport(assignment: String): AssignmentReport {
        val reports = withContext(Dispatchers.IO) { repository.find(null, assignment, null) }
        if (reports.isEmpty()) throw NotFoundException("Для задания '$assignment' нет проанализированных отправок")
        val students = reports.groupBy { it.student }.map { (student, attempts) ->
            val latest = attempts.maxWith(compareBy<BuildReport> { it.attempt }.thenBy { it.submittedAt })
            StudentResult(
                student = student,
                attempts = attempts.size,
                verdict = latest.verdict,
                passed = latest.passed,
                failedChecks = latest.checks.filterNot { it.passed }.map { it.name },
                latest = latest,
            )
        }.sortedBy { it.student.lowercase() }
        val passed = students.count { it.passed }
        return AssignmentReport(
            assignment = assignment,
            generatedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString(),
            totalStudents = students.size,
            passedStudents = passed,
            rejectedStudents = students.size - passed,
            totalSubmissions = reports.size,
            allPassed = passed == students.size,
            students = students,
        )
    }

    suspend fun assignments(): List<AssignmentSummary> {
        val reports = withContext(Dispatchers.IO) { repository.all() }
        return reports.groupBy { it.assignment }.map { (assignment, list) ->
            val latestByStudent = list.groupBy { it.student }.values.map { a -> a.maxBy { it.attempt } }
            AssignmentSummary(
                assignment = assignment,
                students = latestByStudent.size,
                submissions = list.size,
                passedStudents = latestByStudent.count { it.passed },
                reportUrl = "$publicBasePath/assignments/$assignment/report",
                viewUrl = "$publicBasePath/assignments/$assignment/report/view",
            )
        }.sortedBy { it.assignment }
    }
}
