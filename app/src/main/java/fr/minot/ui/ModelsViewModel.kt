package fr.minot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.MinotApplication
import fr.minot.ai.AiModel
import fr.minot.ai.Transfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ModelUiState(
    val model: AiModel,
    val downloaded: Boolean,
    val selected: Boolean = false,
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val progress: Int = 0,
    val error: String? = null,
    /** Attend le retour du réseau. */
    val waiting: Boolean = false,
)

data class CatalogUiState(
    val refreshing: Boolean = false,
    val updatedAt: Long = 0L,
    val error: String? = null,
)

class ModelsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MinotApplication
    private val manager = app.modelManager
    private val downloads = app.downloads
    private var catalogJob: Job? = null
    private val mutableStates = MutableStateFlow<Map<String, ModelUiState>>(emptyMap())
    private val mutableCatalogState = MutableStateFlow(CatalogUiState())

    val states = combine(manager.modelsState, mutableStates, downloads.state) { models, localStates, transfers ->
        models.map { model ->
            (localStates[model.id]?.copy(
                model = model,
                selected = manager.isSelected(model),
            ) ?: initialState(model)).with(transfers[model.id])
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val catalogState = mutableCatalogState.asStateFlow()

    init {
        refreshFiles()
        refreshCatalog()
    }

    fun refreshFiles() {
        mutableStates.update { current ->
            val updated = current.toMutableMap()
            manager.models.forEach { model ->
                updated[model.id] = initialState(model)
            }
            updated
        }
    }

    fun refreshCatalog(force: Boolean = false) {
        if (catalogJob?.isActive == true) {
            return
        }
        catalogJob = viewModelScope.launch {
            mutableCatalogState.update { it.copy(refreshing = true, error = null) }
            try {
                val result = manager.refreshCatalog(force)
                withContext(Dispatchers.IO) { refreshFiles() }
                mutableCatalogState.value = CatalogUiState(
                    refreshing = false,
                    updatedAt = result.updatedAt,
                    error = result.error,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableCatalogState.value = CatalogUiState(
                    refreshing = false,
                    error = error.message ?: "Synchronisation impossible",
                )
            }
        }
    }

    fun select(model: AiModel) {
        manager.select(model)
        mutableStates.update { current ->
            current.mapValues { (id, state) ->
                if (state.model.role == model.role) {
                    state.copy(selected = id == model.id)
                } else {
                    state
                }
            }
        }
    }

    fun download(model: AiModel) = downloads.start(model)
    fun cancel(model: AiModel) = downloads.pause(model.id)

    fun delete(model: AiModel) {
        if (downloads.state.value[model.id]?.running == true) return
        downloads.forget(model.id)
        viewModelScope.launch(Dispatchers.IO) {
            manager.file(model).delete()
            File(manager.file(model).path + ".part").delete()
            fr.minot.ai.MinotModelCatalog.helpersOf(model).forEach { eyes -> downloads.pause(eyes.id); downloads.forget(eyes.id); manager.file(eyes).delete(); manager.partialFile(eyes).delete() }
            update(model.id) {
                it.copy(
                    downloaded = false,
                    downloading = false,
                    downloadedBytes = 0L,
                    progress = 0,
                    error = null,
                )
            }
        }
    }

    private fun ModelUiState.with(transfer: Transfer?): ModelUiState = when {
        transfer == null -> this
        transfer.done -> copy(downloaded = true, downloading = false, downloadedBytes = model.sizeBytes, progress = 100, error = null)
        else -> copy(downloading = transfer.running, downloadedBytes = transfer.bytes, progress = progressFor(model, transfer.bytes),
            error = transfer.error, waiting = transfer.waiting)
    }

    private fun initialState(model: AiModel): ModelUiState {
        val downloaded = manager.isDownloaded(model)
        val bytes = if (downloaded) model.sizeBytes else manager.partialSize(model)
        return ModelUiState(
            model = model,
            downloaded = downloaded,
            selected = manager.isSelected(model),
            downloadedBytes = bytes,
            progress = progressFor(model, bytes),
        )
    }

    private fun progressFor(model: AiModel, bytes: Long): Int =
        if (bytes <= 0L) {
            0
        } else {
            ((bytes.toDouble() * 100.0) / model.sizeBytes.toDouble())
                .coerceIn(0.0, 100.0)
                .toInt()
        }

    private fun update(modelId: String, transform: (ModelUiState) -> ModelUiState) {
        mutableStates.update { current ->
            val model = manager.models.firstOrNull { it.id == modelId }
            if (model == null) {
                current
            } else {
                val existing = current[modelId] ?: initialState(model)
                current + (modelId to transform(existing))
            }
        }
    }
}
