package org.build.storing

import java.sql.Connection
import java.sql.ResultSet

// Сохраняет метаданные артефактов и записи об отправках.
class SubmissionRepository(private val db: Database, private val publicBasePath: String) {

    init {
        db.connection { c ->
            c.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS artifacts (
                        id            VARCHAR(36)   PRIMARY KEY,
                        file_name     VARCHAR(512)  NOT NULL,
                        content_type  VARCHAR(255)  NOT NULL,
                        size_bytes    BIGINT        NOT NULL,
                        sha256        VARCHAR(64)   NOT NULL,
                        storage_path  VARCHAR(1024) NOT NULL,
                        created_at    VARCHAR(40)   NOT NULL
                    )
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS submissions (
                        id              VARCHAR(36)   PRIMARY KEY,
                        student         VARCHAR(255)  NOT NULL,
                        assignment      VARCHAR(64)   NOT NULL,
                        attempt         INT           NOT NULL,
                        submitted_at    VARCHAR(40)   NOT NULL,
                        artifact_id     VARCHAR(36)   NOT NULL REFERENCES artifacts(id),
                        analysis_status VARCHAR(20)   NOT NULL,
                        analysis_error  VARCHAR(2000)
                    )
                    """.trimIndent()
                )
                st.execute("CREATE INDEX IF NOT EXISTS idx_submissions_assignment_student ON submissions(assignment, student)")
            }
        }
    }

    data class StoredArtifact(
        val id: String,
        val fileName: String,
        val contentType: String,
        val sizeBytes: Long,
        val sha256: String,
        val storagePath: String,
        val createdAt: String,
    )

    // Атомарно записывает артефакт и новую отправку: attempt = число предыдущих попыток + 1.
    fun create(
        submissionId: String,
        student: String,
        assignment: String,
        submittedAt: String,
        artifact: StoredArtifact,
    ): SubmissionDto = db.transaction { c ->
        c.prepareStatement(
            "INSERT INTO artifacts(id, file_name, content_type, size_bytes, sha256, storage_path, created_at) VALUES (?,?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, artifact.id)
            ps.setString(2, artifact.fileName)
            ps.setString(3, artifact.contentType)
            ps.setLong(4, artifact.sizeBytes)
            ps.setString(5, artifact.sha256)
            ps.setString(6, artifact.storagePath)
            ps.setString(7, artifact.createdAt)
            ps.executeUpdate()
        }
        val attempt = c.prepareStatement(
            "SELECT COALESCE(MAX(attempt), 0) FROM submissions WHERE assignment = ? AND student = ?"
        ).use { ps ->
            ps.setString(1, assignment)
            ps.setString(2, student)
            ps.executeQuery().use { rs -> rs.next(); rs.getInt(1) + 1 }
        }
        c.prepareStatement(
            "INSERT INTO submissions(id, student, assignment, attempt, submitted_at, artifact_id, analysis_status) VALUES (?,?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, submissionId)
            ps.setString(2, student)
            ps.setString(3, assignment)
            ps.setInt(4, attempt)
            ps.setString(5, submittedAt)
            ps.setString(6, artifact.id)
            ps.setString(7, AnalysisStatus.PENDING.name)
            ps.executeUpdate()
        }
        findById(c, submissionId)!!
    }

    fun updateAnalysisStatus(submissionId: String, status: AnalysisStatus, error: String?): SubmissionDto =
        db.connection { c ->
            c.prepareStatement("UPDATE submissions SET analysis_status = ?, analysis_error = ? WHERE id = ?").use { ps ->
                ps.setString(1, status.name)
                ps.setString(2, error?.take(2000))
                ps.setString(3, submissionId)
                ps.executeUpdate()
            }
            findById(c, submissionId)!!
        }

    fun findById(submissionId: String): SubmissionDto? = db.connection { c -> findById(c, submissionId) }

    fun find(student: String?, assignment: String?): List<SubmissionDto> = db.connection { c ->
        val where = buildList {
            if (student != null) add("s.student = ?")
            if (assignment != null) add("s.assignment = ?")
        }
        val sql = SELECT + (if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")) +
            " ORDER BY s.assignment, s.student, s.attempt DESC"
        c.prepareStatement(sql).use { ps ->
            var i = 1
            if (student != null) ps.setString(i++, student)
            if (assignment != null) ps.setString(i, assignment)
            ps.executeQuery().use { rs -> rs.mapRows(::toSubmission) }
        }
    }

    fun findArtifact(artifactId: String): StoredArtifact? = db.connection { c ->
        c.prepareStatement("SELECT * FROM artifacts WHERE id = ?").use { ps ->
            ps.setString(1, artifactId)
            ps.executeQuery().use { rs ->
                rs.mapRows {
                    StoredArtifact(
                        id = it.getString("id"),
                        fileName = it.getString("file_name"),
                        contentType = it.getString("content_type"),
                        sizeBytes = it.getLong("size_bytes"),
                        sha256 = it.getString("sha256"),
                        storagePath = it.getString("storage_path"),
                        createdAt = it.getString("created_at"),
                    )
                }.firstOrNull()
            }
        }
    }

    private fun findById(c: Connection, submissionId: String): SubmissionDto? =
        c.prepareStatement("$SELECT WHERE s.id = ?").use { ps ->
            ps.setString(1, submissionId)
            ps.executeQuery().use { rs -> rs.mapRows(::toSubmission).firstOrNull() }
        }

    private fun toSubmission(rs: ResultSet) = SubmissionDto(
        submissionId = rs.getString("id"),
        student = rs.getString("student"),
        assignment = rs.getString("assignment"),
        attempt = rs.getInt("attempt"),
        submittedAt = rs.getString("submitted_at"),
        artifact = ArtifactDto(
            artifactId = rs.getString("artifact_id"),
            fileName = rs.getString("file_name"),
            contentType = rs.getString("content_type"),
            sizeBytes = rs.getLong("size_bytes"),
            sha256 = rs.getString("sha256"),
            downloadUrl = "$publicBasePath/files/${rs.getString("artifact_id")}",
        ),
        analysisStatus = AnalysisStatus.valueOf(rs.getString("analysis_status")),
        analysisError = rs.getString("analysis_error"),
    )

    private companion object {
        const val SELECT = """
            SELECT s.id, s.student, s.assignment, s.attempt, s.submitted_at, s.artifact_id,
                   s.analysis_status, s.analysis_error,
                   a.file_name, a.content_type, a.size_bytes, a.sha256
            FROM submissions s JOIN artifacts a ON a.id = s.artifact_id
        """
    }
}
