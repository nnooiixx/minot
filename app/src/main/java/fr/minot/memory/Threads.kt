package fr.minot.memory

import fr.minot.text.fold
import fr.minot.web.Source
import org.json.JSONArray
import org.json.JSONObject

enum class Kind { IMAGE, DOCUMENT }

/** Le contenu (image ou texte complet) est dans le coffre, sous [key]. [text] garde le texte lu dans une image. */
data class Attachment(val kind: Kind, val key: String, val name: String, val pages: Int = 0, val text: String = "")

data class ChatMessage(
    val id: Long, val text: String, val fromUser: Boolean,
    val web: Boolean = false, val sources: List<Source> = emptyList(),
    val notice: String? = null,
    val files: List<Attachment> = emptyList(),
    /** Ce que Groak a retenu ou oublié à la demande de ce message. */
    val memo: String? = null,
    /** Raisonnement écrit avant la réponse, s’il a été demandé. */
    val thought: String? = null,
    /** Prévisions affichées sous forme de carte, voir web/Weather.kt. */
    val card: String? = null,
    /** Demande traitée par une recherche approfondie. */
    val quest: Boolean = false,
    /** Outils utilisés pour répondre. */
    val uses: List<fr.minot.tools.Use> = emptyList(),
    /** Réponses proposées à une question posée par Groak. */
    val choices: List<String> = emptyList(),
)

data class ThreadData(
    val id: Long, val messages: List<ChatMessage>,
    val private: Boolean = false,
    val summary: String = "",
    /** Dernier message couvert par le résumé. */
    val summarized: Long = 0L,
    val updated: Long = 0L,
    /** Nom choisi par l’utilisateur. */
    val name: String = "",
    val pinned: Boolean = false,
    /** Dernier message relu pour apprendre à connaître l’utilisateur. */
    val learned: Long = 0L,
) {
    val title get() = name.ifBlank { null } ?: messages.firstOrNull()?.text?.trim()?.replace('\n', ' ')?.take(72).orEmpty()
}

internal fun ThreadData.toJson(): String = JSONObject()
    .put("v", 1).put("id", id).put("summary", summary).put("summarized", summarized).put("updated", updated).put("name", name).put("pinned", pinned).put("learned", learned)
    .put("messages", JSONArray().apply {
        messages.forEach { m ->
            put(JSONObject().put("id", m.id).put("text", m.text).put("user", m.fromUser).put("web", m.web)
                .put("notice", m.notice).put("memo", m.memo).put("thought", m.thought).put("card", m.card).put("quest", m.quest).put("choices", JSONArray(m.choices))
                .put("uses", JSONArray(m.uses.map { u -> JSONObject().put("connector", u.connector).put("tool", u.tool).put("input", u.input).put("output", u.output.take(4000)).put("ok", u.ok).put("private", u.private) }))
                .put("sources", JSONArray().apply { m.sources.forEach { s ->
                    put(JSONObject().put("title", s.title).put("url", s.url).put("excerpt", s.excerpt).put("date", s.date).put("icon", s.icon))
                } })
                .put("files", JSONArray().apply { m.files.forEach { f ->
                    put(JSONObject().put("kind", f.kind.name).put("key", f.key).put("name", f.name).put("pages", f.pages).put("text", f.text))
                } }))
        }
    }).toString()

private fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
private fun JSONObject.textOrNull(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

internal fun threadFromJson(raw: String): ThreadData {
    val root = JSONObject(raw)
    return ThreadData(
        id = root.getLong("id"), summary = root.optString("summary"), summarized = root.optLong("summarized"), updated = root.optLong("updated"), name = root.optString("name"), pinned = root.optBoolean("pinned"), learned = root.optLong("learned"),
        messages = root.getJSONArray("messages").objects().map { m ->
            ChatMessage(m.getLong("id"), m.getString("text"), m.getBoolean("user"), m.optBoolean("web"),
                m.optJSONArray("sources").objects().map { Source(it.getString("title"), it.getString("url"), it.getString("excerpt"), it.textOrNull("date"), it.textOrNull("icon")) },
                m.textOrNull("notice"),
                m.optJSONArray("files").objects().mapNotNull { f ->
                    Kind.entries.firstOrNull { it.name == f.optString("kind") }?.let { Attachment(it, f.getString("key"), f.getString("name"), f.optInt("pages"), f.optString("text")) }
                },
                m.textOrNull("memo"), m.textOrNull("thought"), m.textOrNull("card"), m.optBoolean("quest"),
                m.optJSONArray("uses").objects().map { u -> fr.minot.tools.Use(u.optString("connector"), u.optString("tool"), u.optString("input"), u.optString("output"), u.optBoolean("ok"), u.optBoolean("private")) },
                m.optJSONArray("choices")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty())
        },
    )
}

data class Hit(val thread: ThreadData, val message: Long?, val snippet: String)

/** Tous les mots doivent apparaître dans la discussion, sans tenir compte des accents ni des majuscules. */
internal fun search(threads: List<ThreadData>, query: String): List<Hit> {
    val terms = query.fold().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (terms.isEmpty()) return emptyList()
    return threads.mapNotNull { thread ->
        val texts = thread.messages.map { it.id to (it.text + " " + it.files.joinToString(" ") { f -> f.name }) }
        val whole = (thread.name + " " + texts.joinToString(" ") { it.second } + " " + thread.summary).fold()
        if (terms.any { it !in whole }) return@mapNotNull null
        val best = texts.maxByOrNull { (_, text) -> text.fold().let { t -> terms.count { it in t } } } ?: return@mapNotNull null
        Hit(thread, best.first, snippet(best.second, terms))
    }.sortedByDescending { it.thread.updated }
}

internal fun snippet(text: String, terms: List<String>, size: Int = 90): String {
    val flat = text.replace(Regex("\\s+"), " ").trim()
    val words = flat.split(' ')
    val first = words.indexOfFirst { word -> val w = word.fold(); terms.any { it in w } }.coerceAtLeast(0)
    val start = (first - 4).coerceAtLeast(0)
    val cut = words.drop(start).joinToString(" ")
    return (if (start > 0) "… " else "") + cut.take(size).trim() + if (cut.length > size) "…" else ""
}
