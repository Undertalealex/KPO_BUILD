plugins {
    // Плагин Kotlin DSL упрощает разработку convention plugins.
    // Convention plugins находятся в `src/main/kotlin`, имеют расширение `.gradle.kts`
    // и подключаются в файлах `build.gradle.kts` проекта по мере необходимости.
    `kotlin-dsl`
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    // Зависимость от плагина Kotlin Gradle нужна, чтобы convention plugins могли применять его.
    implementation(libs.kotlinGradlePlugin)
}
