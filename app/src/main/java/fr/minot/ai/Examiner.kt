package fr.minot.ai

import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.edit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale

/** Résultats des essais, gardés sur le téléphone et jamais envoyés. */
class TrialStore(context: Context) {
    private val saved = context.getSharedPreferences("minot_trials", Context.MODE_PRIVATE)
    fun all(): Map<String, Trial> = saved.all.mapNotNull { (id, raw) -> read(raw as? String)?.let { id to it } }.toMap()
    operator fun get(id: String): Trial? = read(saved.getString(id, null))
    operator fun set(id: String, trial: Trial) = saved.edit { putString(id, JSONObject().put("at", trial.at).put("good", trial.good).put("asked", trial.asked).put("speed", trial.speed)
        .put("accelerator", trial.accelerator?.name).put("sees", trial.sees).put("words", trial.words).put("seconds", trial.seconds).put("failed", trial.failed).toString()) }
    /** Une mesure de vitesse seule, venue de la page Performances. */
    fun speed(id: String, speed: Double, accelerator: Accelerator) { this[id] = (this[id] ?: Trial(0)).copy(at = System.currentTimeMillis(), speed = speed, accelerator = accelerator, failed = false) }
    private fun read(raw: String?): Trial? = raw?.let { runCatching {
        JSONObject(it).run { Trial(getLong("at"), getInt("good"), getInt("asked"), getDouble("speed"), optString("accelerator").let { n -> Accelerator.entries.firstOrNull { a -> a.name == n } },
            if (isNull("sees")) null else getBoolean("sees"), getDouble("words"), getDouble("seconds"), getBoolean("failed")) }
    }.getOrNull() }
}

