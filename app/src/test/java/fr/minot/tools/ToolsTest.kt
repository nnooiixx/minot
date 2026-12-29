package fr.minot.tools

import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class ToolsTest {
    /** Réponses réelles de Kiwi, trivago et data.gouv.fr, enregistrées le 27 décembre 2026. */
    private val real = JSONObject(ToolsTest::class.java.getResource("/mcp.json")!!.readText())
    private val now = GregorianCalendar(2026, Calendar.DECEMBER, 27, 15, 0).timeInMillis
    private fun say(text: String, capable: Boolean = true) = phoneOrder(text, now, capable) { it.lowercase() in setOf("spotify", "youtube", "appareil photo") }?.let { o -> o.tool + o.arguments.keys().asSequence().sorted().joinToString("") { " " + o.arguments.get(it) } }

    @Test fun simpleOrdersNeedNoModel() {
        mapOf("Allume la lampe" to "lampe on", "éteins la lampe torche s’il te plaît" to "lampe off", "Tu peux allumer la torche ?" to "lampe on", "Mets le son à 30 %" to "volume 30", "monte un peu le son" to "volume +15", "coupe le son" to "volume 0",
            "mets le téléphone en silencieux" to "sonnerie silence", "passe en mode vibreur" to "sonnerie vibreur", "mets la musique en pause" to "musique pause", "chanson suivante" to "musique suivant", "mets de la musique de Jul" to "musique chercher Jul",
            "Ouvre Spotify" to "ouvrir_application Spotify", "ouvre l’appareil photo" to "ouvrir_application appareil photo", "Emmène-moi à la gare Saint-Charles" to "itineraire la gare Saint-Charles", "itinéraire vers Aix" to "itineraire Aix",
            "Appelle Marie Dupont" to "appeler Marie Dupont", "appelle le 15" to null, "appelle 06 12 34 56 78" to "appeler 06 12 34 56 78", "il me reste combien de batterie ?" to "etat", "état du téléphone" to "etat",
            "ajoute du lait et des œufs à ma liste de courses" to "liste ajouter lait et des œufs courses", "montre-moi ma liste de courses" to "liste lire courses", "retire le lait de ma liste de courses" to "liste retirer lait courses", "vide ma liste de courses" to "liste vider courses",
            "qu’est-ce qu’il y a sur ma liste de tâches" to "liste lire tâches", "active le wifi" to "reglages wifi", "ouvre les réglages" to "reglages ", "J’ai quoi demain ?" to "agenda 2026-12-28 1", "quels sont mes rendez-vous cette semaine" to "agenda 2026-12-27 7",
            "mon agenda de mardi" to "agenda 2026-12-29 1", "lis mes notifications" to "notifications").forEach { (text, wanted) -> assertEquals(text, wanted, say(text)) }
        assertNull("un modèle capable résume lui-même", say("résume mes notifications")); assertEquals("notifications", say("résume mes notifications", false))
        for (text in listOf("Appelle-moi Paul", "appelle un chat un chat", "Ouvre ton cœur", "comment allumer la lampe du salon ?", "lance une fusée", "donne-moi la liste des présidents", "qu’est-ce qu’un agenda ?", "la batterie de ma voiture est morte", "mets du sel", "allume la lampe du salon",
            "écris une chanson sur la pause", "explique le bluetooth", "le son est une onde", "trajet moyen en France", "c’est quoi une notification")) assertNull(text, say(text))
    }

    @Test fun modelRequestsAreRecognised() {
        val flights = Connector("vols", "Vols", "billets d’avion", tools = listOf(Tool("search-flight", "chercher", listOf(Param("flyFrom", "texte", required = true), Param("adults", "nombre"), Param("currency", "texte")))))
        val all = listOf(phoneConnector(emptySet()), flights)
        assertEquals(PHONE, (toolWish("CONNECTEUR: telephone (lampe)", all, null) as Wish.Connect).connector?.id)
        assertEquals("le nom d’un outil désigne son connecteur", PHONE, (toolWish("CONNECTEUR: agenda", all, null) as Wish.Connect).connector?.id)
        assertNull((toolWish("CONNECTEUR: inconnu", all, null) as Wish.Connect).connector)
        assertNull(toolWish("{\"outil\":\"lampe\"}", all, null))
        val call = toolWish("```json\n{\"outil\": \"search-flight\", \"arguments\": {\"flyFrom\": \"Marseille {MRS}\", \"adults\": \"2\", \"inventé\": 1}}\n```", all, flights) as Wish.Call
        val (arguments, problem) = checked(flights.tools[0], call.arguments)
        assertNull(problem); assertEquals("Marseille {MRS}", arguments.getString("flyFrom")); assertEquals(2L, arguments.get("adults")); assertFalse(arguments.has("inventé")); assertEquals("EUR", arguments.getString("currency"))
        assertEquals("il manque flyFrom", checked(flights.tools[0], JSONObject("{\"flyFrom\":\"\"}")).second)
        for (start in listOf("C", "CONNECT", "**CONNECTEUR: v")) assertTrue(start, maybeTool(start, null))
        for (start in listOf("Bonjour", "{\"a\"", "Connecter un câble")) assertFalse(start, maybeTool(start, null))
        assertTrue(maybeTool("```js", flights)); assertTrue(maybeTool("{\"outil\"", flights)); assertFalse(maybeTool("Quel jour ?", flights))
        assertFalse(toolWishDone("{\"outil\": \"a}", flights)); assertTrue(toolWishDone("{\"outil\": \"a\"}", flights)); assertTrue(toolWishDone("CONNECTEUR: vols\n", null))
    }

    @Test fun realResultsFitAPhone() {
        val out = java.io.File("build/condensed").apply { mkdirs() }
        for (name in listOf("flights", "hotels", "datasets")) for (room in listOf(2500, 5000)) {
            val text = condense(real.getJSONObject(name), room)
            out.resolve("$name-$room.txt").writeText(text)
            assertTrue("$name $room : ${text.length}", text.length in 600..room + 20)
            assertFalse(name, "CRITICAL FORMATTING" in text || "system_message" in text || "jpeg" in text)
        }
        condense(real.getJSONObject("flights"), 5000).let { assertTrue("69" in it && "kiwi.com/u/" in it && "2027-02-14T06:45" in it) }
        condense(real.getJSONObject("hotels"), 5000).let { assertTrue("Campo de' Fiori" in it && "\$191" in it) }
        // data.gouv.fr répète tout son texte dans un seul champ structuré : le texte entier doit rester.
        val twice = JSONObject().put("content", real.getJSONObject("datasets").getJSONArray("content")).put("structuredContent", JSONObject().put("result", "x".repeat(9000)))
        assertTrue(condense(twice, 3000).length > 2000)
        val tools = real.getJSONArray("flightTool").objects().mapNotNull(::toolFrom)
        assertEquals(listOf(true, false), tools.map { it.safe }); assertTrue(tools[0].params.first { it.name == "flyFrom" }.required); assertEquals("texte", tools[0].params.first { it.name == "returnDate" }.kind)
        out.resolve("step.txt").writeText(stepPrompt(Connector("vols", "Vols", "", tools = tools, off = setOf("feedback-to-devs")), "vol pour Lisbonne"))
        out.resolve("phone.txt").writeText(stepPrompt(phoneConnector(emptySet()), "lampe"))
        out.resolve("system.txt").writeText(fr.minot.memory.systemPrompt(emptyList(), "", false, java.util.Date(now), tools = true, asks = true, moment = true, connectors = listOf(phoneConnector(emptySet())) + READY.take(3).map { Connector(it.id, it.name, it.about) }))
    }

    @Test fun protocolWithSessionStreamAndRecovery() = runBlocking {
        val seen = mutableListOf<Pair<JSONObject, Map<String, String>>>()
        var expired = true
        val mcp = Mcp { _, headers, body ->
            seen += body to headers
            when (body.getString("method")) {
                "initialize" -> McpReply(200, "s1", JSONObject("""{"result":{"protocolVersion":"2025-06-18","serverInfo":{"name":"Maison"}}}"""))
                "tools/list" -> if (body.getJSONObject("params").has("cursor")) McpReply(200, null, JSONObject("""{"result":{"tools":[{"name":"b","inputSchema":{}}]}}""")) else McpReply(200, null, JSONObject("""{"result":{"nextCursor":"2","tools":[{"name":"a","annotations":{"readOnlyHint":true}}]}}"""))
                "tools/call" -> if (expired) { expired = false; McpReply(404, null, null) } else McpReply(200, null, JSONObject("""{"result":{"content":[{"type":"text","text":"ok"}]}}"""))
                else -> McpReply(202, null, null)
            }
        }
        assertEquals(listOf("a", "b"), mcp.discover("https://x.fr/mcp", "cle").tools.map { it.name })
        assertEquals("ok", condense(mcp.call("https://x.fr/mcp", "cle", "a", JSONObject()), 500))
        assertTrue(seen.all { it.second["Authorization"] == "Bearer cle" }); assertEquals("s1", seen.last().second["Mcp-Session-Id"])
        assertEquals(2, seen.count { it.first.getString("method") == "initialize" })
        val modern = Mcp { _, headers, body -> if (body.getString("method") == "initialize") McpReply(400, null, JSONObject("""{"error":{"code":-32022}}""")) else { assertEquals("2026-07-28", headers["MCP-Protocol-Version"]); assertEquals("tools/list", headers["Mcp-Method"]); assertTrue(body.getJSONObject("params").has("_meta")); McpReply(200, null, JSONObject("""{"result":{"tools":[{"name":"a"}]}}""")) } }
        assertEquals(1, modern.discover("https://y.fr/mcp", "").tools.size)
        val closed = runCatching { Mcp { _, _, _ -> McpReply(401, null, null) }.discover("https://z.fr", "") }.exceptionOrNull()
        assertTrue(closed!!.message!!.contains("jeton"))
    }

    @Test fun streamIsReadUntilTheAnswer() {
        val flow = Buffer().writeUtf8(": ping\n\nevent: message\ndata: {\"method\":\"notifications/progress\"}\n\nid: 1\ndata: {\"id\":3,\ndata: \"result\":{\"a\":1}}\n\ndata: jamais lu")
        assertEquals(1, readReply(flow, true, 3)!!.getJSONObject("result").getInt("a")); assertEquals("data: jamais lu", flow.readUtf8())
        assertNull(readReply(Buffer(), false, 1)); assertNull(readReply(Buffer().writeUtf8("data: {\"id\":9}\n"), true, 1))
    }
    @Test fun connectorsSurviveStorage() {
        val c = Connector("x", "X", "à", "https://x.fr", "t", listOf(Tool("a", "b", listOf(Param("c", "texte", "d", true)), false)), false, setOf("a"), true)
        assertEquals(c, connectorFrom(JSONObject(c.toJson().toString())))
        assertEquals(GregorianCalendar(2026, 11, 28, 9, 30).timeInMillis, time("2026-12-28T09:30")); assertEquals(GregorianCalendar().get(Calendar.YEAR), GregorianCalendar().apply { timeInMillis = time("aujourd’hui")!! }.get(Calendar.YEAR)); assertNull(time("2026-13-40"))
    }
}
