package org.build.storing

import java.nio.file.Path
import kotlin.io.path.Path

// Конфигурация времени выполнения, считываемая из переменных окружения (см. docker-compose.yml).
data class StoringConfig(
    val port: Int = 8081,
    // JDBC-URL базы H2 для записей об отправках и артефактах.
    val dbUrl: String = "jdbc:h2:file:./data/storing/db;DB_CLOSE_DELAY=-1",
    // Каталог для хранения байтов артефактов.
    val storageDir: Path = Path("./data/storing/artifacts"),
    // Базовый URL сервиса анализа файлов во внутренней сети.
    val analysisServiceUrl: String = "http://localhost:8082",
    // Максимальный размер загружаемого файла.
    val maxUploadBytes: Long = 50L * 1024 * 1024,
    // Публичный префикс API Gateway для ссылок на скачивание в ответах клиентам.
    val publicBasePath: String = "/api",
) {
    companion object {
        fun fromEnv(): StoringConfig {
            val env = System.getenv()
            val d = StoringConfig()
            return StoringConfig(
                port = env["PORT"]?.toInt() ?: d.port,
                dbUrl = env["DB_URL"] ?: d.dbUrl,
                storageDir = env["STORAGE_DIR"]?.let { Path(it) } ?: d.storageDir,
                analysisServiceUrl = env["ANALYSIS_SERVICE_URL"]?.trimEnd('/') ?: d.analysisServiceUrl,
                maxUploadBytes = env["MAX_UPLOAD_MB"]?.toLong()?.times(1024 * 1024) ?: d.maxUploadBytes,
                publicBasePath = env["PUBLIC_BASE_PATH"] ?: d.publicBasePath,
            )
        }
    }
}
