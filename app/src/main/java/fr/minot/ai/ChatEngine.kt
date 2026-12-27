package fr.minot.ai

import android.content.Context
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.Executors

data class Turn(val fromUser: Boolean, val text: String)

data class ChatRequest(
    /** Dernier message déjà connu du modèle. Permet de poursuivre la conversation sans la relire. */
    val tail: Long,
    val reply: Long,
    val system: String,
    val history: List<Turn>,
    val prompt: String,
    val images: List<ByteArray> = emptyList(),
    val maxOutputTokens: Int = 1024,
)

data class EngineStatus(
    val modelId: String? = null,
    val accelerator: Accelerator? = null,
    val loading: Boolean = false,
    /** Le modèle a été relu depuis le début ou poursuivi à chaud. */
    val reused: Boolean = false,
)

data class BenchResult(
    val accelerator: Accelerator,
    val prefill: Double = 0.0,
    val decode: Double = 0.0,
    val firstToken: Double = 0.0,
    val load: Double = 0.0,
    val error: String? = null,
)

interface ChatEngine {
    val status: StateFlow<EngineStatus>
    fun contextTokens(model: AiModel): Int
    /** Maximum annoncé par le fichier du modèle, ou 0 s’il est inconnu. Minot en utilise moins pour ménager la mémoire. */
    fun maxTokens(model: AiModel): Int = 0
    fun seesImages(model: AiModel): Boolean
    suspend fun load(model: AiModel, vision: Boolean = false)
    fun reply(model: AiModel, request: ChatRequest): Flow<String>
    /** Conversation courte et isolée, par exemple pour résumer. Ne perturbe pas la discussion en cours. */
    suspend fun once(system: String, prompt: String, maxOutputTokens: Int): String
    fun cancel()
    suspend fun release()
    suspend fun bench(model: AiModel, accelerator: Accelerator): BenchResult
    fun candidates(model: AiModel): List<Accelerator>
}

/** Estimation prudente pour du français. Le moteur donne le compte exact une fois la conversation ouverte. */
internal fun roughTokens(text: String): Int = text.length / 3 + 4

