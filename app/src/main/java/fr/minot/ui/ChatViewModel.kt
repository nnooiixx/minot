package fr.minot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import fr.minot.MinotApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.Executors

data class ChatMessage(
    val id: Long,
    val text: String,
    val fromUser: Boolean,
)

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val modelAvailable: Boolean = false,
    val modelReady: Boolean = false,
    val isLoading: Boolean = false,
    val isResponding: Boolean = false,
    val error: String? = null,
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MinotApplication
    private val modelManager = app.modelManager
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(ChatUiState())
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var nextMessageId = 1L

    val state = mutableState.asStateFlow()

    init {
        refreshModelAvailability()
    }

    fun refreshModelAvailability() {
        mutableState.update {
            it.copy(modelAvailable = modelManager.isDownloaded(modelManager.llm))
        }
    }

    fun loadModel() {
        scope.launch {
            mutex.withLock {
                if (engine != null) {
                    mutableState.update { it.copy(modelReady = true, error = null) }
                    return@withLock
                }
                val modelFile = modelManager.file(modelManager.llm)
                if (!modelManager.isDownloaded(modelManager.llm)) {
                    mutableState.update {
                        it.copy(error = "Téléchargez Qwen3 0.6B dans l’onglet Modèles")
                    }
                    return@withLock
                }
                mutableState.update { it.copy(isLoading = true, error = null) }
                try {
                    val config = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.CPU(),
                        cacheDir = app.cacheDir.absolutePath,
                    )
                    val candidate = Engine(config)
                    candidate.initialize()
                    engine = candidate
                    conversation = candidate.createConversation(defaultConversationConfig())
                    mutableState.update {
                        it.copy(modelReady = true, isLoading = false, modelAvailable = true)
                    }
                } catch (error: Exception) {
                    releaseLocked()
                    mutableState.update {
                        it.copy(
                            modelReady = false,
                            isLoading = false,
                            error = error.message ?: "Chargement du modèle impossible",
                        )
                    }
                }
            }
        }
    }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            return
        }
        scope.launch {
            mutex.withLock {
                val currentConversation = conversation
                if (currentConversation == null || mutableState.value.isResponding) {
                    return@withLock
                }
                mutableState.update { state ->
                    state.copy(
                        messages = state.messages + ChatMessage(nextId(), clean, true),
                        isResponding = true,
                        error = null,
                    )
                }
                try {
                    val response = currentConversation.sendMessage(clean).toString()
                    mutableState.update { state ->
                        state.copy(
                            messages = state.messages + ChatMessage(
                                nextId(),
                                response.ifBlank { "Réponse vide du modèle" },
                                false,
                            ),
                        )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    mutableState.update {
                        it.copy(error = error.message ?: "Réponse impossible")
                    }
                } finally {
                    mutableState.update { it.copy(isResponding = false) }
                }
            }
        }
    }

    fun unloadModel() {
        scope.launch {
            mutex.withLock {
                releaseLocked()
                mutableState.update {
                    it.copy(modelReady = false, isLoading = false, isResponding = false)
                }
            }
        }
    }

    fun clearConversation() {
        scope.launch {
            mutex.withLock {
                val currentEngine = engine ?: return@withLock
                closeConversationLocked()
                try {
                    conversation = currentEngine.createConversation(defaultConversationConfig())
                    mutableState.update { it.copy(messages = emptyList(), error = null) }
                } catch (error: Exception) {
                    conversation = null
                    mutableState.update {
                        it.copy(error = error.message ?: "Nouvelle conversation impossible")
                    }
                }
            }
        }
    }

    private fun defaultConversationConfig() = ConversationConfig(
        systemInstruction = Contents.of(
            "Tu es Minot, un assistant personnel concis et utile. Réponds en français sauf si l’utilisateur écrit dans une autre langue. N’invente pas tes capacités.",
        ),
    )

    private fun nextId(): Long = nextMessageId++

    private fun closeConversationLocked() {
        val current = conversation
        conversation = null
        if (current != null) {
            try {
                current.close()
            } catch (_: IllegalStateException) {
            }
        }
    }

    private fun closeEngineLocked() {
        val current = engine
        engine = null
        if (current != null) {
            try {
                current.close()
            } catch (_: IllegalStateException) {
            }
        }
    }

    private fun releaseLocked() {
        closeConversationLocked()
        closeEngineLocked()
    }

    override fun onCleared() {
        val job = scope.launch {
            mutex.withLock { releaseLocked() }
        }
        job.invokeOnCompletion {
            dispatcher.close()
            scope.cancel()
        }
    }
}
