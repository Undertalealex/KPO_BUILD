package org.build.analysis

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.sql.ResultSet

// Хранит отчёты о сборке: один отчёт на отправку, повторный анализ заменяет предыдущий.
class ReportRepository(private val db: Database, private val publicBasePath: String) {
    private val checksSerializer = ListSerializer(CheckResult.serializer())

    init {
        db.connection { c ->
            c.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS reports (
                        report_id     VARCHAR(36)  PRIMARY KEY,
                        submission_id VARCHAR(36)  NOT NULL UNIQUE,
                        student       VARCHAR(255) NOT NULL,
                        assignment    VARCHAR(64)  NOT NULL,
                        attempt       INT          NOT NULL,
                        submitted_at  VARCHAR(40)  NOT NULL,
                        analyzed_at   VARCHAR(40)  NOT NULL,
                        artifact_id   VARCHAR(36)  NOT NULL,
                        file_name     VARCHAR(512) NOT NULL,
                        status        VARCHAR(20)  NOT NULL,
                        verdict       VARCHAR(20)  NOT NULL,
                        summary       VARCHAR(255) NOT NULL,
                        checks_json   CLOB         NOT NULL
                    )
                    """.trimIndent()
                )
                st.execute("CREATE INDEX IF NOT EXISTS idx_reports_assignment_student ON reports(assignment, student)")
            }
        }
    }

    fun save(report: BuildReport): BuildReport = db.transaction { c ->
        c.prepareStatement("DELETE FROM reports WHERE submission_id = ?").use { ps ->
            ps.setString(1, report.submissionId)
            ps.executeUpdate()
        }
        c.prepareStatement(
            """
            INSERT INTO reports(report_id, submission_id, student, assignment, attempt, submitted_at, analyzed_at,
                                artifact_id, file_name, status, verdict, summary, checks_json)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, report.reportId)
            ps.setString(2, report.submissionId)
            ps.setString(3, report.student)
            ps.setString(4, report.assignment)
            ps.setInt(5, report.attempt)
            ps.setString(6, report.submittedAt)
            ps.setString(7, report.analyzedAt)
            ps.setString(8, report.artifactId)
            ps.setString(9, report.fileName)
            ps.setString(10, report.status.name)
            ps.setString(11, report.verdict.name)
            ps.setString(12, report.summary)
            ps.setString(13, Json.encodeToString(checksSerializer, report.checks))
            ps.executeUpdate()
        }
        report
    }

    fun findById(reportId: String): BuildReport? = query("WHERE report_id = ?", reportId).firstOrNull()

    fun find(student: String?, assignment: String?, submissionId: String?): List<BuildReport> {
        val conditions = mutableListOf<String>()
        val args = mutableListOf<String>()
        student?.let { conditions += "student = ?"; args += it }
        assignment?.let { conditions += "assignment = ?"; args += it }
        submissionId?.let { conditions += "submission_id = ?"; args += it }
        val where = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")
        return query(where, *args.toTypedArray())
    }

    fun all(): List<BuildReport> = query("")

    private fun query(where: String, vararg args: String): List<BuildReport> = db.connection { c ->
        c.prepareStatement("SELECT * FROM reports $where ORDER BY assignment, student, attempt DESC").use { ps ->
            args.forEachIndexed { i, a -> ps.setString(i + 1, a) }
            ps.executeQuery().use { rs -> rs.mapRows(::toReport) }
        }
    }

    private fun toReport(rs: ResultSet): BuildReport {
        val status = ReportStatus.valueOf(rs.getString("status"))
        val verdict = Verdict.valueOf(rs.getString("verdict"))
        return BuildReport(
            reportId = rs.getString("report_id"),
            submissionId = rs.getString("submission_id"),
            student = rs.getString("student"),
            assignment = rs.getString("assignment"),
            attempt = rs.getInt("attempt"),
            submittedAt = rs.getString("submitted_at"),
            analyzedAt = rs.getString("analyzed_at"),
            artifactId = rs.getString("artifact_id"),
            fileName = rs.getString("file_name"),
            fileUrl = "$publicBasePath/files/${rs.getString("artifact_id")}",
            status = status,
            verdict = verdict,
            passed = verdict == Verdict.PASSED,
            summary = rs.getString("summary"),
            checks = Json.decodeFromString(checksSerializer, rs.getString("checks_json")),
        )
    }
}
