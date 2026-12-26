package fr.minot.web

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import okhttp3.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

internal data class ReadResult(val pages:List<Source>,val notice:String?=null)

internal class WebReader(
    private val request:suspend (HttpUrl)->Document = { HttpPages.fetch(it) }
) {
    suspend fun read(input:String, report:(String)->Unit={}): ReadResult = withContext(Dispatchers.IO) {
        val route=plan(input)
        val links=when(route) {
            is WebPlan.Invalid -> return@withContext ReadResult(emptyList(),route.reason)
            is WebPlan.Search -> {
                report("Recherche sur DuckDuckGo…")
                try {
                    results(request(searchPage(route.query)))
                } catch(c: CancellationException) { throw c }
                  catch(_: Exception) { emptyList() }
            }
            is WebPlan.Pages -> route.urls
        }
        if(links.isEmpty())return@withContext ReadResult(emptyList(),
            "Recherche indisponible. Essaie dans ton navigateur, puis partage un lien HTTPS avec Minot.")
        report(if(links.size==1)"Lecture de la page…" else "Lecture des pages…")
        val sources=links.map { url ->
            async {
                try {
                    val doc=request(url)
                    publicUrl(doc.location())?.let { extract(doc,it,input) }
                } catch(c:CancellationException){ throw c }
                  catch(_:Exception){ null }
            }
        }.awaitAll().filterNotNull().distinctBy {it.url}
        ReadResult(sources,when {
            sources.isEmpty()->"Aucun texte accessible. Vérifie ta connexion ou essaie une autre page HTML publique."
            sources.size<links.size->"Certaines pages n’ont pas pu être lues."
            else->null
        })
    }
}

private object HttpPages {
    private const val LIMIT = 1_500_000L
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
            .callTimeout(10,TimeUnit.SECONDS)
            .build()
    }

    private data class Payload(val next:String?=null,val bytes:ByteArray=byteArrayOf(),val charset:String?=null)

    private suspend fun get(url:HttpUrl):Payload = suspendCancellableCoroutine { continuation ->
        val call=client.newCall(Request.Builder().url(url)
            .header("User-Agent","Minot/0.5 (Android; +https://github.com/nnooiixx/minot)")
            .header("Accept-Language","fr-FR,fr;q=0.9,en;q=0.6")
            .header("Accept","text/html, application/xhtml+xml;q=0.9, text/plain;q=0.6")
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
                        if(res.code!=200)throw IOException("Page indisponible")
                        val body=res.body
                        val type=body.contentType() ?: throw IOException("Type de page inconnu")
                        if(type.type+"/"+type.subtype !in setOf("text/html","application/xhtml+xml","text/plain"))
                            throw IOException("Texte HTML attendu")
                        // Read at most the first 1.5 MB after decompression. No scripts or subresources.
                        val buffer=okio.Buffer()
                        val stream=body.source()
                        while (buffer.size<LIMIT && continuation.isActive) {
                            if(stream.read(buffer,minOf(32768L,LIMIT-buffer.size))<0)break
                        }
                        Payload(bytes=buffer.readByteArray(),charset=type.charset()?.name())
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
        repeat(4) {
            currentCoroutineContext().ensureActive()
            val payload=get(url)
            val next=payload.next
            if(next==null) return Jsoup.parse(ByteArrayInputStream(payload.bytes),payload.charset,url.toString())
            val target=url.resolve(next)?.let { publicUrl(it.toString()) }
                ?: throw IOException("Redirection refusée")
            if(initial.host=="html.duckduckgo.com" && target.host!=initial.host) throw IOException("Recherche interrompue")
            url=target
        }
        throw IOException("Trop de redirections")
    }
}
