// Этот файл — convention plugin, механизм Gradle для повторного использования логики сборки.
// Gradle распознаёт каталог `buildSrc`, поэтому его плагины доступны остальной части сборки.
package buildsrc.convention

import org.gradle.api.tasks.testing.logging.TestLogEvent

plugins {
    // Плагин Kotlin JVM добавляет поддержку Kotlin в JVM-проектах.
    kotlin("jvm")
}

kotlin {
    // Фиксированная версия Java упрощает запуск в разных окружениях.
    jvmToolchain(25)
}

tasks.withType<Test>().configureEach {
    // Все тестовые задачи Gradle используют JUnitPlatform.
    useJUnitPlatform()

    // В журнал выводятся все результаты тестов, включая успешные.
    testLogging {
        events(
            TestLogEvent.FAILED,
            TestLogEvent.PASSED,
            TestLogEvent.SKIPPED
        )
    }
}
