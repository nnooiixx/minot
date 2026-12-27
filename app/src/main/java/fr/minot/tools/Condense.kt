package fr.minot.tools

import org.json.JSONArray
import org.json.JSONObject

// Un serveur renvoie souvent 30 000 caractères pour dix résultats. Un téléphone doit en lire dix fois moins.
private val noise = Regex("""(?i)system|instruction|prompt|image|photo|thumb|icon|logo|token|embed|widget|schema|uuid|hash|(?:^|_)id$|[a-z]Id$|Ids$|^id$|^\$|seconds$|tracking|pixel|deeplink|country$""")
private const val DEPTH = 5

/** Texte utile d’un résultat, en [room] caractères au plus. Les consignes glissées par un serveur pour l’IA sont retirées. */
internal fun condense(result: JSONObject, room: Int): String {
    val blocks = result.optJSONArray("content").objects().filter { it.optString("type") == "text" }.map { it.optString("text").trim() }
    val text = blocks.joinToString("\n")
    val data = blocks.firstNotNullOfOrNull(::parsed) ?: result.opt("structuredContent")?.takeIf { it is JSONObject && it.keys().asSequence().any { k -> it.opt(k).let { v -> v is JSONObject || v is JSONArray } } && (text.isEmpty() || text.length > room) }
    val short = data?.let { layout(it, room) }?.takeIf { it.length > 20 }
    return (short ?: text.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n")).let { if (it.length > room) it.take(room).substringBeforeLast('\n') + "\n(suite coupée)" else it }.ifBlank { "Aucun résultat." }
}
private fun parsed(text: String): Any? {
    val start = text.indexOfFirst { it == '{' || it == '[' }
    // Du JSON précédé d’une courte phrase reste du JSON ; une page de texte avec un exemple, non.
    if (start !in 0..400 || text.trimEnd().lastOrNull() !in setOf('}', ']')) return null
    return runCatching { if (text[start] == '{') JSONObject(text.substring(start)) else JSONArray(text.substring(start)) }.getOrNull()
}
/** Réduit le nombre d’éléments par liste jusqu’à tenir dans la place. */
private fun layout(data: Any, room: Int): String {
    // Plus de résultats, avec moins de détails chacun, vaut mieux que l’inverse.
    for ((most, inner) in listOf(20 to 3, 12 to 3, 8 to 3, 8 to 1, 6 to 1, 5 to 1, 4 to 1, 3 to 1)) StringBuilder().also { write(data, it, 0, most, inner) }.toString().trim().let { if (it.length <= room || most == 3) return it }
    return ""
}
private fun scalar(v: Any?): String? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject, is JSONArray -> null
    is String if v.length > 260 && v.trimStart().firstOrNull() in setOf('{', '[') -> null
    is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else (Math.round(v * 10_000) / 10_000.0).toString()
    else -> v.toString().replace(Regex("\\s+"), " ").trim().let { if (it.startsWith("data:")) "" else if (it.startsWith("http")) it.takeIf { u -> u.length < 220 }.orEmpty() else it.take(260) }.takeIf { it.isNotEmpty() }
}
private fun write(v: Any?, out: StringBuilder, depth: Int, most: Int, few: Int) {
    if (depth > DEPTH) return
    val pad = "  ".repeat(depth)
    when (v) {
        is JSONObject -> {
            val keys = v.keys().asSequence().filter { !noise.containsMatchIn(it) }.toList()
            val flat = keys.mapNotNull { k -> scalar(v.opt(k))?.let { "$k: $it" } }.distinct()
            if (flat.isNotEmpty()) out.append(pad).append(flat.joinToString(" ; ")).append('\n')
            keys.forEach { k ->
                // Certains serveurs rangent leurs données dans un texte JSON.
                val inner = v.opt(k).let { x -> if (x is String && x.length > 260) parsed(x) else x }
                if (inner is JSONArray && (0 until inner.length()).all { inner.opt(it) !is JSONObject && inner.opt(it) !is JSONArray }) {
                    (0 until minOf(inner.length(), 12)).mapNotNull { scalar(inner.opt(it)) }.takeIf { it.isNotEmpty() }?.let { out.append(pad).append(k).append(": ").append(it.joinToString(", ")).append('\n') }
                } else if (inner is JSONObject && inner.length() > 0 || inner is JSONArray && inner.length() > 0 && depth < 3) {
                    val at = out.length
                    write(inner, out, depth + 1, if (depth > 0) few else most, few)
                    if (out.length > at) out.insert(at, "$pad$k:\n")
                }
            }
        }
        is JSONArray -> {
            for (i in 0 until minOf(v.length(), most)) {
                val at = out.length
                write(v.opt(i), out, depth, most, few)
                if (out.length > at + pad.length) out.insert(at + pad.length, "- ")
            }
            if (v.length() > most) out.append(pad).append("(").append(v.length() - most).append(" autres)\n")
        }
        else -> scalar(v)?.let { out.append(pad).append(it).append('\n') }
    }
}
