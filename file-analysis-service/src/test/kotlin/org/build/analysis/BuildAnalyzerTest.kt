package org.build.analysis

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

fun zipOf(vararg entries: Pair<String, ByteArray?>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, data) in entries) {
            zip.putNextEntry(ZipEntry(name))
            if (data != null) zip.write(data)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

fun validProject(prefix: String = "", sourceBytes: Int = 2048): Array<Pair<String, ByteArray?>> = arrayOf(
    "${prefix}README.md" to "# дз".toByteArray(),
    "${prefix}settings.gradle.kts" to "rootProject.name = \"hw\"".toByteArray(),
    "${prefix}gradlew" to "#!/bin/sh".toByteArray(),
    "${prefix}gradlew.bat" to "@echo off".toByteArray(),
    "${prefix}gradle.properties" to "org.gradle.caching=true".toByteArray(),
    "${prefix}build.gradle.kts" to "plugins {}".toByteArray(),
    "${prefix}src/main/kotlin/Main.kt" to ByteArray(sourceBytes) { 'a'.code.toByte() },
)

class BuildAnalyzerTest {
    @Test
    fun `корректный проект в корне архива проходит проверку`() {
        val outcome = BuildAnalyzer.analyze(zipOf(*validProject()))
        assertTrue(outcome.passed, outcome.checks.toString())
        assertEquals(ReportStatus.COMPLETED, outcome.status)
        assertEquals(9, outcome.checks.size)
        assertEquals("/", outcome.projectRoot)
    }

    @Test
    fun `проект в папке проходит проверку, а служебные файлы macOS игнорируются`() {
        val outcome = BuildAnalyzer.analyze(
            zipOf(*validProject("my-hw/"), "__MACOSX/my-hw/._README.md" to ByteArray(10), "my-hw/.DS_Store" to ByteArray(5))
        )
        assertTrue(outcome.passed, outcome.checks.toString())
        assertEquals("/my-hw/", outcome.projectRoot)
    }

    @Test
    fun `вложенный settings buildSrc не влияет на определение корня`() {
        val outcome = BuildAnalyzer.analyze(
            zipOf(*validProject("proj/"), "proj/buildSrc/settings.gradle.kts" to "x".toByteArray())
        )
        assertTrue(outcome.passed)
        assertEquals("/proj/", outcome.projectRoot)
    }

    @Test
    fun `отсутствующие файлы перечисляются по отдельности`() {
        val entries = validProject().filterNot { it.first == "gradlew.bat" || it.first == "README.md" }
        val outcome = BuildAnalyzer.analyze(zipOf(*entries.toTypedArray()))
        assertFalse(outcome.passed)
        val failed = outcome.checks.filterNot { it.passed }.map { it.name }
        assertEquals(listOf("Файл README.md существует", "Файл gradlew.bat существует"), failed)
    }

    @Test
    fun `исходников размером ровно 1 КБ недостаточно`() {
        val outcome = BuildAnalyzer.analyze(zipOf(*validProject(sourceBytes = 1024)))
        assertFalse(outcome.passed)
        assertEquals(
            listOf("Общий размер исходных файлов больше 1 КБ"),
            outcome.checks.filterNot { it.passed }.map { it.name },
        )
    }

    @Test
    fun `при отсутствии src не проходят обе проверки исходников`() {
        val entries = validProject().filterNot { it.first.startsWith("src/") }
        val outcome = BuildAnalyzer.analyze(zipOf(*entries.toTypedArray()))
        assertEquals(
            listOf("Каталог /src существует", "Общий размер исходных файлов больше 1 КБ"),
            outcome.checks.filterNot { it.passed }.map { it.name },
        )
    }

    @Test
    fun `не ZIP отклоняется как некорректный архив`() {
        val outcome = BuildAnalyzer.analyze("это точно не ZIP-архив".toByteArray())
        assertFalse(outcome.passed)
        assertEquals(ReportStatus.INVALID_ARCHIVE, outcome.status)
        assertEquals(1, outcome.checks.size)
    }

    @Test
    fun `элементы с выходом за пределы каталога игнорируются`() {
        val outcome = BuildAnalyzer.analyze(zipOf(*validProject(), "../evil/README.md" to ByteArray(1)))
        assertTrue(outcome.passed)
    }
}
