package fr.minot.app

import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import fr.minot.ai.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class DetectorTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val now = HubSheet.time("2026-12-27T00:00:00")
    private val s25 = Phone(11_500_000_000, 60_000_000_000, 8, 4470, "SM8750")
    private val middle = Phone(7_700_000_000, 30_000_000_000, 8, 2800)
    private val small = Phone(3_800_000_000, 9_000_000_000, 8, 2000)
    private fun top(phone: Phone, need: Need, extra: List<AiModel> = emptyList(), trials: Map<String, Trial> = emptyMap()) = Detector.rank(MinotModelCatalog.seed + extra, phone, trials, need, now = now)
    private fun community(name: String, bytes: Long, billions: Double, born: String, french: Boolean? = true, vision: Boolean = false) = MinotModelCatalog.seed.first { it.id == "qwen35-4b" }.copy(id = "hf-$name", name = name, repoId = "litert-community/$name",
        sizeBytes = bytes, recommendedRamBytes = bytes * 2, billions = billions, born = HubSheet.time(born + "T00:00:00"), french = french, fans = 200_000, vision = vision)

    @Test fun eachPhoneGetsModelsItCanRun() {
        assertEquals("gemma4-e4b", top(s25, Need.CHAT).first().model.id)
        assertEquals("gemma4-e4b", top(s25, Need.VISION).first().model.id)
        assertEquals("gemma4-e4b-128k", top(s25, Need.LONG).first().model.id)
        assertEquals("whisper-french-q5", top(s25, Need.LISTEN).first().model.id)
        assertEquals("gemma4-e2b", top(middle, Need.CHAT).first().model.id)
        assertTrue(top(middle, Need.LISTEN).first().model.id.startsWith("whisper-small"))
        for (phone in listOf(s25, middle, small)) for (need in Need.entries) top(phone, need).forEach { assertTrue(Detector.fits(it.model, phone)) }
        assertTrue(top(small, Need.LONG).isEmpty()); assertTrue(top(small, Need.CHAT).isNotEmpty())
        // Presque plus de place : rien de lourd n’est proposé, sauf ce qui est déjà installé.
        val full = s25.copy(free = 1_500_000_000)
        assertTrue(top(full, Need.CHAT).all { it.model.sizeBytes < 800_000_000 })
        assertEquals("gemma4-e4b", Detector.rank(MinotModelCatalog.seed, full, emptyMap(), Need.CHAT, { it.id == "gemma4-e4b" }, now).first().model.id)
        val quick = top(s25, Need.QUICK).first(); assertTrue(quick.pace > top(s25, Need.CHAT).first().pace * 1.5)
    }

    @Test fun aModelPublishedTomorrowIsRankedWithoutAnUpdate() {
        val next = community("Gemma-5-E4B", 3_600_000_000, 8.4, "2026-12-26", null, vision = true)
        assertEquals(next.id, top(s25, Need.CHAT, listOf(next)).first().model.id); assertEquals(next.id, top(s25, Need.VISION, listOf(next)).first().model.id)
        // Trop gros, ou sans français : il ne prend pas la tête.
        assertNotEquals("hf-Geant-30B", top(s25, Need.CHAT, listOf(community("Geant-30B", 18_000_000_000, 30.0, "2026-12-26"))).first().model.id)
        assertNotEquals("hf-Panda-7B", top(s25, Need.CHAT, listOf(community("Panda-7B", 3_900_000_000, 7.0, "2026-12-26", french = false))).first().model.id)
        // L’essai réel a le dernier mot, dans les deux sens.
        assertEquals("gemma4-e4b", top(s25, Need.CHAT, listOf(next), mapOf(next.id to Trial(1, 3, 8, 16.0))).first().model.id)
        assertTrue(top(s25, Need.CHAT, listOf(next), mapOf(next.id to Trial(1, failed = true))).none { it.model.id == next.id })
        assertTrue(top(s25, Need.VISION, listOf(next), mapOf(next.id to Trial(1, 8, 8, 16.0, sees = false))).none { it.model.id == next.id })
        assertTrue(top(s25, Need.CHAT, trials = mapOf("gemma4-e4b" to Trial(1, speed = 9.0))).first { it.model.id == "gemma4-e2b" }.pace < top(s25, Need.CHAT).first { it.model.id == "gemma4-e2b" }.pace)
        val ranked = top(s25, Need.CHAT, listOf(next))
        assertEquals(next.id, Detector.upgrade(ranked) { it.id == "gemma4-e4b" }?.model?.id)
        assertNull(Detector.upgrade(ranked) { it.id == next.id })
        // Un petit écart ne vaut pas plusieurs gigaoctets à télécharger.
        assertNull(Detector.upgrade(listOf(ranked[0], ranked[0].copy(model = next.copy(id = "x"), score = ranked[0].score - 4))) { it.id == "x" })
    }

    @Test fun publicSheetsAreFiltered() {
        fun repo(id: String, task: String?, vararg files: String) = JSONObject().put("id", "litert-community/$id").put("pipeline_tag", task).put("gated", false).put("createdAt", "2026-12-20T10:00:00.000Z")
            .put("siblings", JSONArray(files.map { JSONObject().put("rfilename", it) }))
        val list = JSONArray(listOf(repo("Nova-3B", "text-generation", "Nova-3B_int4.litertlm"), repo("medgemma-2", null, "medgemma.litertlm"), repo("Nova-Coder-3B", "text-generation", "a.litertlm"),
            repo("Nova-VL-3B", "image-text-to-text", "Nova-VL-3B_int4.litertlm"), repo("Nova-120B-A12B", "text-generation", "n.litertlm"), repo("Kokoro", "text-to-speech", "k.litertlm"),
            repo("LFM2.5-1.2B-JP-202606", "text-generation", "j.litertlm"), repo("Nova-GPU", "text-generation", "x_gpu.litertlm", "x_Google_Tensor_G6.litertlm"), repo("Nova-3B-Thinking", "text-generation", "t.litertlm")))
        assertEquals(listOf("Nova-3B", "Nova-VL-3B"), HubSheet.chats(list).map { it.getString("id").substringAfter('/') })
        assertEquals("Nova 3B", HubSheet.title("litert-community/Nova-3B-Instruct-2512", "model.litertlm")); assertEquals("Nova 3B Vision", HubSheet.title("a/Nova-3B", "Nova-3B-VL_int8.litertlm"))
        assertEquals(3.0, Detector.billions("Nova-3B"), 0.0); assertEquals(.35, Detector.billions("LFM2.5-350M"), .001); assertEquals(30.0, Detector.billions("Nemotron-30B-A3B"), 0.0); assertEquals(4.0, Detector.billions("Gemma 4 E4B 128k"), 0.0); assertEquals(0.9, Detector.billions("K2-0.9B"), 0.0)
        val base = JSONObject("""{"createdAt":"2026-12-01T00:00:00.000Z","downloads":42,"safetensors":{"total":3000000000},"cardData":{"language":["en","fr"]}}""")
        HubSheet.enrich(community("Nova", 1_000_000_000, 0.0, "2020-01-01", null), base).let { assertEquals(3.0, it.billions, 0.0); assertEquals(true, it.french); assertEquals(42, it.fans) }
        assertEquals(false, HubSheet.enrich(community("Nova", 1, 0.0, "2020-01-01", null), JSONObject("""{"cardData":{"language":"en"}}""")).french)
    }

    @Test fun theExamGradesRealAnswers() = runBlocking {
        val right = listOf("102", "Canberra.", "Chevaux", "Nous finirons", "La bibliothèque ouvre à neuf heures demain.", "14 h 30", "11", "Marteau")
        exam.zip(right).forEach { (q, a) -> assertTrue(q.text, q.right(plain(a))) }
        val wrong = listOf("1020", "Sydney", "Chevals", "Nous finissons", "The library opens", "20 h", "17", "Pomme"); exam.zip(wrong).forEach { (q, a) -> assertFalse(q.text, q.right(plain(a))) }
        assertEquals(1.0, understood("J’achète trois citrons.", "j'achete trois citrons"), .001); assertEquals(2 / 3.0, understood("un deux trois", "un trois"), .001); assertEquals(0.0, understood("un", ""), .001)
        val rate = 24_000; val body = ByteBuffer.allocate(44 + rate * 2).order(ByteOrder.LITTLE_ENDIAN)
        body.put("RIFF".toByteArray()).putInt(0).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(rate * 2)
        repeat(rate) { body.putShort(16_384) }
        samples(body.array()).let { assertEquals(16_000, it.size); assertEquals(.5f, it[8000], .001f) }

        val steps = mutableListOf<String>(); val heard = mutableListOf<Int>()
        val examiner = Examiner(app, app.engine, app.accelerators, { _, sound -> heard += sound.size; Examiner.SENTENCE.replace("citrons", "chatons") }) { FloatArray(16_000 * 8) }
        val chat = MinotModelCatalog.seed.first { it.id == "gemma4-e4b" }
        app.fake.answer = { listOf("Un cercle rouge ", "avec le nombre 47.") }
        examiner.run(chat) { _, step -> steps += step }.let { assertEquals(22.1, it.speed, 0.0); assertEquals(Accelerator.GPU, it.accelerator); assertEquals(8, it.asked); assertEquals(0, it.good); assertEquals(true, it.sees); assertFalse(it.failed) }
        assertTrue(steps.first().startsWith("Vitesse") && steps.last() == "Lecture d’une image")
        val ear = examiner.run(MinotModelCatalog.seed.first { it.id == "whisper-tiny" }) { _, _ -> }
        assertTrue(ear.words in .9..<1.0); assertEquals(2, heard.size)
        app.trials["a"] = ear.copy(sees = null); assertEquals(ear, app.trials["a"]); app.trials.speed("a", 12.0, Accelerator.CPU); assertEquals(12.0, app.trials["a"]!!.speed, 0.0); assertEquals(ear.words, app.trials["a"]!!.words, 0.0)
    }

    @Test fun aBetterModelIsAnnouncedOnce() {
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val advice = top(s25, Need.CHAT).first()
        CatalogWatch.announce(app, advice); assertEquals(1, shown.size())
        app.getSystemService(NotificationManager::class.java).cancelAll(); CatalogWatch.announce(app, advice); assertEquals(0, shown.size())
        // Sans aucun modèle installé, l’accueil suffit.
        assertNull(CatalogWatch.find(app))
        CatalogWatch.plan(app, true); val jobs = app.getSystemService(android.app.job.JobScheduler::class.java); assertEquals(1, jobs.allPendingJobs.size); CatalogWatch.plan(app, false); assertEquals(0, jobs.allPendingJobs.size)
    }
}
