package fr.minot.docs

import android.net.Uri
import fr.minot.memory.Vault
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

data class Doc(val id: Long, val name: String, val pages: Int, val size: Int)

/** Documents gardés d’une discussion à l’autre. Seul leur texte est conservé, chiffré. */
class Shelf(private val vault: Vault, private val scope: CoroutineScope, private val read: suspend (Uri) -> Loaded) {
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val mutable = MutableStateFlow<List<Doc>>(emptyList())
    val docs = mutable.asStateFlow()
    private val importing = MutableStateFlow(0)
    /** Nombre de fichiers en cours de lecture. */
    val reading = importing.asStateFlow()
    private val trouble = MutableStateFlow<String?>(null)
    val problem = trouble.asStateFlow()
    @Volatile var ready = false
        private set

    fun load() = scope.launch(disk) { open() }
    private fun open() {
        if (ready) return
        try { vault.read(FILE)?.let { mutable.value = decode(String(it)) }; ready = true }
        catch (_: Exception) { trouble.value = "La liste des documents est illisible pour le moment. Elle reste sur le téléphone." }
    }

    fun add(uris: List<Uri>) {
        val room = LIMIT - mutable.value.size - importing.value
        trouble.value = if (uris.size > room) "La bibliothèque contient $LIMIT documents au maximum." else null
        val accepted = uris.take(room.coerceAtLeast(0))
        importing.update { it + accepted.size }
        // Un fichier à la fois : plusieurs gros PDF ensemble satureraient la mémoire.
        scope.launch(disk) {
            val failed = mutableListOf<String>()
            for (uri in accepted) {
                try {
                    val file = read(uri)
                    val pages = if (file is Loaded.Text) file.pages else Pages(listOf((file as Loaded.Picture).text))
                    if (pages.pages.all { it.isBlank() }) throw java.io.IOException("Aucun texte trouvé dans ${file.name}.")
                    keep(file.name, pages)
                } catch (stop: CancellationException) { throw stop }
                  catch (e: Exception) { failed += e.message?.take(160) ?: "Un document n’a pas pu être lu." }
                  finally { importing.update { it - 1 } }
            }
            if (failed.isNotEmpty()) trouble.value = failed.distinct().joinToString("\n")
        }
    }
    private fun keep(name: String, pages: Pages) {
        open()
        check(ready) { "La bibliothèque est indisponible pour le moment." }
        val doc = Doc(maxOf(System.currentTimeMillis(), (mutable.value.maxOfOrNull { it.id } ?: 0) + 1), name, pages.pages.size, pages.pages.sumOf { it.length })
        vault.write("d-${doc.id}", pages.encode())
        // Le même fichier ajouté à nouveau remplace l’ancien.
        val old = mutable.value.filter { it.name == name }
        save(mutable.value - old.toSet() + doc)
        old.forEach { vault.delete("d-${it.id}") }
    }
    fun remove(doc: Doc) = scope.launch(disk) { save(mutable.value - doc); vault.delete("d-${doc.id}"); vault.delete("e-d-${doc.id}") }
    fun clearProblem() { trouble.value = null }
    suspend fun pages(doc: Doc): Pages? = withContext(disk) { runCatching { vault.read("d-${doc.id}") }.getOrNull()?.let(Pages::decode) }

    /** Ajoute la liste d’une sauvegarde. Les textes ont été restaurés avant elle. */
    fun merge(raw: String) { open(); if (ready) save((mutable.value + decode(raw).filter { vault.has("d-${it.id}") }).distinctBy { it.id }) }

    private fun save(items: List<Doc>) {
        vault.write(FILE, JSONArray(items.map { JSONObject().put("id", it.id).put("name", it.name).put("pages", it.pages).put("size", it.size) }).toString().toByteArray())
        mutable.value = items
    }
    private fun decode(raw: String) = JSONArray(raw).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).run { Doc(getLong("id"), getString("name"), getInt("pages"), getInt("size")) } } }
    companion object { internal const val FILE = "shelf"; const val LIMIT = 50 }
}
