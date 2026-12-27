package fr.minot.ai

import android.content.Context
import fr.minot.llama.LlamaPort
import fr.minot.llama.LongLost
import fr.minot.llama.RemoteLlama
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/** Modèle au format GGUF, lu par llama.cpp : le seul moteur qui tient 128 000 jetons dans la mémoire d’un téléphone. */
internal val AiModel.long: Boolean get() = fileName.endsWith(".gguf")
internal const val LONG_MOST = 131_072
/** Place réservée pour une photo : 280 jetons au plus, avec ses balises. */
private const val PHOTO_TOKENS = 300

/** Façon d’ouvrir le modèle. [repack] : poids réarrangés en mémoire, plus rapide mais plus gourmand. */
internal data class LongRoute(val gpu: Boolean, val window: Int, val repack: Boolean = false) {
    val key get() = (if (gpu) "G" else if (repack) "R" else "P") + window
    val label get() = (if (gpu) "GPU" else if (repack) "CPU rapide" else "CPU économe") + " ${window / 1024}k"
}

/** Fenêtre de départ sur GPU. Elle grandit ensuite avec la discussion : réserver 128 000 jetons d’avance prendrait 2,2 Go pour rien. */
internal const val GPU_START = 16_384
/** Mémoire en Mo d’une fenêtre en 16 bits, celle du GPU : 16 Ko par jeton avec Gemma 4 E4B, moitié moins avec E2B. */
internal fun wholeMegabytes(tokens: Int): Long = tokens * 17L / 1000

/**
 * Taille à prendre pour contenir [needed] jetons sans dépasser [most], ou null si rien ne convient.
 * [free] : mémoire libre en Mo. L’ancienne fenêtre est rendue avant d’ouvrir la nouvelle, mais les [used] jetons lus sont copiés entre les deux.
 */
internal fun grownWindow(window: Int, used: Int, needed: Int, most: Int, free: Long): Int? =
    generateSequence(window * 2) { it * 2 }.takeWhile { it <= most }.firstOrNull { it > needed }
        ?.takeIf { free + wholeMegabytes(window) >= wholeMegabytes(it) + wholeMegabytes(used) + 500 }

/**
 * Routes à essayer, de la plus rapide à la plus sûre. Une route n’est proposée que si la mémoire libre suffit, avec une marge.
 * Tailles en Mo, mesurées avec Gemma 4 E4B : sur GPU, tout est verrouillé en mémoire. Sur processeur économe, les poids
 * restent dans le fichier et 128 000 jetons coûtent 1,3 Go.
 * [weights] : poids calculés à chaque jeton, sans la table qui reste toujours dans le fichier.
 */
internal fun longRoutes(wanted: Int, free: Long, weights: Long, gpu: Boolean, preferred: Accelerator?): List<LongRoute> = buildList {
    val sizes = generateSequence(wanted) { it / 2 }.takeWhile { it >= 8192 }.toList().ifEmpty { listOf(8192) }
    // Un essai de trop sur GPU ne coûte que quelques secondes : le moteur vit dans son propre processus. La marge reste donc courte.
    if (gpu && preferred != Accelerator.CPU) sizes.filter { it <= GPU_START }.ifEmpty { listOf(wanted) }.firstOrNull { free >= weights + wholeMegabytes(it) + 850 }?.let { add(LongRoute(true, it)) }
    // Marge courte : lire deux à trois fois plus vite vaut un essai, et un refus ne coûte que quelques secondes.
    if (free >= weights + longMegabytes(wanted) + 200) add(LongRoute(false, wanted, true))
    sizes.forEachIndexed { i, size -> if (i == sizes.lastIndex || free >= longMegabytes(size) + 700) add(LongRoute(false, size)) }
}

