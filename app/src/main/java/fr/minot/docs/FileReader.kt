package fr.minot.docs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.*
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface Loaded {
    val name: String
    /** JPEG réencodé : la position GPS et les autres métadonnées de la photo ne sont pas conservées. */
    class Picture(override val name: String, val jpeg: ByteArray, val text: String) : Loaded
    class Text(override val name: String, val pages: Pages, val scanned: Boolean) : Loaded
}

internal suspend fun pdfPages(context: Context, file: File): Pages = withContext(Dispatchers.IO) {
    PDFBoxResourceLoader.init(context.applicationContext)
    try {
        PDDocument.load(file, MemoryUsageSetting.setupMixed(24L * 1024 * 1024).setTempDir(context.cacheDir)).use { document ->
            val count = minOf(document.numberOfPages, 300)
            var size = 0
            val pages = mutableListOf<String>()
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            for (page in 1..count) {
                ensureActive()
                stripper.startPage = page
                stripper.endPage = page
                val text = stripper.getText(document).replace("\u000c", "").trim()
                size += text.length
                if (size > MAX_TEXT) return@use Pages(pages, true)
                pages += text
            }
            Pages(pages, document.numberOfPages > count)
        }
    } catch (_: InvalidPasswordException) { throw IOException("Ce PDF est protégé par un mot de passe.") }
      catch (_: OutOfMemoryError) { throw IOException("Ce PDF est trop lourd pour ce téléphone.") }
}

/** Reconnaissance de texte sur le téléphone. Le modèle est inclus dans l’application. */
object Ocr {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    suspend fun read(bitmap: Bitmap): String = suspendCancellableCoroutine { next ->
        client.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { if (next.isActive) next.resume(it.textBlocks.joinToString("\n") { b -> b.text }) }
            .addOnFailureListener { if (next.isActive) next.resumeWithException(it) }
    }
}

class FileReader(private val context: Context, private val ocr: suspend (Bitmap) -> String = Ocr::read) {
    suspend fun read(uri: Uri): Loaded = withContext(Dispatchers.IO) {
        if (uri.scheme != "content") throw IOException("Fichier refusé.")
        val resolver = context.contentResolver
        var name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.let { n -> name = n } }
        }
        name = name.replace(Regex("[\\p{Cntrl}/\\\\]"), " ").trim().take(80).ifBlank { "Document" }
        val format = formatOf(name, resolver.getType(uri)) ?: throw IOException("Format non pris en charge. Essaie un PDF, un document Word, une image ou un fichier texte.")
        val stream = resolver.openInputStream(uri) ?: throw IOException("Fichier introuvable.")
        stream.use { input ->
            when (format) {
                Format.IMAGE -> picture(name, input.readAtMost(40_000_000))
                Format.DOCX -> text(name, docx(ByteArrayInputStream(input.readAtMost(40_000_000))))
                Format.HTML -> text(name, Pages(listOf(html(Jsoup.parse(ByteArrayInputStream(input.readAtMost(8_000_000)), null, "")).take(MAX_TEXT))))
                Format.TEXT -> decodeText(input.readAtMost(8_000_000)).let { text(name, Pages(listOf(it.take(MAX_TEXT)), it.length > MAX_TEXT)) }
                Format.PDF -> {
                    val copy = File.createTempFile("lecture", ".pdf", context.cacheDir)
                    try {
                        copy.outputStream().use { out -> copyAtMost(input, out, 80_000_000) }
                        val pages = pdfPages(context, copy)
                        if (pages.pages.sumOf { it.length } >= pages.pages.size * 20) text(name, pages)
                        else text(name, scan(copy), true)
                    } finally { copy.delete() }
                }
            }
        }
    }

    private fun copyAtMost(input: java.io.InputStream, output: java.io.OutputStream, limit: Long) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return
            total += count
            if (total > limit) throw IOException("Fichier trop volumineux (80 Mo maximum).")
            output.write(buffer, 0, count)
        }
    }

    private fun text(name: String, pages: Pages, scanned: Boolean = false): Loaded {
        if (pages.pages.all { it.isBlank() }) throw IOException("Aucun texte lisible dans ce document.")
        return Loaded.Text(name, pages, scanned)
    }

    private suspend fun scan(file: File): Pages {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = minOf(renderer.pageCount, 30)
                val pages = (0 until count).map { index ->
                    currentCoroutineContext().ensureActive()
                    val bitmap = renderer.openPage(index).use { page ->
                        val scale = 1800f / maxOf(page.width, page.height).coerceAtLeast(1)
                        Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(android.graphics.Color.WHITE)
                            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                    try { ocr(bitmap) } finally { bitmap.recycle() }
                }
                return Pages(pages, renderer.pageCount > count)
            }
        }
    }

    suspend fun picture(name: String, bytes: ByteArray): Loaded.Picture = withContext(Dispatchers.Default) {
        val bitmap = decode(bytes, 1600) ?: throw IOException("Image illisible.")
        val text = try { ocr(bitmap) } catch (stop: CancellationException) { throw stop } catch (_: Exception) { "" }
        val side = maxOf(bitmap.width, bitmap.height)
        val small = if (side <= 1024) bitmap else Bitmap.createScaledBitmap(bitmap,
            (bitmap.width * 1024L / side).toInt().coerceAtLeast(1), (bitmap.height * 1024L / side).toInt().coerceAtLeast(1), true)
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 88, out)
        Loaded.Picture(name, out.toByteArray(), text.trim().take(4000))
    }

    companion object {
        internal fun decode(bytes: ByteArray, limit: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= limit) sample *= 2
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val angle = runCatching {
                when (exif(bytes)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }.getOrDefault(0f)
            return if (angle == 0f) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(angle) }, true)
        }
        private fun exif(bytes: ByteArray) =
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }
}
