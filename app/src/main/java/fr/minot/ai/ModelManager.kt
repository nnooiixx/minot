package fr.minot.ai

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.StateFlow
import java.io.File

class ModelManager(context: Context) {
    private val directory = File(context.filesDir, "models").apply { mkdirs() }
    private val preferences = context.getSharedPreferences("minot_model_selection", Context.MODE_PRIVATE)
    private val verified = context.getSharedPreferences("minot_model_checks", Context.MODE_PRIVATE)
    private val catalog = ModelCatalogRepository(context, android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }.totalMem)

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
        // Relire plusieurs gigaoctets à chaque chargement coûte des secondes : le résultat vaut tant que le fichier ne change pas.
        val stamp = "${model.sha256}:${file.length()}:${file.lastModified()}"
        val key = "verified_${model.id}"
        if (verified.getString(key, null) == stamp) return true
        val valid = runCatching {
            file.sha256().equals(model.sha256, ignoreCase = true)
        }.getOrDefault(false)
        verified.edit { if (valid) putString(key, stamp) else remove(key) }
        return valid
    }

    fun isSelected(model: AiModel): Boolean = selectedModel(model.role, defaultId(model.role)).id == model.id

    fun select(model: AiModel) {
        preferences.edit { putString(selectionKey(model.role), model.id) }
    }

    val refreshedAt: Long get() = catalog.updatedAt

    suspend fun refreshCatalog(force: Boolean = false): CatalogRefreshResult =
        catalog.refresh(force) { isDownloaded(it) || partialSize(it) > 0 || preferences.getString(selectionKey(it.role), null) == it.id }

    private fun selectedModel(role: ModelRole, defaultId: String): AiModel {
        val selectedId = preferences.getString(selectionKey(role), null)
        return models.firstOrNull { it.id == selectedId && it.role == role }
            ?: models.firstOrNull { it.id == defaultId && it.role == role }
            ?: models.firstOrNull { it.role == role }
            ?: MinotModelCatalog.seed.first { it.id == defaultId }
    }

    private fun selectionKey(role: ModelRole): String = "selected_${role.name}"

    private fun defaultId(role: ModelRole): String =
        when (role) { ModelRole.TRANSCRIPTION -> "whisper-tiny"; ModelRole.CONVERSATION -> "qwen-06b"; ModelRole.MEANING -> MinotModelCatalog.meaning.id
            ModelRole.EYES -> "gemma4-e4b-128k-vue"; ModelRole.BOOST -> "gemma4-e4b-128k-elan" }
}
