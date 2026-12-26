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
    override fun contextTokens(model: AiModel) = 4096
    override fun seesImages(model: AiModel) = vision
    override fun candidates(model: AiModel) = listOf(Accelerator.GPU, Accelerator.CPU)
    override suspend fun load(model: AiModel, vision: Boolean) { status.value = EngineStatus(model.id, Accelerator.GPU) }
    override fun reply(model: AiModel, request: ChatRequest) = flow {
        load(model)
        requests += request
        failure?.let { throw it }
        answer(request).forEachIndexed { index, text -> emit(text); if (index == 0) gate?.await() }
    }
    override suspend fun once(system: String, prompt: String, maxOutputTokens: Int): String { summaries += prompt; return "Résumé : la discussion portait sur Marseille." }
    override fun cancel() {}
    override suspend fun release() { status.value = EngineStatus() }
    override suspend fun bench(model: AiModel, accelerator: Accelerator) = if (accelerator == Accelerator.GPU) BenchResult(accelerator, 1293.0, 22.1, .8, 1.2) else BenchResult(accelerator, 195.0, 17.7, 5.3, 2.0)
}

class TestApp : MinotApplication() {
    val fake = FakeEngine()
    override val engine: ChatEngine get() = fake
    override val keys: KeyWrapper get() = object : KeyWrapper {
        override fun wrap(key: ByteArray) = key.reversedArray()
        override fun unwrap(wrapped: ByteArray) = wrapped.reversedArray()
    }
    override val files by lazy { fr.minot.docs.FileReader(this) { "Texte de l’image" } }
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
