package com.inkrest.app.data.model

import android.content.Context
import com.inkrest.app.engine.ocr.TrOcrTokenizer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class TrOcrModelFile(
    val role: String,
    val url: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long,
)

data class TrOcrModelManifest(
    val id: String,
    val displayName: String,
    val version: String,
    val task: String,
    val license: String,
    val attribution: String,
    val sourceUrl: String,
    val tokenizerAsset: String,
    val inputWidth: Int,
    val inputHeight: Int,
    val decoderStartTokenId: Int,
    val eosTokenId: Int,
    val maxTokens: Int,
    val files: List<TrOcrModelFile>,
) {
    val totalBytes: Long
        get() = files.sumOf { it.sizeBytes }

    val sizeMb: Int
        get() = ((totalBytes + MB - 1L) / MB).toInt().coerceAtLeast(1)

    private companion object {
        const val MB = 1024L * 1024L
    }
}

/**
 * Owns the optional TrOCR handwriting recognition files (encoder + decoder) and the bundled
 * tokenizer asset. Downloads are user-triggered, written to temporary files, verified by size and
 * SHA-256, and only installed after every file passes verification.
 */
class TrOcrModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val tokenizerLock = Any()

    @Volatile
    private var cachedTokenizer: TrOcrTokenizer? = null

    val manifest: TrOcrModelManifest by lazy { loadManifest() }

    fun fileFor(file: TrOcrModelFile): File = File(modelDir(), file.fileName)

    fun availability(): ModelAvailability {
        val manifest = manifest
        if (manifest.files.isEmpty()) return ModelAvailability.INVALID
        val dir = modelDir()
        val files = manifest.files.map { File(dir, it.fileName) }
        if (files.none { it.exists() }) return ModelAvailability.NOT_INSTALLED
        val marker = markerFile(manifest)
        val marked = marker.exists() && marker.readText().trim() == markerContent(manifest)
        val valid = files.all { file ->
            manifest.files.first { it.fileName == file.name }.let { entry ->
                file.exists() && file.length() == entry.sizeBytes
            }
        }
        return if (marked && valid) ModelAvailability.READY else ModelAvailability.INVALID
    }

    fun tokenizer(): TrOcrTokenizer? = synchronized(tokenizerLock) {
        cachedTokenizer ?: runCatching {
            appContext.assets.open(manifest.tokenizerAsset)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
                .let(TrOcrTokenizer::parse)
        }.getOrNull()?.also { cachedTokenizer = it }
    }

    suspend fun download(onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit): Result<Unit> =
        withContext(Dispatchers.IO) {
            val manifest = manifest
            val dir = modelDir().apply { mkdirs() }
            val totalBytes = manifest.totalBytes
            try {
                var completedBytes = 0L
                for (entry in manifest.files) {
                    ensureActive()
                    val partFile = File(dir, "${entry.fileName}.part")
                    partFile.delete()
                    val connection = (URL(entry.url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 30_000
                        readTimeout = 120_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "INKREST/1.0 (Android)")
                        setRequestProperty("Accept-Encoding", "identity")
                    }
                    try {
                        val status = connection.responseCode
                        if (status !in 200..299) {
                            throw IOException("Model download failed with HTTP $status")
                        }
                        val digest = MessageDigest.getInstance("SHA-256")
                        var downloaded = 0L
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        connection.inputStream.use { input ->
                            FileOutputStream(partFile).use { output ->
                                while (true) {
                                    ensureActive()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    digest.update(buffer, 0, read)
                                    downloaded += read
                                    if (downloaded > entry.sizeBytes + MAX_OVERRUN_BYTES) {
                                        throw IOException("Model download is larger than expected")
                                    }
                                    val overall = completedBytes + downloaded
                                    onProgress(overall.coerceAtMost(totalBytes), totalBytes)
                                }
                            }
                        }
                        val hash = digest.digest().toHex()
                        if (downloaded != entry.sizeBytes) {
                            throw IOException("Model size mismatch")
                        }
                        if (!hash.equals(entry.sha256, ignoreCase = true)) {
                            throw IOException("Model checksum mismatch")
                        }
                        completedBytes += downloaded
                        onProgress(completedBytes.coerceAtMost(totalBytes), totalBytes)
                    } finally {
                        connection.disconnect()
                    }
                }

                for (entry in manifest.files) {
                    val partFile = File(dir, "${entry.fileName}.part")
                    val destination = File(dir, entry.fileName)
                    if (destination.exists()) destination.delete()
                    if (!partFile.renameTo(destination)) {
                        partFile.copyTo(destination, overwrite = true)
                        partFile.delete()
                    }
                }
                markerFile(manifest).writeText(markerContent(manifest))
                Result.success(Unit)
            } catch (error: CancellationException) {
                manifest.files.forEach { File(dir, "${it.fileName}.part").delete() }
                throw error
            } catch (error: Exception) {
                manifest.files.forEach { File(dir, "${it.fileName}.part").delete() }
                Result.failure(error)
            }
        }

    fun remove() {
        val manifest = manifest
        val dir = modelDir()
        manifest.files.forEach { File(dir, it.fileName).delete() }
        markerFile(manifest).delete()
    }

    private fun modelDir(): File = File(appContext.filesDir, MODEL_DIR).apply { mkdirs() }

    private fun markerFile(manifest: TrOcrModelManifest): File =
        File(modelDir(), "${manifest.id}.sha256")

    private fun markerContent(manifest: TrOcrModelManifest): String =
        manifest.files.joinToString(separator = "\n") { entry ->
            "${entry.role}:${entry.sha256}:${entry.sizeBytes}"
        }

    private fun loadManifest(): TrOcrModelManifest {
        val json = appContext.assets.open(MANIFEST_ASSET).bufferedReader().use { it.readText() }
        val obj = JSONObject(json)
        val filesArray = obj.getJSONArray("files")
        val files = ArrayList<TrOcrModelFile>(filesArray.length())
        for (index in 0 until filesArray.length()) {
            val file = filesArray.getJSONObject(index)
            files.add(
                TrOcrModelFile(
                    role = file.getString("role"),
                    url = file.getString("url"),
                    fileName = file.getString("fileName"),
                    sha256 = file.getString("sha256"),
                    sizeBytes = file.getLong("sizeBytes"),
                ),
            )
        }
        return TrOcrModelManifest(
            id = obj.getString("id"),
            displayName = obj.getString("displayName"),
            version = obj.getString("version"),
            task = obj.getString("task"),
            license = obj.getString("license"),
            attribution = obj.getString("attribution"),
            sourceUrl = obj.getString("sourceUrl"),
            tokenizerAsset = obj.getString("tokenizerAsset"),
            inputWidth = obj.getInt("inputWidth"),
            inputHeight = obj.getInt("inputHeight"),
            decoderStartTokenId = obj.getInt("decoderStartTokenId"),
            eosTokenId = obj.getInt("eosTokenId"),
            maxTokens = obj.getInt("maxTokens"),
            files = files.toList(),
        )
    }

    private fun ByteArray.toHex(): String = joinToString(separator = "") { byte ->
        (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
    }

    private companion object {
        const val MODEL_DIR = "models/trocr"
        const val MANIFEST_ASSET = "models/trocr/manifest.json"
        const val MAX_OVERRUN_BYTES = 1024L * 1024L
    }
}
