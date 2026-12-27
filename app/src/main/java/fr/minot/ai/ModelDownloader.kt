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

/** Réessayer ne servirait à rien : licence, place, fichier invalide. Les autres erreurs sont des coupures passagères. */
open class DownloadRefused(message: String) : IOException(message)
private class IntegrityException(message: String) : DownloadRefused(message)

/** Le jeton n’est transmis qu’à Hugging Face, jamais au serveur de fichiers vers lequel il redirige. */
internal fun mayReceiveToken(url: URL) = url.protocol == "https" && url.host == "huggingface.co" && url.port in setOf(-1, 443)

class ModelDownloader(private val token: () -> String? = { null }) {
    private fun open(address: String, offset: Long): HttpURLConnection {
        var url = URL(address)
        repeat(6) {
            val connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 30_000
            connection.readTimeout = 60_000
            connection.useCaches = false
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0L) connection.setRequestProperty("Range", "bytes=$offset-")
            if (mayReceiveToken(url)) token()?.takeIf { it.isNotBlank() }?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (connection.responseCode !in setOf(301, 302, 303, 307, 308)) return connection
            val next = connection.getHeaderField("Location")
            connection.disconnect()
            val target = URL(url, next ?: throw IOException("Redirection invalide"))
            if (url.protocol == "https" && target.protocol != "https") throw IOException("Redirection refusée")
            url = target
        }
        throw IOException("Trop de redirections")
    }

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
            throw DownloadRefused("Espace insuffisant : libère au moins ${(requiredSpace - availableSpace) / 1_000_000 + 1} Mo.")
        }
        if (offset == 0L) {
            partial.delete()
        }
        val connection = open(model.url, offset)
        try {
            val status = connection.responseCode
            if (model.gated && status in setOf(401, 403)) {
                throw DownloadRefused("Accepte la licence de ce modèle sur huggingface.co, puis ajoute ton jeton dans Réglages.")
            }
            if (status == 416) {
                partial.delete()
                throw IOException("Reprise refusée. Le téléchargement recommence.")
            }
            if (status in 400..499 && status !in setOf(408, 425, 429)) throw DownloadRefused("Téléchargement refusé : HTTP $status")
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
                throw IOException("Connexion interrompue. Reprends le téléchargement.")
            }
            val actual = digest.digest().toHex()
            if (!actual.equals(model.sha256, ignoreCase = true)) {
                throw IntegrityException("Empreinte SHA-256 invalide")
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
        } catch (error: IntegrityException) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

}
