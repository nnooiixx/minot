package fr.minot.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.net.Uri
import android.os.Looper
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import fr.minot.actions.*
import fr.minot.docs.*
import fr.minot.memory.*
import fr.minot.ui.ChatViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class FindingTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private lateinit var chat: ChatViewModel
    @Before fun setUp() { app.install("qwen-06b"); app.settings.update { it.copy(preload = false) }; chat = ChatViewModel(app); runBlocking { app.history.load().join(); app.shelf.load().join() } }
    @After fun tearDown() { app.filesDir.deleteRecursively() }
    private fun until(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 15_000
        while (!condition()) { shadowOf(Looper.getMainLooper()).idle(); if (System.currentTimeMillis() > limit) fail("$what : ${chat.state.value}"); Thread.sleep(5) }
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun file(name: String, text: String): Uri = Uri.parse("content://exemple/$name").also { shadowOf(app.contentResolver).registerInputStreamSupplier(it) { text.byteInputStream() } }
    private val filler = (1..80).joinToString("\n") { "Paragraphe $it sur les horaires de la mairie et la gestion des salles municipales, sans autre information utile pour le lecteur pressé." }

    @Test fun theLibraryAnswersInAnyConversation() {
        app.shelf.add(listOf(file("bail.txt", "$filler\nLe locataire peut résilier avec un préavis de trois mois."), file("notes.txt", "Mon guidon grince."), file("vide.txt", " ")))
        until("lecture") { app.shelf.reading.value == 0 && app.shelf.docs.value.size == 2 }
        assertTrue(app.shelf.problem.value!!.contains("Aucun texte"))
        app.settings.update { it.copy(shelf = true) }
        chat.send("Quel est le préavis du locataire ?"); until("réponse") { !chat.state.value.busy }
        assertTrue(app.fake.requests.last().prompt.contains("trois mois"))
        assertEquals("D’après bail.txt.", chat.state.value.current.messages.first().notice)
        // Autres mots : introuvable sans le modèle de sens, trouvé avec lui.
        chat.open(null); chat.send("Ma bicyclette fait du bruit"); until("sans modèle") { !chat.state.value.busy }
        assertFalse(app.fake.requests.last().prompt.contains("guidon"))
        app.embedder.ready = true
        runBlocking { app.finder.refresh() }
        chat.open(null); chat.send("Ma bicyclette fait du bruit"); until("avec modèle") { !chat.state.value.busy }
        assertTrue(app.fake.requests.last().prompt.contains("guidon"))
        val calls = app.embedder.calls
        runBlocking { app.finder.refresh() }
        assertTrue("seuls les messages nouveaux sont analysés", app.embedder.calls - calls <= 8)
        // Relecture après redémarrage, puis suppression complète.
        val again = Shelf(app.vault, app.scope) { error("inutile") }.also { runBlocking { it.load().join() } }
        assertEquals(listOf("bail.txt", "notes.txt"), again.docs.value.map { it.name })
        val doc = app.shelf.docs.value.first { it.name == "notes.txt" }
        assertTrue(app.vault.has("e-d-${doc.id}"))
        runBlocking { app.shelf.remove(doc).join() }
        assertFalse(app.vault.has("d-${doc.id}") || app.vault.has("e-d-${doc.id}"))
        app.settings.update { it.copy(shelf = false) }
        chat.open(null); chat.send("Quel est le préavis du locataire ?"); until("bibliothèque coupée") { !chat.state.value.busy }
        assertFalse(app.fake.requests.last().prompt.contains("trois mois"))
    }

    @Test fun oldConversationsAreFoundByMeaning() {
        app.embedder.ready = true
        val thread = ThreadData(1, listOf(ChatMessage(2, "Je suis végétarien, une idée de dîner ?", true)), updated = 5)
        val other = ThreadData(3, listOf(ChatMessage(4, "Quel temps fera-t-il demain ?", true)), updated = 6)
        app.history.save(thread); app.history.save(other)
        runBlocking {
            app.finder.refresh()
            val all = app.history.library.value.threads
            assertTrue(search(all, "repas sans viande").isEmpty())
            assertEquals(1L, app.finder.near(all, "repas sans viande", emptySet()).single().thread.id)
            assertTrue(app.finder.near(all, "repas sans viande", setOf(1)).isEmpty())
            until("vecteurs") { app.vault.has("e-t-1") }
            app.history.delete(thread)
            until("effacement") { !app.vault.has("e-t-1") && !app.vault.has("t-1") }
        }
    }

    @Test fun aLongAttachedDocumentIsReadByMeaning() {
        app.embedder.ready = true
        chat.attach(file("contrat.txt", "$filler\nPour y mettre fin, écrivez au service client."))
        until("pièce jointe") { chat.state.value.attached.size == 1 }
        chat.send("Je veux résilier"); until("réponse") { !chat.state.value.busy }
        assertTrue(app.fake.requests.last().prompt.contains("service client"))
        chat.open(null, private = true)
        val before = app.embedder.calls
        chat.attach(file("prive.txt", "$filler\nPour y mettre fin, écrivez ailleurs.")); until("privé") { chat.state.value.attached.size == 1 }
        chat.send("Je veux résilier"); until("réponse privée") { !chat.state.value.busy }
        assertEquals("rien d’une discussion privée n’est analysé ni gardé", before, app.embedder.calls)
    }

    @Test fun actionsNeedConsent() {
        val shadow = shadowOf(app)
        assertTrue(chat.send("Mets un minuteur de 10 minutes"))
        assertNotNull(chat.state.value.action); assertNull(shadow.nextStartedActivity)
        chat.answerAction(false)
        assertNull(shadow.nextStartedActivity); assertEquals("D’accord, je ne fais rien.", chat.state.value.current.messages.last().text)
        chat.send("Mets un minuteur de 10 minutes"); chat.answerAction(true)
        shadow.nextStartedActivity.let { assertEquals(AlarmClock.ACTION_SET_TIMER, it.action); assertEquals(600, it.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)) }
        chat.send("12 × 12"); assertTrue(chat.state.value.current.messages.last().text.contains("**144**"))
        assertTrue("aucun modèle n’a été appelé", app.fake.requests.isEmpty())
        chat.send("Envoie un SMS à Paul pour lui dire que j’arrive"); chat.discussAction(); until("discussion") { !chat.state.value.busy }
        assertEquals(1, app.fake.requests.size); assertNull(shadow.nextStartedActivity)
        app.settings.update { it.copy(actions = false) }
        chat.send("Mets un minuteur de 10 minutes"); until("actions coupées") { !chat.state.value.busy }
        assertEquals(2, app.fake.requests.size)
    }

    @Test fun aReminderSurvivesARestartAndRings() {
        chat.send("Rappelle-moi d’appeler Paul")
        assertEquals("Quand dois-je te le rappeler ?", chat.state.value.current.messages.last().text)
        chat.send("dans 20 minutes")
        assertEquals("Appeler Paul", (chat.state.value.action!!.action as PhoneAction.Remind).text)
        chat.answerAction(true)
        val reminder = app.reminders.list.value.single()
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertEquals(reminder.at, alarm.triggerAtMs)
        assertFalse("le texte reste chiffré", String(java.io.File(app.filesDir, "vault/reminders").readBytes(), Charsets.ISO_8859_1).contains("Paul"))
        val next = Reminders(app, app.vault).also { it.rearm() }
        assertEquals(listOf(reminder), next.list.value)
        next.fire(reminder.id)
        assertEquals("Appeler Paul", shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single().extras.getString("android.text"))
        assertTrue(next.list.value.isEmpty())
        next.fire(reminder.id)
        assertEquals(1, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
    }

    @Test fun aSharedAnswerHasNoMarkup() =
        assertEquals("Titre\n• Point fort\nsite (https://a.fr)", fr.minot.voice.plainText("## Titre\n- **Point** fort [1]\n[site](https://a.fr)"))
}
