package org.build.analysis

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

// Проверка готовности отправленного ZIP-архива к сборке. Чистая функция, ввод-вывод ограничен чтением байтов.
//
// Архив проходит проверку, если в корне проекта есть:
//  - каталог `src`;
//  - файлы README.md, settings.gradle.kts, gradlew, gradlew.bat, gradle.properties, build.gradle.kts;
//  - исходные файлы в `src` общим размером больше 1 КБ.
//
// Корень проекта совпадает с корнем архива или находится в папке, в которую завёрнут проект
// (например, `my-hw/settings.gradle.kts`), — так обычно выглядит результат архивации папки.
object BuildAnalyzer {
    val REQUIRED_FILES = listOf(
        "README.md", "settings.gradle.kts", "gradlew", "gradlew.bat", "gradle.properties", "build.gradle.kts",
    )
    const val SOURCE_DIR = "src"
    const val MIN_SOURCE_BYTES = 1024L

    // Защита от zip-бомб: распакованных байтов читается не больше этого предела.
    const val MAX_UNCOMPRESSED_BYTES = 1024L * 1024 * 1024
    const val MAX_ENTRIES = 100_000

    data class Outcome(val status: ReportStatus, val checks: List<CheckResult>, val projectRoot: String?) {
        val passed: Boolean get() = status == ReportStatus.COMPLETED && checks.all { it.passed }
    }

    private data class Listing(val files: Map<String, Long>, val dirs: Set<String>)

    private class ArchiveException(message: String) : Exception(message)

    fun analyze(bytes: ByteArray): Outcome {
        val listing = try {
            readZip(ByteArrayInputStream(bytes))
        } catch (e: ArchiveException) {
            return invalid(e.message!!)
        } catch (e: ZipException) {
            return invalid("файл не является корректным ZIP-архивом (${e.message})")
        } catch (e: IllegalArgumentException) {
            return invalid("архив содержит некорректные имена элементов (${e.message})")
        }

        val root = detectProjectRoot(listing)
        val shownRoot = if (root.isEmpty()) "/" else "/$root"
        val checks = mutableListOf<CheckResult>()
        checks += CheckResult(
            name = "Архив является читаемым ZIP",
            passed = true,
            details = "Файлов: ${listing.files.size}; корень проекта: '$shownRoot'",
        )

        val srcPrefix = "$root$SOURCE_DIR/"
        val hasSrc = "$root$SOURCE_DIR" in listing.dirs
        checks += CheckResult(
            name = "Каталог /$SOURCE_DIR существует",
            passed = hasSrc,
            details = if (hasSrc) "найден '$shownRoot$SOURCE_DIR'" else "каталог '$SOURCE_DIR' отсутствует в корне проекта",
        )

        for (file in REQUIRED_FILES) {
            val present = "$root$file" in listing.files
            checks += CheckResult(
                name = "Файл $file существует",
                passed = present,
                details = if (present) "найден '$shownRoot$file'" else "файл '$file' отсутствует в корне проекта",
            )
        }

        val sourceFiles = listing.files.filterKeys { it.startsWith(srcPrefix) }
        val totalSourceBytes = sourceFiles.values.sum()
        checks += CheckResult(
            name = "Общий размер исходных файлов больше 1 КБ",
            passed = totalSourceBytes > MIN_SOURCE_BYTES,
            details = "Файлов в /$SOURCE_DIR: ${sourceFiles.size}, общий размер ${formatSize(totalSourceBytes)} " +
                "(требуется > ${formatSize(MIN_SOURCE_BYTES)})",
        )
        return Outcome(ReportStatus.COMPLETED, checks, shownRoot)
    }

    private fun invalid(reason: String) = Outcome(
        status = ReportStatus.INVALID_ARCHIVE,
        checks = listOf(CheckResult("Архив является читаемым ZIP", false, reason)),
        projectRoot = null,
    )

    private fun readZip(input: InputStream): Listing {
        val files = LinkedHashMap<String, Long>()
        val dirs = HashSet<String>()
        var totalBytes = 0L
        var entries = 0
        val buffer = ByteArray(64 * 1024)
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw ArchiveException("архив содержит больше $MAX_ENTRIES элементов")
                val name = normalize(entry.name)
                if (name == null) {
                    zip.closeEntry()
                    continue
                }
                if (entry.isDirectory) {
                    addDirWithParents(dirs, name)
                } else {
                    // Реальный размер измеряется чтением: размеры в заголовке могут отсутствовать или быть подделаны.
                    var size = 0L
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        size += read
                        totalBytes += read
                        if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                            throw ArchiveException("размер распакованного архива превышает ${formatSize(MAX_UNCOMPRESSED_BYTES)}")
                        }
                    }
                    files[name] = size
                    name.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let { addDirWithParents(dirs, it) }
                }
                zip.closeEntry()
            }
        }
        if (files.isEmpty() && dirs.isEmpty()) throw ArchiveException("файл пуст или не является ZIP-архивом")
        return Listing(files, dirs)
    }

    // Нормализует имя элемента; возвращает null для элементов, которые нужно игнорировать.
    private fun normalize(raw: String): String? {
        val parts = raw.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        if (parts.first() == "__MACOSX" || parts.last() == ".DS_Store") return null
        return parts.joinToString("/")
    }

    private fun addDirWithParents(dirs: MutableSet<String>, dir: String) {
        var current = dir
        while (current.isNotEmpty() && dirs.add(current)) {
            current = current.substringBeforeLast('/', "")
        }
    }

    // Возвращает префикс корня: "" или "папка/".
    private fun detectProjectRoot(listing: Listing): String {
        if ("settings.gradle.kts" in listing.files || "build.gradle.kts" in listing.files) return ""
        // Самая верхняя папка с settings.gradle.kts: buildSrc и другие вложенные папки находятся глубже.
        listing.files.keys
            .filter { it.endsWith("/settings.gradle.kts") }
            .minByOrNull { it.count { c -> c == '/' } }
            ?.let { return it.substringBeforeLast('/') + "/" }
        // Одна папка, в которую завёрнут проект.
        val topLevel = (listing.files.keys + listing.dirs).map { it.substringBefore('/') }.toSet()
        val single = topLevel.singleOrNull()
        if (single != null && single in listing.dirs) return "$single/"
        return ""
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "%.1f МБ".format(java.util.Locale.ROOT, bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "%.1f КБ".format(java.util.Locale.ROOT, bytes / 1024.0)
        else -> "$bytes Б"
    }
}
