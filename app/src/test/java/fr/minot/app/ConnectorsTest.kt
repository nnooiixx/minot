package fr.minot.app

import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import fr.minot.WebMode
import fr.minot.ai.ChatRequest
import fr.minot.memory.threadFromJson
import fr.minot.memory.toJson
import fr.minot.tools.*
import fr.minot.ui.ChatViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ConnectorsTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private lateinit var chat: ChatViewModel
    @Before fun setUp() { app.install("gemma4-e4b"); app.settings.update { it.copy(preload = false, web = WebMode.AUTO) }; chat = ChatViewModel(app) }
    @After fun tearDown() { app.filesDir.deleteRecursively() }
    private fun until(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 15_000
        while (!condition()) { shadowOf(Looper.getMainLooper()).idle(); if (System.currentTimeMillis() > limit) fail("$what : ${chat.state.value}"); Thread.sleep(5) }
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun say(text: String) { assertTrue(chat.send(text)); until("réponse ou accord") { !chat.state.value.busy || chat.state.value.gate != null } }
    private fun decide(agree: Boolean, always: Boolean = false) { val gate = chat.state.value.gate!!; chat.answerGate(agree, always); until("fin") { !chat.state.value.busy || chat.state.value.gate.let { it != null && it != gate } } }
    private val last get() = chat.state.value.current.messages.last().text
    private val asked get() = chat.state.value.current.messages.last { it.fromUser }
    private fun script(connector: String, call: String, end: String = "Voilà.") { app.fake.answer = { r: ChatRequest -> listOf(when { "Résultat de" in r.prompt || "n’a pas fonctionné" in r.prompt -> end; "Outils du connecteur" in r.prompt -> call; else -> "CONNECTEUR: $connector\n" }) } }
    private val flight = """{"outil":"search-flight","arguments":{"flyFrom":"Marseille","flyTo":"Lisbonne","departureDate":"14/02/2027"}}"""

    @Test fun simpleOrdersSkipTheModel() {
        say("ajoute du lait et du pain à ma liste de courses"); assertEquals("**Liste courses** (2)\n- Lait\n- Pain", last)
        say("retire le lait de ma liste de courses"); assertTrue("Pain" in last && "Lait" !in last)
        say("mets le son à 40"); assertEquals("Volume à 40 %.", last)
        say("emmène-moi à la gare Saint-Charles"); assertTrue(shadowOf(app).nextStartedActivity.data.toString().startsWith("google.navigation:q=la%20gare"))
        say("appelle 06 12 34 56 78"); shadowOf(app).nextStartedActivity.let { assertEquals("jamais d’appel direct", Intent.ACTION_DIAL, it.action); assertEquals("tel:0612345678", it.data.toString()) }
        assertTrue(app.fake.requests.isEmpty())
        val saved = threadFromJson(chat.state.value.current.toJson()); assertEquals(chat.state.value.current.messages.map { it.uses }, saved.messages.map { it.uses })
        assertTrue(saved.messages.any { m -> m.uses.any { it.private } })
    }
    @Test fun androidPermissionIsAskedOnce() {
        say("j’ai quoi demain ?"); assertEquals(android.Manifest.permission.READ_CALENDAR, chat.state.value.gate!!.need)
        decide(false); assertTrue(last, "pas été autorisé" in last)
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        say("j’ai quoi demain ?"); assertNull(chat.state.value.gate); assertTrue(last, last.startsWith("Rien dans ton agenda"))
        app.settings.update { it.copy(phoneOff = setOf("agenda", "rendez_vous")) }
        say("j’ai quoi demain ?"); assertEquals("outil coupé : le modèle répond", 1, app.fake.requests.size); assertFalse("- agenda :" in app.fake.requests.last().prompt)
    }
    @Test fun remoteToolWaitsForConsent() {
        assertEquals("écrire reste coupé", setOf("feedback-to-devs"), runBlocking { app.connectors.add(READY[0]) }.off)
        script("vols", "```json\n$flight\n```", "Dès 69 €.")
        say("trouve-moi un vol Marseille Lisbonne le 14 février")
        chat.state.value.gate!!.let { assertTrue(it.always); assertTrue("Lisbonne" in it.detail!!); assertTrue("mcp.kiwi.com" in it.text) }
        assertTrue("rien n’est parti avant l’accord", app.sent.isEmpty()); assertTrue(app.visited.isEmpty())
        decide(true, always = true); assertEquals("Dès 69 €.", last); assertEquals(1, app.sent.size); assertTrue("\"currency\":\"EUR\"" in app.sent[0])
        assertEquals(listOf(true), asked.uses.map { it.ok }); assertTrue(app.fake.requests.last().prompt.let { "69 EUR" in it && it.length < 9000 })
        assertTrue("CONNECTEUR: vols (billets" in app.fake.requests[0].system && "RECHERCHE:" in app.fake.requests[0].system)
        say("et le 15 ?"); assertNull("lecture autorisée une fois pour toutes", chat.state.value.gate); assertEquals(2, app.sent.size)
        // Dès que la discussion contient des données du téléphone, chaque envoi est de nouveau montré.
        say("ajoute du lait à ma liste de courses"); say("un vol pour Porto ?"); assertFalse(chat.state.value.gate!!.always)
        decide(false); assertEquals(2, app.sent.size); assertFalse(asked.uses.single().ok); assertEquals("Dès 69 €.", last)
        chat.open(null, private = true); say("un vol ?"); assertFalse("vols (" in app.fake.requests.last().system); assertEquals(2, app.sent.size)
    }
    @Test fun searchAfterPrivateDataIsShown() {
        say("ajoute du lait à ma liste de courses")
        app.fake.answer = { listOf(if ("Réponds sans chercher" in it.prompt) "D’accord." else "RECHERCHE: secret\n") }
        say("raconte-moi un truc"); assertEquals("secret", chat.state.value.gate!!.detail); decide(false)
        assertTrue(app.visited.isEmpty()); assertEquals("D’accord.", last)
    }
    @Test fun changesAlwaysNeedConsent() {
        script("telephone (rappel)", """{"outil":"rappel","arguments":{"texte":"Appeler Paul","quand":"2090-01-02T09:00"}}""")
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        say("pense à me faire appeler Paul"); assertTrue(chat.state.value.gate!!.title, "Appeler Paul" in chat.state.value.gate!!.title); assertTrue(app.reminders.list.value.isEmpty())
        decide(true); assertEquals("Appeler Paul", app.reminders.list.value.single().text); assertEquals("Voilà.", last)
        script("telephone", """{"outil":"rappel","arguments":{"texte":"Hier","quand":"2020-01-02T09:00"}}""", "Date passée.")
        say("pense à hier"); assertNull(chat.state.value.gate); assertFalse(asked.uses.single().ok); assertEquals(1, app.reminders.list.value.size)
    }
    @Test fun badServersAndBadRequests() {
        for (url in listOf("http://exemple.fr/mcp", "https://192.168.1.4/mcp", "https://maison.local/mcp", "https://panne.fr/mcp")) assertTrue(url, runCatching { runBlocking { app.connectors.add(url) } }.exceptionOrNull() is McpFailure)
        assertTrue(app.connectors.list.value.isEmpty())
        val made = runBlocking { app.connectors.add("maison.exemple.fr/mcp", "Bearer cle") }
        assertEquals("maison" to "cle", made.id to made.token); assertEquals("maison.exemple.fr", made.url.substringAfter("//").substringBefore('/'))
        script("inconnu", flight); say("allume le chauffage du salon"); assertEquals(1, app.fake.requests.count { "n’existe pas" in it.prompt }); assertTrue(last, "pas réussi" in last)
        // Un modèle qui boucle finit toujours par s’arrêter.
        app.fake.requests.clear(); app.fake.answer = { listOf("CONNECTEUR: maison\n") }; say("encore"); assertTrue(app.fake.requests.size <= 8)
        app.connectors.remove(made.id); assertTrue(app.connectors.list.value.isEmpty())
    }
    @Test fun stoppingWhileWaitingLeavesNothingBehind() {
        runBlocking { app.connectors.add(READY[0]) }; script("vols", flight)
        say("un vol pour Lisbonne"); chat.stop(); until("arrêt") { !chat.state.value.busy }
        assertNull(chat.state.value.gate); assertTrue(app.sent.isEmpty())
    }
}
