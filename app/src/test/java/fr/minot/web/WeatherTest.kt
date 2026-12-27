package fr.minot.web

import fr.minot.ai.*
import fr.minot.memory.ChatMessage
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.util.Calendar

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class WeatherTest {
    private fun ask(text: String) = weatherAsk(text, Calendar.WEDNESDAY)

    @Test fun weatherQuestionsAreUnderstood() {
        mapOf(
            "Quelle est la météo à Marseille ?" to WeatherAsk("Marseille"), "météo" to WeatherAsk(null), "Météo Lyon demain" to WeatherAsk("Lyon", 1),
            "Quel temps fait-il ?" to WeatherAsk(null), "quel temps fera-t-il demain à Aix-en-Provence" to WeatherAsk("Aix-en-Provence", 1),
            "Il va pleuvoir ce soir à Nice ?" to WeatherAsk("Nice"), "météo de la semaine à Paris" to WeatherAsk("Paris", 0, 7),
            "la météo ce week-end à La Ciotat" to WeatherAsk("La Ciotat", 3, 2), "météo samedi à Toulon" to WeatherAsk("Toulon", 3), "Donne-moi la météo pour après-demain à Lille s'il te plaît" to WeatherAsk("Lille", 2),
            "il fait froid dehors ?" to WeatherAsk(null), "il fait quel temps à Marseille" to WeatherAsk("Marseille"),
        ).forEach { (text, wanted) -> assertEquals(text, wanted, ask(text)) }
        for (text in listOf("explique la météo", "La météorite de Marseille", "il fait froid sur Mars pourquoi ?", "comment marche une prévision météo", "météo marine : comment ça marche", "Écris un poème sur la pluie", "il fait beau et je suis content d'aller à la plage"))
            assertNull(text, ask(text)?.place)
    }

    @Test fun norwegianForecastBecomesDays() {
        val cast = norway(WeatherTest::class.java.getResource("/met.json")!!.readText(), "Marseille", ZoneId.of("Europe/Paris"))
        assertEquals("2026-12-27", cast.days.first().date); assertTrue(cast.days.size in 7..8); assertEquals(8, cast.hours.size)
        assertTrue(cast.days.all { it.low <= it.high }); assertEquals(cast, forecastFrom(cast.toJson()))
        assertTrue(cast.told(1).startsWith("Il fait **")); assertTrue(cast.copy(focus = 1).told(1).startsWith("À Marseille, demain :")); assertTrue(cast.told(7).contains("cette semaine"))
        assertNull(forecastFrom("{}"))
    }

    @Test fun openMeteoIsRead() {
        val cast = openMeteo("""{"current":{"time":"2026-12-27T15:15","temperature_2m":10.6,"weather_code":2,"wind_speed_10m":38.2,"is_day":1},
            "hourly":{"time":["2026-12-27T14:00","2026-12-27T15:00","2026-12-27T16:00"],"temperature_2m":[9.9,10.4,10.1],"weather_code":[2,61,0],"precipitation_probability":[0,45,null]},
            "daily":{"time":["2026-12-27","2026-12-28"],"weather_code":[61,95],"temperature_2m_max":[11.2,12.6],"temperature_2m_min":[5.5,4.4],"precipitation_probability_max":[60,90],"precipitation_sum":[2.1,14.0],"wind_speed_10m_max":[52.0,30.0]}}""", "Marseille")
        assertEquals(11 to Sky.FAIR, cast.now to cast.sky); assertEquals(HourCast(15, 10, Sky.RAIN, 45), cast.hours.first())
        assertEquals(DayCast("2026-12-28", 4, 13, Sky.STORM, 90, 14.0, 30), cast.days[1]); assertTrue(cast.told(1).contains("prends un parapluie, vent jusqu’à 52 km/h"))
    }

    @Test fun questSearchesAreCleaned() {
        assertEquals(listOf("Prix du vélo 2026", "Avis vélo"), questSearches("Voici les recherches :\n1. Prix du vélo 2026\n- \"Avis vélo\"\n2) prix du vélo 2026", "x"))
        assertEquals(listOf("quel vélo choisir"), questSearches("", "cherche sur internet quel vélo choisir"))
        val found = (1..5).map { Source("t$it", "https://site$it.fr/", "texte") }
        assertEquals(3, gather(emptyList(), found).size); assertEquals(5, gather(found.take(3), found).size)
    }

    @Test fun miniAppsAreDetectedAndSealed() {
        for (text in listOf("Crée une mini-application : un minuteur", "Fais-moi un jeu de morpion", "code une calculatrice", "je voudrais un quiz sur la Provence")) assertTrue(text, wantsApp(text, null))
        for (text in listOf("Quels sont les meilleurs jeux ?", "Écris un script python pour un jeu", "Explique ce qu’est une application", "Fais une liste de jeux", "Ajoute du sel")) assertFalse(text, wantsApp(text, null))
        val app = ChatMessage(1, "Voilà :\n```html\n<!DOCTYPE html><html><button>Go</button></html>\n```\nTouche Go.", false)
        assertEquals("<!DOCTYPE html><html><button>Go</button></html>", appIn(app.text)); assertTrue(wantsApp("Ajoute un score", app)); assertNull(appIn("```kotlin\nval html = 1\n```"))
        assertTrue(sealed(appIn(app.text)!!).startsWith("<!DOCTYPE html><html><head><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'"))
    }
}
