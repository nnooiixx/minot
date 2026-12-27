package fr.minot.tools

import fr.minot.web.publicUrl
import fr.minot.web.reachable
import fr.minot.web.why
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Échec expliqué à l’utilisateur tel quel. */
internal class McpFailure(message: String, val code: Int = 0) : IOException(message)
internal class McpReply(val code: Int, val session: String?, val body: JSONObject?)
/** Envoi d’un message JSON-RPC. Remplacé dans les tests. */
internal fun interface McpWire { suspend fun send(url: String, headers: Map<String, String>, body: JSONObject): McpReply }
internal class McpServer(val name: String, val about: String, val tools: List<Tool>)

/**
 * Client MCP en « Streamable HTTP ». La poignée de main `initialize` (versions 2025) est essayée d’abord,
 * puis le mode sans session de la version 2026-07-28. Aucune capacité n’est offerte au serveur : il ne peut rien demander au téléphone.
 */
internal class Mcp(private val wire: McpWire = HttpWire()) {
    private class Session(val id: String?, val version: String, val modern: Boolean, val about: JSONObject?)
    private val sessions = java.util.concurrent.ConcurrentHashMap<String, Session>()
    private var number = 0

    suspend fun discover(url: String, token: String): McpServer {
        sessions.remove(url)
        val session = session(url, token)
        val tools = mutableListOf<Tool>()
        var cursor: String? = null
        // Un serveur peut découper sa liste. Cinq pages suffisent et évitent une boucle sans fin.
        for (page in 0 until 5) {
            val result = request(url, token, session, "tools/list", JSONObject().apply { cursor?.let { put("cursor", it) } })
            tools += result.optJSONArray("tools").objects().mapNotNull(::toolFrom)
            cursor = result.optString("nextCursor").takeIf { it.isNotEmpty() && !result.isNull("nextCursor") } ?: break
        }
        if (tools.isEmpty()) throw McpFailure("Ce serveur ne propose aucun outil.")
        val info = session.about?.optJSONObject("serverInfo")
        return McpServer(info?.let { i -> i.optString("title").ifBlank { i.optString("name") } }.orEmpty().take(40), session.about?.optString("instructions").orEmpty(), tools.take(80))
    }

    suspend fun call(url: String, token: String, tool: String, arguments: JSONObject): JSONObject {
        val params = JSONObject().put("name", tool).put("arguments", arguments)
        val known = sessions[url]
        return try { request(url, token, known ?: session(url, token), "tools/call", params) }
        catch (e: McpFailure) {
            // Session oubliée par le serveur : la norme demande d’en ouvrir une autre.
            if (known == null || e.code !in listOf(400, 404)) throw e
            sessions.remove(url)
            request(url, token, session(url, token), "tools/call", params)
        }
    }
    fun forget(url: String) { sessions.remove(url) }

