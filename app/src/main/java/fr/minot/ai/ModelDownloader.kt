package fr.minot.ai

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
import java.util.Locale

class ModelDownloader {
    suspend fun download(
        model: AiModel,
        destination: File,
        onProgress: (Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (destination.isFile && destination.length() == model.sizeBytes) {
            onProgress(100)
            return@withContext
        }
        destination.parentFile?.mkdirs()
        val partial = File(destination.parentFile, "${destination.name}.part")
        partial.delete()
        val connection = URL(model.url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("Téléchargement refusé: HTTP $status")
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: model.sizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1_024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) {
                            break
                        }
                        if (count == 0) {
                            continue
                        }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        onProgress(((downloaded * 100) / total).coerceIn(0, 99).toInt())
                    }
                    output.fd.sync()
                    val actual = digest.digest().toHex()
                    if (downloaded != model.sizeBytes) {
                        throw IOException("Taille incomplète: $downloaded/${model.sizeBytes}")
                    }
                    if (!actual.equals(model.sha256, ignoreCase = true)) {
                        throw IOException("Empreinte SHA-256 invalide")
                    }
                }
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("Impossible de remplacer l’ancien modèle")
            }
            if (!partial.renameTo(destination)) {
                partial.copyTo(destination, overwrite = true)
                partial.delete()
            }
            onProgress(100)
        } catch (error: Throwable) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun ByteArray.toHex(): String = buildString {
        for (byte in this@toHex) {
            append(String.format(Locale.US, "%02x", byte))
        }
    }
}
