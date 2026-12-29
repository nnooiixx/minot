package fr.minot.app

import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import fr.minot.Incoming
import fr.minot.Quick
import fr.minot.ui.*
import fr.minot.ui.theme.MinotTheme
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Parcourt les écrans réels. Les images sont écrites dans build/screens pour être regardées. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, qualifiers = "fr-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<TestApp>()

    @Before fun setUp() {
        // AndroidX garde la première Application dans un champ statique ; Robolectric en crée une par test.
        val factory = androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory::class.java
        factory.declaredFields.filter { it.type == factory && java.lang.reflect.Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }.forEach { it.set(null, null) }
        app.install("whisper-tiny"); app.install("qwen-06b")
        app.settings.preferences.edit().putBoolean("introduced", true).commit()
        app.settings.update { it.copy(motion = false, preload = false) }
    }
    /** Robolectric photographie toujours la fenêtre principale : une feuille ou un dialogue se dessine donc à la main. */
    private fun window(text: String): androidx.compose.ui.graphics.ImageBitmap {
        val node = rule.onNode(isRoot() and hasAnyDescendant(hasText(text))).fetchSemanticsNode()
        return rule.runOnUiThread {
            val view = (node.root as androidx.compose.ui.platform.ViewRootForTest).view
            android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }.asImageBitmap()
        }
    }

    /** [within] : texte présent dans la fenêtre à photographier, pour les dialogues et les feuilles. */
    private fun shot(name: String, within: String? = null) {
        rule.waitForIdle()
        val folder = File("build/screens").apply { mkdirs() }
        (if (within == null) rule.onAllNodes(isRoot())[0].captureToImage() else window(within)).asAndroidBitmap()
            .let { image -> File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    private fun wait(text: String) = rule.waitUntil(15_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun detectorFindsTriesAndKeeps() {
        app.install("gemma4-e2b"); app.install("qwen-06b")
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 11_500_000_000; availMem = 5_000_000_000 })
        app.getSharedPreferences("minot_model_catalog", 0).edit().putString("models_json_2", "[]").putLong("updated_at", System.currentTimeMillis()).commit()
        rule.setContent { MinotApp(fr.minot.Incoming.Detector) }
        wait("Quel modèle est fait"); shot("detecteur-accueil")
        app.getSharedPreferences("minot_detector", 0).edit().putBoolean("scanned", true).commit()
        rule.onNodeWithContentDescription("Retour").performClick(); wait("Mieux que tes modèles actuels".uppercase()); shot("modeles-detecteur")
        rule.onNodeWithText("Mieux que tes modèles actuels".uppercase()).performClick()
        wait("Voici les meilleurs"); shot("detecteur")
        app.fake.answer = { listOf("Un rond rouge avec 47") }
        rule.onAllNodesWithText("Essai réel")[0].performScrollTo().performClick(); rule.waitForIdle()
        rule.waitUntil(15_000) { app.trials["gemma4-e2b"]?.asked == 8 }
        wait("Essayé sur ton téléphone"); rule.onAllNodesWithText("Essayé sur ton téléphone", substring = true)[0].performScrollTo(); shot("detecteur-essai")
        rule.onNodeWithText("Écouter ta voix".uppercase()).performScrollTo(); shot("detecteur-ecoute")
        rule.onNodeWithText("Surveiller les nouveautés").performScrollTo().performClick(); assertEquals(false, app.settings.options.value.watch); shot("detecteur-bas")
    }
    @Test fun chatWithMarkdownAndSources() {
        app.fake.answer = { listOf("## Marseille\nIl fait **beau** aujourd’hui [1], avec un `mistral` modéré [2].\n\n| Moment | Ciel | Temp. |\n|:--|:-:|--:|\n| Matin | Clair | 9 |\n| Après-midi | Soleil | 14 |\n\n- Prends une veste\n  - légère\n\n```kotlin\nfun main() = println(\"Oh Groak !\") // salut\n```") }
        rule.setContent { MinotApp() }
        rule.onNodeWithText("On parle de quoi ?").assertIsDisplayed()
        shot("accueil")
        rule.onNodeWithContentDescription("Message").performTextInput("Quelle est la météo à Marseille ?")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Chercher sur le Web ?")
        shot("accord-web")
        rule.onNodeWithText("Chercher").performClick()
        wait("Oh Groak !")
        shot("reponse")
        rule.onNodeWithText("2 pages lues").performScrollTo().performClick()
        wait("Sources"); shot("sources", "Comparer")
        rule.onNodeWithContentDescription("Copier le code").assertExists()
    }
    @Test fun drawerSettingsMemoryAndBench() {
        app.facts.add("Je suis végétarien")
        rule.setContent { MinotApp() }
        rule.onNodeWithContentDescription("Message").performTextInput("Où manger à Marseille")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Réponse numéro 1.")
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithContentDescription("Options de la discussion").performClick(); rule.onNodeWithText("Épingler").performClick()
        rule.onNodeWithContentDescription("Options de la discussion").performClick(); rule.onNodeWithText("Renommer").performClick()
        rule.onNodeWithContentDescription("Nom de la discussion").performTextReplacement("Restos du Vieux-Port"); rule.onNodeWithContentDescription("Enregistrer le nom").performClick()
        wait("Restos du Vieux-Port"); rule.onNodeWithText("Épinglées".uppercase()).assertExists()
        rule.onNodeWithContentDescription("Fermer le menu").performClick()
        // Le message tient la saisie, puis le menu s’ouvre : plus aucun champ ne doit la garder, sinon le clavier monte.
        rule.onNodeWithContentDescription("Message").performClick(); rule.onNodeWithContentDescription("Message").assertIsFocused()
        rule.onNodeWithContentDescription("Menu").performClick(); rule.waitForIdle()
        rule.onAllNodes(isFocused() and hasSetTextAction()).assertCountEquals(0)
        rule.onNodeWithContentDescription("Rechercher dans les discussions").assertDoesNotExist()
        rule.onNodeWithText("Rechercher").performClick(); rule.onNodeWithContentDescription("Rechercher dans les discussions").assertIsFocused()
        rule.onNodeWithContentDescription("Rechercher dans les discussions").performTextInput("marseille")
        rule.mainClock.advanceTimeBy(400)
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Où manger à Marseille", substring = true).fetchSemanticsNodes().size >= 2 }
        shot("recherche")
        rule.onNodeWithText("Mémoire").performClick()
        wait("végétarien"); shot("memoire")
        rule.onNodeWithText("Données").performClick(); shot("memoire-donnees")
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Réglages").performClick()
        wait("Thème, animations, vibrations"); shot("reglages")
        rule.onNodeWithText("Apparence").performClick()
        rule.onNodeWithText("Noir").performClick()
        assertEquals(3, app.settings.options.value.theme); shot("apparence-noir")
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithText("Moteur").performScrollTo().performClick()
        rule.onNodeWithText("Performances").performScrollTo().performClick()
        rule.onNodeWithText("Lancer le test").performScrollTo().performClick()
        wait("Le plus rapide".uppercase()); shot("performances-noir")
        assertEquals(fr.minot.ai.Accelerator.GPU, app.accelerators.fastest("qwen-06b"))
    }
    @Test fun documentsActionsAndReminders() {
        app.vault.write("d-1", "Texte du bail".toByteArray())
        app.shelf.merge("""[{"id":1,"name":"Bail appartement.pdf","pages":12,"size":24000}]""")
        app.reminders.add(System.currentTimeMillis() + 3_600_000, "Appeler Paul")
        rule.setContent { MinotApp() }
        rule.onNodeWithContentDescription("Chercher dans mes documents").performClick()
        assertTrue(app.settings.options.value.shelf)
        rule.onNodeWithContentDescription("Message").performTextInput("Mets un minuteur de 10 minutes")
        shot("chat-docs")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Lancer un minuteur de 10 minutes ?"); shot("accord-action")
        rule.onNodeWithText("Annuler").performClick()
        wait("je ne fais rien")
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Documents").performClick()
        wait("Bail appartement.pdf"); shot("documents")
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Mémoire").performClick()
        rule.onNodeWithText("Rappels").performClick()
        rule.onNodeWithText("Appeler Paul").performScrollTo(); shot("rappels")
    }
    @Test fun comfortSettings() {
        app.install("gemma4-e2b")
        app.settings.update { it.copy(betas = false) }
        rule.setContent { MinotApp() }
        rule.onNodeWithText("Gemma 4 E2B").performClick()
        rule.onNodeWithText("Choix automatique").performClick(); shot("choix-modele", "Tous les modèles")
        assertTrue(app.settings.options.value.auto)
        rule.onNodeWithText("Tous les modèles").performScrollTo().performClick(); wait("HUGGING FACE"); shot("modeles-auto")
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithText("Auto").assertExists()
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Réglages").performClick()
        rule.onNodeWithText("À propos").performScrollTo().performClick()
        rule.onNodeWithText("Proposer aussi les bêtas").performScrollTo().performClick(); shot("reglages-betas")
        assertTrue(app.settings.options.value.betas)
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithText("Voix").performScrollTo().performClick(); shot("reglages-voix")
        rule.onNodeWithText("Assistant du téléphone").performScrollTo().performClick()
        wait("Groak à la place de Gemini"); shot("assistant", "Groak à la place de Gemini")
    }
    @Test fun contextSizeIsShown() {
        app.install("gemma4-e2b")
        rule.setContent { MinotApp() }
        rule.onNodeWithText("Gemma 4 E2B").performClick()
        rule.onNodeWithText("Tous les modèles").performScrollTo().performClick()
        rule.onNodeWithText("Actif",substring=true).performClick()
        wait("4\u00a0096 tokens, environ 2\u00a0700 mots"); shot("contexte", "TAILLE DU CONTEXTE")
        rule.onNodeWithText("32\u00a0000 tokens").assertExists()
        rule.onNodeWithText("16k").performScrollTo().performClick()
        assertEquals(16_384, app.settings.options.value.window)
        rule.onNodeWithText("Auto").assertExists()
    }
    @Test fun thinkingIsOptionalAndVisible() {
        app.install("gemma4-e2b"); app.fake.thinks = true
        rule.setContent { MinotApp() }
        rule.runOnIdle { kotlinx.coroutines.runBlocking { app.fake.load(app.modelManager.models.first { it.id == "gemma4-e2b" }, false) } }
        rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription("Réfléchir avant de répondre").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Réfléchir avant de répondre").performScrollTo().performClick(); shot("reflechir")
        rule.onNodeWithContentDescription("Message").performTextInput("Combien de lapins ?")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Voir la réflexion"); rule.onNodeWithText("Voir la réflexion").performClick()
        wait("Je compte les pattes puis les têtes."); shot("reflexion")
        assertEquals(1024, app.fake.requests.last().thinking)
    }
    @Test fun contextQuestionsAndLearning() {
        app.install("gemma4-e4b"); app.settings.update { it.copy(auto = false) }
        fun talk(id: Long, text: String) = fr.minot.memory.ThreadData(id, listOf(fr.minot.memory.ChatMessage(id, text, true), fr.minot.memory.ChatMessage(id + 1, "Voilà.", false)), updated = System.currentTimeMillis())
        app.history.save(talk(10, "je suis infirmier à Lyon")); app.history.save(talk(20, "idée de recette ?"))
        app.facts.add("Prénom : Léo"); app.facts.learn(listOf("Métier : Infirmier", "Régime : Végétarien"))
        rule.setContent { MinotApp() }
        wait("Je peux apprendre à te connaître"); shot("apprendre-accueil")
        rule.onNodeWithText("Activer").performScrollTo().performClick(); assertTrue(app.settings.options.value.learn); wait("REPRENDRE")
        app.fake.answer = { listOf("QUESTION: Quel est ton budget ? | Moins de 50 € | 50 à 100 € | Plus de 100 €") }
        rule.onNodeWithContentDescription("Message").performTextInput("Aide-moi à choisir un cadeau"); rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("50 à 100 €"); shot("question-choix")
        rule.onNodeWithContentDescription("Message").performTextInput("Un bon restaurant italien près de moi ?"); rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Utiliser ta position ?"); shot("accord-position"); rule.onNodeWithText("Non").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithText("Utiliser ta position ?").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithContentDescription("Menu").performClick(); rule.onNodeWithText("Mémoire").performClick()
        wait("APPRIS EN DISCUTANT"); shot("memoire-apprise")
    }
    @Test fun weatherQuestAndApps() {
        app.sky = true; app.settings.update { it.copy(web = fr.minot.WebMode.AUTO) }
        rule.setContent { MinotApp() }
        rule.onNodeWithContentDescription("Message").performTextInput("Il fait quel temps à Marseille ?")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Prévisions MET Norway"); shot("meteo")
        rule.onNodeWithText("Ce week-end").performScrollTo(); assertEquals(0, app.fake.requests.size)
        app.fake.answer = { listOf("```html\n<!DOCTYPE html><title>Pile ou face</title><button>Lancer</button>\n```\nTouche le bouton.") }
        rule.onNodeWithContentDescription("Message").performTextInput("Crée une mini-application : pile ou face")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Pile ou face"); shot("mini-appli")
        app.fake.answer = { listOf("## L’essentiel\nLe vélo électrique revient moins cher qu’un scooter en ville [1]. ".repeat(6)) }
        rule.onNodeWithContentDescription("Recherche approfondie").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Message").performTextInput("Comment est l’hiver à Marseille ?"); shot("enquete-saisie")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Plus court"); shot("enquete")
    }
    @Test fun connectors() {
        app.install("gemma4-e4b"); app.settings.update { it.copy(auto = false) }
        rule.setContent { MinotApp() }
        rule.onNodeWithText("Connecteurs").performClick(); wait("Agir sur le téléphone"); shot("connecteurs")
        rule.onNodeWithContentDescription("Brancher Vols").performScrollTo().performClick(); wait("Essayer"); shot("connecteurs-services")
        rule.onNodeWithText("Ajouter un serveur").performScrollTo().performClick(); wait("Ajouter un serveur MCP"); shot("connecteurs-ajout", "Ajouter un serveur MCP")
        rule.onNodeWithContentDescription("Adresse").performTextInput("maison.exemple.fr/mcp"); rule.onNodeWithContentDescription("Nom").performTextInput("Maison"); rule.onNodeWithContentDescription("Utilité").performTextInput("lumières"); rule.onNodeWithText("Ajoute seulement", substring = true).assertExists(); rule.onAllNodesWithText("Brancher").onLast().performScrollTo().performClick()
        wait("Débrancher ce serveur"); rule.onNodeWithText("Débrancher ce serveur").performScrollTo().performClick(); wait("Son adresse et son jeton"); rule.onNodeWithText("Débrancher").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Vols").performScrollTo().performClick(); wait("Lire sans demander"); shot("connecteur-vols", "Lire sans demander"); rule.onNodeWithText("Actif").performClick(); rule.onNodeWithText("Actif").performClick()
        rule.onNodeWithText("Débrancher ce serveur").performScrollTo().performClick(); wait("Son adresse et son jeton"); rule.onNodeWithText("Débrancher").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Brancher Vols").performScrollTo().performClick(); rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription("Essayer Vols").fetchSemanticsNodes().isNotEmpty() }
        app.fake.answer = { r -> when { "Résultat de" in r.prompt -> listOf("Le moins cher est à **69 €**, avec une escale à Nantes : départ 6 h 45, arrivée 19 h 20.\n\nLe vol direct est à **82 €**, de 10 h 45 à 12 h 10."); "Outils du connecteur" in r.prompt -> listOf("{\"outil\":\"search-flight\",\"arguments\":{\"flyFrom\":\"Marseille\",\"flyTo\":\"Lisbonne\",\"departureDate\":\"14/02/2027\"}}"); else -> listOf("CONNECTEUR: vols\n") } }
        rule.onNodeWithContentDescription("Essayer Vols").performScrollTo().performClick(); wait("Trouve-moi un vol")
        rule.onNodeWithContentDescription("Envoyer").performClick(); wait("Demander à Vols ?"); shot("connecteur-accord")
        rule.onNodeWithText("Envoyer").performClick(); wait("69 €"); rule.onNodeWithText("Vols · search flight").performClick(); shot("connecteur-reponse")
    }
    @Test fun questSteps() {
        rule.setContent { Frame { Column(Modifier.padding(18.dp)) { QuestCard(listOf(fr.minot.web.QuestStep("Prix du vélo électrique 2026", true, 3), fr.minot.web.QuestStep("Avis vélo électrique", true, 2), fr.minot.web.QuestStep("Limites batterie vélo"), fr.minot.web.QuestStep("Vélo ou scooter"), fr.minot.web.QuestStep("Rédiger le rapport"))) } } }
        rule.onNodeWithText("5 pages lues").assertIsDisplayed(); shot("enquete-etapes")
    }
    @Test fun textFromAnotherAppWaitsInTheDraft() {
        var incoming by androidx.compose.runtime.mutableStateOf<Incoming?>(Incoming.Text("La réunion est décalée à jeudi, 14 h."))
        rule.setContent { MinotApp(incoming) { incoming = null } }
        wait("Répondre"); shot("texte-partage"); assertEquals(0, app.fake.requests.size)
        rule.onNodeWithText("Répondre").performClick(); wait("Réponse numéro 1.")
        assertTrue(app.fake.requests.single().prompt.contains("La réunion est décalée"))
    }
    @Test fun liveNotificationLooksLikeMinot() {
        val sheet = Bitmap.createBitmap(1000, 200, Bitmap.Config.ARGB_8888); val canvas = android.graphics.Canvas(sheet)
        fr.minot.live.Stage.entries.forEachIndexed { i, s -> canvas.drawBitmap(fr.minot.live.portrait(s.mood, 1.4f), i * 200f, 4f, null) }
        File("build/screens").mkdirs(); File("build/screens/notification.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun homeWithHistory() {
        app.history.save(fr.minot.memory.ThreadData(5, listOf(fr.minot.memory.ChatMessage(6, "Où manger à Marseille ce soir ?", true), fr.minot.memory.ChatMessage(7, "Au Vieux-Port.", false)), updated = System.currentTimeMillis()))
        rule.setContent { MinotApp() }
        wait("Où manger à Marseille"); shot("accueil-reprise")
    }
    @Test fun windowSizes() {
        rule.setContent { Frame { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier) { WindowChoice(16_384, 32_000, true) {}; androidx.compose.material3.Text(windowAdvice(16_384, 16_384, 0)) } } }
        for (name in listOf("Auto", "4k", "8k", "16k", "32k")) rule.onNodeWithText(name).assertIsDisplayed()
        shot("fenetre")
    }
    @Test fun betaDialog() {
        val beta = fr.minot.update.AppRelease("v0.8.1-beta.1", "Groak 0.8.1 bêta 1", "Quelques corrections.", "https://github.com/", fr.minot.update.UpdateAsset("Groak-0.8.1-beta.1.apk", "https://github.com/x", 62_000_000, "a"), true)
        rule.setContent { Frame { AppUpdateDialog(AppUpdateUiState(UpdateStatus.AVAILABLE, "0.8.0", beta, showDialog = true), {}, {}, {}, {}) } }
        rule.onNodeWithText("Tes discussions, ta mémoire et tes modèles restent en place.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Installer la bêta").assertIsDisplayed(); shot("mise-a-jour-beta", "Installer la bêta")
    }
    @Test fun privateShortcut() {
        var incoming by androidx.compose.runtime.mutableStateOf<Incoming?>(Incoming.Shortcut(Quick.PRIVATE))
        rule.setContent { MinotApp(incoming) { incoming = null } }
        wait("Rien ne sera gardé."); shot("privee")
        assertTrue(rule.activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
    }
    @Test fun visionModels() {
        rule.setContent { MinotApp() }
        rule.onNodeWithText("Qwen3 0.6B").performClick()
        rule.onNodeWithText("Tous les modèles").performScrollTo().performClick()
        rule.onNodeWithText("Vision").performClick()
        wait("Gemma 4 E2B"); shot("modeles-vision")
        rule.onAllNodesWithText("NPU", substring = true).assertCountEquals(0)
    }
    @Composable private fun Frame(content: @Composable () -> Unit) = MinotTheme(true, motion = false) { Surface(Modifier.fillMaxSize()) { content() } }

    @Test fun callScreen() {
        rule.setContent { Frame { CallScreen(CallState(Phase.Speaking, "Quel temps fait-il ?", "Il fait beau sur le Vieux-Port."), null, { .5f }, {}, {}, {}, { _, _ -> }) } }
        rule.onNodeWithText("Terminer").assertIsDisplayed()
        shot("appel")
    }
    /** Un historique rempli, de jour et de nuit : chaque sujet a son dessin. */
    @Test fun fullLibrary() {
        val now = System.currentTimeMillis(); val day = 86_400_000L
        fun talk(id: Long, ask: String, answer: String, ago: Long, pin: Boolean = false) = fr.minot.memory.ThreadData(id, listOf(fr.minot.memory.ChatMessage(id * 10, ask, true), fr.minot.memory.ChatMessage(id * 10 + 1, answer, false)), updated = now - ago, pinned = pin)
        val list = listOf(talk(1, "Où manger à Marseille ce soir ?", "Au Vieux-Port, tu as **trois bonnes adresses** à moins de 20 €.", 0, true), talk(2, "Écris un script Python qui trie mes photos", "Voici un script qui classe tes photos par date.", 60_000), talk(3, "Recette de crêpes pour six", "Mélange 500 g de farine et six œufs.", 120_000),
            talk(4, "Météo à Lyon demain", "Demain à Lyon : pluie, entre 6 et 11 degrés.", day), talk(5, "Traduis ce message en anglais", "Here is the message.", day), talk(6, "Combien font 18 % de 240 ?", "43,2", 3 * day), talk(7, "Idées de week-end à Lisbonne", "Commence par l’Alfama.", 4 * day), talk(8, "Pourquoi le ciel est bleu ?", "À cause de la diffusion de la lumière.", 40 * day))
        var dark by androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { MinotTheme(dark, false, false) { Surface(Modifier.width(317.dp).fillMaxHeight(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
            LibraryDrawer(ChatUiState(current = list[1], recent = list), false, true, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}) } } }
        shot("historique"); dark = true; shot("historique-nuit")
        assertEquals(listOf(Subject.TALK, Subject.CODE, Subject.COOKING, Subject.WEATHER, Subject.LANGUAGE, Subject.MATHS, Subject.TRAVEL, Subject.TALK), list.map { it.subject() })
    }
    @Test fun theFrogActsOnTheSubject() {
        assertNull(subjectOf("Quel est le code postal de Lyon ?")); assertNull(subjectOf("Bonjour, ça va ?"))
        assertEquals(Subject.CODE, subjectOf("Écris un script en Python")); assertEquals(Subject.WRITING, subjectOf("Écris un mail à mon patron"))
        assertEquals(Subject.MATHS, subjectOf("12 x 48")); assertEquals(Subject.WEATHER, subjectOf("Météo Marseille"))
        assertEquals(Mood.CODING, writingMood("Aide-moi", "Voici :\n```html\n<p>")); assertNull(writingMood("Aide-moi", "Voici :\n```\na\n```\nfini"))
        assertEquals(Mood.RAINY, fr.minot.web.Sky.RAIN.mood())
        // Une discussion privée ne montre pas son sujet dans la notification.
        val asked = ChatUiState(current = fr.minot.memory.ThreadData(1, listOf(fr.minot.memory.ChatMessage(1, "Recette de crêpes", true))), replying = true)
        assertEquals(Mood.COOKING, fr.minot.live.liveStatus(asked)!!.mood); assertEquals(Mood.THINKING, fr.minot.live.liveStatus(asked.copy(current = asked.current.copy(private = true)))!!.mood)
    }
    @OptIn(ExperimentalLayoutApi::class)
    @Test fun moods() {
        // Trois instants de chaque humeur, dessinés directement : la planche montre le mouvement.
        val all = Mood.entries; val scale = 5; val across = 5; val w = FROG_W * scale + 14; val h = FROG_H * scale + 14
        val sheet = Bitmap.createBitmap(w * across, h * ((all.size * 2 + across - 1) / across), Bitmap.Config.ARGB_8888); val canvas = android.graphics.Canvas(sheet); canvas.drawColor(0xFFF9FAF0.toInt()); val paint = android.graphics.Paint()
        all.flatMap { listOf(it to stillPose(it).second, it to 15.05f) }.forEachIndexed { n, (mood, t) ->
            val cells = frog(Pose().also { aim(mood, t, .6f, it) }, t, mood); assertTrue(mood.name, cells.count { it != 0 } > 300)
            runs(cells, FROG_W) { x, y, length, color -> paint.color = color; canvas.drawRect(n % across * w + 7f + x * scale, n / across * h + 7f + y * scale, n % across * w + 7f + (x + length) * scale, n / across * h + 7f + (y + 1) * scale, paint) }
        }
        File("build/screens").mkdirs(); File("build/screens/mouvements.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.setContent { Frame { FlowRow(Modifier.padding(20.dp)) { all.forEach { Mascot(Modifier.size(72.dp), it) } } } }
        shot("humeurs")
    }

    /** Aucune posture ne sort du cadre ni ne plante, à tout instant. */
    @Test fun frogStaysAliveInEveryMood() {
        val pose = Pose()
        val seen = Mood.entries.map { mood ->
            for (i in 0..600) { aim(mood, i / 20f, i % 11 / 10f, pose); val cells = frog(pose, i / 20f, mood); assertTrue(cells.count { it != 0 } > 300) }
            stillPose(mood).let { (still, t) -> frog(still, t, mood).toList() }
        }
        assertEquals(Mood.entries.size, seen.distinct().size)
    }

    @Test fun introductionInFourSteps() {
        app.settings.preferences.edit().putBoolean("introduced", false).commit()
        rule.setContent { MinotApp() }
        wait("Salut, moi c’est Groak."); shot("intro-1")
        rule.onNodeWithContentDescription("Prénom").performTextInput("Nora")
        rule.onNodeWithText("Enchanté, Nora").performClick()
        wait("Quel cerveau je prends ?"); shot("intro-2")
        rule.onNodeWithText("Léger").performScrollTo().performClick()
        rule.onNodeWithText("Continuer").performClick()
        wait("Et pour chercher sur Internet ?"); shot("intro-recherche")
        rule.onNodeWithText("Sur le téléphone").performScrollTo().performClick()
        rule.onNodeWithText("Continuer").performClick()
        assertEquals(fr.minot.WebMode.AUTO to fr.minot.Finder.PHONE, app.settings.options.value.let { it.web to it.finder })
        wait("Ce qui est à toi reste ici."); shot("intro-3")
        rule.onNodeWithText("Commencer").performClick()
        wait("On parle de quoi ?"); shot("accueil-prenom")
        assertEquals("Nora", app.facts.firstName)
        rule.onNodeWithText(greeting("Nora")).assertExists()
        assertTrue(app.settings.preferences.getBoolean("introduced", false))
    }

    @Test fun animatedHomeAndAttachments() {
        app.settings.update { it.copy(motion = true) }
        rule.setContent { MinotApp() }
        rule.onNodeWithText("On parle de quoi ?").assertExists()
        rule.mainClock.advanceTimeBy(1500); shot("accueil-anime")
        rule.onNodeWithContentDescription("Ajouter une photo ou un document").performClick()
        wait("Montre-moi"); rule.mainClock.advanceTimeBy(600); shot("joindre", "Montre-moi")
        for (name in listOf("Appareil photo", "Document", "Bibliothèque")) rule.onNodeWithText(name).assertExists()
    }

    @Test fun nightHomeAndDrawer() {
        app.settings.update { it.copy(theme = 2) }
        rule.setContent { MinotApp() }
        wait("On parle de quoi ?"); shot("accueil-nuit")
    }

    @Test fun iconsDraw() {
        val sheet = Bitmap.createBitmap(1300, 440, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet).apply { drawColor(0xFF777777.toInt()) }
        listOf(fr.minot.R.drawable.ic_minot_back, fr.minot.R.drawable.ic_minot_front).forEach { app.getDrawable(it)!!.apply { setBounds(0, 0, 432, 432); draw(canvas) } }
        app.getDrawable(fr.minot.R.drawable.ic_minot_mono)!!.apply { setBounds(432, 0, 864, 432); draw(canvas) }
        app.getDrawable(fr.minot.R.drawable.ic_notice)!!.apply { setBounds(864, 0, 1296, 432); draw(canvas) }
        assertTrue(sheet.getPixel(216, 260) != 0xFF777777.toInt())
        File("build/screens/icone.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun greetingsAndAdvice() {
        assertEquals("Bonjour, Nora.", greeting("Nora", 9)); assertEquals("Bonsoir.", greeting(null, 20)); assertEquals("Encore debout, Nora ?", greeting("Nora", 2))
        assertEquals("gemma4-e4b", advised(11_500_000_000)); assertEquals("qwen-06b", advised(4_000_000_000))
        assertEquals(listOf("qwen-06b"), brainsFor(4_000_000_000, setOf("qwen-06b", "gemma4-e4b", "gemma4-e2b")).map { it.id })
    }

    @Test fun widget() {
        val view = fr.minot.widget.MinotWidget.views(app).apply(app, android.widget.FrameLayout(app))
        val width = 640; val height = 128
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(image))
        File("build/screens").mkdirs()
        File("build/screens/widget.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals("Demande à Groak…", view.findViewById<android.widget.TextView>(fr.minot.R.id.widget_field).text)
    }
}
