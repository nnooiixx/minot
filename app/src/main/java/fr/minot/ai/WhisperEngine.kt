package fr.minot.ai

import fr.minot.text.fold
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/** Whisper invente parfois ces formules sur du silence ou du bruit. */
private val phantom = listOf("sous titres realises", "sous titrage", "amara org", "merci d avoir regarde", "soustitreur", "abonnez vous")
private val annotations = Regex("""[\[(*♪][^\])*♪]{0,60}[\])*♪]""")

internal fun cleanTranscript(raw: String): String {
    val text = raw.replace(annotations, " ").replace(Regex("""\s+"""), " ").trim()
    val plain = text.fold().replace(Regex("[^a-z0-9]+"), " ").trim()
    if (plain.isEmpty() || (plain.length < 90 && phantom.any { it in plain })) return ""
    return text
}

/** Garde le modèle de dictée en mémoire entre deux phrases. */
class WhisperEngine(private val manager: ModelManager, private val care: DeviceCare) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Mutex()
    private var handle = 0L
    private var loaded: String? = null
    private var idle: Job? = null
    private val language get() = if (Locale.getDefault().language == "fr") "fr" else "auto"

    /** À appeler dès l’ouverture du micro : le chargement se fait pendant que tu parles. */
    fun warm(model: AiModel) { scope.launch { runCatching { lock.withLock { prepare(model); rest() } } } }

    suspend fun transcribe(model: AiModel, samples: FloatArray, quick: Boolean = samples.size < 24 * 16_000): String =
        withContext(scope.coroutineContext.minusKey(Job)) {
            lock.withLock {
                idle?.cancel()
                prepare(model)
                WhisperNative.nativeAbort(false)
                try {
                    // Le code natif bloque son thread : un second suit l’annulation et la lui transmet.
                    coroutineScope {
                        val watch = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                            try { awaitCancellation() } finally { WhisperNative.nativeAbort(true) }
                        }
                        val bytes = WhisperNative.nativeRun(handle, samples, language, care.pace.threads.coerceAtMost(4), quick)
                        watch.cancel()
                        cleanTranscript(String(bytes, Charsets.UTF_8))
                    }
                } finally { rest() }
            }
        }

    fun release() { scope.launch { lock.withLock { close() } } }

    private fun prepare(model: AiModel) {
        if (loaded == model.id && handle != 0L) return
        close()
        check(manager.hasValidChecksum(model)) { "Le fichier de dictée est incomplet." }
        handle = WhisperNative.open(manager.file(model))
        loaded = model.id
    }
    private fun rest() {
        idle?.cancel()
        idle = scope.launch { delay(5 * 60 * 1000L); lock.withLock { close() } }
    }
    private fun close() {
        if (handle != 0L) WhisperNative.nativeClose(handle)
        handle = 0L
        loaded = null
    }
}
