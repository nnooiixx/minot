package fr.minot.app

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import fr.minot.ai.*
import fr.minot.docs.*
import fr.minot.memory.*
import fr.minot.ui.ChatViewModel
import kotlinx.coroutines.launch
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class WindowTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private lateinit var chat: ChatViewModel
    @Before fun setUp() { app.install("gemma4-e2b"); app.modelManager.select(app.modelManager.models.first { it.id == "gemma4-e2b" }); app.settings.update { it.copy(preload = false, actions = false) }; chat = ChatViewModel(app) }
    @After fun tearDown() { app.filesDir.deleteRecursively() }
    private fun until(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 15_000
        while (!condition()) { shadowOf(Looper.getMainLooper()).idle(); if (System.currentTimeMillis() > limit) fail("$what : ${chat.state.value}"); Thread.sleep(5) }
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun say(text: String) { assertTrue(chat.send(text, decided = true)); until(text) { !chat.state.value.busy } }

    @Test fun theWindowFollowsTheModelTheChoiceAndTheMemory() {
        val go = 1_000_000_000L
        assertEquals(16_384, windowFor(DYNAMIC_MOST, 0, 11_500_000_000))
        assertEquals(8192, windowFor(DYNAMIC_MOST, 0, 7_600_000_000))
        assertEquals(4096, windowFor(DYNAMIC_MOST, 0, 4 * go))
        assertEquals(32_000, windowFor(DYNAMIC_MOST, 32_768, 12 * go))
        assertEquals(4096, windowFor(4096, 32_768, 12 * go))
        assertEquals(4096, windowFor(0, 0, 16 * go))
        assertEquals(8192, windowFor(DYNAMIC_MOST, 32_768, 12 * go, cap = 8192))
        for (window in windowChoices.drop(1)) for (fast in listOf(true, false)) roomsFor(window, fast).let {
            assertTrue("$window $it", it.reading / 3 + it.echo / 3 + it.summary / 3 + it.facts / 3 < window * 4 / 5)
        }
    }

    @Test fun aMemoryFailureShrinksTheWindowBeforeDroppingTheGpu() {
        fun crash(window: Int) = app.getSharedPreferences("minot_accelerator", 0).edit().putString("pending", "m:GPU").putInt("pending_window", window).commit()
        crash(16_384)
        AcceleratorStore(app).let { assertEquals(8192, it.cap("m")); assertTrue(it.blocked("m").isEmpty()) }
        crash(4096)
        assertEquals(setOf(Accelerator.GPU), AcceleratorStore(app).blocked("m"))
        val store = AcceleratorStore(app)
        store.uncap(); store.answering("m", 32_768)
        assertFalse(AcceleratorStore(app).recover(starved = false)); assertEquals(0, store.cap("m"))
        store.answering("m", 32_768)
        assertTrue(AcceleratorStore(app).recover(starved = true)); assertEquals(16_384, store.cap("m"))
        assertFalse(store.recover(starved = true))
        store.answering("m", 32_768); store.answering(null)
        assertFalse(store.recover(starved = true))
    }

    @Test fun aFailedFullPrecisionTrialKeepsTheGpu() {
        app.getSharedPreferences("minot_accelerator", 0).edit().putString("pending", "m:GPU").putInt("pending_window", 16_384).putBoolean("pending_full", true).commit()
        val store = AcceleratorStore(app)
        assertEquals(Precision.LOOSE, store.precision("m")); assertEquals(0, store.cap("m")); assertTrue(store.blocked("m").isEmpty())
        assertEquals(true, copied("740318, 295167, 861504.")); assertEquals(true, copied("740 318 / 295 167 / 861 504")); assertEquals(false, copied("740381, 295167, 861504")); assertNull(copied("Voici la réponse :"))
        assertTrue(probePrompt().length / 4 > 2300 && roughTokens(probePrompt()) < SMALL_WINDOW + 400)
        assertTrue(roomsFor(16_384, true, exact = false).reading < 6000)
    }

    @Test fun anOldDetailComesBackWhenItNoLongerFits() {
        app.fake.answer = { listOf("Très bien. " + "Voici une explication assez longue sur ce sujet. ".repeat(40)) }
        say("Le code du portail de Lucie est 4827, garde-le en tête")
        repeat(9) { say("Raconte l’épisode numéro $it de la série") }
        assertFalse(app.fake.requests.last().history.any { "4827" in it.text })
        say("Quel est le code du portail de Lucie ?")
        val asked = app.fake.requests.last()
        assertTrue(asked.prompt.contains("4827") && asked.prompt.endsWith("Quel est le code du portail de Lucie ?"))
        val used = roughTokens(asked.system) + roughTokens(asked.prompt) + asked.history.sumOf { roughTokens(it.text) } + asked.maxOutputTokens
        assertTrue("$used = ${roughTokens(asked.system)} ${roughTokens(asked.prompt)} ${asked.history.size} ${asked.maxOutputTokens}", used <= 4096)
        // Tout tient dans une grande fenêtre : aucun rappel, mais l’historique entier.
        app.fake.window = 16_384
        say("Quel est le code du portail de Lucie, déjà ?")
        assertTrue(app.fake.requests.last().history.any { "4827" in it.text })
    }

    @Test fun anotherDiscussionIsOnlyReadWhenAsked() {
        say("Pour Lisbonne, prévois un budget de 900 euros")
        chat.open(null); say("Quel budget pour Lisbonne ?")
        assertFalse(app.fake.requests.last().prompt.contains("900 euros"))
        chat.open(null); say("Tu te souviens du budget pour Lisbonne ?")
        assertTrue(app.fake.requests.last().prompt.contains("900 euros"))
        assertTrue(chat.state.value.current.messages.first().notice!!.startsWith("Retrouvé dans"))
        chat.open(null, private = true); say("Tu te souviens du budget pour Lisbonne ?")
        assertFalse(app.fake.requests.last().prompt.contains("900 euros"))
    }

    @Test fun questionsAboutThePastAreRecognised() {
        for (yes in listOf("On avait parlé de quoi pour Rome ?", "Tu m’avais conseillé un livre", "Souviens-toi de la recette", "La dernière fois, c’était quoi ?", "Dans une autre discussion j’ai donné mon adresse")) assertTrue(yes, asksPast(yes))
        for (no in listOf("Parle-moi de Rome", "Que dit la loi ?", "Écris une fois la liste", "Conseille-moi un livre")) assertFalse(no, asksPast(no))
    }

    @Test fun aLongDocumentIsReadInParts() {
        val text = (1..400).joinToString("\n") { "Ligne $it : le port de Marseille reçoit le navire numéro $it avec sa cargaison de blé." }
        val uri = android.net.Uri.parse("content://exemple/long.txt")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { text.byteInputStream() }
        chat.attach(uri); until("lecture") { chat.state.value.attached.isNotEmpty() && chat.state.value.reading == 0 }
        say("Résume ce document")
        assertTrue("${app.fake.digests.size}", app.fake.digests.size in 6..12)
        assertTrue(app.fake.digests.first().contains("Ligne 1 :") && app.fake.digests.last().contains("Ligne 400"))
        assertTrue(app.fake.requests.last().prompt.contains("Notes de la partie 1."))
        assertTrue(chat.state.value.current.messages.first().notice!!.contains("lu en entier"))
        val before = app.fake.digests.size
        assertTrue(chat.send("Résume ce document", retry = true)); until("nouvel essai") { !chat.state.value.busy }
        assertEquals(before, app.fake.digests.size)
        assertTrue(wantsAll("Quels sont les points clés ?")); assertFalse(wantsAll("Quel navire porte le numéro 212 ?"))
        assertNull(parts(Pages(listOf("court")), 5000, 12))
    }

    @Test fun theLongEngineReachesABook() {
        assertEquals(131_072, longWindowFor(0, 11_500_000_000)); assertEquals(65_536, longWindowFor(0, 7_600_000_000))
        assertEquals(131_072, longWindowFor(131_072, 7_600_000_000))
        assertTrue(longMegabytes(131_072) in 1200..1400)
        roomsFor(131_072, true).let { assertEquals(60_000, it.reading); assertTrue(it.reading / 3 + it.echo / 3 + it.summary / 3 + it.facts / 3 < 131_072 * 3 / 4) }
        roomsFor(131_072, false).let { assertEquals(24_000, it.reading); assertEquals(150_000, it.whole) }; roomsFor(16_384, false).let { assertEquals(it.reading, it.whole) }
        val long = MinotModelCatalog.seed.filter { it.fileName.endsWith(".gguf") }
        assertEquals(6, long.size); assertEquals(2, long.count { it.role == ModelRole.BOOST }); assertTrue(long.filter { it.role == ModelRole.CONVERSATION }.let { all -> all.size == 2 && all.all { it.vision && MinotModelCatalog.eyesOf(it) in long } } && long.all { it.repoId !in MinotModelCatalog.conversationRepoIds })
    }

    @Test fun theLongEnginePicksARouteThatFits() {
        val e4b = 2846L
        // Galaxy S25 : le GPU démarre avec une petite fenêtre qui grandira, le processeur reste en secours.
        assertEquals(listOf("G16384", "P131072", "P65536", "P32768", "P16384", "P8192"), longRoutes(131_072, 4200, e4b, true, null).map { it.key })
        assertEquals("G16384", longRoutes(131_072, 9000, e4b, true, null).first().key)
        assertEquals("G8192", longRoutes(131_072, 3900, e4b, true, null).first().key); assertEquals("G8192", longRoutes(8192, 9000, e4b, true, null).first().key)
        assertEquals("P131072", longRoutes(131_072, 3700, e4b, true, null).first().key)
        // Agrandir : la plus petite taille suffisante, si la mémoire suit.
        assertEquals(32_768, grownWindow(16_384, 15_000, 18_000, 131_072, 1500)); assertEquals(131_072, grownWindow(16_384, 0, 70_000, 131_072, 3000))
        assertNull(grownWindow(16_384, 15_000, 18_000, 131_072, 700)); assertNull(grownWindow(65_536, 60_000, 70_000, 65_536, 9000))
        assertTrue(longRoutes(131_072, 9000, e4b, true, Accelerator.CPU).none { it.gpu }); assertTrue(longRoutes(131_072, 9000, e4b, false, null).none { it.gpu })
        assertEquals(listOf("P8192"), longRoutes(131_072, 100, e4b, true, null).map { it.key })
    }

    /** Moteur factice qui meurt à la demande, comme le ferait le vrai processus. */
    private class Mortal : fr.minot.llama.LlamaPort {
        val opened = mutableListOf<String>(); var dieAt = mutableListOf<Int>(); var words = "un deux trois quatre cinq".split(' '); var place = 0; var used = 0; var fed = mutableListOf<Int>()
        @Volatile override var alive = false
        /** Ouverture retenue, jusqu’à ce que le moteur soit arrêté. */
        @Volatile var hold: java.util.concurrent.CountDownLatch? = null
        override fun start(gpu: Boolean): String { alive = true; used = 0; fed.clear(); return if (gpu) "Adreno" else "" }
        override fun stop() { alive = false; hold?.let { hold = null; it.countDown() } }
        private fun die(): Nothing { alive = false; throw fr.minot.llama.LongLost("signal 6 libggml-opencl.so") }
        var scouts = mutableListOf<Boolean>()
        override fun open(file: String, scout: String, tokens: Int, gpu: Boolean, repack: Boolean, threads: Int): Long { opened += "$tokens"; scouts += scout.isNotEmpty(); size = 0; hold?.await(); if (dieAt.firstOrNull() == -1) { dieAt.removeAt(0); die() }; if (!alive) throw fr.minot.llama.LongLost(null); return tokens.toLong() }
        var size = 0; val grown = mutableListOf<String>(); var dieGrowing = 0
        override fun resize(handle: Long, file: String, scout: String, tokens: Int, gpu: Boolean, threads: Int) {
            grown += (if (gpu) "G" else if (file.isNotEmpty()) "GP" else "P") + tokens; if (dieGrowing > 0) { dieGrowing--; die() }; size = tokens
        }
        override fun fork(handle: Long, tokens: Int, gpu: Boolean, threads: Int) = handle
        override fun close(handle: Long) {}
        override fun used(handle: Long) = used
        override fun size(handle: Long) = if (size > 0) size else handle.toInt()
        override fun tokens(handle: Long, text: ByteArray, special: Boolean) = IntArray(String(text).split(' ').size) { String(text).hashCode() }
        override fun read(handle: Long, tokens: IntArray, from: Int): Int { used += tokens.size - from; return tokens.size - from }
        override fun image(handle: Long, eyes: String, image: ByteArray, threads: Int) = 258
        override fun next(handle: Long, greedy: Boolean): ByteArray? { if (dieAt.firstOrNull() == place) { dieAt.removeAt(0); die() }; return words.getOrNull(place++)?.let { "$it ".toByteArray() } }
        override fun tune(handle: Long, threads: Int, guessing: Boolean) {}
        override fun luck(handle: Long) = longArrayOf(0, 0, 0)
        override fun mark(handle: Long) = 1
        override fun forget(handle: Long, mark: Int) {}
        override fun back(handle: Long, mark: Int, position: Int) = true
        override fun clear(handle: Long) { used = 0 }
    }
    @Test fun aCrashOfTheLongEngineNeverReachesTheUser() = kotlinx.coroutines.runBlocking {
        val model = MinotModelCatalog.seed.first { it.id == "gemma4-e2b-128k" }.copy(sizeBytes = 4, sha256 = "9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a")
        app.modelManager.file(model).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3, 4)) }
        shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 11_500_000_000; availMem = 4_500_000_000 })
        val port = Mortal(); val store = AcceleratorStore(app)
        val engine = LlamaEngine(app, app.modelManager, store, app.care, { 65_536 }, port)
        val request = ChatRequest(1, 2, "sys", emptyList(), "Compte")
        // Une mort à l’ouverture, puis une en pleine réponse : le texte reste entier, sans doublon.
        port.dieAt = mutableListOf(-1, 3)
        val text = StringBuilder(); engine.reply(model, request).collect { text.append(it) }
        assertEquals("un deux trois quatre cinq ", text.toString())
        assertEquals(listOf("65536", "65536", "32768"), port.opened)
        assertEquals(2, store.incidents().size); assertTrue(store.incidents().first().contains("opencl"))
        // Mort au repos : la question suivante rouvre le moteur.
        port.alive = false; port.place = 0; text.clear()
        engine.reply(model, request.copy(tail = 2, reply = 4)).collect { text.append(it) }
        assertEquals("un deux trois quatre cinq ", text.toString()); assertFalse(engine.status.value.reused)
        // Un choix explicite de taille efface les échecs.
        store.uncap(); assertFalse(store.avoided(model.id, "P65536")); engine.release()
    }

    @Test fun theInstructionsAreReadBeforeTheFirstMessage() = kotlinx.coroutines.runBlocking {
        val sum = "9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a"
        val model = MinotModelCatalog.seed.first { it.id == "gemma4-e2b-128k" }.copy(sizeBytes = 4, sha256 = sum)
        app.modelManager.file(model).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3, 4)) }
        shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 11_500_000_000; availMem = 4_500_000_000 })
        val port = Mortal(); val engine = LlamaEngine(app, app.modelManager, AcceleratorStore(app), app.care, { 65_536 }, port)
        val request = ChatRequest(7, 8, "sys", emptyList(), "Compte")
        engine.warm(model, "sys", false, 7); val read = port.used; assertTrue(read > 0)
        engine.reply(model, request).collect {}; assertTrue(engine.status.value.reused)
        // D’autres consignes : tout est relu, rien ne se mélange.
        port.place = 0; engine.warm(model, "autre", false, 9); port.place = 0; engine.reply(model, request.copy(tail = 9, reply = 10)).collect {}; assertFalse(engine.status.value.reused)
        engine.release()
    }

    private fun longModel(id: String) = MinotModelCatalog.seed.first { it.id == id }.copy(sizeBytes = 4, sha256 = "9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a")
        .also { app.modelManager.file(it).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3, 4)) } }
    private fun free(megabytes: Long) = shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 11_500_000_000; availMem = megabytes shl 20 })

    @Test fun theGpuWindowGrowsWithTheConversation() = kotlinx.coroutines.runBlocking {
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "SOC_MODEL", "SM8750")
        val model = longModel("gemma4-e4b-128k"); free(6000)
        val port = Mortal(); val store = AcceleratorStore(app); val engine = LlamaEngine(app, app.modelManager, store, app.care, { 0 }, port)
        fun words(n: Int) = List(n) { "mot" }.joinToString(" ")
        suspend fun ask(tail: Long, n: Int) { port.place = 0; engine.reply(model, ChatRequest(tail, tail + 1, "sys", emptyList(), words(n))).collect {} }
        ask(1, 100)
        assertEquals(listOf("16384"), port.opened); assertEquals(Accelerator.GPU, engine.status.value.accelerator); assertEquals(131_072, engine.contextTokens(model)); assertTrue(port.grown.isEmpty())
        // La discussion déborde : la fenêtre grandit sur place, rien n’est relu.
        ask(2, 20_000); assertEquals(listOf("G32768"), port.grown); assertTrue(engine.status.value.reused); assertEquals(1, port.opened.size)
        free(1500); ask(3, 20_000); assertEquals(listOf("G32768", "G65536"), port.grown); assertEquals(1, port.opened.size)
        engine.release()
    }

    @Test fun aConversationLeavesTheGpuWithoutBeingRead() = kotlinx.coroutines.runBlocking {
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "SOC_MODEL", "SM8750")
        val model = longModel("gemma4-e4b-128k"); free(3000)
        val port = Mortal(); val store = AcceleratorStore(app); val engine = LlamaEngine(app, app.modelManager, store, app.care, { 0 }, port)
        fun words(n: Int) = List(n) { "mot" }.joinToString(" ")
        suspend fun ask(tail: Long, n: Int) { port.place = 0; engine.reply(model, ChatRequest(tail, tail + 1, "sys", emptyList(), words(n))).collect {} }
        ask(1, 100); store.avoid(model.id, "G32768", "", "", true)
        ask(2, 20_000); assertEquals(listOf("GP32768"), port.grown); assertEquals(Accelerator.CPU, engine.status.value.accelerator); assertTrue(engine.status.value.reused)
        ask(3, 100); assertEquals(1, port.opened.size)
        // Nouvelle discussion : retour sur GPU.
        ask(50, 100); assertEquals(listOf("16384", "16384"), port.opened); assertEquals(Accelerator.GPU, engine.status.value.accelerator)
        // Le passage échoue : la réponse arrive quand même, directement sur processeur.
        port.dieGrowing = 1; ask(51, 20_000); assertEquals("131072", port.opened.last()); assertEquals(Accelerator.CPU, engine.status.value.accelerator)
        engine.release()
    }

    @Test fun aLongTextStillFitsWhenTheGpuCannotGrow() = kotlinx.coroutines.runBlocking {
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "SOC_MODEL", "SM8750")
        val model = longModel("gemma4-e4b-128k"); free(3000)
        val port = Mortal(); val store = AcceleratorStore(app); val engine = LlamaEngine(app, app.modelManager, store, app.care, { 0 }, port)
        engine.load(model); assertEquals(Accelerator.GPU, engine.status.value.accelerator)
        // La mémoire a fondu depuis l’ouverture : ni le GPU ni le passage en route ne tiennent, le 128k économe si.
        free(2000); port.place = 0; val text = StringBuilder()
        engine.reply(model, ChatRequest(1, 2, "sys", emptyList(), List(70_000) { "mot" }.joinToString(" "))).collect { text.append(it) }
        assertEquals("un deux trois quatre cinq ", text.toString()); assertEquals("131072", port.opened.last()); assertEquals(Accelerator.CPU, engine.status.value.accelerator)
        engine.release()
    }

    @Test fun anotherModelDoesNotWaitForTheFirst() = kotlinx.coroutines.runBlocking {
        val first = longModel("gemma4-e4b-128k"); val second = longModel("gemma4-e2b-128k"); free(4500)
        val port = Mortal(); val store = AcceleratorStore(app); val engine = LlamaEngine(app, app.modelManager, store, app.care, { 0 }, port)
        port.hold = java.util.concurrent.CountDownLatch(1)
        val slow = launch(kotlinx.coroutines.Dispatchers.Default) { runCatching { engine.load(first) } }
        while (port.opened.isEmpty()) kotlinx.coroutines.delay(5)
        kotlinx.coroutines.withTimeout(5000) { engine.load(second) }; slow.join()
        assertEquals(second.id, engine.status.value.modelId)
        // Ce n’est pas une panne : rien n’est noté ni écarté.
        assertTrue(store.incidents().isEmpty()); assertEquals(2, port.opened.size)
        engine.release()
    }

    @Test fun aCrashDropsTheAcceleratorBeforeTheWindow() {
        val store = AcceleratorStore(app); assertFalse(store.scoutless("m")); store.dropScout("m"); assertTrue(store.scoutless("m"))
        assertNull(store.drafts("m", Accelerator.CPU)); store.drafts("m", Accelerator.CPU, false); assertEquals(false, store.drafts("m", Accelerator.CPU)); assertNull(store.drafts("m", Accelerator.GPU))
        assertEquals(0, store.threads("lite")); store.threads("lite", 4); assertEquals(4, store.threads("lite"))
        // Le réglage mesuré vaut sur un téléphone frais ; chaud, le nombre de cœurs baisse toujours.
        assertTrue(app.care.threads(2) == 2); assertTrue(app.care.threads(0) == app.care.pace.threads)
    }

    @Test fun charactersSplitBetweenTokensAreJoined() {
        val text = "Été 😀 œuf €"
        for (size in 1..5) { val pieces = Utf8Pieces(); assertEquals(text, text.toByteArray().toList().chunked(size).joinToString("") { pieces.add(it.toByteArray()) }) }
        assertEquals("<|turn>system\n<|think|>", GemmaTurns.opening("x", true).second.first())
    }

    @Test fun onlyOneEngineIsLoaded() {
        val lite = FakeEngine(); val long = FakeEngine()
        val engines = Engines(lite, long, app.scope)
        val small = MinotModelCatalog.seed.first { it.id == "gemma4-e4b" }; val big = MinotModelCatalog.seed.first { it.id == "gemma4-e4b-128k" }
        kotlinx.coroutines.runBlocking {
            engines.load(small); assertEquals("gemma4-e4b", engines.status.value.modelId)
            engines.load(big); assertEquals("gemma4-e4b-128k", engines.status.value.modelId)
            assertNull(lite.status.value.modelId)
            engines.load(small); assertNull(long.status.value.modelId)
            engines.release(); assertNull(engines.status.value.modelId)
        }
        val seen = mutableListOf<String?>()
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { engines.status.collect { synchronized(seen) { seen += it.modelId } } }
        kotlinx.coroutines.runBlocking { engines.load(big) }
        until("état") { synchronized(seen) { "gemma4-e4b-128k" in seen } }; job.cancel()
    }

    @Test fun aDocumentStillInMemoryIsNotReadTwice() {
        app.fake.window = 131_072
        val uri = android.net.Uri.parse("content://exemple/livre.txt")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { (1..1500).joinToString("\n") { "Ligne $it : le navire numéro $it décharge du blé sur le quai." }.byteInputStream() }
        chat.attach(uri); until("lecture") { chat.state.value.attached.isNotEmpty() && chat.state.value.reading == 0 }
        say("Que fait le navire numéro 1207 ?")
        assertTrue(app.fake.requests.last().prompt.contains("numéro 1207 décharge") && app.fake.requests.last().prompt.contains("numéro 3 décharge"))
        assertEquals(1, app.fake.documents.size)
        app.fake.remembers = true
        say("Et le navire numéro 12 ?")
        assertFalse(app.fake.requests.last().prompt.contains("Document «"))
        app.fake.remembers = false
        say("Et le navire numéro 45 ?")
        assertTrue(app.fake.requests.last().prompt.contains("Document «"))
        assertNull(chat.state.value.webStatus)
    }

    @Test fun aHugeMessageStillFits() {
        say("Corrige ce texte. " + "Le mistral souffle sur la ville. ".repeat(1200) + "Fin du texte.")
        val asked = app.fake.requests.last()
        assertTrue(Regex("^\\[Contexte : [^\\n]+]\\nCorrige ce texte\\.").containsMatchIn(asked.prompt) && asked.prompt.endsWith("Fin du texte."))
        assertTrue(roughTokens(asked.system) + roughTokens(asked.prompt) + asked.maxOutputTokens <= 4096)
        assertTrue(chat.state.value.current.messages.first().notice!!.contains("très long"))
    }

    @Test fun thoughtsAreKeptApart() {
        app.fake.thinks = true
        say("Bonjour"); assertEquals(0, app.fake.requests.last().thinking)
        app.settings.update { it.copy(think = true) }
        say("Combien de lapins ?")
        val answer = chat.state.value.current.messages.last()
        assertEquals("Je compte les pattes puis les têtes.", answer.thought)
        assertFalse(answer.text.contains("pattes"))
        assertEquals(answer.thought, threadFromJson(chat.state.value.current.toJson()).messages.last().thought)
        say("Et de poules ?")
        assertFalse(app.fake.requests.last().history.any { "pattes" in it.text })
    }
}