@OptIn(ExperimentalApi::class)
class LiteRtEngine(
    private val context: Context,
    private val manager: ModelManager,
    private val store: AcceleratorStore,
    private val care: DeviceCare,
) : ChatEngine {
    private data class Facts(val vision: Boolean, val gpu: Boolean, val visionGpu: Boolean, val tokens: Int, val drafts: Boolean)
    private class Live(val conversation: Conversation, val system: String, var tail: Long)

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Minot-LLM") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(EngineStatus())
    override val status = mutable.asStateFlow()
    private val facts = java.util.concurrent.ConcurrentHashMap<String, Facts>()
    private var engine: Engine? = null
    private var vision = false
    private var live: Live? = null
    @Volatile private var active: Conversation? = null
    private var idle: Job? = null

    private fun facts(model: AiModel): Facts = facts.getOrPut(model.id) {
        try {
            ModelInfo.from(manager.file(model).absolutePath).use { info ->
                val sees = info.inputModalities().vision
                Facts(
                    vision = sees,
                    gpu = BackendType.GPU in info.supportedBackends(Modality.TEXT),
                    visionGpu = sees && BackendType.GPU in info.supportedBackends(Modality.VISION),
                    tokens = info.maxContextTokens(),
                    drafts = (info as? LlmCapability)?.hasSpeculativeDecodingSupport() == true,
                )
            }
        } catch (_: Exception) {
            return Facts(vision = false, gpu = true, visionGpu = false, tokens = 0, drafts = false)
        } catch (_: LinkageError) {
            return Facts(vision = false, gpu = false, visionGpu = false, tokens = 0, drafts = false)
        }
    }

    override fun contextTokens(model: AiModel): Int {
        val known = if (manager.isDownloaded(model)) facts(model).tokens else 0
        return if (model.soc != null) known.takeIf { it > 0 } ?: 1280 else known.coerceIn(CONTEXT, 8192)
    }
    override fun maxTokens(model: AiModel) = if (manager.isDownloaded(model)) facts(model).tokens else 0
    override fun seesImages(model: AiModel) = manager.isDownloaded(model) && facts(model).vision
    override fun candidates(model: AiModel): List<Accelerator> =
        acceleratorPlan(model.soc != null, facts(model).gpu, null, emptySet())

    private fun backend(accelerator: Accelerator): Backend = when (accelerator) {
        Accelerator.NPU -> Backend.NPU(context.applicationInfo.nativeLibraryDir)
        Accelerator.GPU -> Backend.GPU()
        Accelerator.CPU -> Backend.CPU(care.pace.threads)
    }

    private fun prepare(model: AiModel, wantVision: Boolean): Engine {
        engine?.let { if (mutable.value.modelId == model.id && (vision || !wantVision)) return it }
        close()
        mutable.value = EngineStatus(loading = true)
        try {
            check(manager.hasValidChecksum(model)) { "Fichier incomplet. Supprime ce modèle et télécharge-le à nouveau." }
            val known = facts(model)
            val preferred = store.preferred ?: store.fastest(model.id)
            val plan = acceleratorPlan(model.soc != null, known.gpu, preferred, store.blocked(model.id))
            var failure: Exception? = null
            for (accelerator in plan) {
                val candidate = Engine(EngineConfig(
                    modelPath = manager.file(model).absolutePath,
                    backend = backend(accelerator),
                    visionBackend = if (!wantVision || !known.vision) null
                        else backend(if (accelerator == Accelerator.GPU && !known.visionGpu) Accelerator.CPU else accelerator),
                    maxNumTokens = if (model.soc != null) null else contextTokens(model),
                    cacheDir = context.cacheDir.absolutePath,
                    speculativeDecodingConfig = if (known.drafts && accelerator == Accelerator.GPU)
                        SpeculativeDecodingConfig(SpeculativeDecodingMode.ADAPTIVE) else null,
                ))
                try {
                    store.guarded(model.id, accelerator) {
                        candidate.initialize()
                        // Un premier jeton vérifie que le graphe s’exécute vraiment, pas seulement qu’il se charge.
                        if (accelerator != Accelerator.CPU) candidate.createConversation(quietConfig("")).use {
                            it.sendMessage("Bonjour", maxOutputToken = 1)
                        }
                    }
                    engine = candidate
                    vision = wantVision && known.vision
                    mutable.value = EngineStatus(model.id, accelerator)
                    return candidate
                } catch (error: Exception) {
                    if (candidate.isInitialized()) runCatching { candidate.close() }
                    failure = error
                    if (accelerator == Accelerator.GPU) store.block(model.id, accelerator)
                }
            }
            throw IllegalStateException(
                if (model.soc != null) "Le NPU refuse ce modèle. Choisis une version GPU / CPU du catalogue."
                else "Ce modèle ne démarre pas sur ce téléphone. Essaie un modèle plus léger.", failure)
        } finally {
            if (engine == null) mutable.value = EngineStatus()
        }
    }

    private fun quietConfig(system: String, history: List<Turn> = emptyList()) = ConversationConfig(
        systemInstruction = system.takeIf { it.isNotBlank() }?.let { Contents.of(it) },
        initialMessages = history.map { if (it.fromUser) Message.user(it.text) else Message.model(it.text) },
        // Sans ce réglage, certains modèles consomment des centaines de jetons invisibles avant de répondre.
        thinkingConfig = ThinkingConfig(false, 0),
    )

    override suspend fun load(model: AiModel, vision: Boolean) = withContext(worker) {
        lock.withLock { prepare(model, vision); rest() }
    }

    override fun reply(model: AiModel, request: ChatRequest): Flow<String> = channelFlow {
        lock.withLock {
            idle?.cancel()
            val ready = prepare(model, request.images.isNotEmpty())
            val limit = contextTokens(model)
            val needed = roughTokens(request.prompt) + request.images.size * IMAGE_TOKENS + minOf(request.maxOutputTokens, limit / 4)
            val kept = live?.takeIf {
                it.tail == request.tail && it.system == request.system && it.conversation.isAlive &&
                    it.conversation.getTokenCount() + needed < limit
            }
            if (kept == null) closeLive()
            val current = kept ?: Live(ready.createConversation(quietConfig(request.system, request.history)), request.system, request.tail).also { live = it }
            mutable.update { it.copy(reused = kept != null) }
            var complete = false
            active = current.conversation
            try {
                val content = Contents.of(request.images.map { Content.ImageBytes(it) } + Content.Text(request.prompt))
                current.conversation.sendMessageStream(content, maxOutputToken = request.maxOutputTokens).collect { chunk ->
                    val text = chunk.toString()
                    if (text.isNotEmpty()) send(text)
                }
                current.tail = request.reply
                complete = true
            } finally {
                active = null
                // Après une interruption, LiteRT-LM refuse tout nouveau message dans la même conversation.
                if (!complete) withContext(NonCancellable) { runCatching { current.conversation.cancelProcess() }; closeLive() }
                rest()
            }
        }
    }.buffer(kotlinx.coroutines.channels.Channel.UNLIMITED).flowOn(worker)

    override suspend fun once(system: String, prompt: String, maxOutputTokens: Int): String = withContext(worker) {
        lock.withLock {
            val ready = checkNotNull(engine) { "Aucun modèle chargé" }
            idle?.cancel()
            try {
                ready.createConversation(quietConfig(system)).use { conversation ->
                    active = conversation
                    val text = StringBuilder()
                    conversation.sendMessageStream(prompt, maxOutputToken = maxOutputTokens).collect { text.append(it.toString()) }
                    text.toString().trim()
                }
            } finally {
                active = null
                rest()
            }
        }
    }

    override fun cancel() {
        scope.launch { runCatching { active?.cancelProcess() } }
    }

    override suspend fun release() = withContext(worker + NonCancellable) { lock.withLock { idle?.cancel(); close() } }

    override suspend fun bench(model: AiModel, accelerator: Accelerator): BenchResult = withContext(worker) {
        lock.withLock {
            close()
            try {
                check(manager.hasValidChecksum(model)) { "Fichier incomplet." }
                val small = model.soc != null
                val info = store.guarded(model.id, accelerator) {
                    benchmark(
                        modelPath = manager.file(model).absolutePath, backend = backend(accelerator),
                        prefillTokens = if (small) 128 else 256, decodeTokens = 64,
                        cacheDir = context.cacheDir.absolutePath,
                        maxNumTokens = if (small) null else 1024,
                    )
                }
                BenchResult(accelerator, info.lastPrefillTokensPerSecond, info.lastDecodeTokensPerSecond,
                    info.timeToFirstTokenInSecond, info.initTimeInSecond)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                BenchResult(accelerator, error = "Non disponible avec ce modèle")
            }
        }
    }

    /** La mémoire est rendue après dix minutes sans message. */
    private fun rest() {
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_MS)
            lock.withLock { close() }
        }
    }
    private fun closeLive() {
        live?.let { runCatching { it.conversation.close() } }
        live = null
    }
    private fun close() {
        closeLive()
        runCatching { engine?.close() }
        engine = null
        vision = false
        mutable.value = EngineStatus()
    }

    private companion object {
        const val CONTEXT = 4096
        const val IMAGE_TOKENS = 300
        const val IDLE_MS = 10 * 60 * 1000L
    }
}
