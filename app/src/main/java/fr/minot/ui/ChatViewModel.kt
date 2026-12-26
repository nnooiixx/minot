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
    val modelName: String = "Qwen3 0.6B",
    val modelSizeBytes: Long = 0L,
    val modelExperimental: Boolean = false,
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
    private var loadedModelId: String? = null
    private var nextMessageId = 1L

    val state = mutableState.asStateFlow()

    init {
        refreshModelAvailability()
    }

    fun refreshModelAvailability() {
        val model = modelManager.llm
        val selectionChanged = loadedModelId != null && loadedModelId != model.id
        mutableState.update {
            it.copy(
                modelAvailable = modelManager.isDownloaded(model),
                modelName = model.name,
                modelSizeBytes = model.sizeBytes,
                modelExperimental = model.experimental,
                modelReady = if (selectionChanged) false else it.modelReady,
            )
        }
    }

    fun loadModel() {
        scope.launch {
            mutex.withLock {
                val model = modelManager.llm
                if (engine != null && loadedModelId == model.id) {
                    mutableState.update { it.copy(modelReady = true, error = null) }
                    return@withLock
                }
                if (engine != null) {
                    releaseLocked()
                    mutableState.update { it.copy(modelReady = false) }
                }
                val modelFile = modelManager.file(model)
                if (!modelManager.isDownloaded(model)) {
                    mutableState.update {
                        it.copy(error = "Téléchargez ${model.name} dans l’onglet Modèles")
                    }
                    return@withLock
                }
                mutableState.update { it.copy(isLoading = true, error = null) }
                try {
                    if (!modelManager.hasValidChecksum(model)) {
                        throw IllegalStateException("Le modèle est incomplet ou corrompu. Supprimez-le et retéléchargez-le.")
                    }
                    val config = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.CPU(),
                        cacheDir = app.cacheDir.absolutePath,
                    )
                    val candidate = Engine(config)
                    candidate.initialize()
                    engine = candidate
                    conversation = candidate.createConversation(defaultConversationConfig())
                    loadedModelId = model.id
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
                } catch (error: LinkageError) {
                    releaseLocked()
                    mutableState.update {
                        it.copy(
                            modelReady = false,
                            isLoading = false,
                            error = "Le moteur LiteRT-LM n’a pas pu être chargé sur cet appareil",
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
                } catch (error: LinkageError) {
                    mutableState.update {
                        it.copy(error = "Le moteur LiteRT-LM s’est arrêté pendant la réponse")
                    }
                } finally {
                    mutableState.update { it.copy(isResponding = false) }
                }
            }
        }
    }

    fun dismissError() {
        mutableState.update { it.copy(error = null) }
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
        loadedModelId = null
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
