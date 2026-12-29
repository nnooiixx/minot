package fr.minot.app

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import fr.minot.*
import fr.minot.docs.Loaded
import fr.minot.memory.Kind
import fr.minot.memory.threadFromJson
import fr.minot.memory.toJson
import fr.minot.ui.ChatViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ConversationTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private lateinit var chat: ChatViewModel

    @Before fun setUp() { app.install("qwen-06b"); app.settings.update { it.copy(preload = false) }; chat = ChatViewModel(app) }
    @After fun tearDown() { app.filesDir.deleteRecursively() }

    private fun until(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 15_000
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > limit) fail("$what : ${chat.state.value}")
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun say(text: String, online: Boolean = false, decided: Boolean = false) {
        assertTrue(chat.send(text, online = online, decided = decided))
        until("réponse à $text") { !chat.state.value.busy }
    }

    @Test fun aConversationContinuesAndSurvivesARestart() {
        say("Bonjour"); say("Et ensuite ?")
        val (first, second) = app.fake.requests
        assertEquals(first.reply, second.tail)
        assertEquals(first.system, second.system)
        assertEquals(listOf("Bonjour", "Réponse numéro 1."), second.history.map { it.text })
        val id = chat.state.value.current.id
        until("écriture") { File(app.filesDir, "vault/t-$id").isFile }
        Thread.sleep(200)
        val history = fr.minot.memory.History(fr.minot.memory.Vault(File(app.filesDir, "vault"), app.keys), app.scope)
        runBlocking { history.load().join() }
        assertEquals(4, history.library.value.threads.single().messages.size)
    }

    @Test fun theInstructionsReadAheadAreTheOnesUsed() {
        for (model in listOf("qwen-06b", "gemma4-e4b")) {
            app.install(model); app.fake.status.value = fr.minot.ai.EngineStatus(); app.settings.update { it.copy(preload = true) }
            val early = ChatViewModel(app); val before = app.fake.warmed.size
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)); until("lecture à l’avance") { app.fake.warmed.size > before }
            val (tail, system) = app.fake.warmed.last(); assertEquals(early.state.value.current.id, tail)
            assertTrue(early.send("Bonjour")); until("réponse") { !early.state.value.busy }
            // Un seul caractère d’écart et tout serait relu.
            app.fake.requests.last().let { assertEquals(system, it.system); assertEquals(tail, it.tail) }
            // Une nouvelle discussion se prépare aussi.
            val count = app.fake.warmed.size; early.open(null); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)); until("nouvelle discussion") { app.fake.warmed.size > count }
            assertEquals(early.state.value.current.id, app.fake.warmed.last().first)
            app.settings.update { it.copy(preload = false) }
        }
    }

    @Test fun retryReplacesTheLastAnswer() {
        say("Un"); say("Deux")
        assertTrue(chat.send("Deux", retry = true)); until("nouvel essai") { !chat.state.value.busy }
        assertEquals(listOf("Un", "Réponse numéro 1.", "Deux", "Réponse numéro 3."), chat.state.value.current.messages.map { it.text })
        assertEquals(app.fake.requests[0].reply, app.fake.requests[2].tail)
    }

    @Test fun webNeedsConsentThenShowsSources() {
        assertTrue(chat.send("Quelle est la météo à Marseille ?"))
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(chat.state.value.ask)
        assertTrue(app.visited.isEmpty() && app.fake.requests.isEmpty())
        chat.answerAsk(false); until("sans Web") { !chat.state.value.busy }
        assertTrue(app.visited.isEmpty())
        chat.send("Quelle est la météo à Marseille ?"); chat.answerAsk(true); until("avec Web") { !chat.state.value.busy }
        val question = chat.state.value.current.messages.last { it.fromUser }
        assertEquals(2, question.sources.size)
        assertEquals("2026-12-26", question.sources[0].date)
        assertTrue(app.fake.requests.last().prompt.contains("mistral"))
        val visits = app.visited.size
        chat.compare(question); until("comparaison") { !chat.state.value.busy }
        assertEquals(visits, app.visited.size)
        assertTrue(app.fake.requests.last().prompt.contains("Compare les sources"))
    }

    @Test fun theModelSearchesByItselfThenAnswers() {
        app.install("gemma4-e4b"); app.settings.update { it.copy(web = WebMode.AUTO) }
        app.fake.answer = { r -> if ("Voici ce que tu as trouvé" in r.prompt) listOf("Du soleil [1].") else if ("vélo" in r.prompt) listOf("RECH", "ERCHE: météo", " Marseille demain\n", "Il pleut.") else listOf("Avec ", "plaisir.") }
        assertTrue(chat.send("Je peux prendre mon vélo demain ?")); until("recherche") { !chat.state.value.busy }
        val (question, answer) = chat.state.value.current.messages
        assertEquals("Du soleil [1].", answer.text); assertEquals(2, question.sources.size)
        assertTrue(question.notice!!.contains("météo Marseille demain")); assertTrue(app.visited.first().contains("q=m%C3%A9t%C3%A9o%20Marseille%20demain"))
        val (first, second) = app.fake.requests
        assertEquals(first.reply, second.tail); assertEquals(second.reply, answer.id); assertEquals("RECHERCHE: météo Marseille demain", second.history.last().text)
        assertTrue("RECHERCHE: mots-clés" in first.system && "CONNECTEUR: telephone" in first.system)
        // Une réponse directe garde le numéro connu du moteur : la discussion n’est pas relue.
        assertTrue(chat.send("Merci")); until("merci") { !chat.state.value.busy }
        assertEquals(app.fake.requests.last().reply, chat.state.value.current.messages.last().id); assertEquals(answer.id, app.fake.requests.last().tail)
        // Sans aucun connecteur, le modèle reçoit la consigne de recherche seule.
        app.settings.update { it.copy(actions = false) }; chat.open(null); assertTrue(chat.send("Coucou")); until("coucou") { !chat.state.value.busy }
        assertTrue(app.fake.requests.last().system.let { "Tu peux aller sur Internet" in it && "CONNECTEUR" !in it })
    }

    @Test fun theModelAsksBeforeSearching() {
        app.install("gemma4-e4b"); app.settings.update { it.copy(web = WebMode.ASK) }
        app.fake.answer = { r -> if ("Voici ce que tu as trouvé" in r.prompt) listOf("Du soleil.") else if ("sans chercher" in r.prompt) listOf("Aucune idée.") else listOf("RECHERCHE: météo Marseille") }
        assertTrue(chat.send("Je peux prendre mon vélo ?")); until("demande") { !chat.state.value.busy }
        assertEquals("météo Marseille", chat.state.value.ask!!.query); assertTrue(app.visited.isEmpty() && chat.state.value.current.messages.isEmpty())
        chat.answerAsk(true); until("accord") { !chat.state.value.busy }
        assertEquals(listOf("Je peux prendre mon vélo ?", "Du soleil."), chat.state.value.current.messages.map { it.text })
        assertTrue(chat.send("Et mon vélo après-demain ?")); until("demande 2") { !chat.state.value.busy }
        chat.answerAsk(false); until("refus") { !chat.state.value.busy }
        assertEquals("Aucune idée.", chat.state.value.current.messages.last().text)
    }

    @Test fun aSpokenYesAllowsTheSearch() {
        assertTrue(chat.send("Quelle est la météo à Marseille ?", oral = true))
        assertTrue(chat.state.value.ask!!.oral)
        // Répondre à voix haute interrompt d’abord Groak : la question doit rester posée.
        runBlocking { chat.stopAndWait() }
        assertEquals(true, fr.minot.voice.consent("Oui, vas-y."))
        chat.answerAsk(true); until("réponse orale") { !chat.state.value.busy }
        assertTrue(app.fake.requests.last().prompt.contains("mistral"))
        assertTrue(chat.oralTurn != 0L)
    }

    @Test fun privateThreadsLeaveNothing() {
        app.facts.add("Je suis végétarien")
        chat.open(null, private = true)
        say("Retiens que mon code est secret")
        assertEquals(1, app.facts.facts.value.size)
        assertFalse(app.fake.requests.last().system.contains("végétarien"))
        val id = chat.state.value.current.id
        chat.open(null)
        assertTrue(chat.state.value.recent.isEmpty())
        Thread.sleep(150)
        assertFalse(File(app.filesDir, "vault/t-$id").exists())
        app.settings.update { it.copy(web = WebMode.AUTO) }
        chat.open(null, private = true)
        say("Quelle est la météo à Marseille ?")
        assertTrue(app.visited.isEmpty())
    }

    @Test fun preferencesReachTheModelAndCanBeUndone() {
        say("Retiens que je suis végétarien")
        assertEquals("Retenu : Je suis végétarien", chat.state.value.current.messages.first().memo)
        say("Une idée de repas ?")
        assertTrue(app.fake.requests.last().system.contains("Je suis végétarien"))
        chat.undoMemo(chat.state.value.current.messages.first())
        assertTrue(app.facts.facts.value.isEmpty())
    }

    @Test fun longThreadsAreSummarised() {
        app.fake.answer = { listOf("Une longue réponse sur Marseille. ".repeat(60)) }
        repeat(7) { say("Question $it " + "détail ".repeat(80)) }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        until("résumé") { chat.state.value.current.summary.isNotEmpty() }
        say("Suite")
        val request = app.fake.requests.last()
        assertTrue(request.system.contains("Résumé : la discussion"))
        assertTrue(request.history.none { it.text.startsWith("Question 0") })
    }

    @Test fun stoppingKeepsThePartialAnswer() {
        app.fake.gate = CompletableDeferred()
        chat.send("Raconte")
        until("début") { chat.state.value.current.messages.size == 2 }
        chat.stop(); until("arrêt") { !chat.state.value.busy }
        assertEquals("Réponse ", chat.state.value.current.messages.last().text)
        app.fake.gate = null
        say("Continue")
    }

    @Test fun anEngineFailureIsExplained() {
        app.fake.failure = RuntimeException("native")
        say("Bonjour")
        assertNotNull(chat.state.value.error)
        app.fake.failure = null
        say("Encore")
        assertNull(chat.state.value.error)
    }

    @Test fun weatherAnswersWithoutTheModel() {
        app.sky = true; app.settings.update { it.copy(web = WebMode.AUTO) }
        // La position a son propre test : ici, elle est coupée dans Connecteurs.
        app.settings.update { it.copy(phoneOff = setOf("position", "lieux_autour")) }; say("Quel temps fait-il ?")
        assertTrue(chat.state.value.current.messages.last().text.startsWith("Pour quelle ville"))
        say("Marseille")
        val card = fr.minot.web.forecastFrom(chat.state.value.current.messages.last().card!!)!!
        assertEquals("Marseille" to 0, card.place to card.focus)
        say("Et demain ?")
        assertEquals(1, fr.minot.web.forecastFrom(chat.state.value.current.messages.last().card!!)!!.focus)
        assertEquals(0, app.fake.requests.size)
        app.facts.add("J’habite à Marseille"); chat.open(null); say("Météo")
        assertNotNull(chat.state.value.current.messages.last().card)
        // Sans réseau, une recherche ordinaire prend le relais.
        app.sky = false; say("Quelle est la météo à Marseille ?"); until("relais") { app.fake.requests.isNotEmpty() && !chat.state.value.busy }
        assertNull(chat.state.value.current.messages.last().card)
        app.settings.update { it.copy(web = WebMode.NEVER) }; val before = app.visited.size
        say("Quelle est la météo à Marseille ?"); assertEquals(before, app.visited.size)
    }

    @Test fun aQuestReadsSeveralAnglesThenWritesAReport() {
        assertTrue(chat.send("Comment est l’hiver à Marseille ?", quest = true)); until("enquête") { !chat.state.value.busy }
        val (question, answer) = chat.state.value.current.messages
        assertTrue(question.quest); assertTrue(question.sources.isNotEmpty()); assertFalse(answer.text.isBlank())
        assertTrue(question.notice!!.contains("« Météo Marseille hiver », « Mistral Marseille »"))
        assertTrue(app.fake.requests.single().prompt.contains("## L’essentiel")); assertTrue(chat.state.value.steps.isEmpty())
        val copy = threadFromJson(fr.minot.memory.ThreadData(1, chat.state.value.current.messages, name = "Vélo", pinned = true).toJson())
        assertTrue(copy.messages[0].quest && copy.pinned); assertEquals("Vélo", copy.title)
    }

    @Test fun liveStatusFollowsTheAnswer() {
        val base = fr.minot.ui.ChatUiState(fr.minot.memory.ThreadData(1, listOf(fr.minot.memory.ChatMessage(1, "Explique la photosynthèse", true))), replying = true)
        fun of(s: fr.minot.ui.ChatUiState) = fr.minot.live.liveStatus(s)!!
        assertEquals("Groak réfléchit" to "Explique la photosynthèse", of(base).let { it.title to it.text })
        assertEquals(fr.minot.live.Stage.WAKE, of(base.copy(loading = true)).stage)
        of(base.copy(webStatus = "Groak lit… 42 % de 12 000 tokens")).let { assertEquals(42, it.percent); assertEquals("42 %", it.chip); assertEquals(242, it.position) }
        assertEquals(fr.minot.live.Stage.SEARCH, of(base.copy(webStatus = "Recherche : « x »")).stage)
        val writing = base.copy(current = base.current.copy(messages = base.current.messages + fr.minot.memory.ChatMessage(2, "Les plantes captent la **lumière**.", false)))
        of(writing).let { assertEquals("Groak t’écrit · 5 mots", it.title); assertEquals("Les plantes captent la lumière.", it.text) }
        assertEquals("Discussion privée", of(writing.copy(current = writing.current.copy(private = true))).text)
        assertEquals("2/3", of(base.copy(steps = listOf(fr.minot.web.QuestStep("a", true, 2), fr.minot.web.QuestStep("b"), fr.minot.web.QuestStep("c"), fr.minot.web.QuestStep("Rédiger")))).chip)
        assertNull(fr.minot.live.liveStatus(base.copy(replying = false)))
        for (sdk in listOf(30, 36)) fr.minot.live.liveNotice(app, of(writing), 1f, fr.minot.live.Live.open(app), sdk).let { n ->
            assertEquals("Groak t’écrit · 5 mots", n.extras.getCharSequence("android.title").toString())
            assertEquals("Contenu masqué", n.publicVersion.extras.getCharSequence("android.text").toString()); assertEquals(1, n.actions.size)
        }
    }

    @Test fun picturesAndDocuments() {
        val bitmap = Bitmap.createBitmap(3000, 1500, Bitmap.Config.ARGB_8888)
        val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        chat.attachPhoto(jpeg); until("photo") { chat.state.value.attached.size == 1 }
        say("")
        assertEquals(1, app.fake.requests.last().images.size)
        assertTrue(app.fake.requests.last().prompt.contains("Texte de l’image"))
        app.fake.vision = false
        chat.attachPhoto(jpeg); until("photo") { chat.state.value.attached.size == 1 }
        say("Que lis-tu ?")
        assertTrue(app.fake.requests.last().images.isEmpty())
        assertTrue(chat.state.value.current.messages.last { it.fromUser }.notice!!.contains("ne voit pas"))
        chat.attachPhoto(byteArrayOf(1, 2, 3)); until("refus") { chat.state.value.error != null }
    }

    private fun pdf(vararg pages: String): ByteArray {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(app)
        return PDDocument().use { doc ->
            pages.forEach { text -> val page = PDPage(); doc.addPage(page)
                PDPageContentStream(doc, page).use { it.beginText(); it.setFont(PDType1Font.HELVETICA, 12f); it.newLineAtOffset(50f, 700f); it.showText(text); it.endText() } }
            ByteArrayOutputStream().also { doc.save(it) }.toByteArray()
        }
    }

    @Test fun pdfTextIsReadPageByPageAndReusedLater() {
        val uri = Uri.parse("content://exemple/rapport.pdf")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { pdf("Rapport annuel du port", "Le budget est de douze millions").inputStream() }
        val loaded = runBlocking { app.files.read(uri) } as Loaded.Text
        assertEquals(listOf("Rapport annuel du port", "Le budget est de douze millions"), loaded.pages.pages)
        chat.attach(uri); until("PDF") { chat.state.value.attached.singleOrNull()?.kind == Kind.DOCUMENT }
        say("Résume")
        assertTrue(app.fake.requests.last().prompt.contains("[p. 2] Le budget"))
        say("Quel est le budget ?")
        assertTrue(app.fake.requests.last().prompt.contains("douze millions"))
        assertThrows(java.io.IOException::class.java) { runBlocking { app.files.read(Uri.parse("file:///data/data/fr.minot/secret.txt")) } }
    }

    @Test fun onlyTheWidgetAndShortcutsOpenTheMicrophone() {
        val quick = quickIntent(app, Quick.VOICE)
        assertEquals(Incoming.Shortcut(Quick.VOICE), read(quick))
        assertNull(read(Intent(Quick.VOICE.action).setComponent(ComponentName(app, MainActivity::class.java))))
        val alias = app.packageManager.getActivityInfo(quick.component!!, 0)
        assertFalse(alias.exported)
        val own = Uri.parse("content://${BuildConfig.APPLICATION_ID}.fileprovider/x")
        assertNull(read(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, own)))
        val other = Uri.parse("content://galerie/1")
        assertEquals(Incoming.Files(listOf(other)), read(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, other)))
        assertEquals(Incoming.Link("https://example.org/a"), read(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Ouvre https://example.org/a")))
        assertEquals(Incoming.Text("Bonjour à tous"), read(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Bonjour à tous ")))
        assertEquals(Incoming.Text("Un passage"), read(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, "Un passage")))
    }

    @Test fun aCrashDuringGpuStartIsNotRepeated() {
        val store = fr.minot.ai.AcceleratorStore(app)
        app.getSharedPreferences("minot_accelerator", 0).edit().putString("pending", "m:GPU").commit()
        assertTrue(store.blocked("m").isEmpty())
        assertEquals(setOf(fr.minot.ai.Accelerator.GPU), fr.minot.ai.AcceleratorStore(app).blocked("m"))
        store.unblockAll()
        assertTrue(fr.minot.ai.AcceleratorStore(app).blocked("m").isEmpty())
    }
}
