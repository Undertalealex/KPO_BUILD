package org.build.storing

import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes

// Хранит байты артефактов на локальном диске.
// Имя файла состоит только из созданного идентификатора, поэтому имя от пользователя не может выйти за пределы root.
class ArtifactStorage(private val root: Path) {
    init {
        root.createDirectories()
    }

    data class Saved(val path: Path, val sha256: String)

    fun save(artifactId: String, bytes: ByteArray): Saved {
        val path = root.resolve("$artifactId.bin")
        path.writeBytes(bytes)
        return Saved(path, sha256(bytes))
    }

    fun read(storagePath: String): ByteArray? {
        val path = Path.of(storagePath)
        return if (path.exists()) path.readBytes() else null
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
