package fr.minot.memory

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

data class Library(val threads: List<ThreadData> = emptyList(), val ready: Boolean = false, val problem: String? = null)

/** Discussions conservées dans le coffre. Une discussion privée ne passe que par la mémoire vive. */
class History(private val vault: Vault, private val scope: CoroutineScope, io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)) {
    private val disk = io
    private val mutable = MutableStateFlow(Library())
    val library = mutable.asStateFlow()
    private val volatile = ConcurrentHashMap<String, ByteArray>()
    private val removed = ConcurrentHashMap.newKeySet<Long>()
    private var last = 0L

    /** Identifiants croissants et uniques, y compris d’un lancement à l’autre. */
    @Synchronized fun nextId(): Long { last = maxOf(last + 1, System.currentTimeMillis()); return last }

    fun load() = scope.launch(disk) {
        var unreadable = 0
        val threads = try {
            vault.names("t-").mapNotNull { name ->
                try { vault.read(name)?.let { threadFromJson(String(it)) } } catch (_: Exception) { unreadable++; null }
            }
        } catch (_: Exception) { unreadable++; emptyList() }
        if (unreadable == 0) runCatching { sweep(threads) }
        mutable.update { now ->
            val known = now.threads.map { it.id }.toSet()
            Library((now.threads + threads.filter { it.id !in known && it.id !in removed }).sortedByDescending { it.updated }, true,
                when {
                    unreadable == 0 -> null
                    vault.keyLost -> "La clé du téléphone a changé. $unreadable ancienne(s) discussion(s) ne peuvent plus être lues."
                    else -> "$unreadable discussion(s) illisible(s) pour le moment. Elles restent sur le téléphone."
                })
        }
    }

    /** Efface les pièces jointes qu’aucune discussion n’utilise, par exemple après un arrêt brutal. */
    private fun sweep(threads: List<ThreadData>) {
        val used = threads.flatMap { t -> t.messages.flatMap { m -> m.files.map { it.key } } }.toSet()
        val recent = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        vault.names("b-").filter { it !in used && (it.removePrefix("b-").toLongOrNull() ?: Long.MAX_VALUE) < recent }.forEach(vault::delete)
    }

    fun save(thread: ThreadData) {
        if (thread.private || thread.messages.isEmpty() || thread.id in removed) return
        mutable.update { lib -> lib.copy(threads = (listOf(thread) + lib.threads.filterNot { it.id == thread.id }).sortedByDescending { it.updated }) }
        scope.launch(disk) {
            if (thread.id in removed) return@launch
            runCatching { vault.write("t-${thread.id}", thread.toJson().toByteArray()) }
                .onFailure { mutable.update { lib -> lib.copy(problem = "La dernière discussion n’a pas pu être enregistrée. Vérifie l’espace libre.") } }
        }
    }

    fun delete(thread: ThreadData) {
        removed += thread.id
        mutable.update { lib -> lib.copy(threads = lib.threads.filterNot { it.id == thread.id }) }
        val keys = thread.messages.flatMap { m -> m.files.map { it.key } }
        keys.forEach(volatile::remove)
        if (!thread.private) scope.launch(disk) { vault.delete("t-${thread.id}"); vault.delete("e-t-${thread.id}"); keys.forEach { vault.delete(it); vault.delete("e-f-$it") } }
    }

    /** Reprend une discussion d’une sauvegarde, sauf si celle du téléphone est plus récente. */
    fun restore(thread: ThreadData): Boolean {
        if (thread.messages.isEmpty() || library.value.threads.any { it.id == thread.id && it.updated >= thread.updated }) return false
        removed -= thread.id
        save(thread)
        return true
    }

    fun deleteAll() { library.value.threads.forEach(::delete) }

    suspend fun store(content: ByteArray, private: Boolean): String {
        val key = "b-${nextId()}"
        if (private) volatile[key] = content else withContext(disk) { vault.write(key, content) }
        return key
    }
    suspend fun fetch(key: String): ByteArray? = volatile[key] ?: withContext(disk) { runCatching { vault.read(key) }.getOrNull() }
    fun drop(key: String) { if (volatile.remove(key) == null) scope.launch(disk) { vault.delete(key) } }
}
