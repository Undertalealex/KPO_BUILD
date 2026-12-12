package org.build.analysis

data class AnalysisConfig(
    val port: Int = 8082,
    val dbUrl: String = "jdbc:h2:file:./data/analysis/db;DB_CLOSE_DELAY=-1",
    // Базовый URL сервиса хранения файлов во внутренней сети, из которого скачиваются артефакты.
    val storingServiceUrl: String = "http://localhost:8081",
    // Публичный префикс API Gateway для ссылок в JSON и HTML.
    val publicBasePath: String = "/api",
) {
    companion object {
        fun fromEnv(): AnalysisConfig {
            val env = System.getenv()
            val d = AnalysisConfig()
            return AnalysisConfig(
                port = env["PORT"]?.toInt() ?: d.port,
                dbUrl = env["DB_URL"] ?: d.dbUrl,
                storingServiceUrl = env["STORING_SERVICE_URL"]?.trimEnd('/') ?: d.storingServiceUrl,
                publicBasePath = env["PUBLIC_BASE_PATH"] ?: d.publicBasePath,
            )
        }
    }
}
