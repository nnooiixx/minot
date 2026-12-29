package fr.minot.memory

import fr.minot.text.fold
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** [learned] : compris au fil des discussions, sans demande explicite. */
data class Fact(val id: Long, val text: String, val learned: Boolean = false)

internal sealed interface MemoryOrder {
    data class Keep(val text: String) : MemoryOrder
    data class Forget(val text: String) : MemoryOrder
}

private val keep = Regex("""(?is)^(?:(?:groak|groac|croak|minot)[ ,]+)?(?:s'il te pla[iî]t[ ,]+)?(?:retiens|souviens-toi|souviens toi|n'oublie pas|note|mémorise|memorise|rappelle-toi)(?: bien)?(?: que | qu'|\s*:\s*)(.{3,240}?)[.! ]*$""")
private val forget = Regex("""(?is)^(?:(?:groak|groac|croak|minot)[ ,]+)?oublie(?: que | qu'|\s*:\s*| ce que je t'ai dit sur )(.{3,240}?)[.! ]*$""")
private val name = Regex("""(?:^|[.!,;] *)(?i:je m'appelle|appelle-moi|mon prénom est) ([\p{L}][\p{L}'’-]{1,30}(?: \p{Lu}[\p{L}'’-]{1,30})?)""")
private val habit = Regex("""(?is)^(je pr[ée]f[èe]re (?:que tu |des r[ée]ponses |les r[ée]ponses |qu'on ).{3,160}?|(?:r[ée]ponds|parle|tutoie|vouvoie)(?:-moi)? toujours .{3,160}?|(?:à partir de maintenant|désormais),? .{3,160}?)[.! ]*$""")

/** Seules des formulations explicites sont retenues. Une question ne l’est jamais. */
internal fun memoryOrder(message: String): MemoryOrder? {
    val text = message.trim().replace('’', '\'')
    if (text.endsWith("?")) return null
    forget.find(text)?.let { return MemoryOrder.Forget(it.groupValues[1].trim()) }
    keep.find(text)?.let { return MemoryOrder.Keep(it.groupValues[1].trim().replaceFirstChar(Char::uppercase)) }
    habit.find(text)?.let { return MemoryOrder.Keep(it.groupValues[1].trim().replaceFirstChar(Char::uppercase)) }
    name.find(text)?.let { return MemoryOrder.Keep("Prénom : " + it.groupValues[1].trim()) }
    return null
}

/** Le fait le plus proche, si au moins la moitié des mots utiles concordent. */
internal fun closest(facts: List<Fact>, wanted: String): Fact? {
    val terms = Regex("[a-z0-9]{3,}").findAll(wanted.fold()).map { it.value }.toSet() - setOf("que", "les", "des", "est", "suis", "mon", "mes", "une", "dans", "pour")
    if (terms.isEmpty()) return null
    return facts.map { fact -> fact to fact.text.fold().let { t -> terms.count { it in t } } }
        .filter { it.second * 2 >= terms.size }.maxByOrNull { it.second }?.first
}

class FactStore(private val vault: Vault, private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)) {
    private val mutable = MutableStateFlow<List<Fact>>(emptyList())
    val facts = mutable.asStateFlow()
    @Volatile private var readable = false

    val firstName: String? get() = mutable.value.firstOrNull { it.text.startsWith(NAME) }?.text?.removePrefix(NAME)

    fun load() = scope.launch(io) {
        try {
            val raw = vault.read(FILE)
            val saved = if (raw == null) emptyList() else JSONArray(String(raw)).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Fact(it.getLong("id"), it.getString("text"), it.optBoolean("learned")) } } }
            mutable.value = (saved + mutable.value).distinctBy { it.id }
            readable = true
        } catch (_: Exception) { readable = vault.keyLost }
    }

    fun add(text: String): Fact {
        val clean = text.trim().take(240)
        mutable.value.firstOrNull { it.text.fold() == clean.fold() }?.let { old -> return if (old.learned) old.copy(learned = false).also { asked -> set(mutable.value.map { if (it.id == old.id) asked else it }) } else old }
        val fact = Fact(maxOf(System.currentTimeMillis(), (mutable.value.maxOfOrNull { it.id } ?: 0L) + 1), clean)
        // Un seul prénom à la fois.
        val kept = if (clean.startsWith("Prénom : ")) mutable.value.filterNot { it.text.startsWith("Prénom : ") } else mutable.value
        val asked = (kept.filterNot { it.learned } + fact).takeLast(MAX)
        set(kept.filter { it.learned } + asked)
        return fact
    }
    /** Ajoute ce que Groak a compris. Renvoie vrai si quelque chose a changé. */
    fun learn(texts: List<String>): Boolean {
        val next = merged(mutable.value, texts, System.currentTimeMillis(), LEARNED)
        return (next != mutable.value).also { if (it) set(next) }
    }
    fun forgetLearned() = set(mutable.value.filterNot { it.learned })
    fun edit(id: Long, text: String) = set(mutable.value.map { if (it.id == id) it.copy(text = text.trim().take(240)) else it }.filter { it.text.isNotEmpty() })
    fun remove(id: Long) = set(mutable.value.filterNot { it.id == id })
    fun clear() = set(emptyList())

    private fun set(list: List<Fact>) {
        mutable.value = list
        scope.launch(io) {
            if (!readable) return@launch
            runCatching { vault.write(FILE, JSONArray(mutable.value.map { JSONObject().put("id", it.id).put("text", it.text).put("learned", it.learned) }).toString().toByteArray()) }
        }
    }
    private companion object { const val NAME = "Prénom : "; const val FILE = "facts"; const val MAX = 40; const val LEARNED = 60 }
}

/** Jetons facultatifs (Hugging Face, Brave). Chiffrés comme le reste, jamais affichés en entier. */
class Secrets(private val vault: Vault) {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun get(name: String): String? = cache.getOrPut(name) {
        runCatching { vault.read("s-$name")?.let { String(it) } }.getOrNull().orEmpty()
    }.takeIf { it.isNotBlank() }
    fun set(name: String, value: String) {
        val clean = value.trim()
        require(clean.length <= 300 && clean.none { it.isWhitespace() || it.code !in 33..126 }) { "Jeton invalide" }
        if (clean.isEmpty()) vault.delete("s-$name") else vault.write("s-$name", clean.toByteArray())
        cache[name] = clean
    }
    companion object { const val HUGGING_FACE = "hf"; const val BRAVE = "brave" }
}
