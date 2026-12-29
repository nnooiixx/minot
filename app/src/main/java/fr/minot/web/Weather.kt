package fr.minot.web

import fr.minot.text.fold
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant

import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

enum class Sky(val label: String) { CLEAR("ciel dégagé"), FAIR("quelques nuages"), CLOUDY("ciel couvert"), FOG("brouillard"), RAIN("pluie"), SNOW("neige"), STORM("orages") }

data class HourCast(val hour: Int, val degrees: Int, val sky: Sky, val rain: Int?)
/** [rain] en pourcentage de risque, ou null si la source ne le donne pas. [water] en millimètres. */
data class DayCast(val date: String, val low: Int, val high: Int, val sky: Sky, val rain: Int?, val water: Double, val wind: Int)
/** [focus] : jour demandé, 0 pour aujourd’hui. */
data class Forecast(val place: String, val source: String, val now: Int, val sky: Sky, val night: Boolean, val wind: Int, val hours: List<HourCast>, val days: List<DayCast>, val focus: Int = 0)

/** [place] null : la ville manque. [span] : nombre de jours demandés. */
internal data class WeatherAsk(val place: String?, val day: Int = 0, val span: Int = 1)

private const val START = """^(?:(?:dis|hey|ok|salut|bonjour)[ ,]+)?(?:(?:groak|groac|croak|minot)[ ,]+)?(?:(?:est-ce que |est-ce qu'|tu peux |peux-tu |dis-moi |donne(?:-moi)? |affiche |montre(?:-moi)? |cherche |regarde |et )*)"""
private fun rx(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
private val subject = rx(START + """(?:(?:quelle est |c'est quoi |quelles sont |il y a quoi comme )?(?:la |les )?(?:m[ée]t[ée]os?|pr[ée]visions?(?: m[ée]t[ée]o)?)(?!\p{L})|quel temps (?:fait-il|fera-t-il|il fait|il fera|va-t-il faire|il va faire)|(?:il fait|fait-il|il fera|fera-t-il) (?:quel temps|beau|froid|chaud|combien|quelle temp[ée]rature)|(?:va-t-il|il va|risque-t-il de|il risque de) (?:pleuvoir|neiger|faire (?:beau|froid|chaud))|il (?:pleut|neige|pleuvra|neigera)|pleut-il|quelle temp[ée]rature (?:fait-il|fera-t-il|il fait|il fera))""")
private val whole = rx("""\b(?:de |pour |cette |toute )?(?:la )?semaine(?: prochaine)?\b|\b(?:les )?(?:\d+|sept) (?:prochains )?jours\b""")
private val weekend = rx("""\b(?:ce |le )?week-?end\b""")
private val when_ = rx("""(?<!\p{L})(?:aujourd'hui|(?:ce |cet )?(?:matin|midi|apr[èe]s-midi|soir)|cette nuit|en ce moment|maintenant|actuellement|dehors|apr[èe]s-demain|demain)(?!\p{L})""")
private val names = listOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")
private val dayName = rx("""(?<!\p{L})(?:ce |le )?(${names.joinToString("|")})(?: prochain)?(?!\p{L})""")
private val link = rx("""^(?:[\s,:]+|(?:à|a|au|aux|en|sur|de|du|des|pour|dans|chez|la ville de|s'il te pla[iî]t)(?=\s)|d'|l')+""")

/** Reconnaît une vraie question de météo. Au moindre doute, le modèle répond. */
internal fun weatherAsk(input: String, today: Int = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)): WeatherAsk? {
    val text = input.trim().replace('’', '\'').replace('\u00a0', ' ').trimEnd('?', '!', '.', ' ')
    if (text.length > 90 || '\n' in text) return null
    // « Météo » seul, ou suivi d’une ville.
    val found = subject.find(text) ?: return null
    var rest = text.substring(found.range.last + 1)
    var day = 0
    var span = 1
    whole.find(rest)?.let { span = 7; rest = rest.removeRange(it.range) }
    weekend.find(rest)?.let { day = (Calendar.SATURDAY - today + 7) % 7; span = if (today == Calendar.SUNDAY) 1.also { day = 0 } else 2; rest = rest.removeRange(it.range) }
    dayName.find(rest)?.let { day = (names.indexOf(it.groupValues[1].lowercase()) + 1 - today + 7) % 7; rest = rest.removeRange(it.range) }
    while (true) {
        val m = when_.find(rest) ?: break
        val word = m.value.fold()
        if (word.startsWith("apres-demain")) day = 2 else if (word == "demain") day = 1
        rest = rest.removeRange(m.range)
    }
    val place = rest.replace(Regex("\\s+"), " ").replace(link, "").trim(' ', ',', ':', '-').replace(rx("""(?:\s+|^)(?:à|a|en|sur|pour|de|le|la|s'il te pla[iî]t|stp|svp)$"""), "").trim()
    if (place.isEmpty()) return WeatherAsk(null, day, span)
    if (place.length > 45 || place.split(' ').size > 5 || place.any { it.isDigit() || it in "?!;«»\"()" } ||
        place.fold().split(' ', '\'').any { it in setOf("que", "qui", "quoi", "si", "et", "ou", "mais", "mars", "lune", "planete", "pour", "avec", "sans", "hier", "histoire", "comment", "pourquoi", "mois", "ete", "hiver", "ici", "chez") })
        return if (place.fold() in setOf("ici", "chez moi")) WeatherAsk(null, day, span) else null
    return WeatherAsk(place.replaceFirstChar(Char::uppercase), day, span)
}

