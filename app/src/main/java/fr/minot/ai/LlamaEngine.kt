package fr.minot.ai

import android.content.Context
import fr.minot.llama.LlamaNative
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/** Modèle au format GGUF, lu par llama.cpp : le seul moteur qui tient 128 000 jetons dans la mémoire d’un téléphone. */
internal val AiModel.long: Boolean get() = fileName.endsWith(".gguf")
internal const val LONG_MOST = 131_072
/** Sur processeur, lire plus que cela prendrait des dizaines de minutes. */
private const val LONG_CPU = 32_768

/** Format de dialogue de Gemma 4. Les balises sont écrites par Minot, jamais par l’utilisateur ni par une page Web. */
internal object GemmaTurns {
    fun opening(system: String, thinking: Boolean) = "<bos>" to listOf("<|turn>system\n" + (if (thinking) "<|think|>" else ""), system.trim(), "<turn|>\n")
    const val USER = "<|turn>user\n"
    const val MODEL = "<|turn>model\n"
    const val END = "<turn|>\n"
    const val THOUGHT = "<|channel>"
    const val ANSWER = "<channel|>"
}

/** Recolle les caractères coupés entre deux jetons. */
internal class Utf8Pieces {
    private val rest = ByteArrayOutputStream()
    fun add(piece: ByteArray): String {
        rest.write(piece)
        val all = rest.toByteArray()
        var cut = all.size
        // Remonte au début du dernier caractère s’il est incomplet.
        for (back in 1..minOf(3, all.size)) {
            val b = all[all.size - back].toInt() and 0xFF
            if (b and 0xC0 == 0x80) continue
            val length = if (b >= 0xF0) 4 else if (b >= 0xE0) 3 else if (b >= 0xC0) 2 else 1
            if (length > back) cut = all.size - back
            break
        }
        rest.reset(); rest.write(all, cut, all.size - cut)
        return String(all, 0, cut, Charsets.UTF_8)
    }
}

