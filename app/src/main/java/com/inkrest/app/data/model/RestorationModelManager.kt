package com.inkrest.app.data.model

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class ModelAvailability {
    NOT_INSTALLED,
    READY,
    INVALID,
}

data class RestorationModelManifest(
    val id: String,
    val displayName: String,
    val version: String,
    val task: String,
    val url: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long,
    val license: String,
    val attribution: String,
    val sourceUrl: String,
    val inputName: String,
    val outputName: String,
    val inputWidth: Int,
    val inputHeight: Int,
)

/**
 * Owns the optional restoration model file. Downloads are user-triggered, written to a
 * temporary file, and only installed after size and SHA-256 verification pass.
 */
class RestorationModelManager(context: Context) {
    private val appContext = context.applicationContext

    val manifest: RestorationModelManifest by lazy { loadManifest() }

    fun modelFile(): File = File(File(appContext.filesDir, MODEL_DIR), manifest.fileName)

    fun availability(): ModelAvailability {
        val file = modelFile()
        if (!file.exists()) return ModelAvailability.NOT_INSTALLED
        val marker = markerFile()
        val marked = marker.exists() && marker.readText().trim() == manifest.sha256
        return if (marked && file.length() == manifest.sizeBytes) {
            ModelAvailability.READY
        } else {
            ModelAvailability.INVALID
        }
    }

    suspend fun download(onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit): Result<Unit> =
        withContext(Dispatchers.IO) {
            val modelsDir = File(appContext.filesDir, MODEL_DIR).apply { mkdirs() }
            val tempFile = File(modelsDir, "${manifest.fileName}.part")
            tempFile.delete()
            try {
                val connection = (URL(manifest.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "INKREST/1.0 (Android)")
                    setRequestProperty("Accept-Encoding", "identity")
                }
                try {
                    val status = connection.responseCode
                    if (status !in 200..299) {
                        throw IOException("Model download failed with HTTP $status")
                    }
                    val totalBytes = connection.contentLengthLong
                        .takeIf { it > 0L }
                        ?: manifest.sizeBytes
                    val digest = MessageDigest.getInstance("SHA-256")
                    var downloaded = 0L
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    connection.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloaded += read
                                if (downloaded > manifest.sizeBytes + MAX_OVERRUN_BYTES) {
                                    throw IOException("Model download is larger than expected")
                                }
                                onProgress(downloaded, totalBytes)
                            }
                        }
                    }
                    val hash = digest.digest().toHex()
                    if (downloaded != manifest.sizeBytes) {
                        throw IOException("Model size mismatch")
                    }
                    if (!hash.equals(manifest.sha256, ignoreCase = true)) {
                        throw IOException("Model checksum mismatch")
                    }

                    val destination = modelFile()
                    if (destination.exists()) destination.delete()
                    if (!tempFile.renameTo(destination)) {
                        tempFile.copyTo(destination, overwrite = true)
                        tempFile.delete()
                    }
                    markerFile().writeText(manifest.sha256)
                    Result.success(Unit)
                } finally {
                    connection.disconnect()
                }
            } catch (error: CancellationException) {
                tempFile.delete()
                throw error
            } catch (error: Exception) {
                tempFile.delete()
                Result.failure(error)
            }
        }

    fun remove() {
        modelFile().delete()
        markerFile().delete()
    }

    private fun markerFile(): File = File(File(appContext.filesDir, MODEL_DIR), "${manifest.id}.sha256")

    private fun loadManifest(): RestorationModelManifest {
        val json = appContext.assets.open(MANIFEST_ASSET).bufferedReader().use { it.readText() }
        val obj = JSONObject(json)
        return RestorationModelManifest(
            id = obj.getString("id"),
            displayName = obj.getString("displayName"),
            version = obj.getString("version"),
            task = obj.getString("task"),
            url = obj.getString("url"),
            fileName = obj.getString("fileName"),
            sha256 = obj.getString("sha256"),
            sizeBytes = obj.getLong("sizeBytes"),
            license = obj.getString("license"),
            attribution = obj.getString("attribution"),
            sourceUrl = obj.getString("sourceUrl"),
            inputName = obj.getString("inputName"),
            outputName = obj.getString("outputName"),
            inputWidth = obj.getInt("inputWidth"),
            inputHeight = obj.getInt("inputHeight"),
        )
    }

    private fun ByteArray.toHex(): String = joinToString(separator = "") { byte ->
        (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
    }

    private companion object {
        const val MODEL_DIR = "models"
        const val MANIFEST_ASSET = "models/docshadow_sd7k.json"
        const val MAX_OVERRUN_BYTES = 1024L * 1024L
    }
}
