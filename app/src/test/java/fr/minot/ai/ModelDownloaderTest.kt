package fr.minot.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.SocketException
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import kotlin.concurrent.thread

class ModelDownloaderTest {
    @Test
    fun downloadsAndVerifiesFile() {
        val body = "minot-model".toByteArray()
        val directory = tempDirectory()
        try {
            withServer(body) { url ->
                val destination = File(directory, "model.bin")
                val progress = Collections.synchronizedList(mutableListOf<ModelDownloadProgress>())
                runBlocking {
                    ModelDownloader().download(model(body, url), destination) { progress += it }
                }
                assertArrayEquals(body, destination.readBytes())
                assertEquals(100, progress.last().percent)
                assertFalse(File(directory, "model.bin.part").exists())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun replacesCorruptCompleteFileAfterChecksumFailure() {
        val body = "minot-model".toByteArray()
        val directory = tempDirectory()
        try {
            withServer(body) { url ->
                val destination = File(directory, "model.bin")
                destination.writeBytes(ByteArray(body.size) { 0 })
                runBlocking {
                    ModelDownloader().download(model(body, url), destination) {}
                }
                assertArrayEquals(body, destination.readBytes())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsInvalidHashAndRemovesPartialFile() {
        val body = "minot-model".toByteArray()
        val directory = tempDirectory()
        try {
            withServer(body) { url ->
                val destination = File(directory, "model.bin")
                val invalid = model(body, url).copy(sha256 = "0".repeat(64))
                assertThrows(IOException::class.java) {
                    runBlocking {
                        ModelDownloader().download(invalid, destination) {}
                    }
                }
                assertFalse(destination.exists())
                assertFalse(File(directory, "model.bin.part").exists())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun resumesPartialFileWithRange() {
        val body = "minot-model-resume".toByteArray()
        val directory = tempDirectory()
        try {
            withServer(body) { url ->
                val destination = File(directory, "model.bin")
                val partial = File(directory, "model.bin.part")
                val offset = 5
                partial.writeBytes(body.copyOfRange(0, offset))
                runBlocking {
                    ModelDownloader().download(model(body, url), destination) {}
                }
                assertArrayEquals(body, destination.readBytes())
                assertFalse(partial.exists())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun progressIsBounded() {
        val progress = ModelDownloadProgress(50L, 100L)
        assertEquals(50, progress.percent)
        assertEquals(0.5f, progress.fraction, 0.0001f)
        assertEquals(100, ModelDownloadProgress(200L, 100L).percent)
        assertEquals(0, ModelDownloadProgress(1L, 0L).percent)
    }

    private fun model(body: ByteArray, url: String) = AiModel(
        id = "test-model",
        name = "Test model",
        fileName = "model.bin",
        url = url,
        sizeBytes = body.size.toLong(),
        sha256 = sha256(body),
        description = "Test",
    )

    private fun withServer(body: ByteArray, block: (String) -> Unit) {
        val server = ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())
        var failure: Throwable? = null
        val worker = thread(isDaemon = true, name = "MinotTestHttp") {
            try {
                server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    input.readLine()
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        val separator = line.indexOf(':')
                        if (separator > 0) {
                            headers[line.substring(0, separator).lowercase(Locale.US)] =
                                line.substring(separator + 1).trim()
                        }
                    }
                    val range = headers["range"]
                    val offset = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    val responseBody = if (offset > 0) body.copyOfRange(offset, body.size) else body
                    val status = if (offset > 0) "206 Partial Content" else "200 OK"
                    val output = socket.getOutputStream()
                    val header = buildString {
                        append("HTTP/1.1 $status\r\n")
                        append("Content-Length: ${responseBody.size}\r\n")
                        if (offset > 0) {
                            append("Content-Range: bytes $offset-${body.size - 1}/${body.size}\r\n")
                        }
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(header.toByteArray())
                    output.write(responseBody)
                    output.flush()
                }
            } catch (error: SocketException) {
                if (!server.isClosed) failure = error
            } catch (error: Throwable) {
                failure = error
            }
        }
        try {
            block("http://${server.inetAddress.hostAddress}:${server.localPort}/model.bin")
        } finally {
            server.close()
            worker.join(5_000)
        }
        val error = failure
        if (error != null) {
            throw error
        }
    }

    private fun tempDirectory(): File =
        File(System.getProperty("java.io.tmpdir"), "minot-downloader-${System.nanoTime()}")
            .apply { mkdirs() }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            String.format(Locale.US, "%02x", it)
        }
}