    private suspend fun session(url: String, token: String): Session {
        val me = JSONObject().put("name", "Groak").put("version", fr.minot.BuildConfig.VERSION_NAME)
        val hello = JSONObject().put("jsonrpc", "2.0").put("id", ++number).put("method", "initialize")
            .put("params", JSONObject().put("protocolVersion", LEGACY).put("capabilities", JSONObject()).put("clientInfo", me))
        val reply = wire.send(url, auth(token), hello)
        val result = reply.body?.optJSONObject("result")
        val session = if (reply.code in 200..299 && result != null) Session(reply.session, result.optString("protocolVersion", LEGACY), false, result)
            else if (reply.code in listOf(400, 404) && reply.body?.has("error") == true) Session(null, MODERN, true, null)
            else throw refused(reply)
        if (!session.modern) runCatching { wire.send(url, auth(token) + head(session), JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized")) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        sessions[url] = session
        return session
    }
    private suspend fun request(url: String, token: String, session: Session, method: String, params: JSONObject): JSONObject {
        val headers = auth(token) + head(session) + if (session.modern) mapOf("Mcp-Method" to method) + (params.optString("name").takeIf { it.isNotEmpty() }?.let { mapOf("Mcp-Name" to it) } ?: emptyMap()) else emptyMap()
        val asked = if (!session.modern) params else JSONObject(params.toString()).put("_meta", JSONObject().put("io.modelcontextprotocol/protocolVersion", MODERN)
            .put("io.modelcontextprotocol/clientInfo", JSONObject().put("name", "Groak").put("version", fr.minot.BuildConfig.VERSION_NAME)).put("io.modelcontextprotocol/clientCapabilities", JSONObject()))
        val reply = wire.send(url, headers, JSONObject().put("jsonrpc", "2.0").put("id", ++number).put("method", method).put("params", asked))
        reply.body?.optJSONObject("error")?.takeIf { reply.code in 200..299 }?.let { throw McpFailure("Le serveur répond : " + it.optString("message", "erreur").take(200)) }
        return reply.body?.optJSONObject("result")?.takeIf { reply.code in 200..299 } ?: throw refused(reply)
    }
    private fun head(s: Session) = buildMap { put("MCP-Protocol-Version", s.version); s.id?.let { put("Mcp-Session-Id", it) } }
    private fun auth(token: String) = if (token.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $token")
    private fun refused(r: McpReply) = McpFailure(when (r.code) {
        401, 403 -> "Ce serveur refuse l’accès. Il demande un jeton, ou une connexion par compte que Groak ne sait pas encore faire."
        404, 405 -> "Aucun serveur MCP à cette adresse. Elle se termine souvent par /mcp."
        429 -> "Ce serveur a reçu trop de demandes. Réessaie plus tard."
        in 500..599 -> "Ce serveur est en panne (erreur ${r.code})."
        else -> r.body?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let { "Le serveur répond : " + it.take(200) } ?: "Réponse inattendue du serveur (${r.code})."
    }, r.code)
    private companion object { const val LEGACY = "2025-06-18"; const val MODERN = "2026-07-28" }
}

private val sentence = Regex("""(?<=[.!?])\s+""")
internal fun toolFrom(o: JSONObject): Tool? {
    val name = o.optString("name").takeIf { it.isNotBlank() && it.length <= 128 } ?: return null
    val schema = o.optJSONObject("inputSchema")
    val required = schema?.optJSONArray("required").let { a -> if (a == null) emptySet() else (0 until a.length()).map(a::optString).toSet() }
    val fields = schema?.optJSONObject("properties")
    // La première phrase dit à quoi sert l’outil. Le reste s’adresse à de plus grands modèles.
    val about = o.optString("description").lines().filterNot { it.startsWith("#") }.joinToString(" ").replace(Regex("\\s+"), " ").trim().split(sentence).fold("") { a, s -> if (a.length > 40) a else "$a $s" }.trim()
    return Tool(name, about.take(240).ifEmpty { o.optString("title") }, fields?.keys()?.asSequence()?.mapNotNull { key ->
        fields.optJSONObject(key)?.let { Param(key, kind(it), it.optString("description").replace(Regex("\\s+"), " ").trim().take(160), key in required) }
    }?.toList().orEmpty().take(40), o.optJSONObject("annotations")?.optBoolean("readOnlyHint") == true)
}
private fun kind(s: JSONObject): String {
    s.optJSONArray("enum")?.let { e -> return (0 until minOf(e.length(), 10)).joinToString(" ou ") { "\"${e.opt(it)}\"" } }
    val type = s.optString("type").ifEmpty { null }?.takeUnless { it.startsWith("[") } ?: s.optJSONArray("type")?.let { a -> (0 until a.length()).map(a::optString).firstOrNull { it != "null" } }
        ?: listOf("anyOf", "oneOf").firstNotNullOfOrNull { k -> s.optJSONArray(k).objects().firstOrNull { it.optString("type") != "null" }?.let { return kind(it) } }
    return when (type) { "integer", "number" -> "nombre"; "boolean" -> "true ou false"; "array" -> "liste"; "object" -> "objet"; else -> "texte" }
}

/** Lit la réponse sans attendre la fin du flux : certains serveurs le laissent ouvert. */
internal fun readReply(source: BufferedSource, stream: Boolean, id: Int, limit: Long = 3_000_000): JSONObject? {
    if (!stream) return source.readBounded(limit).takeIf { it.isNotBlank() }?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }
    val data = StringBuilder()
    var read = 0L
    while (true) {
        val line = source.readUtf8Line()
        if (line != null) { read += line.length; if (read > limit) throw McpFailure("Réponse trop volumineuse.") }
        if (line?.startsWith("data:") == true) { if (data.isNotEmpty()) data.append('\n'); data.append(line.substring(5).removePrefix(" ")) }
        if (line.isNullOrEmpty()) {
            if (data.isNotEmpty()) runCatching { JSONObject(data.toString()) }.getOrNull()?.takeIf { it.opt("id")?.toString() == id.toString() && (it.has("result") || it.has("error")) }?.let { return it }
            data.clear()
            if (line == null) return null
        }
    }
}
private fun BufferedSource.readBounded(limit: Long): String { request(limit); if (buffer.size >= limit) throw McpFailure("Réponse trop volumineuse."); return buffer.readUtf8() }

/** Uniquement en HTTPS, vers une adresse publique, sans suivre de redirection : le jeton ne part jamais ailleurs. */
internal class HttpWire(build: OkHttpClient.Builder.() -> Unit = {
    dns { host -> reachable(Dns.SYSTEM.lookup(host)).ifEmpty { throw java.net.UnknownHostException("Adresse non publique") } }
    proxy(java.net.Proxy.NO_PROXY)
}) : McpWire {
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).apply(build).build() }
    override suspend fun send(url: String, headers: Map<String, String>, body: JSONObject): McpReply {
        val target = publicUrl(url) ?: throw McpFailure("Il faut une adresse HTTPS accessible depuis Internet.")
        return suspendCancellableCoroutine { next ->
            val call = client.newCall(Request.Builder().url(target).header("Accept", "application/json, text/event-stream").header("User-Agent", "Groak/" + fr.minot.BuildConfig.VERSION_NAME)
                .apply { headers.forEach { (k, v) -> header(k, v) } }.post(body.toString().toRequestBody("application/json".toMediaType())).build())
            next.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (next.isActive) next.resumeWithException(McpFailure("Serveur injoignable : ${why(e)}.")) }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use { r ->
                        val stream = r.body.contentType()?.let { it.type == "text" && it.subtype == "event-stream" } == true
                        McpReply(r.code, r.header("Mcp-Session-Id"), if (r.code == 202) null else readReply(r.body.source(), stream, body.optInt("id")))
                    } }
                    if (next.isActive) result.fold({ next.resume(it) }, { next.resumeWithException(it as? McpFailure ?: McpFailure("Réponse illisible du serveur.")) })
                }
            })
        }
    }
}
