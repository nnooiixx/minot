package fr.minot.web

import java.net.InetAddress
import java.io.IOException
import kotlinx.coroutines.*
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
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
        assertEquals(listOf("one.org","two.org","three.org","four.org"),results(doc).map {it.host})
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

    @Test fun freshQuestionsAreDetectedLocally() {
        for(q in listOf("Quelle est la météo à Marseille demain ?","Qui a gagné le match hier soir ?","Cherche sur Internet la recette du pistou",
            "Prix du Galaxy S25","Quoi de neuf en 2026 ?","Lis https://example.org")) assertTrue(q,needsWeb(q,2026))
        for(q in listOf("Traduis « la météo est belle » en anglais","Écris un poème sur l'actualité","Explique la photosynthèse","Que s'est-il passé en 1789 ?","Bonjour !")) assertFalse(q,needsWeb(q,2026))
        assertEquals("la recette du pistou",searchTerms("Cherche sur Internet la recette du pistou"))
        assertEquals("horaires du Mucem",searchTerms("Peux-tu chercher horaires du Mucem en ligne").removePrefix("Peux-tu chercher "))
    }

    @Test fun theModelAsksForASearch() {
        assertEquals("texte NIS2 France",wished("RECHERCHE: texte NIS2 France"))
        assertEquals("météo Lyon",wished("Je regarde.\n**RECHERCHE :** « météo Lyon »\nIl fait beau."))
        assertNull(wished("Ta recherche avance bien : bravo"))
        for(start in listOf("","RE","RECHERCHE","RECHERCHE: mé"," **Recherche :")) assertTrue(start,maybeWish(start))
        for(start in listOf("Oui","Rennes","Recherche et développement")) assertFalse(start,maybeWish(start))
        assertFalse(wishDone("RECHERCHE: météo")); assertTrue(wishDone("RECHERCHE: météo\nIl"))
    }

    private val exaAnswer="event: message\ndata: "+org.json.JSONObject().put("result",org.json.JSONObject().put("content",org.json.JSONArray().put(org.json.JSONObject().put("type","text").put("text",
        "Title: Le Parlement adopte NIS 2\nURL: https://www.lemonde.fr/a.html\nPublished: 2026-12-15T15:55:43.000Z\nAuthor: AFP\nHighlights:\n## L’essentiel\nLe Parlement a définitivement adopté mardi 15 décembre un projet de loi sur la cybersécurité.\n\n...\n\n---\n\nTitle: Vide\nURL: https://vide.fr/\nHighlights:\nCourt\n\n---\n\nTitle: Local\nURL: http://192.168.1.1/\nHighlights:\n"+"Texte à ignorer. ".repeat(8)))))+"\n\n"
    private val parallelAnswer=org.json.JSONObject().put("result",org.json.JSONObject().put("content",org.json.JSONArray().put(org.json.JSONObject().put("text",
        """{"results":[{"url":"https://silicon.fr/nis2","title":"NIS 2","publish_date":"2026-12-24","excerpts":["La loi a été publiée au Journal officiel le 24 décembre 2026, après le vote du Sénat."]}]}""")))).toString()

    @Test fun fastSearchGivesPassagesWithoutOpeningPages() = runBlocking {
        val opened=mutableListOf<String>(); var local=false
        val sent=mutableListOf<Pair<String,String>>()
        fun reader(down:Boolean)=WebReader(object:WebServices {
            override val braveKey:String?=null
            override suspend fun icon(url:okhttp3.HttpUrl):String?=null
            override suspend fun json(url:okhttp3.HttpUrl,headers:Map<String,String>):String=throw Refused()
            override suspend fun post(url:okhttp3.HttpUrl,body:String):String { sent+=url.host to body; return if(url.host=="mcp.exa.ai") { if(down) throw Refused(429); exaAnswer } else parallelAnswer }
        },browser={ page -> opened+=page.host; listOf(publicUrl("https://news.org/")!!) },local={ local }) { u -> opened+=u.host; Jsoup.parse(simple,u.toString()) }
        val fast=reader(false).read("regarde où en est le texte nis2","texte NIS2 France")
        assertEquals("www.lemonde.fr".removePrefix("www."),fast.pages.single().host); assertEquals("2026-12-15",fast.pages.single().date)
        assertTrue(fast.pages.single().excerpt.startsWith("L’essentiel")); assertFalse("---" in fast.pages.single().excerpt)
        assertTrue(opened.isEmpty()); assertTrue("texte NIS2 France" in sent.single().second && "regarde" !in sent.single().second)
        assertEquals("silicon.fr",reader(true).read("nis2").pages.single().host)
        // Méthode locale : aucun intermédiaire.
        sent.clear(); local=true
        assertEquals("news.org",reader(false).read("Vieux-Port Marseille").pages.single().host)
        assertTrue(sent.isEmpty()); assertEquals(listOf("duckduckgo.com","news.org"),opened)
    }

    @Test fun thePhoneBrowserKeepsOnlyRealResults() {
        assertEquals(listOf("https://a.org/x","https://b.org/"),outside(listOf("https://duckduckgo.com/y.js?ad=1","https://help.duckduckgo.com/","https://a.org/x","https://www.a.org/y","http://c.org","https://b.org/"),"duckduckgo.com").map { it.toString() })
        assertEquals(listOf("https://a.org"),HiddenBrowser.decode(org.json.JSONObject.quote("[\"https://a.org\"]")))
        assertTrue(HiddenBrowser.decode("null").isEmpty())
    }

    @Test fun wikipediaDoesNotAnswerByAccident() = runBlocking {
        val fake=Fake(answers=mapOf("fr.wikipedia.org" to """{"query":{"search":[{"title":"Aller"}]}}"""))
        val result=WebReader(fake) { u -> if(u.host.endsWith("duckduckgo.com")) throw Refused(202) else Jsoup.parse("<title>Aller</title><article><p>"+"Aller est un verbe et une rivière d’Allemagne. ".repeat(3),u.toString()) }.read("aller internet")
        assertTrue(result.pages.isEmpty())
    }

    private class Fake(override val braveKey:String?=null, val answers:Map<String,String>):WebServices {
        val calls=mutableListOf<Pair<String,Map<String,String>>>()
        override suspend fun json(url:okhttp3.HttpUrl, headers:Map<String,String>):String { calls+=url.host to headers; return answers[url.host] ?: throw Refused() }
        override suspend fun icon(url:okhttp3.HttpUrl):String?="aWNvbg=="
    }

    @Test fun blockedEnginesFallBackAndRest() = runBlocking {
        val asked=mutableListOf<String>()
        var now=0L
        val fake=Fake(answers=mapOf("fr.wikipedia.org" to """{"query":{"search":[{"title":"Vieux-Port de Marseille"}]}}"""))
        val reader=WebReader(fake,{now}) { u ->
            asked+=u.host
            if(u.host.endsWith("duckduckgo.com")) throw Refused()
            Jsoup.parse(simple,u.toString())
        }
        val first=reader.read("Vieux-Port Marseille")
        assertEquals("https://fr.wikipedia.org/wiki/Vieux-Port_de_Marseille",first.pages.single().url)
        assertTrue(first.notice!!.contains("Wikipédia"))
        assertEquals("aWNvbg==",first.pages.single().icon)
        assertEquals(listOf("html.duckduckgo.com","lite.duckduckgo.com","fr.wikipedia.org"),asked)
        asked.clear(); reader.read("Vieux-Port Marseille")
        assertEquals(listOf("fr.wikipedia.org"),asked)
        now=11*60*1000L; asked.clear(); reader.read("Vieux-Port Marseille")
        assertTrue("html.duckduckgo.com" in asked)
    }

    @Test fun offlineDoesNotPutEnginesToRest() = runBlocking {
        var online=false
        val reader=WebReader { u -> if(!online) throw IOException("hors ligne")
            if(u.host=="html.duckduckgo.com") Jsoup.parse("<a class=result__a href=https://news.org>x</a>",u.toString()) else Jsoup.parse(simple,u.toString()) }
        assertTrue(reader.read("Marseille").pages.isEmpty())
        online=true
        assertEquals("news.org",reader.read("Marseille").pages.single().host)
    }

    @Test fun braveKeyOnlyGoesToBraveAndOffTopicPagesAreDropped() = runBlocking {
        val fake=Fake("secret",mapOf("api.search.brave.com" to """{"web":{"results":[{"url":"https://good.org/a"},{"url":"http://bad.org"},{"url":"https://off.org"}]}}"""))
        val result=WebReader(fake) { u -> if(u.host=="off.org") Jsoup.parse("<article><p>"+"Recette de gâteau au chocolat et noisettes. ".repeat(5),u.toString()) else Jsoup.parse(simple,u.toString()) }.read("Marseille Méditerranée")
        assertEquals(listOf("good.org"),result.pages.map {it.host})
        assertEquals("api.search.brave.com",fake.calls.single().first)
        assertEquals("secret",fake.calls.single().second["X-Subscription-Token"])
    }

    @Test fun datesAndIconsComeFromThePage() {
        val page=publicUrl("https://www.site.fr/a")!!
        val doc=Jsoup.parse("""<link rel="shortcut icon" href="https://cdn.tracker.net/i.png"><link rel="icon" href="/logo.png">
            <script type="application/ld+json">{"datePublished": "2026-03-12T08:00:00Z"}</script>$simple""",page.toString())
        assertEquals("2026-03-12",published(doc))
        assertEquals("https://www.site.fr/logo.png",iconOf(doc,page).toString())
        assertEquals("2026-03-12",extract(doc,page,"port")!!.date)
        assertNull(published(Jsoup.parse(simple)))
    }

    @Test fun pdfPagesKeepTheirNumbers() {
        val url=publicUrl("https://site.fr/rapport.pdf")!!
        val doc=pdfDocument(fr.minot.docs.Pages(listOf("Rapport annuel\n"+article,"Le budget atteint douze millions d’euros cette année à Marseille.")),url)
        val source=extract(doc,url,"budget")!!
        assertEquals("Rapport annuel",source.title)
        assertTrue(source.excerpt.contains("(p. 2) Le budget"))
    }

    @Test fun aSiteInsideASentenceIsOpened() {
        fun sites(text:String)=(plan(text) as? WebPlan.Pages)?.urls?.map { it.toString() }
        assertEquals(listOf("https://techwatchalert.com/"),sites("regarde techwatchalert.com"))
        assertEquals(listOf("https://techwatchalert.com/"),sites("Techwatchalert.com, tu en penses quoi ?"))
        assertEquals(listOf("https://www.service-public.fr/aides"),sites("Va voir www.service-public.fr/aides."))
        assertEquals(listOf("https://site.xyz/page"),sites("Lis site.xyz/page"))
        assertEquals(listOf("https://a-b.co.uk/","https://lemonde.fr/"),sites("Compare a-b.co.uk et lemonde.fr"))
        for(text in listOf("Ouvre notes.txt","écris à lea@example.com","Il est tard.Je rentre","C’est fini.de toute façon","version 3.5","main.py plante","météo à Marseille","a.b")) assertNull(text,sites(text))
        assertTrue(needsWeb("regarde techwatchalert.com",2026))
        assertFalse(needsWeb("Traduis « visite lemonde.fr » en anglais",2026))
        val page=Source("Accueil","https://techwatchalert.com/","Un texte")
        assertTrue(asQuestion("regarde techwatchalert.com",listOf(page)).endsWith("résume les informations principales."))
        assertTrue(asQuestion("regarde techwatchalert.com et donne le prix",listOf(page)).endsWith("donne le prix"))
    }

    @Test fun mobileNetworksReachIpv4SitesThroughNat64() {
        fun nat(a:Int,b:Int,c:Int,d:Int)=InetAddress.getByAddress(byteArrayOf(0,0x64,0xff.toByte(),0x9b.toByte(),0,0,0,0,0,0,0,0,a.toByte(),b.toByte(),c.toByte(),d.toByte()))
        assertTrue(routable(nat(52,142,124,215)))
        for(ip in listOf(nat(10,0,0,1),nat(127,0,0,1),nat(192,168,1,1),nat(169,254,169,254))) assertFalse(routable(ip))
        val public=InetAddress.getByName("1.1.1.1")
        assertEquals(listOf(public),reachable(listOf(InetAddress.getByName("10.0.0.1"),public)))
    }

    @Test fun failuresSayWhy() = runBlocking {
        val refused=WebReader { throw Refused(403) }.read("regarde techwatchalert.com").notice!!
        assertTrue(refused,"techwatchalert.com : le site refuse la lecture automatique (réponse 403)" in refused)
        assertTrue("connexion absente" in WebReader { throw java.net.UnknownHostException() }.read("Marseille").notice!!)
        assertTrue("DuckDuckGo : pas de réponse à temps" in WebReader { throw java.net.SocketTimeoutException() }.read("Marseille").notice!!)
        val fake=Fake(answers=mapOf("fr.wikipedia.org" to """{"query":{"search":[{"title":"Marseille"}]}}"""))
        val late=WebReader(fake) { u -> if(u.host.endsWith("duckduckgo.com")) throw Refused(202) else Jsoup.parse(simple,u.toString()) }
        assertTrue("informations du jour" in late.read("Vieux-Port Marseille en ce moment").notice!!)
        assertFalse("informations du jour" in late.read("Vieux-Port Marseille").notice!!)
        assertEquals("maire Marseille",encyclopediaTerms("Qui est le maire de Marseille ?"))
    }

    @Test fun aPageThatNeedsJavaScriptStillGivesItsDescription() {
        val page=publicUrl("https://site.fr/")!!
        val about="Le site qui suit les mises à jour de tes logiciels."
        val doc=Jsoup.parse("""<title>Site</title><meta name="description" content="$about"><div id="root"></div>""",page.toString())
        assertEquals(about,extract(doc,page,"regarde site.fr")!!.excerpt)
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
