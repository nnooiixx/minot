package fr.minot.memory

import fr.minot.web.Source
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.security.UnrecoverableKeyException

internal class TestKeys(var state: Int = 0) : KeyWrapper {
    override fun wrap(key: ByteArray) = key.map { (it.toInt() xor 85).toByte() }.toByteArray()
    override fun unwrap(wrapped: ByteArray): ByteArray = when (state) { 1 -> throw UnrecoverableKeyException(); 2 -> throw java.security.ProviderException("occupé"); else -> wrap(wrapped) }
}

@RunWith(RobolectricTestRunner::class)
class MemoryTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var directory: File
    @Before fun setUp() { directory = File(folder.root, "vault") }

    @Test fun filesAreEncryptedAndBoundToTheirName() {
        val vault = Vault(directory, TestKeys())
        vault.write("t-1", "secret marseillais".toByteArray())
        assertFalse(String(File(directory, "t-1").readBytes(), Charsets.ISO_8859_1).contains("marseillais"))
        assertEquals("secret marseillais", String(Vault(directory, TestKeys()).read("t-1")!!))
        File(directory, "t-1").copyTo(File(directory, "t-2"))
        assertThrows(Exception::class.java) { vault.read("t-2") }
        File(directory, "t-1").let { file -> file.writeBytes(file.readBytes().also { it[20] = (it[20] + 1).toByte() }) }
        assertThrows(Exception::class.java) { vault.read("t-1") }
        assertThrows(IllegalArgumentException::class.java) { vault.read("../x") }
        assertNull(vault.read("t-9"))
    }

    @Test fun aLostKeyKeepsOldFilesAndABusyKeystoreChangesNothing() {
        Vault(directory, TestKeys()).write("t-1", "ancien".toByteArray())
        val busy = Vault(directory, TestKeys(2))
        assertThrows(Exception::class.java) { busy.read("t-1") }
        assertEquals("ancien", String(Vault(directory, TestKeys()).read("t-1")!!))
        val lost = Vault(directory, TestKeys(1))
        lost.write("t-2", "nouveau".toByteArray())
        assertTrue(lost.keyLost)
        assertThrows(Exception::class.java) { lost.read("t-1") }
        assertTrue(File(directory, "t-1").isFile)
        assertEquals("nouveau", String(lost.read("t-2")!!))
    }

    private val thread = ThreadData(5, listOf(
        ChatMessage(6, "Où manger à Marseille ?", true, web = true, sources = listOf(Source("T", "https://a.org/", "e", "2026-01-02", "aWNv")), notice = "n",
            files = listOf(Attachment(Kind.DOCUMENT, "b-1", "carte.pdf", 3, "")), memo = "Retenu : X"),
        ChatMessage(7, "Près du Vieux-Port, goûte la bouillabaisse.", false)), summary = "Repas", summarized = 6, updated = 9)

    @Test fun threadsSurviveARoundTrip() { assertEquals(thread, threadFromJson(thread.toJson())) }

    @Test fun historyRestoresDeletesAndNeverStoresPrivateThreads() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val history = History(Vault(directory, TestKeys()), scope).also { it.load().join() }
        val key = history.store("image".toByteArray(), false)
        val saved = thread.copy(messages = thread.messages.map { it.copy(files = it.files.map { f -> f.copy(key = key) }) })
        history.save(saved)
        history.save(ThreadData(50, thread.messages, private = true, updated = 99))
        val hidden = history.store("privé".toByteArray(), true)
        assertEquals("privé", String(history.fetch(hidden)!!))
        withTimeout(5000) { while (!File(directory, "t-5").isFile) delay(10) }
        assertFalse(File(directory, "t-50").exists() || File(directory, hidden).exists())
        val again = History(Vault(directory, TestKeys()), scope).also { it.load().join() }
        assertEquals(listOf(saved), again.library.value.threads)
        assertEquals("image", String(again.fetch(key)!!))
        again.delete(saved)
        withTimeout(5000) { while (File(directory, "t-5").exists() || File(directory, key).exists()) delay(10) }
        assertTrue(again.library.value.threads.isEmpty())
        assertTrue(again.nextId() < again.nextId())
        scope.cancel()
    }

    @Test fun anUnreadableThreadIsReportedAndKept() = runBlocking {
        val vault = Vault(directory, TestKeys())
        vault.write("t-1", thread.copy(id = 1).toJson().toByteArray())
        vault.write("b-1", byteArrayOf(1))
        File(directory, "t-2").writeBytes(ByteArray(40))
        val history = History(vault, this).also { it.load().join() }
        assertEquals(1, history.library.value.threads.size)
        assertNotNull(history.library.value.problem)
        assertTrue(File(directory, "t-2").isFile && File(directory, "b-1").isFile)
    }

    @Test fun searchIgnoresAccentsAndNeedsEveryWord() {
        val hits = search(listOf(thread, ThreadData(8, listOf(ChatMessage(9, "Marseille", true)))), "GOUTE marseille")
        assertEquals(5L, hits.single().thread.id)
        assertTrue(search(listOf(thread), "carte.pdf").isNotEmpty())
        assertTrue(search(listOf(thread), "  ").isEmpty())
        assertTrue(snippet("un deux trois quatre cinq six sept Méditerranée huit", listOf("mediterranee")).contains("Méditerranée"))
    }

    @Test fun onlyExplicitRequestsAreRemembered() {
        assertEquals(MemoryOrder.Keep("Je suis végétarien"), memoryOrder("Retiens que je suis végétarien."))
        assertEquals(MemoryOrder.Keep("Prénom : Camille"), memoryOrder("Bonjour, je m’appelle Camille et je voudrais une idée"))
        assertTrue(memoryOrder("Désormais, réponds en deux phrases") is MemoryOrder.Keep)
        assertEquals(MemoryOrder.Forget("je suis végétarien"), memoryOrder("Oublie que je suis végétarien"))
        for (no in listOf("Tu retiens que quoi ?", "Je préfère le bleu au rouge ?", "Explique la mémoire", "Comment je m'appelle ?")) assertNull(no, memoryOrder(no))
        val facts = listOf(Fact(1, "Je suis végétarien"), Fact(2, "Mon chat s'appelle Pixel"))
        assertEquals(1L, closest(facts, "je suis végétarien")?.id)
        assertNull(closest(facts, "la voiture rouge"))
    }

    @Test fun contextFitsItsBudgetAndSummariesCoverTheRest() {
        val long = (1L..40L).map { ChatMessage(it, "Message $it " + "mot ".repeat(60), it % 2 == 1L) }
        val some = recall(long, 600)
        assertFalse(some.complete)
        assertTrue(some.turns.isNotEmpty() && some.turns.size % 2 == 0)
        assertTrue(some.turns.first().fromUser && some.turns.last().text.startsWith("Message 40"))
        assertTrue(some.turns.sumOf { fr.minot.ai.roughTokens(it.text) } <= 600)
        assertTrue(recall(long, 100_000).complete)
        val (prompt, last) = summaryPrompt(ThreadData(1, long), some.from!!, 4000)!!
        assertEquals(some.from!! - 1, last)
        assertTrue(prompt.contains("Message 1 "))
        assertNull(summaryPrompt(ThreadData(1, long, summarized = 38), Long.MAX_VALUE, 4000))
        val system = systemPrompt(listOf(Fact(1, "Je suis végétarien")), "Résumé X", true)
        assertTrue("végétarien" in system && "Résumé X" in system && "voix haute" in system)
    }

    @Test fun secretsAreValidatedAndErasable() {
        val secrets = Secrets(Vault(directory, TestKeys()))
        secrets.set(Secrets.BRAVE, " abc ")
        assertEquals("abc", Secrets(Vault(directory, TestKeys())).get(Secrets.BRAVE))
        assertThrows(IllegalArgumentException::class.java) { secrets.set(Secrets.BRAVE, "a\nb") }
        secrets.set(Secrets.BRAVE, "")
        assertNull(secrets.get(Secrets.BRAVE))
    }
}
