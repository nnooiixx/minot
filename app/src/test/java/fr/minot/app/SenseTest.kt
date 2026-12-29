package fr.minot.app

import android.content.ClipData
import android.content.ClipboardManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import fr.minot.WebMode
import fr.minot.memory.*
import fr.minot.place.Place
import fr.minot.place.Whereabouts
import fr.minot.place.nearestTown
import fr.minot.tools.*
import fr.minot.ui.ChatViewModel
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.GregorianCalendar

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class SenseTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private lateinit var chat: ChatViewModel
    @Before fun setUp() { app.install("gemma4-e4b"); app.settings.update { it.copy(preload = false, web = WebMode.AUTO) }; chat = ChatViewModel(app) }
    @After fun tearDown() { app.filesDir.deleteRecursively() }
    private fun until(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 15_000
        while (!condition()) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)); if (System.currentTimeMillis() > limit) fail("$what : ${chat.state.value}"); Thread.sleep(5) }
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun say(text: String) { assertTrue(chat.send(text)); until("réponse ou accord") { !chat.state.value.busy || chat.state.value.gate != null } }
    private fun decide(agree: Boolean) { val gate = chat.state.value.gate!!; chat.answerGate(agree); until("fin") { !chat.state.value.busy && chat.state.value.gate != gate } }
    private val last get() = chat.state.value.current.messages.last()
    private fun standIn(lat: Double, lon: Double, allow: Boolean = true) {
        if (allow) shadowOf(app).grantPermissions(Whereabouts.NEED)
        val manager = app.getSystemService(LocationManager::class.java)
        shadowOf(manager).setLocationEnabled(true); shadowOf(manager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadowOf(manager).setLastKnownLocation(LocationManager.NETWORK_PROVIDER, Location(LocationManager.NETWORK_PROVIDER).apply { latitude = lat; longitude = lon; time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() })
    }
    private fun town(lat: Double, lon: Double) = nearestTown(app.assets.open("villes.dat"), lat, lon)?.name

    @Test fun townsAreFoundWithoutInternet() {
        assertEquals("Marseille", town(43.283, 5.371)); assertEquals("Marseille", town(43.33, 5.42)); assertEquals("Aubagne", town(43.293, 5.571)); assertEquals("Paris", town(48.87, 2.33)); assertEquals("Boulogne-Billancourt", town(48.835, 2.241))
        assertEquals("Montréal", town(45.51, -73.58)); assertNull("au milieu de l’océan", town(0.0, -30.0))
        assertEquals("Marseille, France", nearestTown(app.assets.open("villes.dat"), 43.3, 5.38)!!.label)
    }
    @Test fun positionIsAskedOnlyWhenTheQuestionNeedsIt() {
        say("raconte une blague"); assertNull(chat.state.value.gate); assertFalse("à Marseille" in app.fake.requests.last().prompt); assertTrue("[Contexte : " in app.fake.requests.last().prompt)
        say("quels bons restaurants près de moi ?"); assertEquals(Whereabouts.NEED, chat.state.value.gate!!.need); decide(false)
        assertFalse("Marseille" in app.fake.requests.last().prompt); say("et un bon cinéma dans le coin ?"); assertNull("refus respecté", chat.state.value.gate)
        standIn(43.3, 5.38); say("un bon parc près de moi ?"); assertTrue(app.fake.requests.last().prompt, "à Marseille, France]" in app.fake.requests.last().prompt)
        assertFalse("les consignes ne changent pas", "Marseille" in app.fake.requests.last().system)
        val prompts = app.fake.requests.size; say("je suis où ?"); assertEquals("Tu es à Marseille, France, ou tout près.", last.text); assertEquals(prompts, app.fake.requests.size)
        app.settings.update { it.copy(phoneOff = setOf("position", "lieux_autour")) }; say("un bon musée près de moi ?"); assertFalse("Marseille" in app.fake.requests.last().prompt)
        app.settings.update { it.copy(moment = false) }; say("bonjour"); assertFalse("[Contexte" in app.fake.requests.last().prompt); assertFalse("[Contexte]" in app.fake.requests.last().system)
    }
    @Test fun nearbyPlacesOpenTheMap() {
        say("où est la pharmacie la plus proche ?"); assertEquals("geo:0,0?q=pharmacie", shadowOf(app).nextStartedActivity.data.toString()); assertTrue(app.fake.requests.isEmpty())
    }
    @Test fun weatherUsesTheTownNotThePosition() {
        app.sky = true; standIn(43.2871, 5.3629, allow = false)
        say("météo"); assertEquals(Whereabouts.NEED, chat.state.value.gate!!.need); shadowOf(app).grantPermissions(Whereabouts.NEED); decide(true)
        assertNotNull(last.card); assertTrue(app.visited.none { "geocoding" in it }); assertTrue(app.visited.toString(), app.visited.all { "43.30" in it && "5.38" in it })
    }
    @Test fun weatherWithoutPositionAsksTheTown() {
        app.sky = true; say("météo"); decide(false); until("question") { "Pour quelle ville" in last.text }
        say("Marseille"); assertNotNull(last.card)
    }
    @Test fun groakAsksWithChoices() {
        app.fake.answer = { r -> if ("cadeau" in r.prompt) listOf("QUES", "TION: Quel est ton budget ? | Moins", " de 50 € | 50 à 100 €") else listOf("Un livre.") }
        say("aide-moi à choisir un cadeau"); assertEquals("Quel est ton budget ?", last.text); assertEquals(listOf("Moins de 50 €", "50 à 100 €"), last.choices); assertTrue("QUESTION:" in app.fake.requests.last().system)
        assertEquals(last.choices, threadFromJson(chat.state.value.current.toJson()).messages.last().choices)
        assertTrue(chat.send("Moins de 50 €", decided = true)); until("fin") { !chat.state.value.busy }; assertEquals("Un livre.", last.text); assertTrue(last.choices.isEmpty())
        chat.send("bonjour", oral = true); until("fin") { !chat.state.value.busy }; assertFalse("à l’oral, pas de boutons", "QUESTION:" in app.fake.requests.last().system)
    }
    @Test fun inquiryIsReadTolerantly() {
        assertEquals(Inquiry("Tu préfères une destination ?", listOf("Plage", "Montagne")), inquiry("QUESTION: Tu préfères une destination : plage | montagne"))
        assertEquals(Inquiry("D’accord.\n\nQuel niveau ?", listOf("Débutant", "Confirmé")), inquiry("D’accord.\n\n**QUESTION:** Quel niveau ? | débutant | confirmé"))
        assertEquals("", inquiry("QUEST", true).text); assertEquals("Que faire", inquiry("Que faire", true).text)
        val code = "```\nQUESTION: a | b"; assertEquals(code, inquiry(code).text); assertEquals("Et toi ?", inquiry("QUESTION: Et toi ?").text)
    }
    @Test fun momentDependsOnTheModel() {
        val at = GregorianCalendar(2026, 11, 29, 21, 5).time; val here = Place("Lyon", "France", 45.75, 4.85)
        assertEquals("[Contexte : mardi 29 décembre 2026, 21 h 05, à Lyon, France]\n", momentLine("salut", here, true, at)); assertEquals("", momentLine("salut", here, false, at))
        assertEquals("[Contexte : mardi 29 décembre 2026, 21 h 05]\n", momentLine("il est quelle heure ?", here, false, at))
        for (t in listOf("un resto près d’ici", "le métro le plus proche", "je suis où ?", "que faire à proximité")) assertTrue(t, needsPlace(t))
        for (t in listOf("écris un poème", "mes proches me manquent", "où est né Mozart ?", "près de Lyon", "à côté de la gare")) assertFalse(t, needsPlace(t))
    }
    @Test fun copiedTextReachesTheModelAndStaysPrivate() {
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("x", "Good night moon"))
        say("traduis ce que je viens de copier"); assertTrue("Good night moon" in app.fake.requests.last().prompt); assertTrue(chat.state.value.current.messages.first().uses.single().private)
        say("bonjour"); assertFalse("Good night moon" in app.fake.requests.last().prompt)
    }
    @Test fun learningIsOffUntilChosenThenFollowsEveryThread() {
        app.fake.once = { system, _ -> if (system == LEARN) "Ville : Lyon\nMétier : infirmier\nAnimaux : chat Pixel\nPrénom : non mentionné" else null }
        say("je suis infirmier à Lyon, un conseil pour dormir ?"); chat.open(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(20)); Thread.sleep(100)
        assertTrue(app.facts.facts.value.isEmpty()); assertTrue(app.fake.asked.none { it.first == LEARN })
        chat.startLearning(); until("appris") { app.facts.facts.value.size == 2 }
        assertEquals("le chat n’a jamais été cité", listOf("Ville : Lyon", "Métier : Infirmier"), app.facts.facts.value.map { it.text }); assertTrue(app.facts.facts.value.all { it.learned })
        say("bonjour"); assertTrue("Métier : Infirmier" in app.fake.requests.last().system)
        val before = app.fake.requests.last().system; app.facts.learn(listOf("Goûts : Café serré")); say("un café me ferait du bien ?")
        assertEquals("les consignes d’une discussion en cours ne bougent pas", before, app.fake.requests.last().system); assertTrue("Tu sais aussi de l’utilisateur : Goûts : Café serré" in app.fake.requests.last().prompt)
        chat.open(); say("salut"); assertTrue("Café serré" in app.fake.requests.last().system)
        chat.open(null, private = true); say("salut"); assertFalse("Infirmier" in app.fake.requests.last().system)
        app.settings.update { it.copy(learn = false) }; chat.open(); say("coucou"); assertFalse("Infirmier" in app.fake.requests.last().system)
    }
    @Test fun nextThreadIsPreparedEvenWhileLearning() {
        app.settings.update { it.copy(preload = true) }; app.fake.once = { system, _ -> if (system == LEARN) "Ville : Lyon" else null }
        say("bonjour"); var count = app.fake.warmed.size; chat.open(); until("rien à apprendre : prête tout de suite") { app.fake.warmed.size > count }; assertTrue(app.fake.asked.none { it.first == LEARN })
        app.settings.update { it.copy(learn = true) }; say("j’habite à Lyon"); count = app.fake.warmed.size; chat.open()
        until("préparée avec ce qui vient d’être appris") { app.fake.warmed.size > count && "Ville : Lyon" in app.fake.warmed.last().second }
        assertEquals(chat.state.value.current.id, app.fake.warmed.last().first)
    }
    @Test fun whatIsLearnedIsChecked() {
        fun thread(vararg texts: String) = ThreadData(1, texts.mapIndexed { i, t -> ChatMessage(i + 1L, t, true) })
        assertNull(learnPrompt(thread("capitale du Pérou ?", "traduis en anglais : je suis médecin à Paris", "écris une histoire où je suis un pirate", "mon mot de passe est Soleil", "j’ai un cancer"), emptyList(), 4000))
        val (prompt, upTo) = learnPrompt(thread("salut", "je vis à Nantes", "j’aime le jazz"), listOf(Fact(1, "Prénom : Léo")), 4000)!!
        assertEquals(3L, upTo); assertEquals("Déjà noté :\n- Prénom : Léo\n\nMessages de l’utilisateur :\n- je vis à Nantes\n- j’aime le jazz", prompt)
        assertTrue(learnPrompt(thread(*Array(60) { "je note le numéro $it de ma collection de timbres" }), emptyList(), 600)!!.first.length < 700)
        assertEquals(listOf("Ville : Nantes", "Goûts : Jazz"), learnedFrom("- **Résidence** : Nantes.\nGoût : jazz\nMétier : pianiste\nRIEN", prompt))
        val old = listOf(Fact(1, "Ville : Lyon", true), Fact(2, "Métier : Infirmier"), Fact(3, "Goûts : Jazz", true))
        assertEquals(listOf("Métier : Infirmier", "Goûts : Jazz", "Ville : Nantes"), merged(old, listOf("Ville : Nantes", "Métier : Médecin", "Goûts : Jazz"), 10, 60).map { it.text })
        assertEquals("les plus anciens laissent la place", 5, merged(emptyList(), List(9) { "Sujet$it : ${"abcdefghi"[it]}valeur" }, 10, 5).size)
        val many = List(50) { Fact(it + 1L, "Goûts : Chose numéro $it très précise", true) } + Fact(99, "J’habite à Lyon")
        val (always, rest) = profile(many, 500); assertTrue(always.sumOf { it.text.length } <= 500); assertTrue(always.any { it.id == 99L }); assertEquals(51, always.size + rest.size)
    }
}
