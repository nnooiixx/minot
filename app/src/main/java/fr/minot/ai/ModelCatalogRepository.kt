package fr.minot.ai

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class CatalogRefreshResult(
    val modelCount: Int,
    val updatedAt: Long,
    val error: String? = null,
)

class ModelCatalogRepository(context: Context, private val soc: String? = deviceSoc(),
    private val arm64: Boolean = "arm64-v8a" in android.os.Build.SUPPORTED_64_BIT_ABIS) {
    private val preferences = context.getSharedPreferences("minot_model_catalog", Context.MODE_PRIVATE)
    private val mutableModels = MutableStateFlow(loadCachedModels().let { cached -> cached + MinotModelCatalog.seed.filter { s -> cached.none { it.id == s.id } } }.usable())
    private var lastRefresh = preferences.getLong(KEY_UPDATED_AT, 0L).takeIf { preferences.contains(KEY_CACHE) } ?: 0L

    val models: StateFlow<List<AiModel>> = mutableModels.asStateFlow()

    suspend fun refresh(force: Boolean = false): CatalogRefreshResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && lastRefresh > 0L && now - lastRefresh < REFRESH_INTERVAL_MS) {
            return@withContext CatalogRefreshResult(mutableModels.value.size, lastRefresh)
        }
        val remoteModels = mutableListOf<AiModel>()
        val failures = mutableListOf<String>()
        val whisper = fetchRepository(MinotModelCatalog.WHISPER_REPO)
        if (whisper == null) {
            failures += MinotModelCatalog.WHISPER_REPO
        } else {
            remoteModels += parseRepository(whisper, MinotModelCatalog.WHISPER_REPO, ModelRole.TRANSCRIPTION)
        }
        val discovered = fetchDiscoveredRepositories()
        val repositoryIds = (MinotModelCatalog.conversationRepoIds + discovered)
            .distinct()
            .take(MAX_REPOSITORIES)
        val semaphore = Semaphore(4)
        val repositories = coroutineScope {
            repositoryIds.map { repoId ->
                async {
                    semaphore.withPermit { repoId to fetchRepository(repoId) }
                }
            }.awaitAll()
        }
        repositories.forEach { (repoId, repository) ->
            if (repository == null) {
                failures += repoId
            } else {
                remoteModels += parseRepository(repository, repoId, ModelRole.CONVERSATION)
            }
        }
        if (remoteModels.isNotEmpty()) {
            val seedIds = MinotModelCatalog.seed.mapTo(mutableSetOf()) { it.id }
            val merged = (MinotModelCatalog.seed + remoteModels)
                .groupBy { it.id }
                .map { (_, models) -> models.last() }
                .groupBy { "${it.role.name}:${it.sha256}" }
                .map { (_, models) -> models.firstOrNull { it.id in seedIds } ?: models.first() }
                .sortedWith(compareBy({ it.role.name }, { it.name.lowercase(Locale.FRANCE) }))
            mutableModels.value = merged.usable()
            cacheModels(merged)
            lastRefresh = now
            preferences.edit { putLong(KEY_UPDATED_AT, now) }
        }
        CatalogRefreshResult(
            modelCount = mutableModels.value.size,
            updatedAt = lastRefresh,
            error = if (failures.isEmpty()) null else "Certaines sources Hugging Face n’ont pas répondu",
        )
    }

    /** Les paquets NPU ne sont proposés que sur la puce pour laquelle ils ont été compilés, et le moteur long que sur ARM 64 bits. */
    private fun List<AiModel>.usable() = filter { (it.soc == null || it.soc == soc) && (arm64 || !it.long) }

    private fun fetchDiscoveredRepositories(): List<String> {
        val response = fetchText(AUTHOR_MODELS_URL) ?: return emptyList()
        val array = runCatching { JSONArray(response) }.getOrNull() ?: return emptyList()
        return (0 until array.length())
            .mapNotNull { index -> array.optJSONObject(index) }
            .filter { repository ->
                val id = repository.optString("id")
                val tags = repository.stringList("tags")
                val files = repository.objectList("siblings").map { it.optString("rfilename") }
                id.startsWith("litert-community/") &&
                    !repository.optBoolean("gated", false) &&
                    tags.contains("text-generation") &&
                    files.any { it.endsWith(".litertlm") } &&
                    excludedTags.none { tags.contains(it) }
            }
            .sortedByDescending { it.optString("lastModified") }
            .take(DISCOVERED_REPOSITORY_LIMIT)
            .map { it.optString("id") }
    }

    private fun fetchRepository(repoId: String): JSONObject? {
        val url = "https://huggingface.co/api/models/${repoId.encodePath()}?blobs=true"
        val response = fetchText(url) ?: return null
        return runCatching { JSONObject(response) }.getOrNull()
    }

    private fun parseRepository(
        repository: JSONObject,
        repoId: String,
        role: ModelRole,
    ): List<AiModel> {
        val files = repository.objectList("siblings")
        return files.mapNotNull { file ->
            val fileName = file.optString("rfilename")
            val seed = MinotModelCatalog.seed.firstOrNull {
                it.repoId == repoId && it.fileName == fileName
            }
            if (seed == null && !isCompatibleFile(fileName, role)) {
                return@mapNotNull null
            }
            val lfs = file.optJSONObject("lfs")
            val size = lfs?.optLong("size")?.takeIf { it > 0L }
                ?: file.optLong("size").takeIf { it > 0L }
                ?: return@mapNotNull null
            val sha256 = lfs?.optString("sha256")?.takeIf { it.length == 64 }
                ?: return@mapNotNull null
            val url = "https://huggingface.co/${repoId.encodePath()}/resolve/main/${fileName.encodePath()}"
            seed?.copy(sizeBytes = size, sha256 = sha256, url = url) ?: AiModel(
                id = dynamicId(repoId, fileName),
                name = humanize(fileName),
                fileName = fileName,
                url = url,
                sizeBytes = size,
                sha256 = sha256,
                description = if (role == ModelRole.TRANSCRIPTION) {
                    "Variante Whisper.cpp détectée sur Hugging Face, à utiliser localement."
                } else {
                    "Variante LiteRT-LM communautaire détectée automatiquement. Compatibilité à valider sur votre appareil."
                },
                role = role,
                format = if (role == ModelRole.TRANSCRIPTION) "GGML · Whisper.cpp" else "LiteRT-LM · GPU / CPU",
                source = repoId,
                badge = "COMMUNAUTÉ",
                repoId = repoId,
                recommendedRamBytes = estimatedRam(role, size),
                experimental = role == ModelRole.CONVERSATION,
                gated = repository.has("gated") && repository.opt("gated") != false,
            )
        }.distinctBy { it.sha256 }
    }

    private fun isCompatibleFile(fileName: String, role: ModelRole): Boolean {
        if (role == ModelRole.TRANSCRIPTION) {
            return fileName.startsWith("ggml-") && fileName.endsWith(".bin")
        }
        val normalized = fileName.lowercase(Locale.US)
        return normalized.endsWith(".litertlm") && excludedFileMarkers.none { normalized.contains(it) }
    }

    private fun fetchText(url: String): String? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("HTTP $status")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun cacheModels(models: List<AiModel>) {
        val array = JSONArray()
        models.forEach { model ->
            array.put(
                JSONObject()
                    .put("id", model.id)
                    .put("name", model.name)
                    .put("fileName", model.fileName)
                    .put("url", model.url)
                    .put("sizeBytes", model.sizeBytes)
                    .put("sha256", model.sha256)
                    .put("description", model.description)
                    .put("role", model.role.name)
                    .put("format", model.format)
                    .put("source", model.source)
                    .put("badge", model.badge)
                    .put("repoId", model.repoId)
                    .put("recommendedRamBytes", model.recommendedRamBytes)
                    .put("experimental", model.experimental)
                    .put("soc", model.soc)
                    .put("vision", model.vision)
                    .put("gated", model.gated),
            )
        }
        preferences.edit { putString(KEY_CACHE, array.toString()) }
    }

    private fun loadCachedModels(): List<AiModel> {
        val raw = preferences.getString(KEY_CACHE, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val model = AiModel(
                    id = item.optString("id"),
                    name = item.optString("name"),
                    fileName = item.optString("fileName"),
                    url = item.optString("url"),
                    sizeBytes = item.optLong("sizeBytes"),
                    sha256 = item.optString("sha256"),
                    description = item.optString("description"),
                    role = ModelRole.valueOf(item.optString("role")),
                    format = item.optString("format"),
                    source = item.optString("source"),
                    badge = item.nullableString("badge"),
                    repoId = item.optString("repoId"),
                    recommendedRamBytes = item.optLong("recommendedRamBytes"),
                    experimental = item.optBoolean("experimental"),
                    soc = item.nullableString("soc"),
                    vision = item.optBoolean("vision"),
                    gated = item.optBoolean("gated"),
                )
                model.takeIf {
                    it.id.isNotBlank() && it.fileName.isNotBlank() &&
                        it.sizeBytes > 0L && it.sha256.length == 64
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun JSONObject.objectList(key: String): List<JSONObject> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { index -> array.optJSONObject(index) }
    }

    private fun JSONObject.stringList(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { index -> array.optString(index).takeIf { it.isNotBlank() } }
    }

    private fun JSONObject.nullableString(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun dynamicId(repoId: String, fileName: String): String =
        "hf-" + "$repoId/$fileName".replace(Regex("[^A-Za-z0-9._-]"), "-")

    private fun humanize(fileName: String): String = fileName
        .substringBeforeLast('.')
        .replace('_', ' ')
        .replace('-', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
        .replaceFirstChar { it.uppercase(Locale.FRANCE) }

    private fun estimatedRam(role: ModelRole, size: Long): Long {
        val minimum = if (role == ModelRole.CONVERSATION) 2_147_483_648L else 1_073_741_824L
        return (size * 2L).coerceAtLeast(minimum)
    }

    private fun String.encodePath(): String = split('/').joinToString("/") {
        URLEncoder.encode(it, "UTF-8").replace("+", "%20")
    }

    companion object {
        private const val KEY_CACHE = "models_json_2"
        private const val KEY_UPDATED_AT = "updated_at"
        private const val REFRESH_INTERVAL_MS = 6 * 60 * 60 * 1_000L
        private const val MAX_REPOSITORIES = 24
        private const val DISCOVERED_REPOSITORY_LIMIT = 12
        private const val AUTHOR_MODELS_URL =
            "https://huggingface.co/api/models?author=litert-community&limit=100&full=true"
        private val excludedTags = setOf(
            "image-text-to-text",
            "vlm",
            "multimodal",
            "audio",
            "automatic-speech-recognition",
            "embedding",
            "medical",
            "healthcare",
        )
        private val excludedFileMarkers = setOf(
            "gpu",
            "npu",
            "google_tensor",
            "qualcomm",
            "mediatek",
            "sm855",
            "sm865",
            "sm875",
            "sm885",
            "mt698",
            "mt699",
            "intel",
            "coreai",
            "web",
            "-vl",
            "_vl",
            "vision",
            "audio",
            "embedding",
            "mask",
            "tracker",
        )
    }
}
