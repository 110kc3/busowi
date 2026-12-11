package pl.busowi.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

private const val MAP_RELEASE_URL = "https://github.com/110kc3/busowi/releases/download/map-silesia/"
private const val MANIFEST = "map-manifest.json"

sealed interface OfflineMapState {
    data object Missing : OfflineMapState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : OfflineMapState
    data class Ready(val file: File) : OfflineMapState
    data class Failed(val message: String) : OfflineMapState
}

class OfflineMaps(context: Context, private val scope: CoroutineScope) {
    private val directory = File(context.filesDir, "maps")
    private val mutableState = MutableStateFlow(installedState())
    val state: StateFlow<OfflineMapState> = mutableState
    private var job: Job? = null

    private fun installedFile(): File? =
        directory.listFiles { file -> file.name.endsWith(".pmtiles") }?.maxByOrNull { it.lastModified() }

    private fun installedState(): OfflineMapState = installedFile()?.let { OfflineMapState.Ready(it) } ?: OfflineMapState.Missing

    fun download() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            try {
                val manifest = JSONObject(String(fetch(MAP_RELEASE_URL + MANIFEST), Charsets.UTF_8))
                val name = manifest.getString("file")
                val total = manifest.getLong("bytes")
                val expected = manifest.getString("sha256")
                directory.mkdirs()
                val partial = File(directory, "$name.part")
                val digest = MessageDigest.getInstance("SHA-256")
                mutableState.value = OfflineMapState.Downloading(0, total)
                open(MAP_RELEASE_URL + name).let { connection ->
                    try {
                        connection.inputStream.use { input ->
                            partial.outputStream().use { output ->
                                val buffer = ByteArray(256 * 1024)
                                var downloaded = 0L
                                var lastReported = 0L
                                while (isActive) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    digest.update(buffer, 0, read)
                                    downloaded += read
                                    if (downloaded - lastReported > 1_000_000) {
                                        lastReported = downloaded
                                        mutableState.value = OfflineMapState.Downloading(downloaded, total)
                                    }
                                }
                            }
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (actual != expected) {
                    partial.delete()
                    throw IOException("checksum mismatch")
                }
                directory.listFiles { file -> file.name.endsWith(".pmtiles") }?.forEach { it.delete() }
                val target = File(directory, name)
                if (!partial.renameTo(target)) throw IOException("could not save the map")
                mutableState.value = OfflineMapState.Ready(target)
            } catch (error: Exception) {
                directory.listFiles { file -> file.name.endsWith(".part") }?.forEach { it.delete() }
                mutableState.value = OfflineMapState.Failed(error.message ?: error.javaClass.simpleName)
            }
        }
    }

    fun delete() {
        job?.cancel()
        directory.listFiles()?.forEach { it.delete() }
        mutableState.value = OfflineMapState.Missing
    }

    private fun open(url: String): HttpURLConnection {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "busowi-app")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IOException("HTTP ${connection.responseCode}")
        }
        return connection
    }

    private fun fetch(url: String): ByteArray {
        val connection = open(url)
        try {
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }
}
