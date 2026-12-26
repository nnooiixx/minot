package fr.minot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.MinotApplication
import fr.minot.ai.AiModel
import fr.minot.ai.ModelDownloader
import fr.minot.core.MinotCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ModelUiState(
    val model: AiModel,
    val downloaded: Boolean,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val error: String? = null,
)

class ModelsViewModel(application: Application) : AndroidViewModel(application) {
    private val manager = (application as MinotApplication).modelManager
    private val downloader = ModelDownloader()
    private val mutableStates = MutableStateFlow(
        manager.models.map { model ->
            ModelUiState(model = model, downloaded = manager.isDownloaded(model))
        },
    )

    val states = mutableStates.asStateFlow()
    val rustVersion = runCatching { MinotCore.version() }.getOrElse { "indisponible" }

    fun download(model: AiModel) {
        if (mutableStates.value.any { it.model.id == model.id && it.downloading }) {
            return
        }
        viewModelScope.launch {
            update(model.id) { it.copy(downloading = true, progress = 0, error = null) }
            try {
                downloader.download(model, manager.file(model)) { progress ->
                    update(model.id) { it.copy(progress = progress) }
                }
                update(model.id) {
                    it.copy(downloaded = true, downloading = false, progress = 100, error = null)
                }
            } catch (error: Exception) {
                update(model.id) {
                    it.copy(downloading = false, error = error.message ?: "Téléchargement impossible")
                }
            }
        }
    }

    fun delete(model: AiModel) {
        viewModelScope.launch(Dispatchers.IO) {
            manager.file(model).delete()
            manager.file(model).let { File(it.path + ".part").delete() }
            update(model.id) {
                it.copy(downloaded = false, downloading = false, progress = 0, error = null)
            }
        }
    }

    private fun update(modelId: String, transform: (ModelUiState) -> ModelUiState) {
        mutableStates.update { states ->
            states.map { state ->
                if (state.model.id == modelId) transform(state) else state
            }
        }
    }
}
