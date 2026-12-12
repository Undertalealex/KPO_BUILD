plugins {
    id("buildsrc.convention.kotlin-jvm")
    alias(libs.plugins.kotlinPluginSerialization)
    application
}

dependencies {
    implementation(libs.bundles.ktorServer)
    implementation(libs.bundles.ktorClient)
    implementation(libs.kotlinxSerialization)
    implementation(libs.kotlinxCoroutines)
    implementation(libs.h2)
    implementation(libs.logback)

    testImplementation(kotlin("test"))
    testImplementation(libs.ktorServerTestHost)
    testImplementation(libs.ktorClientMock)
}

application {
    mainClass = "org.build.analysis.ApplicationKt"
}
