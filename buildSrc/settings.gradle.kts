dependencyResolutionManagement {

    // Maven Central и Gradle Plugin Portal используются для зависимостей общей логики сборки (`buildSrc`).
    @Suppress("UnstableApiUsage")
    repositories {
        mavenCentral()
    }

    // Используется каталог версий из основной сборки.
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "buildSrc"
