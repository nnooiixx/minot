package fr.minot.search

import android.content.Context
import com.google.ai.edge.litertlm.*
import fr.minot.ai.*
import fr.minot.memory.Vault
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Transforme un texte en 256 nombres : deux textes proches par le sens ont des nombres proches. */
interface Embedder {
    val ready: Boolean
    suspend fun embed(text: String, question: Boolean): FloatArray
    fun release()
}

@OptIn(ExperimentalApi::class)
class LiteRtEmbedder(private val context: Context, private val manager: ModelManager) : Embedder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Mutex()
    private var engine: EmbeddingEngine? = null
    private var idle: Job? = null
    private val model get() = MinotModelCatalog.meaning
    override val ready get() = manager.isDownloaded(model)

    override suspend fun embed(text: String, question: Boolean): FloatArray = withContext(scope.coroutineContext.minusKey(Job)) {
        lock.withLock {
            idle?.cancel()
            try {
                val live = engine ?: run {
                    check(manager.hasValidChecksum(model)) { "Le modèle de recherche est incomplet." }
                    EmbeddingEngine(EmbeddingEngineConfig(manager.file(model).absolutePath, Backend.CPU(2), cacheDir = context.cacheDir.absolutePath, maxInputLength = 512))
                        .also { it.initialize(); engine = it }
                }
                // Préfixes attendus par EmbeddingGemma. Au-delà de 512 jetons, le moteur refuse le texte.
                fun run(size: Int) = live.computeEmbedding(listOf(InputData.Text((if (question) "task: search result | query: " else "title: none | text: ") + text.take(size))),
                    EmbeddingOptions(normalize = true, outputSize = SIZE)).embedding
                try { run(700) } catch (_: LiteRtLmJniException) { run(200) }
            } finally { idle = scope.launch { delay(60_000); lock.withLock { close() } } }
        }
    }
    override fun release() { scope.launch { lock.withLock { close() } } }
    private fun close() { engine?.close(); engine = null }
}

internal const val SIZE = 256
/** Seuils mesurés sur des textes français : un sujet étranger reste sous 0,68 pour un paragraphe et 0,79 pour une phrase. */
internal const val NEAR_PASSAGE = .70f
internal const val NEAR_MESSAGE = .80f

internal fun pack(vector: FloatArray) = ByteArray(vector.size) { Math.round(vector[it] * 127f).coerceIn(-127, 127).toByte() }
internal fun closeness(question: FloatArray, packed: ByteArray): Float { var sum = 0f; for (i in packed.indices) sum += question[i] * packed[i]; return sum / 127f }

/** Garde les vecteurs chiffrés, un fichier par discussion (`e-t-…`) ou par document (`e-d-…`). Seuls les textes nouveaux sont calculés. */
class Meaning(private val vault: Vault, val embedder: Embedder) {
    private val open = ConcurrentHashMap<String, Map<Long, ByteArray>>()
    val ready get() = embedder.ready

    private fun mark(text: String) = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(text.toByteArray())).long
    private fun load(key: String): Map<Long, ByteArray> = open.getOrPut(key) {
        val raw = runCatching { vault.read("e-$key") }.getOrNull() ?: return@getOrPut emptyMap()
        val buffer = ByteBuffer.wrap(raw)
        buildMap { while (buffer.remaining() >= 8 + SIZE) put(buffer.long, ByteArray(SIZE).also(buffer::get)) }
    }
    /** Vecteurs déjà calculés, dans l’ordre des textes. */
    fun known(key: String, texts: List<String>): List<ByteArray?> { val all = load(key); return if (all.isEmpty()) texts.map { null } else texts.map { all[mark(it)] } }

    /** Calcule ce qui manque. [allowed] est relu entre deux lots, et le travail reprend plus tard là où il s’est arrêté. */
    suspend fun index(key: String, texts: List<String>, allowed: () -> Boolean = { true }): Boolean {
        val all = load(key).toMutableMap()
        val wanted = texts.associateBy(::mark)
        val missing = wanted.filterKeys { it !in all }
        if (missing.isEmpty() && all.size == wanted.size) return true
        all.keys.retainAll(wanted.keys)
        missing.entries.chunked(64).forEach { batch ->
            // Enregistré même en cas d’arrêt : le travail déjà fait n’est pas perdu.
            try {
                for ((mark, text) in batch) {
                    currentCoroutineContext().ensureActive()
                    if (!allowed()) return false
                    all[mark] = pack(embedder.embed(text, false))
                }
            } finally { save(key, all) }
        }
        if (missing.isEmpty()) save(key, all)
        return true
    }
    private fun save(key: String, all: Map<Long, ByteArray>) {
        val buffer = ByteBuffer.allocate(all.size * (8 + SIZE))
        all.forEach { (mark, vector) -> buffer.putLong(mark).put(vector) }
        vault.write("e-$key", buffer.array())
        open[key] = all.toMap()
    }
    suspend fun question(text: String): FloatArray? = if (!ready) null else try { embedder.embed(text, true) } catch (stop: CancellationException) { throw stop } catch (_: Exception) { null } catch (_: LinkageError) { null }
    fun forget(key: String) { open.remove(key); vault.delete("e-$key") }
    fun keys() = vault.names("e-").map { it.removePrefix("e-") }
}