class LlamaEngine(
    private val context: Context,
    private val manager: ModelManager,
    private val store: AcceleratorStore,
    private val care: DeviceCare,
    private val choice: () -> Int = { 0 },
) : ChatEngine {
    /** Début d’un échange : permet de réessayer ou d’arrêter sans tout relire. */
    private class Mark(val id: Int, val position: Int, val tails: Set<Long>, val documents: Set<String> = emptySet())
    private class Live(val system: String, val thinks: Boolean, var tails: Set<Long>, @Volatile var documents: Set<String> = emptySet()) { val marks = ArrayDeque<Mark>() }

    private val worker = Executors.newSingleThreadExecutor { Thread(null, it, "Minot-long", 8L shl 20) }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(EngineStatus())
    override val status = mutable.asStateFlow()
    private val gpuName by lazy { System.loadLibrary("minot_llama"); LlamaNative.nativeInit(context.applicationInfo.nativeLibraryDir) }
    private val ram by lazy { android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }.totalMem }
    private var handle = 0L
    private var window = 0
    private var asked = 0
    @Volatile private var live: Live? = null
    private var idle: Job? = null

    private fun wanted(model: AiModel) = longWindowFor(choice(), ram, store.cap(model.id))
    override fun contextTokens(model: AiModel) = if (mutable.value.modelId == model.id && window > 0 && asked == wanted(model)) window else wanted(model)
    override fun maxTokens(model: AiModel) = LONG_MOST
    override fun seesImages(model: AiModel) = false
    override fun thinks(model: AiModel) = true
    override fun precision(model: AiModel) = store.precision(model.id)
    override fun remembers(tail: Long, system: String, thinking: Boolean, document: String) =
        live?.let { tail in it.tails && it.system == system && it.thinks == thinking && document in it.documents && mutable.value.used + 6000 < window } == true
    override fun candidates(model: AiModel): List<Accelerator> = try { if (gpuName.isEmpty()) listOf(Accelerator.CPU) else listOf(Accelerator.GPU, Accelerator.CPU) } catch (_: LinkageError) { emptyList() }

    private fun prepare(model: AiModel): Long {
        if (handle != 0L && mutable.value.modelId == model.id && asked == wanted(model)) return handle
        close()
        mutable.value = EngineStatus(loading = true)
        try {
            check(manager.hasValidChecksum(model)) { "Fichier incomplet. Supprime ce modèle et télécharge-le à nouveau." }
            val able = candidates(model)
            check(able.isNotEmpty()) { "Le moteur long ne démarre pas sur ce téléphone." }
            val blocked = store.blocked(model.id)
            var failure: Exception? = null
            for (accelerator in able) {
                val gpu = accelerator == Accelerator.GPU
                if (gpu && (store.preferred == Accelerator.CPU || accelerator in blocked)) continue
                var size = wanted(model).let { if (gpu) it else minOf(it, LONG_CPU) }
                while (true) {
                    try {
                        val opened = store.guarded(model.id, accelerator, size) {
                            val h = LlamaNative.nativeOpen(manager.file(model).absolutePath, size, gpu, care.pace.threads)
                            try {
                                // Même épreuve que pour LiteRT : un GPU qui déforme les nombres ne doit pas passer inaperçu.
                                if (gpu && store.precision(model.id) == null) {
                                    mutable.update { it.copy(checking = true) }
                                    feed(h, GemmaTurns.USER, probePrompt(), GemmaTurns.END + GemmaTurns.MODEL)
                                    copied(write(h, 60, greedy = true))?.let { store.precision(model.id, if (it) Precision.HALF else Precision.LOOSE) }
                                    LlamaNative.nativeClear(h)
                                }
                                h
                            } catch (error: Throwable) { LlamaNative.nativeClose(h); throw error }
                        }
                        handle = opened
                        window = LlamaNative.nativeSize(opened)
                        if (gpu && size < wanted(model)) store.cap(model.id, size)
                        asked = wanted(model)
                        mutable.value = EngineStatus(model.id, accelerator, window = window)
                        return opened
                    } catch (error: Exception) {
                        failure = error
                        if (size > 8192) { size /= 2; continue }
                        if (gpu) store.block(model.id, accelerator)
                        break
                    }
                }
            }
            throw IllegalStateException("Ce modèle ne démarre pas sur ce téléphone. Il demande beaucoup de mémoire : ferme les autres applications ou choisis un modèle plus léger.", failure)
        } finally { if (handle == 0L) mutable.value = EngineStatus() }
    }

    private fun tokens(h: Long, text: String, special: Boolean) = LlamaNative.nativeTokens(h, text.toByteArray(), special)
    /** Balises aux rangs pairs, contenu libre aux rangs impairs. */
    private fun tokens(h: Long, parts: List<String>): IntArray = parts.foldIndexed(IntArray(0)) { i, all, part -> if (part.isEmpty()) all else all + tokens(h, part, i % 2 == 0) }
    private fun feed(h: Long, vararg parts: String) { val all = tokens(h, parts.toList()); var done = 0; while (done < all.size) done += LlamaNative.nativeRead(h, all, done) }
    private fun write(h: Long, most: Int, greedy: Boolean = false): String {
        val pieces = Utf8Pieces(); val out = StringBuilder()
        repeat(most) { out.append(pieces.add(LlamaNative.nativeNext(h, greedy) ?: return out.toString())) }
        return out.toString()
    }
    private suspend fun read(h: Long, all: IntArray, progress: (Int, Int) -> Unit) {
        var done = 0
        while (done < all.size) {
            currentCoroutineContext().ensureActive()
            progress(done, all.size)
            done += LlamaNative.nativeRead(h, all, done)
        }
        progress(all.size, all.size)
    }

    override suspend fun load(model: AiModel, vision: Boolean) = withContext(worker) { lock.withLock { prepare(model); rest() } }

    override fun reply(model: AiModel, request: ChatRequest): Flow<String> = channelFlow {
        lock.withLock {
            idle?.cancel()
            val h = prepare(model)
            store.answering(model.id, window)
            var clean = false
            try {
                val thinks = request.thinking > 0
                val ask = listOf(GemmaTurns.USER, request.prompt.trim(), GemmaTurns.END + GemmaTurns.MODEL)
                val question = tokens(h, ask)
                val room = minOf(request.maxOutputTokens + request.thinking, window / 4)
                var known = live?.takeIf { it.system == request.system && it.thinks == thinks }
                if (known != null && request.tail !in known.tails) {
                    // Nouvel essai : on revient au début de l’échange concerné.
                    val mark = known.marks.lastOrNull { request.tail in it.tails }
                    if (mark != null && LlamaNative.nativeReturn(h, mark.id, mark.position)) {
                        while (known.marks.last() !== mark) LlamaNative.nativeForget(h, known.marks.removeLast().id)
                        LlamaNative.nativeForget(h, known.marks.removeLast().id)
                        known.tails = mark.tails; known.documents = mark.documents
                    } else known = null
                }
                if (known != null && LlamaNative.nativeUsed(h) + question.size + room >= window) known = null
                mutable.update { it.copy(reused = known != null) }
                if (known == null) {
                    live = null
                    LlamaNative.nativeClear(h)
                    val (first, opening) = GemmaTurns.opening(request.system, thinks)
                    val past = tokens(h, listOf(first + opening[0], opening[1], opening[2])) +
                        request.history.fold(IntArray(0)) { all, turn -> all + tokens(h, listOf(if (turn.fromUser) GemmaTurns.USER else GemmaTurns.MODEL, turn.text.trim(), GemmaTurns.END)) }
                    check(past.size + question.size + room / 2 < window) { "Trop de texte pour ce contexte. Commence une nouvelle discussion ou choisis une taille plus grande." }
                    read(h, past) { done, _ -> request.onRead(done, past.size + question.size) }
                    known = Live(request.system, thinks, setOf(request.tail)).also { live = it }
                }
                val current = known
                val before = Mark(LlamaNative.nativeMark(h), LlamaNative.nativeUsed(h), current.tails, current.documents)
                current.marks.addLast(before)
                if (current.marks.size > 3) LlamaNative.nativeForget(h, current.marks.removeFirst().id)
                val answer = StringBuilder()
                var said = false
                try {
                    val base = LlamaNative.nativeUsed(h)
                    read(h, question) { done, all -> if (all > 1500) request.onRead(base + done, base + all) }
                    val start = if (thinks) Mark(LlamaNative.nativeMark(h), LlamaNative.nativeUsed(h), emptySet()) else null
                    val pieces = Utf8Pieces()
                    var thought = false; var pondered = 0; var written = 0
                    while (written < request.maxOutputTokens) {
                        currentCoroutineContext().ensureActive()
                        val text = pieces.add(LlamaNative.nativeNext(h, false) ?: break)
                        when {
                            text == GemmaTurns.THOUGHT -> thought = true
                            text == GemmaTurns.ANSWER -> thought = false
                            thought -> {
                                pondered++
                                if (pondered > 1 || text.trim() != "thought") request.onThought(text)
                                // Budget épuisé : on ferme la réflexion et le modèle passe à la réponse.
                                if (pondered >= request.thinking.coerceAtLeast(16)) { feed(h, "\n" + GemmaTurns.ANSWER); thought = false }
                            }
                            else -> { written++; said = true; answer.append(text); send(text) }
                        }
                    }
                    if (start != null) {
                        // Comme le prévoit le modèle, la réflexion ne reste pas dans la conversation.
                        if (LlamaNative.nativeReturn(h, start.id, start.position)) feed(h, "", answer.toString().trim())
                        LlamaNative.nativeForget(h, start.id)
                    }
                    if (LlamaNative.nativeUsed(h) + 8 < window) feed(h, GemmaTurns.END) else live = null
                    current.tails = setOf(request.reply); current.documents += request.documents
                } catch (error: Throwable) {
                    withContext(NonCancellable) {
                        if (error is CancellationException && said && !thinks && LlamaNative.nativeUsed(h) + 8 < window) {
                            // Réponse arrêtée en route : ce qui est écrit reste valable.
                            feed(h, GemmaTurns.END); current.tails = setOf(request.reply); current.documents += request.documents
                        } else if (error is CancellationException && LlamaNative.nativeReturn(h, before.id, before.position)) {
                            current.marks.remove(before); LlamaNative.nativeForget(h, before.id)
                            current.tails = before.tails + request.asked + request.reply
                        } else live = null
                    }
                    throw error
                }
                val used = LlamaNative.nativeUsed(h)
                mutable.update { it.copy(used = used, window = window) }
                clean = true
            } finally {
                store.answering(null)
                if (!clean && live == null) runCatching { LlamaNative.nativeClear(h) }
                rest()
            }
        }
    }.buffer(kotlinx.coroutines.channels.Channel.UNLIMITED).flowOn(worker)

    override suspend fun once(system: String, prompt: String, maxOutputTokens: Int): String = withContext(worker) {
        lock.withLock {
            check(handle != 0L) { "Aucun modèle chargé" }
            idle?.cancel()
            val gpu = mutable.value.accelerator == Accelerator.GPU
            val (first, opening) = GemmaTurns.opening(system, false)
            val all = tokens(handle, listOf(first + opening[0], opening[1], opening[2] + GemmaTurns.USER, prompt.trim(), GemmaTurns.END + GemmaTurns.MODEL))
            val side = LlamaNative.nativeFork(handle, (all.size + maxOutputTokens + 64 + 1023) / 1024 * 1024, gpu, care.pace.threads)
            try {
                read(side, all) { _, _ -> }
                val pieces = Utf8Pieces(); val out = StringBuilder()
                for (i in 0 until maxOutputTokens) { currentCoroutineContext().ensureActive(); out.append(pieces.add(LlamaNative.nativeNext(side, true) ?: break)) }
                out.toString().substringAfterLast(GemmaTurns.ANSWER).trim()
            } finally { LlamaNative.nativeClose(side); rest() }
        }
    }

    /** L’arrêt passe par l’annulation de la tâche, vérifiée entre deux lots et entre deux jetons. */
    override fun cancel() {}
    override suspend fun release() = withContext(worker + NonCancellable) { lock.withLock { idle?.cancel(); close() } }

    override suspend fun bench(model: AiModel, accelerator: Accelerator): BenchResult = withContext(worker) {
        lock.withLock {
            close()
            var h = 0L
            try {
                check(accelerator in candidates(model) && manager.hasValidChecksum(model))
                fun seconds(from: Long) = (System.nanoTime() - from) / 1e9
                val start = System.nanoTime()
                h = store.guarded(model.id, accelerator, 4096) { LlamaNative.nativeOpen(manager.file(model).absolutePath, 4096, accelerator == Accelerator.GPU, care.pace.threads) }
                val load = seconds(start)
                val text = tokens(h, "Le port se réveille doucement et les pêcheurs préparent leurs filets. ".repeat(80), false).copyOf(1024)
                val reading = System.nanoTime(); read(h, text) { _, _ -> }
                LlamaNative.nativeNext(h, true); val first = seconds(reading)
                val writing = System.nanoTime(); var count = 0
                while (count < 48) { currentCoroutineContext().ensureActive(); if (LlamaNative.nativeNext(h, true) == null) break; count++ }
                BenchResult(accelerator, text.size / first, count.coerceAtLeast(1) / seconds(writing), first, load)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                BenchResult(accelerator, error = "Non disponible avec ce modèle")
            } finally { if (h != 0L) LlamaNative.nativeClose(h) }
        }
    }

    /** Relire un très long contexte coûte des minutes : il reste chargé plus longtemps. */
    private fun rest() {
        idle?.cancel()
        val wait = if ((live?.let { LlamaNative.nativeUsed(handle) } ?: 0) > 8000) 30 else 10
        idle = scope.launch { delay(wait * 60_000L); lock.withLock { close() } }
    }
    private fun close() {
        live = null
        if (handle != 0L) LlamaNative.nativeClose(handle)
        handle = 0L; window = 0; asked = 0
        mutable.value = EngineStatus()
    }
}

