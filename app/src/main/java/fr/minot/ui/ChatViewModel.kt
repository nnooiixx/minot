package fr.minot.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import com.google.ai.edge.litertlm.*
import fr.minot.MinotApplication
import fr.minot.ai.AiModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.Executors

data class ChatMessage(val id: Long, val text: String, val fromUser: Boolean)
data class ThreadData(val id: Long, val messages: List<ChatMessage>) {
    val title get() = messages.firstOrNull()?.text?.trim()?.replace('\n',' ')?.take(72).orEmpty()
}
internal fun List<ChatMessage>.recentPairs() = takeLast(16).windowed(2)
    .filter { (request,reply) -> request.fromUser && !reply.fromUser }
    .takeLast(4)

internal fun List<ChatMessage>.beforeLastQuestion() =
    dropLastWhile { !it.fromUser }.dropLast(1)

data class ChatUiState(
    val current: ThreadData = ThreadData(0L,emptyList()),
    val recent: List<ThreadData> = emptyList(),
    val loading: Boolean = false,
    val replying: Boolean = false,
    val loaded: String? = null,
    val error: String? = null,
) {
    val busy get() = loading || replying
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MinotApplication
    private val manager = app.modelManager
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(ChatUiState())
    val state = mutable.asStateFlow()
    private var engine: Engine? = null
    private var modelId: String? = null
    private var serial = 1L
    @Volatile private var active: Conversation? = null
    @Volatile private var stopped = false

    fun dismissError() { mutable.update { it.copy(error = null) } }
    fun open(id: Long? = null) {
        val s = mutable.value
        if (s.busy || id == s.current.id) return
        val target = if (id == null) ThreadData(serial++, emptyList())
            else s.recent.firstOrNull { it.id == id } ?: return
        val history = (listOf(s.current) + s.recent).filter { it.id != id && it.messages.isNotEmpty() }
        mutable.value = s.copy(current=target,recent=history.take(24),error=null)
    }
    fun delete(id: Long) {
        if (mutable.value.busy) return
        mutable.update { s -> s.copy(
            recent=s.recent.filterNot { it.id == id },
            current=if (s.current.id==id) ThreadData(serial++,emptyList()) else s.current,
            error=null) }
    }
    fun unload() {
        if (!mutable.value.busy) scope.launch { lock.withLock { release() } }
    }
    private fun release() {
        runCatching { engine?.close() }
        engine = null
        modelId = null
        mutable.update { it.copy(loaded=null) }
    }
    private fun prepare(model: AiModel): Engine {
        if (modelId == model.id) engine?.let { return it }
        release()
        check(manager.hasValidChecksum(model)) { "Fichier incomplet. Supprime ce modèle et télécharge-le à nouveau." }
        val fresh = Engine(EngineConfig(
            modelPath=manager.file(model).absolutePath,backend=Backend.CPU(),cacheDir=app.cacheDir.absolutePath
        ))
        engine = fresh
        fresh.initialize()
        modelId = model.id
        mutable.update { it.copy(loaded=model.id) }
        return fresh
    }
    fun stop() {
        stopped = true
        scope.launch { runCatching { active?.cancelProcess() } }
    }
    fun send(text:String, retry:Boolean=false): Boolean {
        val input = text.trim()
        val previous = mutable.value
        val model = manager.llm
        if (input.isEmpty() || previous.busy || !manager.isDownloaded(model)) return false
        val history = if (retry) previous.current.messages.beforeLastQuestion()
            else previous.current.messages
        val prompt = ChatMessage(serial++,input,true)
        val replyId = serial++
        val pending = history + prompt
        stopped = false
        mutable.value = previous.copy(current=previous.current.copy(messages=pending),
            loading=previous.loaded != model.id,replying=true,error=null)
        scope.launch {
            lock.withLock {
                val answer = StringBuilder()
                fun publish() {
                    val rendered = answer.toString()
                    if (rendered.isNotBlank()) mutable.update {
                        it.copy(current=it.current.copy(messages=pending + ChatMessage(replyId,rendered,false)))
                    }
                }
                try {
                    val ready = prepare(model)
                    if(stopped) return@withLock
                    // Bound prefill work when returning to an older conversation.
                    val context = history.recentPairs().flatMap {
                            listOf(Message.user(it[0].text.take(600)), Message.model(it[1].text.take(1100)))
                        }
                    val config = ConversationConfig(
                        systemInstruction=Contents.of("Tu es Minot, un assistant local. Réponds directement en français ou dans la langue de la demande. Sois précis et honnête."),
                        initialMessages=context
                    )
                    ready.createConversation(config).use { conversation ->
                        active = conversation
                        mutable.update { it.copy(loading=false) }
                        if (!stopped) {
                            var lastFrame = 0L
                            conversation.sendMessageStream(input).collect { chunk ->
                                if (!stopped) {
                                    answer.append(chunk.toString())
                                    val now=SystemClock.elapsedRealtime()
                                    if (now-lastFrame>=42) { publish(); lastFrame=now }
                                }
                            }
                        }
                    }
                    if (!stopped && answer.isBlank()) mutable.update { it.copy(error="Réponse vide. Essaie une autre formulation.") }
                } catch (e: Exception) {
                    if(!stopped) {
                        release()
                        mutable.update { it.copy(error=e.message?.take(200) ?: "Réponse impossible. Essaie un modèle plus léger.") }
                    }
                } catch (_: LinkageError) {
                    release()
                    mutable.update { it.copy(error="Le moteur local ne fonctionne pas sur cet appareil.") }
                } finally {
                    active=null
                    publish()
                    mutable.update { it.copy(loading=false,replying=false) }
                }
            }
        }
        return true
    }
    override fun onCleared() {
        stop()
        scope.launch { lock.withLock { release() } }.invokeOnCompletion {
            scope.cancel()
            dispatcher.close()
        }
    }
}
