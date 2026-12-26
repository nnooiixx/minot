package fr.minot.web

import fr.minot.docs.Pages
import kotlinx.coroutines.*
import okhttp3.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class ReadResult(val pages:List<Source>,val notice:String?=null)

internal class Refused : IOException("Page indisponible")

/** Services qui ne renvoient pas une page HTML : API de recherche et icônes. */
internal interface WebServices {
    suspend fun json(url:HttpUrl, headers:Map<String,String> = emptyMap()):String
    /** Icône en base64, ou null. */
    suspend fun icon(url:HttpUrl):String?
    val braveKey:String?
}

internal class WebReader(
    private val services:WebServices?,
    private val clock:()->Long = System::currentTimeMillis,
    private val request:suspend (HttpUrl)->Document,
) {
    constructor(request:suspend (HttpUrl)->Document) : this(null, request=request)
    constructor(http:HttpPages = HttpPages()) : this(http, request={ http.fetch(it) })

    private class Engine(val name:String, val search:suspend (String)->List<HttpUrl>)
    /** Un moteur qui bloque est laissé tranquille dix minutes. */
    private val resting=java.util.concurrent.ConcurrentHashMap<String,Long>()

    private fun engines():List<Engine> = buildList {
        val api=services
        api?.braveKey?.let { key -> add(Engine("Brave") { q -> bravePages(api.json(braveSearch(q),mapOf("X-Subscription-Token" to key))) }) }
        add(Engine("DuckDuckGo") { q -> found(request(searchPage(q))) })
        add(Engine("DuckDuckGo Lite") { q -> found(request(litePage(q))) })
        if(api!=null) add(Engine("Wikipédia") { q -> wikipediaPages(api.json(wikipediaSearch(q))) })
    }

    private fun found(doc:Document):List<HttpUrl> {
        if(doc.selectFirst("form#challenge-form, .anomaly-modal__title")!=null) throw Refused()
        return results(doc)
    }

    suspend fun read(input:String, report:(String)->Unit={}): ReadResult = withContext(Dispatchers.IO) {
        when(val route=plan(input)) {
            is WebPlan.Invalid -> ReadResult(emptyList(),route.reason)
            is WebPlan.Pages -> {
                val sources=pages(route.urls,input,report)
                ReadResult(sources,when {
                    sources.isEmpty()->"Aucun texte accessible. Vérifie ta connexion ou essaie une autre page publique."
                    sources.size<route.urls.size->"Certaines pages n’ont pas pu être lues."
                    else->null
                })
            }
            is WebPlan.Search -> search(searchTerms(route.query),report)
        }
    }

    private suspend fun search(query:String, report:(String)->Unit):ReadResult {
        var tried=0
        for(engine in engines()) {
            if((resting[engine.name] ?: 0L)>clock()) continue
            report("Recherche avec "+engine.name+"…")
            val links=try { engine.search(query) }
                catch(c:CancellationException) { throw c }
                catch(_:Refused) { resting[engine.name]=clock()+REST; emptyList() }
                catch(_:Exception) { emptyList() }
            tried+=links.size
            val sources=pages(links,query,report).filter { relevant(it,query) }
            if(sources.isEmpty()) continue
            val notes=listOfNotNull(
                if(engine.name=="Wikipédia") "Les autres moteurs n’ont pas répondu : résultats de Wikipédia uniquement." else null,
                if(sources.size<links.size) "Certaines pages n’ont pas pu être lues ou ne parlaient pas du sujet." else null)
            return ReadResult(sources,notes.joinToString(" ").ifBlank { null })
        }
        return ReadResult(emptyList(),if(tried>0) "Les pages trouvées ne répondent pas à la question. Essaie d’autres mots ou un lien direct."
            else "Recherche indisponible. Essaie dans ton navigateur, puis partage un lien HTTPS avec Minot.")
    }

    private suspend fun pages(links:List<HttpUrl>, question:String, report:(String)->Unit):List<Source> = coroutineScope {
        report(if(links.size==1)"Lecture de la page…" else "Lecture des pages…")
        links.map { url ->
            async {
                try {
                    val doc=request(url)
                    val page=publicUrl(doc.location()) ?: return@async null
                    val icon=iconOf(doc,page)
                    val source=extract(doc,page,question) ?: return@async null
                    val image=icon?.let { address -> withTimeoutOrNull(2500) {
                        try { services?.icon(address) } catch(c:CancellationException) { throw c } catch(_:Exception) { null }
                    } }
                    source.copy(icon=image)
                } catch(c:CancellationException){ throw c }
                  catch(_:Exception){ null }
            }
        }.awaitAll().filterNotNull().distinctBy {it.url}
    }
    private companion object { const val REST=10*60*1000L }
}