/** Dirige chaque modèle vers son moteur. Un seul occupe la mémoire à la fois. */
class Engines(private val lite: ChatEngine, private val long: ChatEngine, scope: CoroutineScope) : ChatEngine {
    private val current = MutableStateFlow(lite)
    @OptIn(ExperimentalCoroutinesApi::class)
    override val status: StateFlow<EngineStatus> = object : StateFlow<EngineStatus> by current.flatMapLatest({ it.status }).stateIn(scope, SharingStarted.Eagerly, EngineStatus()) {
        // Lu juste après un chargement : la valeur doit être celle du moteur, sans attendre la copie.
        override val value get() = current.value.status.value
    }
    private fun of(model: AiModel) = if (model.long) long else lite
    private suspend fun use(model: AiModel): ChatEngine = of(model).also { next ->
        val before = current.value
        if (before !== next) { before.release(); current.value = next }
    }
    override fun contextTokens(model: AiModel) = of(model).contextTokens(model)
    override fun maxTokens(model: AiModel) = of(model).maxTokens(model)
    override fun seesImages(model: AiModel) = of(model).seesImages(model)
    override fun thinks(model: AiModel) = of(model).thinks(model)
    override fun precision(model: AiModel) = of(model).precision(model)
    override fun remembers(tail: Long, system: String, thinking: Boolean, document: String) = current.value.remembers(tail, system, thinking, document)
    override fun candidates(model: AiModel) = of(model).candidates(model)
    override suspend fun load(model: AiModel, vision: Boolean) = use(model).load(model, vision)
    override fun reply(model: AiModel, request: ChatRequest): Flow<String> = flow { emitAll(use(model).reply(model, request)) }
    override suspend fun once(system: String, prompt: String, maxOutputTokens: Int) = current.value.once(system, prompt, maxOutputTokens)
    override fun cancel() = current.value.cancel()
    override suspend fun release() = current.value.release()
    override suspend fun bench(model: AiModel, accelerator: Accelerator) = use(model).bench(model, accelerator)
}