/** Format de dialogue de Gemma 4. Les balises sont écrites par Groak, jamais par l’utilisateur ni par une page Web. */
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
    private val port: LlamaPort = RemoteLlama(context),
) : ChatEngine {
    /** Début d’un échange : permet de réessayer ou d’arrêter sans tout relire. */
    private class Mark(val id: Int, val position: Int, val tails: Set<Long>, val documents: Set<String> = emptySet())
    private class Live(val system: String, val thinks: Boolean, var tails: Set<Long>, @Volatile var documents: Set<String> = emptySet()) { val marks = ArrayDeque<Mark>() }

    private val worker = Executors.newSingleThreadExecutor { Thread(null, it, "Groak-long", 8L shl 20) }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(EngineStatus())
    override val status = mutable.asStateFlow()
    /** Le moteur OpenCL ne sert qu’aux GPU Adreno des puces Qualcomm. */
    private val adreno by lazy { deviceSoc()?.let { it.startsWith("SM") || it.startsWith("QC") } == true }
    private fun memory() = android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }
    private val ram by lazy { memory().totalMem }
    private var route: LongRoute? = null
    private var handle = 0L
    private var window = 0
    private var asked = 0
    /** Taille que la fenêtre peut atteindre en grandissant. */
    @Volatile private var reach = 0
    /** Vrai après un passage du GPU au processeur : la discussion suivante repartira sur GPU. */
    private var moved = false
    /** Modèle en cours d’ouverture, et modèle dont l’ouverture n’intéresse plus personne. */
    @Volatile private var opening: String? = null
    @Volatile private var unwanted: String? = null
    @Volatile private var live: Live? = null
    private var idle: Job? = null

    private fun wanted(model: AiModel) = longWindowFor(choice(), ram)
    override fun contextTokens(model: AiModel) = if (mutable.value.modelId == model.id && reach > 0 && asked == wanted(model)) reach else wanted(model)
    override fun maxTokens(model: AiModel) = LONG_MOST
    override fun seesImages(model: AiModel) = MinotModelCatalog.eyesOf(model)?.let { manager.isDownloaded(it) && manager.hasValidChecksum(it) } == true
    override fun thinks(model: AiModel) = true
    override fun precision(model: AiModel) = store.precision(model.id)
    override fun remembers(tail: Long, system: String, thinking: Boolean, document: String) =
        live?.takeIf { port.alive }?.let { tail in it.tails && it.system == system && it.thinks == thinking && document in it.documents && mutable.value.used + 6000 < reach } == true
    override fun candidates(model: AiModel): List<Accelerator> = if (adreno) listOf(Accelerator.GPU, Accelerator.CPU) else listOf(Accelerator.CPU)

    private fun threads() = care.threads(store.threads("long"))
    private fun scout(model: AiModel) = MinotModelCatalog.boostOf(model)?.takeIf { !store.scoutless(model.id) && manager.hasValidChecksum(it) }?.let { manager.file(it).absolutePath }.orEmpty()

    /** Un autre modèle est demandé : inutile d’attendre la fin d’une ouverture devenue sans objet. */
    private suspend fun hurry(next: String?) {
        val now = opening
        if (now != null && now != next) withContext(Dispatchers.IO + NonCancellable) { unwanted = now; port.stop() }
    }
    private fun prepare(model: AiModel): Long {
        if (handle != 0L && port.alive && mutable.value.modelId == model.id && asked == wanted(model)) return handle
        shut()
        mutable.value = EngineStatus(loading = true)
        unwanted = null; opening = model.id
        try {
            check(manager.hasValidChecksum(model)) { "Fichier incomplet. Supprime ce modèle et télécharge-le à nouveau." }
            val all = longRoutes(wanted(model), memory().availMem shr 20, sizeOnGpu(model), adreno, store.preferred ?: store.swift(model.id))
            var failure: Exception? = null
            // La route la plus sûre a droit à un second essai : la mémoire a pu manquer juste à ce moment-là.
            for (next in all.filterNot { store.avoided(model.id, it.key) }.ifEmpty { all.takeLast(1) }.let { if (scout(model).isEmpty()) it + it.last() else it.take(1) + it + it.last() }) {
                if (unwanted == model.id) throw CancellationException("Autre modèle demandé")
                if (store.avoided(model.id, next.key) && next != all.last()) continue
                try {
                    val opened = open(model, next)
                    handle = opened; route = next
                    window = port.size(opened)
                    asked = wanted(model); reach = if (next.gpu) reachable(model) else window; moved = false
                    mutable.value = EngineStatus(model.id, if (next.gpu) Accelerator.GPU else Accelerator.CPU, window = reach, opened = window)
                    return opened
                } catch (error: LongLost) { if (unwanted == model.id) throw CancellationException("Autre modèle demandé"); failure = error; blame(model, next, error) }
                catch (error: CancellationException) { throw error }
                catch (error: IllegalStateException) { failure = error; port.stop(); store.avoid(model.id, next.key, next.label, error.message.orEmpty(), true) }
            }
            throw IllegalStateException("Ce modèle ne démarre pas pour l’instant. Ferme les autres applications puis réessaie, ou choisis un modèle plus léger.", failure)
        } finally { opening = null; if (handle == 0L) { port.stop(); mutable.value = EngineStatus() } }
    }
    /** Plus grande fenêtre qui tiendra, au pire sur processeur, une fois les poids sortis du GPU. */
    private fun reachable(model: AiModel): Int {
        val free = memory().availMem shr 20
        return generateSequence(asked) { it / 2 }.takeWhile { it > window }.firstOrNull { wholeMegabytes(it) + 500 <= free + sizeOnGpu(model) } ?: window
    }
    private fun sizeOnGpu(model: AiModel) = model.sizeBytes * 65 / 100 shr 20

    /**
     * Fait de la place pour [needed] jetons sans rien relire : fenêtre plus grande sur GPU, sinon passage au processeur.
     * Renvoie faux si la fenêtre est déjà au maximum.
     */
    private fun grow(h: Long, model: AiModel, needed: Int): Boolean {
        if (needed < window) return true
        if (needed >= reach) return false
        val now = route ?: return false
        val used = port.used(h)
        val free = memory().availMem shr 20
        var next = if (now.gpu) grownWindow(window, used, needed, reach, free)?.let { LongRoute(true, it) }?.takeUnless { store.avoided(model.id, it.key) } else null
        if (next == null) next = grownWindow(window, used, needed, reach, free + if (now.gpu) sizeOnGpu(model) else 0)?.let { LongRoute(false, it) } ?: return false
        // Notée d’avance : si le moteur s’arrête ici, c’est cette taille qui sera écartée, pas celle qui marchait.
        route = next
        val leaving = now.gpu && !next.gpu
        try { port.resize(h, if (leaving) manager.file(model).absolutePath else "", scout(model), next.window, next.gpu, threads()) }
        catch (error: LongLost) {
            // Le passage en route a échoué : pour cette longueur, mieux vaut repartir directement sur processeur.
            if (leaving) leaveGpu(model, now.window, "passage au processeur")
            throw error
        }
        window = port.size(h)
        if (!next.gpu) moved = true
        mutable.update { it.copy(accelerator = if (next.gpu) Accelerator.GPU else Accelerator.CPU, window = reach, opened = window) }
        return true
    }
    /** Écarte le GPU quelques heures : la prochaine ouverture se fera sur processeur, avec la grande fenêtre économe. */
    private fun leaveGpu(model: AiModel, size: Int, why: String) = store.avoid(model.id, setOf(8192, GPU_START, size).map { LongRoute(true, it).key }, LongRoute(true, size).label, why)
    /** Une nouvelle discussion n’a plus besoin de la grande fenêtre qui avait chassé la précédente du GPU. */
    private fun settleBack(system: String, tail: Long) {
        if (moved && live?.let { it.system == system && (tail in it.tails || it.marks.any { m -> tail in m.tails }) } != true) shut()
    }
    private fun open(model: AiModel, next: LongRoute): Long {
        val name = port.start(next.gpu)
        check(!next.gpu || name.isNotEmpty()) { "GPU non reconnu" }
        val h = port.open(manager.file(model).absolutePath, scout(model), next.window, next.gpu, next.repack, threads())
        // Même épreuve que pour LiteRT : un GPU qui déforme les nombres ne doit pas passer inaperçu.
        if (next.gpu && store.precision(model.id) == null) {
            mutable.update { it.copy(checking = true) }
            feed(h, GemmaTurns.USER, probePrompt(), GemmaTurns.END + GemmaTurns.MODEL)
            val exact = copied(write(h, 60, greedy = true))
            check(exact != false) { "GPU imprécis" }
            if (exact == true) store.precision(model.id, Precision.HALF)
            port.clear(h)
        }
        return h
    }
    /** Note l’incident et écarte la route : jusqu’à la prochaine version si le moteur a planté, quelques heures si la mémoire a manqué. */
    private fun blame(model: AiModel, route: LongRoute, error: LongLost) {
        // Un plantage avec l’écriture anticipée l’accuse d’abord : la même taille est réessayée sans elle.
        if (error.crash != null && scout(model).isNotEmpty()) { store.dropScout(model.id); store.note(route.label + " · anticipation", error.crash.orEmpty()); return }
        store.avoid(model.id, route.key, route.label, error.crash ?: error.message.orEmpty(), error.hung || error.crash?.let { route.gpu || !it.startsWith("erreur") } == true)
    }

    private fun tokens(h: Long, text: String, special: Boolean) = port.tokens(h, text.toByteArray(), special)
    /** Balises aux rangs pairs, contenu libre aux rangs impairs. */
    private fun tokens(h: Long, parts: List<String>): IntArray = parts.foldIndexed(IntArray(0)) { i, all, part -> if (part.isEmpty()) all else all + tokens(h, part, i % 2 == 0) }
    private fun feed(h: Long, vararg parts: String) { val all = tokens(h, parts.toList()); var done = 0; while (done < all.size) done += port.read(h, all, done) }
    private fun write(h: Long, most: Int, greedy: Boolean = false): String {
        val pieces = Utf8Pieces(); val out = StringBuilder()
        repeat(most) { out.append(pieces.add(port.next(h, greedy) ?: return out.toString())) }
        return out.toString()
    }
    private suspend fun read(h: Long, all: IntArray, progress: (Int, Int) -> Unit) {
        var done = 0
        while (done < all.size) {
            currentCoroutineContext().ensureActive()
            progress(done, all.size)
            done += port.read(h, all, done)
        }
        progress(all.size, all.size)
    }

    override suspend fun load(model: AiModel, vision: Boolean) { hurry(model.id); withContext(worker) { lock.withLock { try { prepare(model) } finally { rest() } } } }

    /** Lit les consignes avant le premier message : il ne reste alors que la question à lire. */
    override suspend fun warm(model: AiModel, system: String, thinking: Boolean, tail: Long) { hurry(model.id); withContext(worker) {
        lock.withLock {
            try {
                if (moved && (!port.alive || live?.marks?.isEmpty() != false || port.used(handle) <= 4000)) shut()
                val h = prepare(model)
                val now = live
                if (now != null && now.marks.isEmpty() && now.system == system && now.thinks == thinking && port.used(h) > 0) { now.tails += tail; return@withLock }
                // Une vraie discussion déjà lue vaut plus que des consignes prêtes.
                if (now != null && now.marks.isNotEmpty() && port.used(h) > 4000) return@withLock
                live = null
                port.clear(h)
                val (first, opening) = GemmaTurns.opening(system, thinking)
                try { read(h, tokens(h, listOf(first + opening[0], opening[1], opening[2]))) { _, _ -> } }
                catch (stop: CancellationException) { withContext(NonCancellable) { if (port.alive) port.clear(h) }; throw stop }
                live = Live(system, thinking, setOf(tail))
            } catch (error: LongLost) { route?.let { blame(model, it, error) }; shut() } finally { rest() }
        }
    } }

    override fun reply(model: AiModel, request: ChatRequest): Flow<String> = channelFlow {
        hurry(model.id)
        lock.withLock {
            idle?.cancel()
            // Si le moteur disparaît en route, on le rouvre autrement et la réponse reprend là où elle s’est arrêtée.
            val written = StringBuilder()
            var losses = 0
            try {
                settleBack(request.system, request.tail)
                while (true) {
                    val h = prepare(model)
                    try { answer(h, model, request, written); break } catch (error: LongLost) {
                        route?.let { blame(model, it, error) }
                        shut()
                        if (++losses > 4) throw IllegalStateException("Le téléphone manque de mémoire pour ce modèle. Ferme les autres applications puis réessaie.", error)
                    }
                }
            } finally { rest() }
        }
    }.buffer(kotlinx.coroutines.channels.Channel.UNLIMITED).flowOn(worker)

    private suspend fun kotlinx.coroutines.channels.ProducerScope<String>.answer(h: Long, model: AiModel, request: ChatRequest, written: StringBuilder) {
        var clean = false
        try {
            val resumed = written.toString()
            val thinks = request.thinking > 0 && resumed.isEmpty()
            val seen = request.images.size
            // Les photos se placent entre le début du message et la question.
            val ask = listOf(if (seen == 0) GemmaTurns.USER else "", request.prompt.trim(), GemmaTurns.END + GemmaTurns.MODEL, resumed)
            val question = tokens(h, ask)
            val room = minOf(request.maxOutputTokens + request.thinking, reach / 4) + seen * PHOTO_TOKENS
            var known = live?.takeIf { it.system == request.system && it.thinks == thinks }
            if (known != null && request.tail !in known.tails) {
                // Nouvel essai : on revient au début de l’échange concerné.
                val mark = known.marks.lastOrNull { request.tail in it.tails }
                if (mark != null && port.back(h, mark.id, mark.position)) {
                    while (known.marks.last() !== mark) port.forget(h, known.marks.removeLast().id)
                    port.forget(h, known.marks.removeLast().id)
                    known.tails = mark.tails; known.documents = mark.documents
                } else known = null
            }
            if (known != null && !grow(h, model, port.used(h) + question.size + room)) known = null
            mutable.update { it.copy(reused = known != null) }
            if (known == null) {
                live = null
                port.clear(h)
                val (first, opening) = GemmaTurns.opening(request.system, thinks)
                val past = tokens(h, listOf(first + opening[0], opening[1], opening[2])) +
                    request.history.fold(IntArray(0)) { all, turn -> all + tokens(h, listOf(if (turn.fromUser) GemmaTurns.USER else GemmaTurns.MODEL, turn.text.trim(), GemmaTurns.END)) }
                val total = past.size + question.size + room
                if (!grow(h, model, total) && past.size + question.size + room / 2 >= window && route?.gpu == true && total < asked) {
                    leaveGpu(model, window, "mémoire insuffisante pour agrandir")
                    throw LongLost(null)
                }
                check(past.size + question.size + room / 2 < window) { "Trop de texte pour ce contexte. Commence une nouvelle discussion ou choisis une taille plus grande." }
                read(h, past) { done, _ -> request.onRead(done, past.size + question.size) }
                known = Live(request.system, thinks, setOf(request.tail)).also { live = it }
            }
            val current = known
            val before = Mark(port.mark(h), port.used(h), current.tails, current.documents)
            current.marks.addLast(before)
            if (current.marks.size > 3) port.forget(h, current.marks.removeFirst().id)
            val answer = StringBuilder()
            var said = false
            try {
                if (seen > 0) {
                    val eyes = manager.file(checkNotNull(MinotModelCatalog.eyesOf(model))).absolutePath
                    feed(h, GemmaTurns.USER)
                    request.images.forEach { currentCoroutineContext().ensureActive(); port.image(h, eyes, it, threads()) }
                }
                val base = port.used(h)
                read(h, question) { done, all -> if (all > 1500) request.onRead(base + done, base + all) }
                val start = if (thinks) Mark(port.mark(h), port.used(h), emptySet()) else null
                val pieces = Utf8Pieces()
                var thought = false; var pondered = 0; var count = resumed.length / 4
                while (count < request.maxOutputTokens) {
                    currentCoroutineContext().ensureActive()
                    val text = pieces.add(port.next(h, false) ?: break)
                    when {
                        text == GemmaTurns.THOUGHT -> thought = true
                        text == GemmaTurns.ANSWER -> thought = false
                        thought -> {
                            pondered++
                            if (pondered > 1 || text.trim() != "thought") request.onThought(text)
                            // Budget épuisé : on ferme la réflexion et le modèle passe à la réponse.
                            if (pondered >= request.thinking.coerceAtLeast(16)) { feed(h, "\n" + GemmaTurns.ANSWER); thought = false }
                        }
                        else -> { count++; said = true; answer.append(text); written.append(text); send(text) }
                    }
                }
                // La réponse est complète : un incident pendant le rangement ne doit pas la relancer.
                try {
                    if (start != null) {
                        // Comme le prévoit le modèle, la réflexion ne reste pas dans la conversation.
                        if (port.back(h, start.id, start.position)) feed(h, "", answer.toString().trim())
                        port.forget(h, start.id)
                    }
                    if (port.used(h) + 8 < window) feed(h, GemmaTurns.END) else live = null
                    current.tails = setOf(request.reply); current.documents += request.documents
                    val used = port.used(h)
                    mutable.update { it.copy(used = used, window = reach) }
                } catch (error: LongLost) { live = null }
            } catch (error: Throwable) {
                try { withContext(NonCancellable) {
                    if (error is CancellationException && said && !thinks && port.used(h) + 8 < window) {
                        // Réponse arrêtée en route : ce qui est écrit reste valable.
                        feed(h, GemmaTurns.END); current.tails = setOf(request.reply); current.documents += request.documents
                    } else if (error is CancellationException && port.back(h, before.id, before.position)) {
                        current.marks.remove(before); port.forget(h, before.id)
                        current.tails = before.tails + request.asked + request.reply
                    } else live = null
                } } catch (_: LongLost) { live = null }
                throw error
            }
            clean = true
        } finally {
            if (!clean && live == null && port.alive) runCatching { port.clear(h) }
        }
    }

    override suspend fun once(system: String, prompt: String, maxOutputTokens: Int): String = withContext(worker) {
        lock.withLock {
            check(handle != 0L && port.alive) { "Aucun modèle chargé" }
            idle?.cancel()
            try {
                val gpu = mutable.value.accelerator == Accelerator.GPU
                val (first, opening) = GemmaTurns.opening(system, false)
                val all = tokens(handle, listOf(first + opening[0], opening[1], opening[2] + GemmaTurns.USER, prompt.trim(), GemmaTurns.END + GemmaTurns.MODEL))
                val side = port.fork(handle, (all.size + maxOutputTokens + 64 + 1023) / 1024 * 1024, gpu, threads())
                try {
                    read(side, all) { _, _ -> }
                    val pieces = Utf8Pieces(); val out = StringBuilder()
                    for (i in 0 until maxOutputTokens) { currentCoroutineContext().ensureActive(); out.append(pieces.add(port.next(side, true) ?: break)) }
                    out.toString().substringAfterLast(GemmaTurns.ANSWER).trim()
                } finally { if (port.alive) port.close(side) }
            } catch (error: LongLost) {
                route?.let { blame(manager.models.first { m -> m.id == mutable.value.modelId }, it, error) }
                shut()
                throw IllegalStateException("Le moteur s’est arrêté pendant la lecture. Réessaie : Groak le rouvrira autrement.", error)
            } finally { rest() }
        }
    }

    /** L’arrêt passe par l’annulation de la tâche, vérifiée entre deux lots et entre deux jetons. */
    override fun cancel() {}
    /** Le moteur vit dans son propre processus : Android peut l’arrêter seul. Inutile de perdre une lecture de plusieurs minutes. */
    override suspend fun trim() {}
    override suspend fun release() { hurry(null); withContext(worker + NonCancellable) { lock.withLock { idle?.cancel(); shut() } } }

    override suspend fun bench(model: AiModel, accelerator: Accelerator): BenchResult = withContext(worker) {
        lock.withLock {
            shut()
            var h = 0L
            try {
                check(accelerator in candidates(model) && manager.hasValidChecksum(model))
                fun seconds(from: Long) = (System.nanoTime() - from) / 1e9
                val gpu = accelerator == Accelerator.GPU
                // Même façon d’ouvrir le modèle que dans une discussion : la mesure doit ressembler à l’usage.
                val way = if (gpu) LongRoute(true, 8192) else longRoutes(8192, memory().availMem shr 20, sizeOnGpu(model), false, Accelerator.CPU).first { it.window == 8192 }
                val start = System.nanoTime()
                h = open(model, way)
                val load = seconds(start)
                val text = tokens(h, "Le port se réveille doucement et les pêcheurs préparent leurs filets. ".repeat(80), false).copyOf(1024)
                val reading = System.nanoTime(); read(h, text) { _, _ -> }
                port.next(h, true); val first = seconds(reading)
                /** Vitesse sur une vraie réponse : un texte répété flatterait l’écriture anticipée. */
                suspend fun pace(threads: Int, guessing: Boolean, most: Int): Double {
                    port.clear(h); port.tune(h, threads, guessing)
                    feed(h, "<bos>" + GemmaTurns.USER, "Explique simplement pourquoi le ciel est bleu, puis pourquoi il devient rouge le soir.", GemmaTurns.END + GemmaTurns.MODEL)
                    val from = System.nanoTime(); var count = 0
                    while (count < most) { currentCoroutineContext().ensureActive(); if (port.next(h, true) == null) break; count++ }
                    return count.coerceAtLeast(1) / seconds(from)
                }
                var best = threads()
                if (!gpu) { best = care.threadChoices.ifEmpty { listOf(best) }.maxBy { pace(it, false, 20) }; store.threads("long", best) }
                val plain = pace(best, false, 40)
                val quick = pace(best, true, 90)
                BenchResult(accelerator, text.size / first, maxOf(plain, quick), first, load, threads = if (gpu) 0 else best, plain = plain)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                BenchResult(accelerator, error = "Non disponible avec ce modèle")
            } finally { port.stop() }
        }
    }

    /** Relire un très long contexte coûte des minutes : il reste chargé plus longtemps. */
    private fun rest() {
        idle?.cancel()
        val wait = if ((if (live != null && port.alive) runCatching { port.used(handle) }.getOrDefault(0) else 0) > 8000) 30 else 10
        idle = scope.launch { delay(wait * 60_000L); lock.withLock { shut() } }
    }
    /** Pas « close » : dans un channelFlow, ce nom fermerait la réponse en cours. */
    private fun shut() {
        live = null
        port.stop()
        handle = 0L; window = 0; reach = 0; asked = 0; route = null; moved = false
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
    override suspend fun warm(model: AiModel, system: String, thinking: Boolean, tail: Long) = use(model).warm(model, system, thinking, tail)
    override fun reply(model: AiModel, request: ChatRequest): Flow<String> = flow { emitAll(use(model).reply(model, request)) }
    override suspend fun once(system: String, prompt: String, maxOutputTokens: Int) = current.value.once(system, prompt, maxOutputTokens)
    override fun cancel() = current.value.cancel()
    override suspend fun release() = current.value.release()
    override suspend fun trim() = current.value.trim()
    override suspend fun bench(model: AiModel, accelerator: Accelerator) = use(model).bench(model, accelerator)
}
