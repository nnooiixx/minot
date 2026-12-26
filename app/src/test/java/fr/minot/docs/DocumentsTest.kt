package fr.minot.docs

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentsTest {
    private fun zip(name: String, content: String) = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { it.putNextEntry(ZipEntry(name)); it.write(content.toByteArray()) } }.toByteArray()

    @Test fun wordParagraphs() {
        val file = zip("word/document.xml", "<w:document><w:body><w:p><w:r><w:t>Bonjour </w:t></w:r><w:r><w:t>Marseille</w:t></w:r></w:p><w:p><w:r><w:t>a</w:t><w:tab/><w:t>b</w:t></w:r></w:p></w:body></w:document>")
        assertEquals("Bonjour Marseille\na\tb", docx(ByteArrayInputStream(file)).pages.single())
        assertThrows(IOException::class.java) { docx(ByteArrayInputStream(zip("autre.xml", "x"))) }
        assertThrows(IOException::class.java) { docx(ByteArrayInputStream(zip("word/document.xml", "a".repeat(25_000_000)))) }
    }
    @Test fun formatsAndEncodings() {
        assertEquals(Format.PDF, formatOf("x", "application/pdf"))
        assertEquals(Format.TEXT, formatOf("Main.kt", "application/octet-stream"))
        assertEquals(Format.IMAGE, formatOf("capture", "image/png"))
        assertNull(formatOf("jeu.apk", "application/vnd.android.package-archive"))
        assertEquals("été", decodeText("été".toByteArray(charset("windows-1252"))))
        assertEquals("été", decodeText("été".toByteArray()))
        assertThrows(IOException::class.java) { decodeText(ByteArray(100)) }
    }
    private val report = Pages((1..30).map { "Chapitre $it. " + "Texte de remplissage sans intérêt. ".repeat(30) + if (it == 17) " Le budget de la rénovation du port est de douze millions." else "" })

    @Test fun theUsefulPageIsFound() {
        val chosen = select(report, "Quel est le budget de rénovation ?", 1800)
        assertFalse(chosen.whole)
        assertTrue(chosen.passages.any { it.page == 17 && "douze millions" in it.text })
        val prompt = documentPrompt("Rapport.pdf", report, "budget rénovation", 1800)
        assertTrue("[p. 17]" in prompt && prompt.length < 2300)
    }
    @Test fun aGeneralRequestSamplesTheWholeDocument() {
        val pages = select(report, "Résume ce document", 3000).passages.map { it.page }
        assertTrue(pages.first() < 5 && pages.last() > 20)
        val small = Pages(listOf("Court."))
        assertTrue(select(small, "?", 500).whole)
        assertEquals(report.pages, Pages.decode(report.encode()).pages)
    }
}
