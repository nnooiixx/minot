package fr.minot.app

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import fr.minot.ai.*
import fr.minot.memory.*
import fr.minot.voice.echo
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ReliabilityTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val model = MinotModelCatalog.seed.first { it.id == "whisper-tiny" }
    private fun until(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 15_000
        while (!condition()) { if (System.currentTimeMillis() > limit) fail(what); Thread.sleep(5) }
    }

    @Test fun aNetworkCutIsRetriedAndARefusalIsNot() {
        var tries = 0
        val waits = mutableListOf<Int>()
        val downloads = Downloads(app, { _, progress -> progress(1000L * ++tries); if (tries < 4) throw IOException("coupure") }, { waits += it })
        downloads.start(model)
        until("fin") { downloads.state.value[model.id]?.done == true }
        assertEquals(4, tries)
        assertEquals("chaque progrès remet l’attente au minimum", listOf(0, 0, 0), waits)
        var refused = 0
        val blocked = Downloads(app, { _, _ -> refused++; throw DownloadRefused("Licence") }, {})
        blocked.start(model)
        until("refus") { blocked.state.value[model.id]?.running == false }
        assertEquals("Licence", blocked.state.value[model.id]!!.error)
        assertEquals(1, refused)
        assertEquals(listOf(3000L, 6000L, 60000L), listOf(0, 1, 9).map(::retryDelay))
    }

    @Test fun anInterruptedDownloadResumesButAPausedOneDoesNot() {
        val stuck = Downloads(app, { _, _ -> awaitCancellation() }, {})
        stuck.start(model)
        var resumed = 0
        val next = Downloads(app, { _, _ -> resumed++ }, {})
        next.resume(); until("reprise") { resumed == 1 && next.state.value[model.id]?.done == true }
        stuck.pause(model.id)
        Downloads(app, { _, _ -> resumed++ }, {}).resume()
        Thread.sleep(100)
        assertEquals(1, resumed)
    }

    @Test fun backupsAreSealed() {
        val big = java.util.Random(1).let { r -> ByteArray(200_000).also(r::nextBytes) }
        val out = ByteArrayOutputStream()
        Backup.write(out, "mot de passe é", 1000, sequenceOf("t-1" to "bonjour".toByteArray(), "b-2" to big))
        val sealed = out.toByteArray()
        fun open(bytes: ByteArray, password: String = "mot de passe é") = buildMap { Backup.read(ByteArrayInputStream(bytes), password) { n, b -> put(n, b) } }
        open(sealed).let { assertEquals("bonjour", String(it.getValue("t-1"))); assertArrayEquals(big, it.getValue("b-2")) }
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains("bonjour"))
        assertTrue(assertThrows(IOException::class.java) { open(sealed, "faux") }.message!!.contains("Mot de passe"))
        assertThrows(IOException::class.java) { open(sealed.copyOf(sealed.size - 40)) }
        assertThrows(IOException::class.java) { open(sealed.clone().also { it[sealed.size / 2] = (it[sealed.size / 2] + 1).toByte() }) }
        // Couper juste après le premier bloc ne doit pas passer pour une fin normale.
        assertThrows(IOException::class.java) { open(sealed.copyOf(28 + 5 + 65536 + 16)) }
        // Vecteur de référence de PBKDF2-HMAC-SHA256 (RFC 7914).
        assertEquals("55ac046e56e3089fec1691c22544b605", Backup.key("passwd", "salt".toByteArray(), 1).encoded.take(16).joinToString("") { "%02x".format(it) })
    }

    @Test fun aNewPhoneRecoversEverything() {
        val scope = app.scope
        runBlocking { app.history.load().join(); app.facts.load().join() }
        val photo = runBlocking { app.history.store(byteArrayOf(1, 2, 3), false) }
        val thread = ThreadData(5, listOf(ChatMessage(6, "Photo du port", true, files = listOf(Attachment(Kind.IMAGE, photo, "Photo")))), updated = 10)
        app.history.save(thread)
        app.facts.add("Je suis végétarien")
        app.secrets.set(Secrets.BRAVE, "cle-secrete")
        until("écriture") { app.vault.has("t-5") && app.vault.has("facts") }
        val file = ByteArrayOutputStream()
        val uri = Uri.parse("content://exemple/sauvegarde")
        shadowOf(app.contentResolver).registerOutputStream(uri, file)
        app.backups.export(uri, "correct horse")
        until("sauvegarde") { !app.backups.state.value.busy }
        assertFalse(app.backups.state.value.message, app.backups.state.value.failed)

        app.history.delete(thread); app.facts.clear(); app.secrets.set(Secrets.BRAVE, "")
        until("effacement") { !app.vault.has("t-5") && !app.vault.has(photo) }
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { file.toByteArray().inputStream() }
        app.backups.restore(uri, "mauvais mot"); until("refus") { !app.backups.state.value.busy }
        assertTrue(app.backups.state.value.failed); assertTrue(app.history.library.value.threads.isEmpty())
        app.backups.restore(uri, "correct horse"); until("restauration") { !app.backups.state.value.busy }
        assertEquals("Photo du port", app.history.library.value.threads.single().title)
        assertArrayEquals(byteArrayOf(1, 2, 3), runBlocking { app.history.fetch(photo) })
        assertEquals("Je suis végétarien", app.facts.facts.value.single().text)
        assertNull(app.secrets.get(Secrets.BRAVE))
    }

    @Test fun minotRecognisesItsOwnVoice() {
        val said = "Il fait beau sur le Vieux-Port, avec quatorze degrés cet après-midi."
        assertTrue(echo("beau sur le vieux port avec quatorze", said))
        assertFalse(echo("Attends, parle-moi plutôt de demain", said))
        assertFalse(echo("Stop", said))
    }

    @Test fun theReportContainsOnlyMeasurements() {
        app.facts.add("Mon secret")
        val text = fr.minot.ui.report(app, model, listOf(BenchResult(Accelerator.GPU, 100.0, 20.0, .5, 1.0)))
        assertTrue(text.contains("génération 20,0 tok/s")); assertFalse(text.contains("secret"))
    }
}
