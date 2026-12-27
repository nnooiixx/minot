package fr.minot.ai

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

class ModelCatalogRepository(context: Context, private val ram: Long = Long.MAX_VALUE, private val soc: String? = deviceSoc(),
    private val arm64: Boolean = "arm64-v8a" in android.os.Build.SUPPORTED_64_BIT_ABIS) {
    private val preferences = context.getSharedPreferences("minot_model_catalog", Context.MODE_PRIVATE)
    private val mutableModels = MutableStateFlow(loadCachedModels().let { cached -> cached + MinotModelCatalog.seed.filter { s -> cached.none { it.id == s.id } } }.usable())
    private var lastRefresh = preferences.getLong(KEY_UPDATED_AT, 0L).takeIf { preferences.contains(KEY_CACHE) } ?: 0L

    val updatedAt: Long get() = lastRefresh
    val models: StateFlow<List<AiModel>> = mutableModels.asStateFlow()

    /** Relit les fiches publiques. [keep] : modèles présents sur le téléphone, jamais retirés de la liste. */
    suspend fun refresh(force: Boolean = false, keep: (AiModel) -> Boolean = { false }): CatalogRefreshResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && lastRefresh > 0L && now - lastRefresh in 0 until REFRESH_INTERVAL_MS) {
            return@withContext CatalogRefreshResult(mutableModels.value.size, lastRefresh)
        }
        val listed = listOf(async { fetchList("$AUTHOR_MODELS_URL&sort=createdAt&direction=-1") }, async { fetchList("$AUTHOR_MODELS_URL&sort=downloads&direction=-1") })
        val french = async { fetchList(FRENCH_WHISPER_URL) }
        val chats = listed.awaitAll().filterNotNull()
        val origins = java.util.concurrent.ConcurrentHashMap<String, String>()
        val found = HubSheet.chats(JSONArray().apply { chats.forEach { list -> for (i in 0 until list.length()) put(list.opt(i)) } }).take(DISCOVERED_REPOSITORY_LIMIT)
        found.forEach { repo -> HubSheet.base(repo)?.let { origins[repo.optString("id")] = it } }
        val ears = french.await()?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) } }.orEmpty()
            .filter { repo -> Regex("(?i)[-_](fr|french)(?=[-_.]|$)").containsMatchIn(repo.optString("id")) && HubSheet.files(repo).any { it == FRENCH_FILE } }.sortedByDescending { it.optString("createdAt") }.take(2).map { it.optString("id") }
        val wanted = listOf(MinotModelCatalog.WHISPER_REPO to ModelRole.TRANSCRIPTION) + (listOf(MinotModelCatalog.FRENCH_WHISPER) + ears).distinct().map { it to ModelRole.TRANSCRIPTION } +
            (MinotModelCatalog.conversationRepoIds + found.map { it.optString("id") }).distinct().map { it to ModelRole.CONVERSATION }
        val gate = Semaphore(6)
        val sheets = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
        val parsed = wanted.map { (repoId, role) -> async {
            val repository = gate.withPermit { fetchRepository(repoId) } ?: return@async repoId to null
            val models = parseRepository(repository, repoId, role)
            val origin = origins[repoId] ?: repository.optJSONObject("cardData")?.opt("base_model")?.let { if (it is JSONArray) it.optString(0) else it.toString() }?.takeIf { '/' in it }
            // La fiche du modèle d’origine donne l’âge, la taille réelle et les langues.
            val sheet = if (role == ModelRole.CONVERSATION && models.isNotEmpty() && origin != null) sheets[origin] ?: gate.withPermit { fetchText("https://huggingface.co/api/models/${origin.encodePath()}?${HubSheet.baseFields}") }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }?.also { sheets[origin] = it } else null
            repoId to models.map { model -> if (sheet != null) HubSheet.enrich(model, sheet) else model }
        } }.awaitAll()
        val failures = parsed.filter { it.second == null }.map { it.first }.toSet()
        val fresh = parsed.flatMap { it.second.orEmpty() }.filter { it.id in seedIds || it.recommendedRamBytes <= ram }
        if (fresh.isNotEmpty()) {
            // Un modèle installé reste dans la liste même si son dépôt disparaît ou ne répond pas.
            val old = mutableModels.value.filter { m -> m.id !in seedIds && (keep(m) || m.repoId in failures || chats.isEmpty() && m.role == ModelRole.CONVERSATION) }
            val merged = (old + MinotModelCatalog.seed + fresh)
                .groupBy { it.id }
                .map { (_, models) -> models.last() }
                .groupBy { "${it.role.name}:${it.sha256}" }
                .flatMap { (_, models) -> (listOf(models.firstOrNull { it.id in seedIds } ?: models.first()) + models.filter(keep)).distinctBy { it.id } }
                .let(::share)
                .sortedWith(compareBy({ it.role.name }, { it.name.lowercase(Locale.FRANCE) }))
            mutableModels.value = merged.usable()
            cacheModels(merged)
            lastRefresh = now
            preferences.edit { putLong(KEY_UPDATED_AT, now) }
        }
        CatalogRefreshResult(
            modelCount = mutableModels.value.size,
            updatedAt = lastRefresh,
            error = if (failures.isEmpty() && chats.size == 2) null else "Certaines sources Hugging Face n’ont pas répondu",
        )
    }

    /** Les versions 128k viennent d’un autre dépôt mais du même modèle : elles en reprennent la fiche. */
    private fun share(all: List<AiModel>) = all.map { m ->
        val twin = if (m.long && m.role == ModelRole.CONVERSATION) all.firstOrNull { it.id == m.id.removeSuffix("-128k") } else null
        if (twin == null) m else m.copy(billions = twin.billions, born = twin.born, fans = twin.fans, french = twin.french)
    }

    /** Les paquets NPU ne sont proposés que sur la puce pour laquelle ils ont été compilés, et le moteur long que sur ARM 64 bits. */
    private fun List<AiModel>.usable() = filter { (it.soc == null || it.soc == soc) && (arm64 || !it.long) }

    private fun fetchList(url: String): JSONArray? = fetchText(url)?.let { runCatching { JSONArray(it) }.getOrNull() }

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
        val chosen = if (role == ModelRole.CONVERSATION) bestFiles(files, repository) else null
        val official = repoId == MinotModelCatalog.WHISPER_REPO
        return files.mapNotNull { file ->
            val fileName = file.optString("rfilename")
            val seed = MinotModelCatalog.seed.firstOrNull {
                it.repoId == repoId && it.url.substringAfter("/resolve/main/") == fileName
            }
            if (seed == null && !(chosen?.contains(fileName) ?: if (official) fileName.startsWith("ggml-") && fileName.endsWith(".bin") && ".en" !in fileName else fileName == FRENCH_FILE)) {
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
                name = if (official) humanize(fileName.removePrefix("ggml-")).let { "Whisper $it" } else HubSheet.title(repoId, fileName),
                fileName = fileName,
                url = url,
                sizeBytes = size,
                sha256 = sha256,
                description = if (role == ModelRole.TRANSCRIPTION) {
                    "Version de Whisper trouvée automatiquement sur Hugging Face."
                } else {
                    "Modèle trouvé automatiquement sur Hugging Face. Lance un essai dans le détecteur pour vérifier qu’il marche chez toi."
                },
                role = role,
                format = if (role == ModelRole.TRANSCRIPTION) "GGML · Whisper.cpp" else "LiteRT-LM · GPU / CPU",
                source = repoId,
                badge = if (official) null else "COMMUNAUTÉ",
                repoId = repoId,
                recommendedRamBytes = estimatedRam(role, size),
                experimental = role == ModelRole.CONVERSATION,
                vision = role == ModelRole.CONVERSATION && HubSheet.sees(repository, fileName),
                french = if (role == ModelRole.TRANSCRIPTION && !official) true else null,
                gated = repository.has("gated") && repository.opt("gated") != false,
            )
        }.distinctBy { it.sha256 }
    }

    /** Un fichier par usage (texte, images) : compressé sur 4 bits si le modèle est gros, sur 8 bits sinon. */
    private fun bestFiles(files: List<JSONObject>, repository: JSONObject): Set<String> = files.map { it.optString("rfilename") to (it.optJSONObject("lfs")?.optLong("size") ?: it.optLong("size")) }
        .filter { (name, size) -> HubSheet.usable(name) && size > 0 }.groupBy { (name, _) -> HubSheet.sees(repository, name) }.filterKeys { sees -> MinotModelCatalog.seed.none { it.repoId == repository.optString("id") && it.soc == null && it.vision == sees } }.values.mapNotNull { group ->
            val four = group.filter { Regex("(?i)int4|q4|wi4").containsMatchIn(it.first) }.minByOrNull { it.second }
            val eight = group.filter { Regex("(?i)int8|q8|wi8|_i8").containsMatchIn(it.first) }.minByOrNull { it.second }
            (if (four != null && (four.second > 900_000_000L || eight == null)) four else eight ?: group.minByOrNull { it.second })?.first
        }.toSet()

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
                    .put("gated", model.gated)
                    .put("billions", model.billions)
                    .put("born", model.born)
                    .put("fans", model.fans)
                    .put("french", model.french),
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
                    billions = item.optDouble("billions", 0.0),
                    born = item.optLong("born"),
                    fans = item.optLong("fans"),
                    french = if (item.isNull("french")) null else item.optBoolean("french"),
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

    private fun JSONObject.nullableString(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun dynamicId(repoId: String, fileName: String): String =
        "hf-" + "$repoId/$fileName".replace(Regex("[^A-Za-z0-9._-]"), "-")

    private fun humanize(fileName: String): String = fileName
        .substringBeforeLast('.')
        .replace('_', ' ')
        .replace('-', ' ')
        .replace(Regex("\\s+"), " ")
        .replace(Regex(" q(\\d) \\d$"), " Q$1")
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
        private const val DISCOVERED_REPOSITORY_LIMIT = 40
        private const val FRENCH_FILE = "ggml-model-q5_0.bin"
        private val seedIds = MinotModelCatalog.seed.mapTo(mutableSetOf()) { it.id }
        private val AUTHOR_MODELS_URL = "https://huggingface.co/api/models?author=litert-community&limit=100" + HubSheet.fields
        private val FRENCH_WHISPER_URL = "https://huggingface.co/api/models?author=bofenghuang&search=whisper&limit=30" + HubSheet.fields
    }
}