internal class Question(val text: String, val right: (String) -> Boolean)
internal fun plain(text: String) = Normalizer.normalize(text.lowercase(Locale.FRENCH), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[\\s\u00a0\u202f’']+"), " ").trim()
private fun number(text: String, value: Int) = Regex("(?<!\\d)$value(?!\\d)").containsMatchIn(text)

/** Petit examen en français. Chaque réponse se vérifie sans l’aide d’un autre modèle, donc il vaut aussi pour les modèles à venir. */
internal val exam = listOf(
    Question("Combien font 17 fois 6 ? Réponds seulement par le nombre.") { number(it, 102) },
    Question("Quelle est la capitale de l’Australie ? Réponds en un mot.") { "canberra" in it },
    Question("Donne le pluriel de « cheval ». Réponds en un mot.") { "chevaux" in it },
    Question("Conjugue « finir » au futur simple avec « nous ». Réponds seulement par le verbe conjugué.") { "finirons" in it },
    Question("Traduis en français, sans rien ajouter : « The library opens at nine tomorrow. »") { "bibliotheque" in it && "demain" in it },
    Question("Message : « Rendez-vous mardi à 14 h 30 avec le docteur Morel, puis dîner à 20 h. » À quelle heure est le docteur ? Réponds seulement par l’heure.") { Regex("14 ?(h|:|heures) ?30").containsMatchIn(it) && !number(it, 20) },
    Question("Marie a 12 pommes. Elle en donne la moitié à Paul, puis en achète 5. Combien en a-t-elle ? Réponds seulement par le nombre.") { number(it, 11) },
    Question("Quel mot est l’intrus : pomme, poire, marteau, cerise ? Réponds en un mot.") { "marteau" in it && "pomme" !in it },
)

/** Part des mots de [said] retrouvés dans l’ordre dans [heard]. */
internal fun understood(said: String, heard: String): Double {
    fun words(text: String) = plain(text).split(Regex("[^\\p{L}\\d]+")).filter { it.isNotEmpty() }
    val a = words(said); val b = words(heard)
    if (a.isEmpty()) return 0.0
    var row = IntArray(b.size + 1) { it }
    for (i in a.indices) { val next = IntArray(b.size + 1); next[0] = i + 1; for (j in b.indices) next[j + 1] = minOf(row[j] + if (a[i] == b[j]) 0 else 1, row[j + 1] + 1, next[j] + 1); row = next }
    return (1 - row[b.size].toDouble() / a.size).coerceIn(0.0, 1.0)
}

/** Son 16 bits d’un fichier WAV, ramené à 16 kHz mono comme l’attend Whisper. */
internal fun samples(wav: ByteArray): FloatArray {
    val data = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    require(wav.size > 44 && String(wav, 0, 4) == "RIFF")
    var at = 12; var rate = 16_000; var channels = 1
    while (at + 8 <= wav.size) {
        val name = String(wav, at, 4); val size = data.getInt(at + 4).let { if (it < 0 || at + 8L + it > wav.size) wav.size - at - 8 else it }
        if (name == "fmt ") { require(data.getShort(at + 8).toInt() == 1 && data.getShort(at + 22).toInt() == 16); channels = data.getShort(at + 10).toInt(); rate = data.getInt(at + 12) }
        if (name == "data") {
            val frames = size / 2 / channels
            val input = FloatArray(frames) { data.getShort(at + 8 + it * 2 * channels) / 32768f }
            return FloatArray((frames * 16_000L / rate).toInt()) { i -> val x = i.toDouble() * rate / 16_000; val k = x.toInt(); val b = input[minOf(k + 1, frames - 1)]; (input[k] + (b - input[k]) * (x - k)).toFloat() }
        }
        at += 8 + size + size % 2
    }
    error("Son illisible")
}

/** Fait passer de vrais essais à un modèle installé : vitesse, français, images, dictée. */
class Examiner(private val context: Context, private val engine: ChatEngine, private val store: AcceleratorStore, private val hear: suspend (AiModel, FloatArray) -> String,
               private val speak: suspend (String) -> FloatArray? = { VoiceSample(context).record(it) }) {
    /** [step] reçoit l’avancement, de 0 à 1, et ce qui se passe. */
    suspend fun run(model: AiModel, step: (Float, String) -> Unit): Trial =
        if (model.role == ModelRole.TRANSCRIPTION) listen(model, step) else talk(model, step)

    private suspend fun talk(model: AiModel, step: (Float, String) -> Unit): Trial {
        val now = System.currentTimeMillis()
        val routes = withContext(Dispatchers.IO) { engine.candidates(model) }
        val results = routes.mapIndexed { i, route -> step(.45f * i / routes.size, "Vitesse sur ${route.label}"); engine.bench(model, route) }
        val best = fastest(results)
        best?.let { store.rememberFastest(model.id, it) }
        step(.45f, "Ouverture du modèle")
        try { engine.load(model) } catch (stop: CancellationException) { throw stop } catch (_: Exception) { return Trial(now, failed = true) }
        var good = 0
        exam.forEachIndexed { i, question ->
            step(.5f + .4f * i / exam.size, "Question ${i + 1} sur ${exam.size}")
            val answer = try { withTimeoutOrNull(60_000) { engine.once("Tu réponds en français, le plus brièvement possible.", question.text, 40) } } catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
            if (answer != null && question.right(plain(answer))) good++
        }
        val sees = if (!withContext(Dispatchers.IO) { engine.seesImages(model) }) (if (model.vision) false else null) else { step(.92f, "Lecture d’une image"); look(model) }
        val speed = results.filter { it.error == null }.let { all -> all.firstOrNull { it.accelerator == best } ?: all.maxByOrNull { it.decode } }
        return Trial(now, good, exam.size, speed?.decode ?: 0.0, best, sees, failed = speed == null && good == 0)
    }

    /** Groak dessine lui-même l’image : la bonne réponse est connue. */
    private suspend fun look(model: AiModel): Boolean = try {
        val request = ChatRequest(-7, -8, "Tu décris les images en français, en une phrase.", emptyList(), "Quelle forme vois-tu, de quelle couleur, et quel nombre est écrit dedans ?", listOf(card()), 80)
        val answer = withTimeoutOrNull(180_000) { plain(engine.reply(model, request).toList().joinToString("")) }.orEmpty()
        listOf("rouge" in answer, Regex("cercle|rond|disque").containsMatchIn(answer), number(answer, 47)).count { it } >= 2
    } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }

    private fun card(): ByteArray {
        val bitmap = Bitmap.createBitmap(448, 448, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawCircle(224f, 224f, 170f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(214, 32, 32) })
            drawText("47", 224f, 278f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 150f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD })
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); bitmap.recycle() }.toByteArray()
    }

    private suspend fun listen(model: AiModel, step: (Float, String) -> Unit): Trial {
        step(.1f, "Enregistrement d’une phrase témoin")
        val sound = speak(SENTENCE) ?: throw IllegalStateException("Aucune voix française hors ligne n’est installée : l’essai a besoin d’une phrase témoin.")
        step(.4f, "Chargement et écoute")
        // Premier passage pour charger le modèle, second pour mesurer.
        return try {
            hear(model, sound)
            step(.7f, "Mesure")
            val start = System.nanoTime(); val text = hear(model, sound)
            Trial(System.currentTimeMillis(), words = understood(SENTENCE, text), seconds = (System.nanoTime() - start) / 1e9 * (10 / (sound.size / 16_000.0)).coerceIn(1.0, 2.0))
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { Trial(System.currentTimeMillis(), failed = true) }
    }

    internal companion object { const val SENTENCE = "Demain matin, rappelle-moi d’acheter du pain, trois citrons et des piles pour la télécommande, puis d’appeler Claire avant midi." }
}

/** Fait dire une phrase à la voix du téléphone, dans un fichier et non dans le haut-parleur. */
internal class VoiceSample(private val context: Context) {
    suspend fun record(text: String): FloatArray? {
        val ready = CompletableDeferred<Boolean>()
        val tts = withContext(Dispatchers.Main) { TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) } }
        val file = File.createTempFile("essai", ".wav", context.cacheDir)
        try {
            if (withTimeoutOrNull(8000) { ready.await() } != true) return null
            val voice = runCatching { tts.voices }.getOrNull().orEmpty().filter { it.locale.language in setOf("fr", "fra") && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                .maxByOrNull { it.quality } ?: return null
            tts.voice = voice
            val done = CompletableDeferred<Boolean>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { done.complete(true) }
                @Deprecated("Remplacé par la version avec un code") override fun onError(id: String?) { done.complete(false) }
                override fun onError(id: String?, code: Int) { done.complete(false) }
            })
            if (tts.synthesizeToFile(text, Bundle(), file, "essai") != TextToSpeech.SUCCESS || withTimeoutOrNull(30_000) { done.await() } != true) return null
            return withContext(Dispatchers.IO) { runCatching { samples(file.readBytes()) }.getOrNull() }
        } finally { runCatching { tts.shutdown() }; file.delete() }
    }
}

/** Le moteur le plus agréable : la vitesse de lecture compte quatre fois moins que celle de l’écriture. */
internal fun fastest(results: List<BenchResult>): Accelerator? = results.filter { it.error == null && it.decode > 0 && it.prefill > 0 }
    .minByOrNull { 400 / it.prefill + 100 / it.decode }?.accelerator
