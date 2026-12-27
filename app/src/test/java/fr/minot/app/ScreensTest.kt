package fr.minot.app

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
    private fun shot(name: String) {
        rule.waitForIdle()
        val folder = File("build/screens").apply { mkdirs() }
        rule.onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureToImage().asAndroidBitmap()
            .let { image -> File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    private fun wait(text: String) = rule.waitUntil(15_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun chatWithMarkdownAndSources() {
        app.fake.answer = { listOf("## Marseille\nIl fait **beau** aujourd’hui [1], avec un `mistral` modéré [2].\n\n| Moment | Ciel | Temp. |\n|:--|:-:|--:|\n| Matin | Clair | 9 |\n| Après-midi | Soleil | 14 |\n\n- Prends une veste\n  - légère\n\n```kotlin\nfun main() = println(\"Oh Minot !\") // salut\n```") }
        rule.setContent { MinotApp() }
        rule.onNodeWithText("On parle de quoi ?").assertIsDisplayed()
        shot("accueil")
        rule.onNodeWithContentDescription("Message").performTextInput("Quelle est la météo à Marseille ?")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Chercher sur le Web ?")
        shot("accord-web")
        rule.onNodeWithText("Chercher").performClick()
        wait("Oh Minot !")
        shot("reponse")
        rule.onNodeWithText("Comparer").assertExists()
        rule.onNodeWithContentDescription("Copier le code").assertExists()
    }
    @Test fun drawerSettingsMemoryAndBench() {
        app.facts.add("Je suis végétarien")
        rule.setContent { MinotApp() }
        rule.onNodeWithContentDescription("Message").performTextInput("Où manger à Marseille")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Réponse numéro 1.")
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithContentDescription("Rechercher dans les discussions").performTextInput("marseille")
        rule.mainClock.advanceTimeBy(400)
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Où manger à Marseille").fetchSemanticsNodes().size >= 2 }
        shot("recherche")
        rule.onNodeWithText("Mémoire").performClick()
        wait("végétarien"); shot("memoire")
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Réglages").performClick()
        wait("APPARENCE"); shot("reglages")
        rule.onNodeWithText("Noir").performClick()
        assertEquals(3, app.settings.options.value.theme)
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
        rule.onNodeWithText("Appeler Paul").performScrollTo(); shot("rappels")
    }
    @Test fun comfortSettings() {
        app.install("gemma4-e2b")
        app.settings.update { it.copy(betas = false) }
        rule.setContent { MinotApp() }
        rule.onNodeWithText("Gemma 4 E2B").performClick()
        rule.onNodeWithText("Choix automatique").performClick(); shot("modeles-auto")
        assertTrue(app.settings.options.value.auto)
        rule.onNodeWithContentDescription("Retour").performClick()
        rule.onNodeWithText("Auto").assertExists()
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Réglages").performClick()
        rule.onNodeWithText("Proposer aussi les bêtas").performScrollTo().performClick(); shot("reglages-betas")
        assertTrue(app.settings.options.value.betas)
        rule.onNodeWithText("Assistant du téléphone").performScrollTo().performClick()
        wait("Minot à la place de Gemini"); shot("assistant")
    }
    @Test fun contextSizeIsShown() {
        app.install("gemma4-e2b")
        rule.setContent { MinotApp() }
        rule.onNodeWithText("Gemma 4 E2B").performClick()
        rule.onNodeWithText("Actif",substring=true).performClick()
        wait("4\u00a0096 tokens, environ 2\u00a0700 mots"); shot("contexte")
        rule.onNodeWithText("32\u00a0000 tokens").assertExists()
        rule.onNodeWithText("16k").performScrollTo().performClick()
        assertEquals(16_384, app.settings.options.value.window)
        rule.onNodeWithText("Auto").assertExists()
    }
    @Test fun thinkingIsOptionalAndVisible() {
        app.install("gemma4-e2b"); app.fake.thinks = true
        rule.setContent { MinotApp() }
        rule.runOnIdle { kotlinx.coroutines.runBlocking { app.fake.load(app.modelManager.models.first { it.id == "gemma4-e2b" }, false) } }
        wait("Réfléchir")
        rule.onNodeWithContentDescription("Réfléchir avant de répondre").performScrollTo().performClick(); shot("reflechir")
        rule.onNodeWithContentDescription("Message").performTextInput("Combien de lapins ?")
        rule.onNodeWithContentDescription("Envoyer").performClick()
        wait("Voir la réflexion"); rule.onNodeWithText("Voir la réflexion").performClick()
        wait("Je compte les pattes puis les têtes."); shot("reflexion")
        assertEquals(1024, app.fake.requests.last().thinking)
    }
    @Test fun windowSizes() {
        rule.setContent { Frame { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier) { WindowChoice(16_384, 32_000, true) {}; androidx.compose.material3.Text(windowAdvice(16_384, 16_384, 0)) } } }
        for (name in listOf("Auto", "4k", "8k", "16k", "32k")) rule.onNodeWithText(name).assertIsDisplayed()
        shot("fenetre")
    }
    @Test fun betaDialog() {
        val beta = fr.minot.update.AppRelease("v0.8.1-beta.1", "Minot 0.8.1 bêta 1", "Quelques corrections.", "https://github.com/", fr.minot.update.UpdateAsset("Minot-0.8.1-beta.1.apk", "https://github.com/x", 62_000_000, "a"), true)
        rule.setContent { Frame { AppUpdateDialog(AppUpdateUiState(UpdateStatus.AVAILABLE, "0.8.0", beta, showDialog = true), {}, {}, {}, {}) } }
        rule.onNodeWithText("Installer la bêta").assertIsDisplayed(); shot("mise-a-jour-beta")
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
    @OptIn(ExperimentalLayoutApi::class)
    @Test fun moods() {
        rule.setContent { Frame { FlowRow(Modifier.padding(20.dp)) { Mood.entries.forEach { Column(Modifier.padding(8.dp)) { Mascot(Modifier.size(90.dp), it); androidx.compose.material3.Text(it.name) } } } } }
        shot("humeurs")
        assertEquals(Mood.entries.size, Mood.entries.map { face(it) }.distinct().size)
        Mood.entries.forEach { mood -> for (mouth in 0..3) for (beat in 0..3) face(mood, true, mouth, beat).let { rows -> assertTrue(rows.all { it.length == 18 }) } }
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
        assertEquals("Demande à Minot…", view.findViewById<android.widget.TextView>(fr.minot.R.id.widget_field).text)
    }
}
