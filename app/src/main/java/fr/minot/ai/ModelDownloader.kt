package fr.minot.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ModelDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
) {
    val percent: Int
        get() = if (totalBytes <= 0L) {
            0
        } else {
            ((downloadedBytes.toDouble() * 100.0) / totalBytes.toDouble())
                .coerceIn(0.0, 100.0)
                .toInt()
        }

    val fraction: Float
        get() = if (totalBytes <= 0L) {
            0f
        } else {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        }
}

class ModelDownloader {
    suspend fun download(
        model: AiModel,
        destination: File,
        onProgress: (ModelDownloadProgress) -> Unit,
    ) = withContext(Dispatchers.IO) {
        require(model.sizeBytes > 0L) { "La taille du modèle doit être positive" }
        val partial = File(destination.parentFile, "${destination.name}.part")
        if (destination.isFile && destination.length() == model.sizeBytes) {
            if (destination.sha256().equals(model.sha256, ignoreCase = true)) {
                partial.delete()
                onProgress(ModelDownloadProgress(model.sizeBytes, model.sizeBytes))
                return@withContext
            }
            if (!destination.delete()) {
                throw IOException("Impossible de supprimer le fichier corrompu")
            }
            partial.delete()
        }
        destination.parentFile?.mkdirs()
        var offset = partial.length().takeIf { it > 0L && it < model.sizeBytes } ?: 0L
        val availableSpace = destination.parentFile?.usableSpace ?: 0L
        val requiredSpace = model.sizeBytes - offset
        if (availableSpace > 0L && availableSpace < requiredSpace) {
            throw IOException("Espace insuffisant : $requiredSpace octets requis")
        }
        if (offset == 0L) {
            partial.delete()
        }
        val connection = URL(model.url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        connection.useCaches = false
        connection.setRequestProperty("Accept-Encoding", "identity")
        try {
            if (offset > 0L) {
                connection.setRequestProperty("Range", "bytes=$offset-")
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("Téléchargement refusé : HTTP $status")
            }
            val append = offset > 0L && status == HttpURLConnection.HTTP_PARTIAL
            if (offset > 0L && !append) {
                offset = 0L
                partial.delete()
            }
            if (append) {
                val contentRange = connection.getHeaderField("Content-Range").orEmpty()
                if (!contentRange.startsWith("bytes $offset-", ignoreCase = true)) {
                    throw IOException("Le serveur a refusé la reprise du téléchargement")
                }
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = offset
            if (append) {
                partial.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1_024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count > 0) digest.update(buffer, 0, count)
                    }
                }
            }
            onProgress(ModelDownloadProgress(downloaded, model.sizeBytes))
            connection.inputStream.use { input ->
                FileOutputStream(partial, append).use { output ->
                    val buffer = ByteArray(64 * 1_024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        onProgress(ModelDownloadProgress(downloaded, model.sizeBytes))
                    }
                    output.fd.sync()
                }
            }
            if (downloaded != model.sizeBytes) {
                throw IOException("Taille incomplète : $downloaded/${model.sizeBytes}")
            }
            val actual = digest.digest().toHex()
            if (!actual.equals(model.sha256, ignoreCase = true)) {
                throw IOException("Empreinte SHA-256 invalide")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("Impossible de remplacer l’ancien modèle")
            }
            if (!partial.renameTo(destination)) {
                partial.copyTo(destination, overwrite = true)
                partial.delete()
            }
            onProgress(ModelDownloadProgress(model.sizeBytes, model.sizeBytes))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

}
