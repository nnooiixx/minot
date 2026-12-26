package fr.minot.web

import java.net.InetAddress
import java.io.IOException
import kotlinx.coroutines.*
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class WebTest {
    private val article="La ville de Marseille est située au bord de la mer Méditerranée. Son Vieux-Port est un lieu très fréquenté."
    private val simple="<title>Marseille</title><article><p>$article</p></article>"

    @Test fun anExplicitPageDoesNotSendTheQuestionToASearchEngine() {
        val pages=plan("Analyse ce lien privé (https://example.org/doc?q=x#section).") as WebPlan.Pages
        assertEquals("https://example.org/doc?q=x",pages.urls.single().toString())
        assertTrue(plan("example.org") is WebPlan.Pages)
        assertTrue(plan("https://ab.com https://bc.com https://cd.com https://de.com") is WebPlan.Invalid)
        assertEquals("école & sport ?",searchPage("école & sport ?").queryParameter("q"))
        assertTrue(plan("a".repeat(281)) is WebPlan.Invalid)
        assertTrue(plan("   ") is WebPlan.Invalid)
    }

    @Test fun rejectsUnsafeLinks() {
        for(address in listOf("http://a.org","https://u:p@a.org","https://127.0.0.1",
            "https://[::1]/","https://host.local","https://example.org:8080",
            "https://localhost","file:///tmp/a","https://a.org\\@test.net")) {
            assertNull(address,publicUrl(address))
            assertTrue(address,plan(address) is WebPlan.Invalid)
        }
    }

    @Test fun actualDnsAddressesMustBePublic() {
        for(ip in listOf("127.0.0.1","0.0.0.0","10.0.1.1","192.168.10.1","172.16.0.2",
            "169.254.169.254","100.64.0.1","::1","fc00::1","fe80::a","2001:db8::1")) {
            assertFalse(ip,routable(InetAddress.getByName(ip)))
        }
        assertTrue(routable(InetAddress.getByName("1.1.1.1")))
        assertTrue(routable(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test fun resultsSkipAdsDuplicateHostsAndUnsafeDestinations() {
        val doc=Jsoup.parse("""
            <div class="result--ad"><a class="result__a" href="https://ad.org">Pub</a></div>
            <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fone.org%2Farticle">Un</a>
            <a class="result__a" href="https://www.one.org/other">Encore</a>
            <a class="result__a" href="http://unsafe.org">Non</a>
            <a class="result__a" href="https://two.org">Deux</a>
            <a class="result-link" href="https://three.org">Trois</a>
            <a class="result__a" href="https://four.org">Quatre</a>
            """,searchPage("Test").toString())
        assertEquals(listOf("one.org","two.org","three.org"),results(doc).map {it.host})
    }

    @Test fun onlyUsefulVisibleTextIsPresented() {
        val page=publicUrl("https://example.org/")!!
        val doc=Jsoup.parse("""<title>Le port</title><nav><p>Menu $article</p></nav>
          <main><script>ne pas extraire</script><div hidden><p>Secret $article</p></div>
          <p>$article</p><p>$article</p></main>""",page.toString())
        val source=extract(doc,page,"Port de Marseille")!!
        assertEquals("Le port",source.title)
        assertEquals(article,source.excerpt)
        assertNull(extract(Jsoup.parse("<form id=challenge-form>...</form>$simple"),page,"test"))
        assertNull(extract(Jsoup.parse("<title>Vide</title>"),page,"test"))
    }

    @Test fun localPromptIsBoundedAndReferencesItsSources() {
        val sources=listOf("abc.org","def.org","ghi.org").map { Source("Test","https://$it/","a".repeat(10000)) }
        val text=asQuestion("Résume https://abc.org/",sources)
        assertTrue(text.contains("[1] abc.org") && text.contains("[3] ghi.org"))
        assertFalse(text.contains("https://"))
        assertTrue(text.length<3400)
        assertEquals("Hors ligne",asQuestion("Hors ligne",emptyList()))
    }

    @Test fun directRequestOnlyFetchesTheLink() {
        runBlocking {
            val called=mutableListOf<String>()
            val test=WebReader { url -> called.add(url.toString());Jsoup.parse(simple,url.toString()) }
            val response=test.read("Mon texte personnel. Lis https://example.org/blog")
            assertEquals(listOf("https://example.org/blog"),called)
            assertEquals("example.org",response.pages.single().host)
        }
    }

    @Test fun partialResultsKeepWorkingSourcesAndAnExplanation() {
        runBlocking {
            val result=WebReader { u ->
                when(u.host) {
                    "html.duckduckgo.com" -> Jsoup.parse("""<a class="result__a" href="https://news.org">Article</a>
                        <a class="result__a" href="https://unavailable.org">Indisponible</a>""",u.toString())
                    "news.org" -> Jsoup.parse(simple,u.toString())
                    else -> throw IOException()
                }
            }.read("Marseille")
            assertEquals("news.org",result.pages.single().host)
            assertNotNull(result.notice)
        }
    }

    @Test fun noInventedSourceOnBlockOrFailure() {
        runBlocking {
            val no=WebReader { u -> Jsoup.parse("<form id=challenge-form>Verify</form>",u.toString()) }.read("Marseille")
            assertTrue(no.pages.isEmpty())
            assertNotNull(no.notice)
            val offline=WebReader {throw IOException("offline")}.read("https://example.org")
            assertTrue(offline.pages.isEmpty())
            assertNotNull(offline.notice)
        }
    }

    @Test fun cancellingSearchStopsTheRequest() {
        runBlocking {
            val start=CompletableDeferred<Unit>()
            val req=launch { WebReader { start.complete(Unit); awaitCancellation() }.read("France") }
            withTimeout(3000) { start.await() }
            req.cancelAndJoin()
            assertTrue(req.isCancelled)
        }
    }

    // Only on CI. Report external availability separately from deterministic test assertions.
    @Test fun liveConnectivityReport() {
        if(System.getenv("MINOT_WEB_CHECK")!="1")return
        runBlocking {
            for ((kind,query) in listOf("direct" to "https://example.com/", "search" to "Kotlin Android Jetpack Compose")) {
                val result=withTimeoutOrNull(22000) { WebReader().read(query){println("MINOT_WEB $kind $it")} }
                println("MINOT_WEB $kind pages="+result?.pages?.size+" hosts="+result?.pages?.map {it.host}+" info="+result?.notice)
            }
        }
    }
}
