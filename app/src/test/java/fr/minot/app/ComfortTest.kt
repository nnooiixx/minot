package fr.minot.app

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import fr.minot.ai.*
import fr.minot.assistant.*
import fr.minot.ui.ChatViewModel
import fr.minot.voice.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ComfortTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val seed = MinotModelCatalog.seed
    private val small = seed.first { it.id == "qwen-06b" }
    private val seeing = seed.filter { it.vision && it.soc == null }.minBy { it.sizeBytes }
    private val large = seed.filter { it.role == ModelRole.CONVERSATION && it.soc == null && !it.vision && !it.gated && it.id != "lfm3-17b" && it.id != "minicpm5-2b" && it.sizeBytes > small.sizeBytes }.minBy { it.sizeBytes }
    @After fun tearDown() { app.filesDir.deleteRecursively() }

    @Test fun theModelFollowsTheRequest() {
        val all = listOf(small, large, seeing)
        val top = all.maxBy { it.sizeBytes }
        fun choice(text: String, loaded: AiModel? = null, images: Boolean = false, opening: Boolean = true, relaxed: Boolean = true, memory: Long = 16_000_000_000, from: List<AiModel> = all, selected: AiModel = small) =
            pick(from, selected, loaded?.id, text, images, false, opening, relaxed, memory)
        assertEquals(small, choice("Bonjour"))
        assertEquals(top, choice("Explique-moi la photosynthèse"))
        assertEquals(seeing, choice("C’est quoi ?", images = true))
        assertEquals("pas de rechargement inutile", top, choice("Merci", loaded = top, opening = false))
        assertEquals(small, choice("Merci", loaded = top, opening = true))
        assertEquals("téléphone chaud", small, choice("Explique-moi la photosynthèse", relaxed = false))
        assertEquals("mémoire trop faible", small, choice("Explique-moi la photosynthèse", memory = 3_100_000_000))
        assertEquals("rien d’installé", small, choice("Bonjour", from = emptyList()))
        assertEquals("sans modèle Vision, le texte de la photo suffit", small, choice("C’est quoi ?", images = true, from = listOf(small)))
        val unknown = large.copy(id = "hf-x", sizeBytes = 9_000_000_000)
        assertNotEquals(unknown, choice("Explique-moi la photosynthèse", from = all + unknown))
    }

    @Test fun betasAreOfferedOnlyOnRequest() {
        // Actif d’office dans une bêta, inactif dans la version stable.
        assertEquals("-beta" in fr.minot.BuildConfig.VERSION_NAME, app.settings.options.value.betas)
        // Une bêta et la stable sont la même application : la stable du même numéro passe après.
        assertEquals("fr.minot", fr.minot.BuildConfig.APPLICATION_ID)
        assertTrue(fr.minot.BuildConfig.VERSION_CODE % 100 == 99 || "-beta" in fr.minot.BuildConfig.VERSION_NAME)
        // Passer de la stable à une bêta garde les réglages et propose les bêtas suivantes, sauf refus ensuite.
        app.settings.preferences.edit().clear().putBoolean("betas", false).putBoolean("think", true).commit()
        fr.minot.Settings(app, beta = true).let { assertTrue(it.options.value.betas && it.options.value.think); it.update { o -> o.copy(betas = false) } }
        assertFalse(fr.minot.Settings(app, beta = true).options.value.betas)
        fun release(tag: String, beta: Boolean, draft: Boolean = false, apk: Boolean = true) = """{"tag_name":"$tag","draft":$draft,"prerelease":$beta,"assets":[${if (apk) """{"name":"$tag.apk","size":5,"browser_download_url":"https://github.com/x","digest":"sha256:${"a".repeat(64)}"}""" else ""}]}"""
        val source = fr.minot.update.AppUpdateRepository()
        fun newest(vararg all: String) = source.newest(org.json.JSONArray("[${all.joinToString()}]"))
        newest(release("v0.6.0-beta.9", true), release("v0.6.0-beta.10", true), release("v0.5.0", false), release("v0.9.0", false, draft = true), release("v0.8.0", false, apk = false), release("essai", true))!!
            .let { assertEquals("v0.6.0-beta.10", it.tagName); assertTrue(it.beta); assertNotNull(it.asset?.sha256) }
        assertFalse("la stable l’emporte", newest(release("v0.6.0-beta.1", true), release("v0.6.0", false))!!.beta)
        assertFalse(fr.minot.update.VersionComparator.isNewer("v0.8.0-beta.2", "0.8.0"))
    }

    @Test fun automaticChoiceIsOptional() {
        app.install(large.id); app.install(small.id)
        shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 12_000_000_000 })
        app.settings.update { it.copy(preload = false) }
        val chat = ChatViewModel(app)
        fun say(text: String) { assertTrue(chat.send(text)); val end = System.currentTimeMillis() + 10_000; while (chat.state.value.busy && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }; shadowOf(Looper.getMainLooper()).idle() }
        say("Explique-moi la photosynthèse"); assertEquals(small.id, app.fake.status.value.modelId)
        app.settings.update { it.copy(auto = true) }
        say("Explique-moi la photosynthèse"); assertEquals(large.id, app.fake.status.value.modelId)
        say("Merci"); assertEquals(large.id, app.fake.status.value.modelId)
        chat.open(null); say("Bonjour"); assertEquals(small.id, app.fake.status.value.modelId)
    }

    @Test fun onlyAndroidCanReachTheAssistant() {
        val manager = app.packageManager
        for (name in listOf(MinotAssistant::class, MinotSessions::class)) assertEquals("android.permission.BIND_VOICE_INTERACTION", manager.getServiceInfo(ComponentName(app, name.java), 0).permission)
        val info = manager.getServiceInfo(ComponentName(app, MinotAssistant::class.java), PackageManager.GET_META_DATA)
        val xml = app.resources.getXml(info.metaData.getInt("android.voice_interaction"))
        while (xml.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) xml.next()
        val space = "http://schemas.android.com/apk/res/android"
        assertEquals(MinotRecognition::class.java.name, xml.getAttributeValue(space, "recognitionService"))
        assertEquals(MinotSessions::class.java.name, xml.getAttributeValue(space, "sessionService"))
        assertFalse(isAssistant(app))
        assertTrue(openAssistantSettings(app))
        assertEquals(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS, shadowOf(app).nextStartedActivity.action)
    }

    @Test fun dictationCanBeEndedByHand() {
        val listener = Listener()
        assertNull(listener.flush())
        repeat(20) { listener.push(Frame(FloatArray(320) { .001f })) }
        repeat(20) { listener.push(Frame(FloatArray(320) { i -> if (i % 2 == 0) .2f else -.2f })) }
        assertTrue(listener.talking)
        assertTrue(listener.flush()!!.size >= 20 * 320); assertFalse(listener.talking)
    }
}
