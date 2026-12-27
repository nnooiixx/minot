package fr.minot.ai

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Lecture des fiches publiques de Hugging Face : quels dépôts sont des modèles de discussion, et lequel de leurs fichiers convient. */
internal object HubSheet {
    /** Champs demandés dans la liste. Sans eux, la réponse pèse plusieurs mégaoctets. */
    val fields = listOf("siblings", "tags", "downloads", "createdAt", "pipeline_tag", "gated", "baseModels").joinToString("") { "&expand[]=$it" }
    val baseFields = listOf("safetensors", "cardData", "createdAt", "downloads", "tags").joinToString("&") { "expand[]=$it" }

    private val tasks = setOf("", "text-generation", "image-text-to-text", "any-to-any")
    private val special = Regex("(?i)guard|shield|coder|[-_]code|medgemma|biomed|medical|translat|-mt\\d|[-_]jp\\b|japan|function|embed|reward|classif|tts|ocr|asr|audio|speech|transcri|rerank|[-_]base\\b|extract|summar|proofread|flux|image|think|reason|[-_]r1\\b|math|npu|lora")
    private val foreign = Regex("(?i)gpu|npu|tensor|qualcomm|mediatek|snapdragon|exynos|sm\\d{4}|mt\\d{4}|intel|coreai|mac|web|embedding|mask|tracker|audio|draft|fp32|f32_|int2|_q2|_fix|think")

    private fun JSONObject.strings(key: String) = optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } }.orEmpty()
    fun files(repo: JSONObject): List<String> = repo.optJSONArray("siblings")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("rfilename") } }.orEmpty()

    /** Dépôts de discussion généralistes, du plus récent au plus ancien, sans ceux qui dépassent toute mémoire de téléphone. */
    fun chats(list: JSONArray): List<JSONObject> = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { repo ->
        val id = repo.optString("id")
        val task = if (repo.isNull("pipeline_tag")) "" else repo.optString("pipeline_tag")
        id.startsWith("litert-community/") && task in tasks && !special.containsMatchIn(id.substringAfter('/')) &&
            (repo.isNull("gated") || repo.opt("gated") == false) && files(repo).any(::usable) && Detector.billions(id) <= 16
    }.distinctBy { it.optString("id") }.sortedByDescending { it.optString("createdAt") }

    fun usable(file: String) = file.endsWith(".litertlm") && !foreign.containsMatchIn(file)
    fun sees(repo: JSONObject, file: String) = repo.optString("pipeline_tag") == "image-text-to-text" || Regex("(?i)[-_]vl[-_.]|vision").containsMatchIn(file)
    fun base(repo: JSONObject): String? = repo.optJSONObject("baseModels")?.optJSONArray("models")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
    fun time(text: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(text)?.time
    }.getOrNull() ?: 0L

    /** Complète un modèle avec la fiche du modèle d’origine : ses paramètres, sa date, ses langues, sa popularité. */
    fun enrich(model: AiModel, base: JSONObject): AiModel {
        val card = base.optJSONObject("cardData")
        val spoken = card?.opt("language")?.let { if (it is JSONArray) card.strings("language") else listOf(it.toString()) }.orEmpty().map { it.lowercase() }
        return model.copy(
            billions = base.optJSONObject("safetensors")?.optLong("total")?.takeIf { it > 0 }?.let { it / 1e9 } ?: model.billions,
            born = time(base.optString("createdAt")).takeIf { it > 0 } ?: model.born,
            fans = base.optLong("downloads").takeIf { it > 0 } ?: model.fans,
            french = when { spoken.any { it == "fr" || it == "fra" || it == "french" || it == "multilingual" } -> true; spoken.isEmpty() -> model.french
                // Beaucoup de fiches n’annoncent que l’anglais et le chinois : ces modèles répondent souvent à côté en français.
                else -> false },
        )
    }

    /** Nom lisible, tiré du dépôt : beaucoup de fichiers s’appellent « model ». */
    fun title(repo: String, file: String): String = repo.substringAfter('/').replace(Regex("(?i)[-_](litert[-_]?lm|litert|it|instruct|gguf)(?=[-_]|$)"), "").replace(Regex("[-_]\\d{4}$"), "").replace(Regex("[-_]+"), " ").trim().replaceFirstChar { it.uppercase(Locale.FRANCE) } +
        if (Regex("(?i)[-_]vl[-_.]").containsMatchIn(file) && !repo.contains("vl", true)) " Vision" else ""
}
