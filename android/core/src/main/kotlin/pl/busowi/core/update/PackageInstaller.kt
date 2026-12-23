package pl.busowi.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pl.busowi.core.data.SUPPORTED_SCHEMA_VERSION
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

private const val CHECKSUM_CHARACTERS_IN_NAME = 16

const val DATA_RELEASE_URL = "https://github.com/110kc3/busowi/releases/download/data-latest"

@Serializable
data class PackageFile(
    val file: String,
    val bytes: Long,
    val sha256: String,
)

@Serializable
data class PackageManifest(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("feed_version") val feedVersion: String,
    @SerialName("first_date") val firstDate: String,
    @SerialName("last_date") val lastDate: String,
    val `package`: PackageFile,
) {
    val installedFileName: String get() = "$feedVersion-${`package`.sha256.take(CHECKSUM_CHARACTERS_IN_NAME)}.sqlite"
}

sealed interface InstallResult {
    data class Installed(val feedVersion: String) : InstallResult
    data class AlreadyCurrent(val feedVersion: String) : InstallResult
    data class AppUpdateRequired(val schemaVersion: Int) : InstallResult
}

private val manifestJson = Json { ignoreUnknownKeys = true }

fun parseManifest(text: String): PackageManifest = manifestJson.decodeFromString(PackageManifest.serializer(), text)

class PackageInstaller(
    private val directory: File,
    private val releaseUrl: String = DATA_RELEASE_URL,
    private val open: (String) -> InputStream = ::httpStream,
    private val isUsable: (File) -> Boolean,
) {
    private val currentPointer = File(directory, "current.txt")
    private val previousPointer = File(directory, "previous.txt")

    fun currentPackage(): File? = pointed(currentPointer)

    fun previousPackage(): File? = pointed(previousPointer)

    fun fallBackToPrevious(): File? {
        val previous = previousPackage() ?: return null
        writePointer(currentPointer, previous.name)
        previousPointer.delete()
        return previous
    }

    fun update(): InstallResult {
        directory.mkdirs()
        val manifest = parseManifest(open("$releaseUrl/manifest.json").use { it.readBytes().decodeToString() })
        if (manifest.schemaVersion > SUPPORTED_SCHEMA_VERSION) return InstallResult.AppUpdateRequired(manifest.schemaVersion)
        val target = File(directory, manifest.installedFileName)
        if (currentPackage()?.name == target.name) return InstallResult.AlreadyCurrent(manifest.feedVersion)
        val staging = File(directory, "${target.name}.download")
        try {
            downloadVerified(manifest.`package`, staging)
            if (!isUsable(staging)) throw IOException("downloaded package failed the integrity check")
            if (!staging.renameTo(target)) throw IOException("cannot move package into place")
        } finally {
            staging.delete()
        }
        activate(target)
        return InstallResult.Installed(manifest.feedVersion)
    }

    private fun downloadVerified(file: PackageFile, destination: File) {
        val digest = MessageDigest.getInstance("SHA-256")
        open("$releaseUrl/${file.file}").use { raw ->
            val hashing = DigestInputStream(raw, digest)
            val unpacked = GZIPInputStream(hashing)
            destination.outputStream().use { unpacked.copyTo(it) }
            hashing.readBytes()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(file.sha256, ignoreCase = true)) throw IOException("checksum mismatch for ${file.file}")
    }

    private fun activate(target: File) {
        val current = currentPackage()
        if (current != null && current.name != target.name) writePointer(previousPointer, current.name)
        writePointer(currentPointer, target.name)
        val keep = setOfNotNull(target.name, previousPackage()?.name)
        directory.listFiles { file -> file.name.endsWith(".sqlite") && file.name !in keep }?.forEach { it.delete() }
    }

    private fun pointed(pointer: File): File? {
        if (!pointer.exists()) return null
        return File(directory, pointer.readText().trim()).takeIf { it.exists() }
    }

    private fun writePointer(pointer: File, name: String) {
        val temporary = File(directory, "${pointer.name}.tmp")
        temporary.writeText(name)
        if (!temporary.renameTo(pointer)) throw IOException("cannot update ${pointer.name}")
    }
}

private fun httpStream(url: String): InputStream {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 60_000
    connection.instanceFollowRedirects = true
    connection.setRequestProperty("User-Agent", "busowi-app")
    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
        connection.disconnect()
        throw IOException("HTTP ${connection.responseCode} from $url")
    }
    return connection.inputStream
}