/** Prévisions libres et sans compte : Open-Meteo, puis l’institut norvégien. Seul le nom de la ville est envoyé. */
internal class Weather(private val get: suspend (HttpUrl) -> String) {
    private class Spot(val name: String, val lat: Double, val lon: Double, val zone: String)

    /** Null si la ville est inconnue ou si aucun service ne répond. */
    suspend fun forecast(place: String, day: Int): Forecast? = cast(attempt { find(place) }, day)
    /** Ville trouvée par le téléphone : ses coordonnées à elle suffisent, jamais celles de l’utilisateur. */
    suspend fun forecast(place: fr.minot.place.Place, day: Int): Forecast? = cast(Spot(place.name, place.lat, place.lon, java.util.TimeZone.getDefault().id), day)
    private suspend fun cast(spot: Spot?, day: Int): Forecast? {
        if (spot == null) return null
        val cast = attempt { openMeteo(get(open(spot)), spot.name) } ?: attempt { norway(get(met(spot)), spot.name, ZoneId.of(spot.zone)) }
        return cast?.takeIf { it.days.size > day }?.copy(focus = day)
    }
    private suspend fun <T> attempt(run: suspend () -> T?): T? = try { run() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private suspend fun find(place: String): Spot? {
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder().addQueryParameter("name", place).addQueryParameter("count", "5").addQueryParameter("language", "fr").build()
        val list = JSONObject(get(url)).optJSONArray("results") ?: return null
        val all = (0 until list.length()).map(list::getJSONObject)
        val wanted = place.plain()
        // Une ville du même nom exact d’abord, la plus peuplée ensuite.
        val best = all.filter { it.getString("name").plain() == wanted }.maxByOrNull { it.optInt("population") } ?: all.firstOrNull() ?: return null
        return Spot(best.getString("name"), best.getDouble("latitude"), best.getDouble("longitude"), best.optString("timezone").ifBlank { "Europe/Paris" })
    }
    private fun String.plain() = fold().replace(Regex("[^a-z]"), "")
    private fun Double.short() = String.format(Locale.ROOT, "%.2f", this)
    private fun open(s: Spot) = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder().addQueryParameter("latitude", s.lat.short()).addQueryParameter("longitude", s.lon.short())
        .addQueryParameter("current", "temperature_2m,weather_code,wind_speed_10m,is_day").addQueryParameter("hourly", "temperature_2m,weather_code,precipitation_probability")
        .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,wind_speed_10m_max")
        .addQueryParameter("timezone", s.zone).addQueryParameter("forecast_days", "8").build()
    private fun met(s: Spot) = "https://api.met.no/weatherapi/locationforecast/2.0/compact".toHttpUrl().newBuilder().addQueryParameter("lat", s.lat.short()).addQueryParameter("lon", s.lon.short()).build()
}

internal fun skyOf(code: Int): Sky = when (code) {
    0, 1 -> Sky.CLEAR; 2 -> Sky.FAIR; 3 -> Sky.CLOUDY; 45, 48 -> Sky.FOG; in 71..77, 85, 86 -> Sky.SNOW; in 95..99 -> Sky.STORM; in 51..82 -> Sky.RAIN; else -> Sky.CLOUDY
}
internal fun skyOf(symbol: String): Sky = when {
    "thunder" in symbol -> Sky.STORM; "snow" in symbol || "sleet" in symbol -> Sky.SNOW; "rain" in symbol -> Sky.RAIN; symbol.startsWith("fog") -> Sky.FOG
    symbol.startsWith("clearsky") -> Sky.CLEAR; symbol.startsWith("fair") || symbol.startsWith("partly") -> Sky.FAIR; else -> Sky.CLOUDY
}

internal fun openMeteo(raw: String, place: String): Forecast {
    val root = JSONObject(raw)
    val now = root.getJSONObject("current")
    val hourly = root.getJSONObject("hourly"); val daily = root.getJSONObject("daily")
    val times = hourly.getJSONArray("time")
    val from = (0 until times.length()).firstOrNull { times.getString(it) >= now.getString("time").take(13) + ":00" } ?: 0
    fun JSONObject.at(name: String, i: Int) = optJSONArray(name)?.let { if (it.isNull(i)) null else it.getDouble(i) }
    val hours = (from until minOf(from + 24, times.length()) step 3).mapNotNull { i ->
        HourCast(times.getString(i).substring(11, 13).toInt(), hourly.at("temperature_2m", i)?.roundToInt() ?: return@mapNotNull null, skyOf(hourly.at("weather_code", i)?.toInt() ?: 3), hourly.at("precipitation_probability", i)?.toInt())
    }
    val dates = daily.getJSONArray("time")
    val days = (0 until dates.length()).mapNotNull { i ->
        DayCast(dates.getString(i), daily.at("temperature_2m_min", i)?.roundToInt() ?: return@mapNotNull null, daily.at("temperature_2m_max", i)?.roundToInt() ?: return@mapNotNull null,
            skyOf(daily.at("weather_code", i)?.toInt() ?: 3), daily.at("precipitation_probability_max", i)?.toInt(), daily.at("precipitation_sum", i) ?: 0.0, daily.at("wind_speed_10m_max", i)?.roundToInt() ?: 0)
    }
    return Forecast(place, "Open-Meteo", now.getDouble("temperature_2m").roundToInt(), skyOf(now.getInt("weather_code")), now.optInt("is_day", 1) == 0, now.getDouble("wind_speed_10m").roundToInt(), hours, days)
}

internal fun norway(raw: String, place: String, zone: ZoneId): Forecast {
    class Step(val at: LocalDateTime, val degrees: Double, val wind: Double, val symbol: String?, val water: Double, val long: Boolean)
    val series = JSONObject(raw).getJSONObject("properties").getJSONArray("timeseries")
    val steps = (0 until series.length()).map { i ->
        val item = series.getJSONObject(i); val data = item.getJSONObject("data"); val here = data.getJSONObject("instant").getJSONObject("details")
        val hour = data.optJSONObject("next_1_hours"); val next = hour ?: data.optJSONObject("next_6_hours")
        Step(LocalDateTime.ofInstant(Instant.parse(item.getString("time")), zone), here.getDouble("air_temperature"), here.optDouble("wind_speed", 0.0) * 3.6,
            next?.optJSONObject("summary")?.optString("symbol_code"), next?.optJSONObject("details")?.optDouble("precipitation_amount", 0.0) ?: 0.0, hour == null)
    }
    val first = steps.first()
    val days = steps.groupBy { it.at.toLocalDate() }.filter { (date, list) -> date == first.at.toLocalDate() || list.size >= 4 }.map { (date, list) ->
        val water = list.sumOf { it.water }
        val seen = list.filter { it.at.hour in 7..21 }.ifEmpty { list }.mapNotNull { it.symbol }.map(::skyOf)
        // La pluie compte si elle est notable. Sinon, le ciel le plus fréquent de la journée.
        val sky = if (water >= 1) seen.filter { it >= Sky.RAIN }.maxOrNull() else null
        DayCast(date.toString(), list.minOf { it.degrees }.roundToInt(), list.maxOf { it.degrees }.roundToInt(), sky ?: seen.filter { it < Sky.RAIN }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: seen.firstOrNull() ?: Sky.CLOUDY,
            null, water, list.maxOf { it.wind }.roundToInt())
    }
    return Forecast(place, "MET Norway", first.degrees.roundToInt(), skyOf(first.symbol.orEmpty()), first.symbol?.endsWith("_night") ?: (first.at.hour !in 7..20), first.wind.roundToInt(),
        steps.filter { !it.long }.take(24).filterIndexed { i, _ -> i % 3 == 0 }.map { HourCast(it.at.hour, it.degrees.roundToInt(), skyOf(it.symbol.orEmpty()), null) }, days.take(8))
}

internal fun dayLabel(date: String, index: Int): String = when (index) { 0 -> "Aujourd’hui"; 1 -> "Demain"; else -> SimpleDateFormat("EEEE", Locale.FRANCE).format(SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(date)!!).replaceFirstChar(Char::uppercase) }

/** Ce que Groak dit, écrit ou lu à voix haute. */
internal fun Forecast.told(span: Int): String {
    fun wet(d: DayCast) = when {
        d.sky == Sky.SNOW -> "de la neige est attendue"
        (d.rain ?: 0) >= 50 || d.water >= 1 -> "prends un parapluie"
        (d.rain ?: 0) >= 25 -> "une averse est possible"
        else -> "pas de pluie prévue"
    }
    fun line(i: Int): String { val d = days[i]; return "${dayLabel(d.date, i)} : ${d.sky.label}, de ${d.low} à ${d.high} °C, ${wet(d)}" + if (d.wind >= 45) ", vent jusqu’à ${d.wind} km/h." else "." }
    return when {
        span >= 7 -> "À $place cette semaine, entre ${days.minOf { it.low }} et ${days.maxOf { it.high }} °C. " + days.withIndex().filter { (_, d) -> d.sky >= Sky.RAIN }.let { wet -> if (wet.isEmpty()) "Pas de pluie prévue." else "Temps humide : " + wet.joinToString(", ") { (i, d) -> dayLabel(d.date, i).lowercase() } + "." }
        span > 1 -> "À $place ce week-end.\n" + (focus until minOf(focus + span, days.size)).joinToString("\n") { line(it) }
        focus == 0 -> "Il fait **$now °C** à $place, ${sky.label}. ${line(0)}"
        else -> "À $place, ${line(focus).replaceFirstChar(Char::lowercase)}"
    }
}

internal fun Forecast.toJson(): String = JSONObject().put("type", "weather").put("place", place).put("source", source).put("now", now).put("sky", sky.name).put("night", night).put("wind", wind).put("focus", focus)
    .put("hours", JSONArray(hours.map { JSONArray(listOf(it.hour, it.degrees, it.sky.name, it.rain ?: -1)) }))
    .put("days", JSONArray(days.map { JSONArray(listOf(it.date, it.low, it.high, it.sky.name, it.rain ?: -1, it.water, it.wind)) })).toString()
internal fun forecastFrom(raw: String): Forecast? = runCatching {
    val o = JSONObject(raw)
    fun list(name: String) = o.getJSONArray(name).let { a -> (0 until a.length()).map(a::getJSONArray) }
    Forecast(o.getString("place"), o.getString("source"), o.getInt("now"), Sky.valueOf(o.getString("sky")), o.getBoolean("night"), o.getInt("wind"),
        list("hours").map { HourCast(it.getInt(0), it.getInt(1), Sky.valueOf(it.getString(2)), it.getInt(3).takeIf { p -> p >= 0 }) },
        list("days").map { DayCast(it.getString(0), it.getInt(1), it.getInt(2), Sky.valueOf(it.getString(3)), it.getInt(4).takeIf { p -> p >= 0 }, it.getDouble(5), it.getInt(6)) }, o.getInt("focus"))
}.getOrNull()
