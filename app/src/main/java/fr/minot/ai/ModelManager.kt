package fr.minot.ai

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.MessageDigest

class ModelManager(context: Context) {
    private val directory = File(context.filesDir, "models").apply { mkdirs() }
    private val preferences = context.getSharedPreferences("minot_model_selection", Context.MODE_PRIVATE)
    private val catalog = ModelCatalogRepository(context)

    val modelsState: StateFlow<List<AiModel>> = catalog.models
    val models: List<AiModel>
        get() = modelsState.value

    val whisper: AiModel
        get() = selectedModel(ModelRole.TRANSCRIPTION, "whisper-tiny")

    val llm: AiModel
        get() = selectedModel(ModelRole.CONVERSATION, "qwen-06b")

    fun file(model: AiModel): File {
        val isSeed = MinotModelCatalog.seed.any { it.id == model.id }
        val safeFileName = model.fileName.substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (isSeed) {
            File(directory, safeFileName)
        } else {
            File(directory, "community/${model.id}/$safeFileName")
        }
    }

    fun partialFile(model: AiModel): File = file(model).let {
        File(it.parentFile, "${it.name}.part")
    }

    fun partialSize(model: AiModel): Long =
        partialFile(model).length().takeIf { it > 0L && it < model.sizeBytes } ?: 0L

    fun isDownloaded(model: AiModel): Boolean {
        val file = file(model)
        return file.isFile && file.length() == model.sizeBytes
    }

    fun hasValidChecksum(model: AiModel): Boolean {
        val file = file(model)
        if (!isDownloaded(model)) {
            return false
        }
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1_024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().toHex()
            actual.equals(model.sha256, ignoreCase = true)
        }.getOrDefault(false)
    }

    fun isSelected(model: AiModel): Boolean = selectedModel(model.role, defaultId(model.role)).id == model.id

    fun select(model: AiModel) {
        preferences.edit { putString(selectionKey(model.role), model.id) }
    }

    suspend fun refreshCatalog(force: Boolean = false): CatalogRefreshResult =
        catalog.refresh(force)

    private fun selectedModel(role: ModelRole, defaultId: String): AiModel {
        val selectedId = preferences.getString(selectionKey(role), null)
        return models.firstOrNull { it.id == selectedId && it.role == role }
            ?: models.firstOrNull { it.id == defaultId && it.role == role }
            ?: models.firstOrNull { it.role == role }
            ?: MinotModelCatalog.seed.first { it.id == defaultId }
    }

    private fun selectionKey(role: ModelRole): String = "selected_${role.name}"

    private fun defaultId(role: ModelRole): String =
        if (role == ModelRole.TRANSCRIPTION) "whisper-tiny" else "qwen-06b"
}