/** Présente un PDF comme une page ordinaire, avec le numéro de page devant chaque passage. */
internal fun pdfDocument(pages:Pages, url:HttpUrl):Document {
    val doc=Document.createShell(url.toString())
    val first=pages.pages.firstOrNull { it.isNotBlank() }?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
    doc.title(first?.take(110) ?: url.pathSegments.last())
    val article=doc.body().appendElement("article")
    pages.pages.forEachIndexed { index,text ->
        text.replace(Regex("\\s+")," ").trim().chunked(400).forEach { article.appendElement("p").text("(p. "+(index+1)+") "+it) }
    }
    return doc
}

internal class HttpPages(
    private val key:()->String? = { null },
    private val pdf:(suspend (ByteArray)->Pages)? = null,
) : WebServices {
    override val braveKey get()=key()
    private val safeDns=object: Dns {
        override fun lookup(hostname:String):List<java.net.InetAddress> {
            val addresses=Dns.SYSTEM.lookup(hostname)
            if(addresses.isEmpty() || !addresses.all(::routable))throw UnknownHostException("Adresse non publique")
            return addresses
        }
    }
    private val client by lazy {
        OkHttpClient.Builder()
            .dns(safeDns)
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .retryOnConnectionFailure(false)
            .connectTimeout(5,TimeUnit.SECONDS)
            .readTimeout(7,TimeUnit.SECONDS)
            .callTimeout(12,TimeUnit.SECONDS)
            .build()
    }

    private class Payload(val next:String?=null,val bytes:ByteArray=byteArrayOf(),val type:String="",val charset:String?=null)

    private suspend fun get(url:HttpUrl, accept:Set<String>, limit:(String)->Long, strict:(String)->Boolean, headers:Map<String,String> = emptyMap()):Payload =
        suspendCancellableCoroutine { continuation ->
        val call=client.newCall(Request.Builder().url(url)
            .header("User-Agent",AGENT)
            .header("Accept-Language","fr-FR,fr;q=0.9,en;q=0.6")
            .header("Accept",accept.joinToString(", "))
            .apply { headers.forEach { (name,value) -> header(name,value) } }
            .build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e:IOException) {
                if(continuation.isActive)continuation.resumeWithException(e)
            }
            override fun onResponse(call:Call,response:Response) {
                try {
                    val payload=response.use { res ->
                        if(res.isRedirect) return@use Payload(next=res.header("Location") ?: throw IOException("Redirection invalide"))
                        if(res.code!=200)throw Refused()
                        val body=res.body
                        val media=body.contentType() ?: throw IOException("Type de page inconnu")
                        val type=(media.type+"/"+media.subtype).lowercase()
                        if(type !in accept && !("image/*" in accept && media.type=="image")) throw IOException("Format non pris en charge")
                        // The limit applies after decompression. No scripts or subresources.
                        val limit=limit(type)
                        val buffer=okio.Buffer()
                        val stream=body.source()
                        while (buffer.size<limit && continuation.isActive) {
                            if(stream.read(buffer,minOf(32768L,limit-buffer.size))<0)break
                        }
                        if(strict(type) && buffer.size>=limit) throw IOException("Fichier trop volumineux")
                        Payload(bytes=buffer.readByteArray(),type=type,charset=media.charset()?.name())
                    }
                    if(continuation.isActive) continuation.resume(payload)
                } catch(e:Exception) {
                    if(continuation.isActive)continuation.resumeWithException(e)
                }
            }
        })
    }

    suspend fun fetch(initial:HttpUrl):Document {
        var url=initial
        val accept=setOf("text/html","application/xhtml+xml","text/plain")+if(pdf!=null) setOf("application/pdf") else emptySet()
        repeat(4) {
            currentCoroutineContext().ensureActive()
            val payload=get(url,accept,{ if(it=="application/pdf") 12_000_000L else 1_500_000L },{ it=="application/pdf" })
            val next=payload.next
            if(next==null) return if(payload.type=="application/pdf") pdfDocument(requireNotNull(pdf)(payload.bytes),url)
                else Jsoup.parse(ByteArrayInputStream(payload.bytes),payload.charset,url.toString())
            val target=url.resolve(next)?.let { publicUrl(it.toString()) }
                ?: throw IOException("Redirection refusée")
            if(initial.host.endsWith("duckduckgo.com") && target.host!=initial.host) throw IOException("Recherche interrompue")
            url=target
        }
        throw IOException("Trop de redirections")
    }

    override suspend fun json(url:HttpUrl, headers:Map<String,String>):String {
        // Une redirection n’est pas suivie : la clé ne quitte jamais le service prévu.
        val payload=get(url,setOf("application/json"),{ 1_000_000L },{ true },headers)
        if(payload.next!=null) throw IOException("Redirection refusée")
        return String(payload.bytes)
    }

    override suspend fun icon(url:HttpUrl):String? {
        val payload=get(url,setOf("image/*"),{ 60_000L },{ true })
        if(payload.next!=null || payload.type=="image/svg+xml" || payload.bytes.size<40) return null
        return okio.ByteString.of(*payload.bytes).base64()
    }
    private companion object { const val AGENT="Minot/0.6 (Android; +https://github.com/nnooiixx/minot)" }
}
