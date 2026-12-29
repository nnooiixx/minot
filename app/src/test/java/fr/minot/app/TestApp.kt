package fr.minot.app

import fr.minot.MinotApplication
import fr.minot.ai.*
import fr.minot.memory.KeyWrapper
import fr.minot.web.WebReader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.*
import org.jsoup.Jsoup
import java.io.File
import java.io.RandomAccessFile

/** Remplace le modèle de langage : réponses connues, demandes enregistrées. */
class FakeEngine : ChatEngine {
    override val status = MutableStateFlow(EngineStatus())
    val requests = mutableListOf<ChatRequest>()
    val summaries = mutableListOf<String>()
    var vision = true
    var answer: (ChatRequest) -> List<String> = { listOf("Réponse ", "numéro ${requests.size}.") }
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    var window = 4096
    var thinks = false
    var remembers = false
    override fun remembers(tail: Long, system: String, thinking: Boolean, document: String) =
        remembers && requests.lastOrNull()?.let { it.reply == tail && it.system == system && document in documents } == true
    val documents = mutableSetOf<String>()
    val digests = mutableListOf<String>()
    override fun contextTokens(model: AiModel) = window
    override fun maxTokens(model: AiModel) = 32_000
    override fun thinks(model: AiModel) = thinks
    override fun seesImages(model: AiModel) = vision
    override fun candidates(model: AiModel) = listOf(Accelerator.GPU, Accelerator.CPU)
    override suspend fun load(model: AiModel, vision: Boolean) { status.value = EngineStatus(model.id, Accelerator.GPU) }
    val warmed = mutableListOf<Pair<Long, String>>()
    override suspend fun warm(model: AiModel, system: String, thinking: Boolean, tail: Long) { load(model); warmed += tail to system }
    override fun reply(model: AiModel, request: ChatRequest) = flow {
        load(model)
        requests += request
        failure?.let { throw it }
        request.onRead(0, 40_000)
        documents += request.documents
        if (request.thinking > 0) request.onThought("Je compte les pattes puis les têtes.")
        answer(request).forEachIndexed { index, text -> emit(text); if (index == 0) gate?.await() }
    }
    /** Réponse aux travaux de fond, ou null pour les réponses habituelles. */
    var once: (String, String) -> String? = { _, _ -> null }
    val asked = mutableListOf<Pair<String, String>>()
    override suspend fun once(system: String, prompt: String, maxOutputTokens: Int): String {
        asked += system to prompt; once(system, prompt)?.let { return it }
        if ("enquête" in system) return "1. Météo Marseille hiver\n- \"Mistral Marseille\"\nPort de Marseille soleil\nMarseille température"
        if (system == fr.minot.docs.PART_SYSTEM) { digests += prompt; return "Notes de la partie ${digests.size}." }
        summaries += prompt; return "Résumé : la discussion portait sur Marseille." }
    override fun cancel() {}
    override suspend fun release() { status.value = EngineStatus() }
    override suspend fun bench(model: AiModel, accelerator: Accelerator) = if (accelerator == Accelerator.GPU) BenchResult(accelerator, 1293.0, 22.1, .8, 1.2) else BenchResult(accelerator, 195.0, 17.7, 5.3, 2.0)
}

/** Deux textes sont proches s’ils parlent du même thème. */
class FakeEmbedder : fr.minot.search.Embedder {
    override var ready = false
    var calls = 0
    private val themes = listOf(listOf("vegetarien", "viande", "legumes"), listOf("velo", "bicyclette", "guidon"), listOf("resilier", "contrat", "mettre fin"))
    override suspend fun embed(text: String, question: Boolean): FloatArray {
        calls++
        val plain = text.lowercase().replace('é', 'e').replace('è', 'e')
        val theme = themes.indexOfFirst { words -> words.any { it in plain } }
        return FloatArray(256).also { it[if (theme >= 0) theme else 10 + Math.floorMod(plain.hashCode(), 200)] = 1f }
    }
    override fun release() {}
}

class TestApp : MinotApplication() {
    override val embedder = FakeEmbedder()
    val fake = FakeEngine()
    override val engine: ChatEngine get() = fake
    override val keys: KeyWrapper get() = object : KeyWrapper {
        override fun wrap(key: ByteArray) = key.reversedArray()
        override fun unwrap(wrapped: ByteArray) = wrapped.reversedArray()
    }
    override val files by lazy { fr.minot.docs.FileReader(this) { "Texte de l’image" } }
    /** Vrai : la météo répond avec un relevé réel de MET Norway, enregistré le 27 décembre 2026. */
    var sky = false
    override val weather by lazy { fr.minot.web.Weather { url ->
        visited += url.toString()
        when {
            !sky -> throw java.io.IOException("hors ligne")
            url.host.startsWith("geocoding") -> """{"results":[{"name":"Marseille","latitude":43.29,"longitude":5.38,"timezone":"Europe/Paris","population":870731}]}"""
            url.host == "api.met.no" -> TestApp::class.java.getResource("/met.json")!!.readText()
            else -> throw java.io.IOException("quota")
        }
    } }
    /** Arguments reçus par le faux serveur MCP, qui répond avec de vrais vols. */
    val sent = mutableListOf<String>()
    private val recorded by lazy { org.json.JSONObject(TestApp::class.java.getResource("/mcp.json")!!.readText()) }
    override val connectors by lazy { fr.minot.tools.Connectors(vault, scope, fr.minot.tools.Mcp { url, _, body ->
        if ("panne" in url) throw fr.minot.tools.McpFailure("Serveur injoignable : pas de réponse à temps.")
        val result = when (body.getString("method")) {
            "initialize" -> org.json.JSONObject("""{"protocolVersion":"2025-06-18","serverInfo":{"name":"Maison"}}""")
            "tools/list" -> org.json.JSONObject().put("tools", recorded.getJSONArray("flightTool"))
            "tools/call" -> { sent += body.getJSONObject("params").toString(); recorded.getJSONObject("flights") }
            else -> null
        }
        fr.minot.tools.McpReply(if (result == null) 202 else 200, null, result?.let { org.json.JSONObject().put("result", it) })
    }) }
    val visited = mutableListOf<String>()
    override val web by lazy {
        WebReader { url ->
            visited += url.toString()
            if (url.host == "html.duckduckgo.com") Jsoup.parse("<a class=result__a href=https://www.meteo-exemple.fr/marseille>x</a><a class=result__a href=https://port-exemple.fr/a>y</a>", url.toString())
            else Jsoup.parse("""<title>Météo de Marseille : soleil et mistral</title><meta property="article:published_time" content="2026-12-26T08:00:00Z">
                <article><p>À Marseille, la météo annonce du soleil avec un mistral modéré et quatorze degrés cet après-midi sur le port.</p></article>""", url.toString())
        }
    }
    /** Fichier creux de la bonne taille : le modèle paraît installé sans occuper le disque. */
    fun install(id: String) {
        val model = MinotModelCatalog.seed.first { it.id == id }
        val file: File = modelManager.file(model)
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { it.setLength(model.sizeBytes) }
        modelManager.select(model)
    }
}
