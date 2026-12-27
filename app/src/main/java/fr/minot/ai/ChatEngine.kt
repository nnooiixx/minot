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
    /** Jetons accordés à la réflexion avant la réponse. 0 : réponse directe. */
    val thinking: Int = 0,
    val onThought: (String) -> Unit = {},
    /** Message de l’utilisateur, pour reprendre après un arrêt. */
    val asked: Long = 0,
    /** Jetons lus et à lire, quand la lecture est longue. */
    val onRead: (Int, Int) -> Unit = { _, _ -> },
    /** Documents donnés en entier dans ce message. */
    val documents: Set<String> = emptySet(),
)

data class EngineStatus(
    val modelId: String? = null,
    val accelerator: Accelerator? = null,
    val loading: Boolean = false,
    /** Le modèle a été relu depuis le début ou poursuivi à chaud. */
    val reused: Boolean = false,
    /** Jetons occupés après la dernière réponse, sur [window]. */
    val used: Int = 0,
    val window: Int = 0,
    /** Premier chargement sur GPU : test de recopie des chiffres. */
    val checking: Boolean = false,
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
    /** Maximum accepté par le modèle, ou 0 s’il est inconnu. Minot en utilise moins pour ménager la mémoire. */
    fun maxTokens(model: AiModel): Int = 0
    fun seesImages(model: AiModel): Boolean
    fun thinks(model: AiModel): Boolean = false
    /** Résultat du test de précision sur GPU, ou null s’il n’a pas eu lieu ou ne s’applique pas. */
    fun precision(model: AiModel): Precision? = null
    /** Vrai si ce document, donné en entier plus tôt, est encore sous les yeux du modèle pour la prochaine question. */
    fun remembers(tail: Long, system: String, thinking: Boolean, document: String): Boolean = false
    suspend fun load(model: AiModel, vision: Boolean = false)
    fun reply(model: AiModel, request: ChatRequest): Flow<String>
    /** Conversation courte et isolée, par exemple pour résumer. Ne perturbe pas la discussion en cours. */
    suspend fun once(system: String, prompt: String, maxOutputTokens: Int): String
    fun cancel()
    suspend fun release()
    /** Android réclame de la mémoire pendant que Minot est en arrière-plan. */
    suspend fun trim() = release()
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
    /** Taille de contexte demandée dans les réglages, 0 pour automatique. */
    private val choice: () -> Int = { 0 },
) : ChatEngine {
    private data class Facts(val vision: Boolean, val gpu: Boolean, val visionGpu: Boolean, val tokens: Int, val drafts: Boolean, val thinks: Boolean, val dynamic: Boolean = false)
    /** Le modèle garde le réglage de réflexion du début de la conversation : en changer impose de la rouvrir. */
    private class Live(val conversation: Conversation, val system: String, val thinks: Boolean, var tail: Long)

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Minot-LLM") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(EngineStatus())
    override val status = mutable.asStateFlow()
    private val facts = java.util.concurrent.ConcurrentHashMap<String, Facts>()
    private var engine: Engine? = null
    private var vision = false
    private var window = 0
    private val ram by lazy { android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }.totalMem }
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
                    tokens = if (info.isDynamicContext()) DYNAMIC_MOST else info.maxContextTokens(),
                    drafts = (info as? LlmCapability)?.hasSpeculativeDecodingSupport() == true,
                    thinks = (info as? LlmCapability)?.supportsThinking() == true,
                    dynamic = info.isDynamicContext(),
                )
            }
        } catch (_: Exception) {
            return Facts(vision = false, gpu = true, visionGpu = false, tokens = 0, drafts = false, thinks = false)
        } catch (_: LinkageError) {
            return Facts(vision = false, gpu = false, visionGpu = false, tokens = 0, drafts = false, thinks = false)
        }
    }

    override fun contextTokens(model: AiModel): Int {
        val known = if (manager.isDownloaded(model)) facts(model).tokens else 0
        // Un paquet NPU est compilé pour une taille fixe.
        return if (model.soc != null) known.takeIf { it > 0 } ?: 1280 else windowFor(known, choice(), ram, store.cap(model.id))
    }
    override fun maxTokens(model: AiModel) = if (manager.isDownloaded(model)) facts(model).tokens else 0
    override fun thinks(model: AiModel) = manager.isDownloaded(model) && facts(model).thinks
    override fun precision(model: AiModel) = store.precision(model.id)
    override fun seesImages(model: AiModel) = manager.isDownloaded(model) && facts(model).vision
    override fun candidates(model: AiModel): List<Accelerator> =
        acceleratorPlan(model.soc != null, facts(model).gpu, null, emptySet())

    private fun backend(accelerator: Accelerator): Backend = when (accelerator) {
        Accelerator.NPU -> Backend.NPU(context.applicationInfo.nativeLibraryDir)
        Accelerator.GPU -> Backend.GPU()
        Accelerator.CPU -> Backend.CPU(care.pace.threads)
    }

    private fun prepare(model: AiModel, wantVision: Boolean): Engine {
        engine?.let { if (mutable.value.modelId == model.id && (vision || !wantVision) && window == contextTokens(model)) return it }
        close()
        mutable.value = EngineStatus(loading = true)
        try {
            check(manager.hasValidChecksum(model)) { "Fichier incomplet. Supprime ce modèle et télécharge-le à nouveau." }
            val known = facts(model)
            val preferred = store.preferred ?: store.fastest(model.id)
            val plan = acceleratorPlan(model.soc != null, known.gpu, preferred, store.blocked(model.id))
            var failure: Exception? = null
            val wanted = contextTokens(model)
            for (accelerator in plan) {
                val gpu = accelerator == Accelerator.GPU
                var size = wanted
                var full = gpu && store.precision(model.id) == Precision.FULL
                var testing = gpu && known.dynamic && store.precision(model.id) == null
                while (true) {
                    val candidate = Engine(EngineConfig(
                        modelPath = manager.file(model).absolutePath,
                        backend = backend(accelerator),
                        visionBackend = if (!wantVision || !known.vision) null
                            else backend(if (gpu && !known.visionGpu) Accelerator.CPU else accelerator),
                        maxNumTokens = if (model.soc != null) null else size,
                        cacheDir = context.cacheDir.absolutePath,
                        activationDataType = if (full) ActivationDataType.FLOAT32 else null,
                        speculativeDecodingConfig = if (known.drafts && gpu)
                            SpeculativeDecodingConfig(SpeculativeDecodingMode.ADAPTIVE) else null,
                    ))
                    try {
                        val exact = store.guarded(model.id, accelerator, if (model.soc != null) 0 else size, full) {
                            candidate.initialize()
                            // Un premier jeton vérifie que le graphe s’exécute vraiment, pas seulement qu’il se charge.
                            if (accelerator != Accelerator.CPU) candidate.createConversation(quietConfig("")).use {
                                it.sendMessage("Bonjour", maxOutputToken = 1)
                            }
                            if (testing) mutable.update { it.copy(checking = true) }
                            if (!testing) true else candidate.createConversation(quietConfig("").copy(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))).use { copied(it.sendMessage(probePrompt(), maxOutputToken = 60).toString()) }
                        }
                        if (testing) {
                            if (exact == null) testing = false
                            else if (exact) store.precision(model.id, if (full) Precision.FULL else Precision.HALF)
                            else {
                                candidate.close()
                                if (full) { store.precision(model.id, Precision.LOOSE); testing = false; size = wanted }
                                full = !full
                                continue
                            }
                        }
                        if (size < wanted) store.cap(model.id, size)
                        engine = candidate
                        window = size
                        vision = wantVision && known.vision
                        mutable.value = EngineStatus(model.id, accelerator, window = size)
                        return candidate
                    } catch (error: Exception) {
                        if (candidate.isInitialized()) runCatching { candidate.close() }
                        failure = error
                        // Le calcul sur 32 bits échoue sur certaines puces : retour au réglage par défaut.
                        if (full && size <= 8192) { store.precision(model.id, Precision.LOOSE); full = false; testing = false; size = wanted; continue }
                        // La mémoire manque peut-être : même moteur, fenêtre deux fois plus petite.
                        if (model.soc == null && size > SMALL_WINDOW) { size = (size / 2).coerceAtLeast(SMALL_WINDOW); continue }
                        if (gpu) store.block(model.id, accelerator)
                        break
                    }
                }
            }
            throw IllegalStateException(
                if (model.soc != null) "Le NPU refuse ce modèle. Choisis une version GPU / CPU du catalogue."
                else "Ce modèle ne démarre pas sur ce téléphone. Essaie un modèle plus léger.", failure)
        } finally {
            if (engine == null) mutable.value = EngineStatus()
        }
    }

    private fun quietConfig(system: String, history: List<Turn> = emptyList(), thinking: Int = 0) = ConversationConfig(
        systemInstruction = system.takeIf { it.isNotBlank() }?.let { Contents.of(it) },
        initialMessages = history.map { if (it.fromUser) Message.user(it.text) else Message.model(it.text) },
        // Sans ce réglage, certains modèles consomment des centaines de jetons invisibles avant de répondre.
        thinkingConfig = ThinkingConfig(thinking > 0, thinking),
    )

    override suspend fun load(model: AiModel, vision: Boolean) = withContext(worker) {
        lock.withLock { prepare(model, vision); rest() }
    }

    override fun reply(model: AiModel, request: ChatRequest): Flow<String> = channelFlow {
        lock.withLock {
            idle?.cancel()
            val ready = prepare(model, request.images.isNotEmpty())
            val limit = window
            val needed = roughTokens(request.prompt) + request.images.size * IMAGE_TOKENS + minOf(request.maxOutputTokens + request.thinking, limit / 4)
            val kept = live?.takeIf {
                it.tail == request.tail && it.system == request.system && it.thinks == request.thinking > 0 && it.conversation.isAlive &&
                    it.conversation.getTokenCount() + needed < limit
            }
            if (kept == null) closeLive()
            val current = kept ?: Live(ready.createConversation(quietConfig(request.system, request.history, request.thinking)), request.system, request.thinking > 0, request.tail).also { live = it }
            mutable.update { it.copy(reused = kept != null) }
            var complete = false
            active = current.conversation
            store.answering(model.id, if (model.soc != null) 0 else window)
            try {
                var full = false
                val content = Contents.of(request.images.map { Content.ImageBytes(it) } + Content.Text(request.prompt))
                current.conversation.sendMessageStream(content, maxOutputToken = request.maxOutputTokens + request.thinking,
                    thinkingConfig = ThinkingConfig(request.thinking > 0, request.thinking)).collect { chunk ->
                    chunk.channels.values.forEach { if (it.isNotEmpty()) request.onThought(it) }
                    val text = chunk.toString()
                    if (text.isNotEmpty()) send(text)
                    if (chunk.finishReason == "max_tokens") full = true
                }
                current.tail = request.reply
                val used = current.conversation.getTokenCount()
                mutable.update { it.copy(used = used, window = window) }
                // Fenêtre pleine : la suite repartira du résumé et des échanges récents.
                if (full) closeLive()
                complete = true
            } finally {
                active = null
                store.answering(null)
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
        window = 0
        mutable.value = EngineStatus()
    }

    private companion object {
        const val IMAGE_TOKENS = 300
        const val IDLE_MS = 10 * 60 * 1000L
    }
}
