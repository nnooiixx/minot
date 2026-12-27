package fr.minot.tools

import fr.minot.memory.Vault
import fr.minot.text.fold
import fr.minot.web.publicUrl
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Serveur public vérifié, utilisable sans compte. */
data class Ready(val id: String, val name: String, val hint: String, val about: String, val url: String, val example: String,
    /** Outils vérifiés en lecture seule, quand le serveur oublie de le dire. */ val reads: Set<String> = emptySet())
internal val READY = listOf(
    Ready("vols", "Vols", "Prix et horaires, par Kiwi.com", "billets d’avion, prix et horaires de vols", "https://mcp.kiwi.com", "Trouve-moi un vol Marseille Lisbonne le 14 février"),
    Ready("hotels", "Hôtels", "Prix par nuit, par trivago", "hôtels et hébergements, prix par nuit", "https://mcp.trivago.com/mcp", "Un hôtel à Rome du 3 au 5 mars pour deux"),
    Ready("data-gouv", "Données publiques", "Statistiques officielles, par data.gouv.fr", "statistiques et jeux de données publics français", "https://mcp.data.gouv.fr/mcp", "Quelles données publiques existent sur les accidents de la route ?"),
    Ready("github", "Projets GitHub", "Comprendre un projet, par DeepWiki", "questions sur un projet de code public hébergé sur GitHub", "https://mcp.deepwiki.com/mcp", "Dans google-ai-edge/LiteRT-LM, quels moteurs sont pris en charge ?", setOf("ask_wiki_question", "read_wiki_contents", "read_wiki_structure")),
)

/** Serveurs MCP de l’utilisateur. Adresses et jetons sont chiffrés dans le coffre et exclus des sauvegardes. */
class Connectors internal constructor(private val vault: Vault, private val scope: CoroutineScope, private val mcp: Mcp = Mcp(), private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)) {
    private val mutable = MutableStateFlow<List<Connector>>(emptyList())
    val list = mutable.asStateFlow()
    private val loading: Job = scope.launch(io) {
        val saved = runCatching { vault.read(FILE)?.let { JSONArray(String(it)).objects().map(::connectorFrom) } }.getOrNull().orEmpty()
        mutable.value = saved
    }
    suspend fun ready() = loading.join()

    /** Seules les lectures sont actives : écrire aux développeurs d’un service, par exemple, reste coupé. */
    suspend fun add(ready: Ready): Connector {
        val made = add(ready.url, "", ready.name, ready.about, ready.id)
        val tools = made.tools.map { if (it.name in ready.reads) it.copy(safe = true) else it }
        return made.copy(tools = tools, off = made.off + tools.filterNot { it.safe }.map { it.name }).also { fixed -> change(made.id) { fixed } }
    }
    /** Interroge le serveur avant de l’enregistrer : une adresse fausse n’est jamais gardée. */
    suspend fun add(url: String, token: String = "", name: String = "", about: String = "", id: String = ""): Connector {
        loading.join()
        val clean = url.trim().let { if ("://" in it) it else "https://$it" }
        if (publicUrl(clean) == null) throw McpFailure("Il faut une adresse HTTPS accessible depuis Internet, par exemple https://exemple.fr/mcp.")
        val key = token.trim().removePrefix("Bearer ").trim()
        if (key.length > 4000 || key.any { it.code !in 33..126 }) throw McpFailure("Ce jeton contient un caractère interdit.")
        val server = mcp.discover(clean, key)
        val known = mutable.value.firstOrNull { it.url == clean }
        val title = name.trim().take(40).ifEmpty { known?.name ?: server.name.ifEmpty { publicUrl(clean)!!.host.removePrefix("mcp.") } }
        val short = known?.id ?: id.ifEmpty { title.fold().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(24).ifEmpty { "serveur" } }.let { base ->
            generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { n -> n != PHONE && mutable.value.none { it.id == n } } }
        val purpose = about.trim().ifEmpty { known?.about?.ifEmpty { null } ?: (title + " : " + server.tools.take(5).joinToString(", ") { it.name.replace('_', ' ').replace('-', ' ') }) }
        val made = Connector(short, title, purpose.take(200), clean, key, server.tools, true, known?.off.orEmpty(), known?.trusted == true)
        save(mutable.value.filterNot { it.url == clean } + made)
        return made
    }
    fun change(id: String, edit: (Connector) -> Connector) = save(mutable.value.map { if (it.id == id) edit(it) else it })
    fun remove(id: String) { mutable.value.firstOrNull { it.id == id }?.let { mcp.forget(it.url) }; save(mutable.value.filterNot { it.id == id }) }

    /** [room] : place disponible pour le résultat. */
    internal suspend fun use(connector: Connector, tool: Tool, arguments: JSONObject, room: Int): Use {
        val input = readable(arguments)
        return try {
            val raw = mcp.call(connector.url, connector.token, tool.name, arguments)
            Use(connector.name, tool.name, input, withContext(Dispatchers.Default) { condense(raw, room) }, !raw.optBoolean("isError"))
        } catch (e: McpFailure) { Use(connector.name, tool.name, input, e.message.orEmpty(), false) }
    }
    private fun save(next: List<Connector>) {
        mutable.value = next
        scope.launch(io) { runCatching { vault.write(FILE, JSONArray(mutable.value.map { it.toJson() }).toString().toByteArray()) } }
    }
    private companion object { const val FILE = "connectors" }
}
