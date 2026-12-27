package fr.minot.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File
import kotlin.math.ln
import kotlin.math.log10

/** Ce que le détecteur sait du téléphone. Rien de tout cela n’est envoyé. */
data class Phone(val ram: Long, val free: Long, val cores: Int, val megahertz: Int, val soc: String? = null, val arm64: Boolean = true) {
    /** Puissance de calcul, de 0 (entrée de gamme) à 2 (haut de gamme). La mémoire et la fréquence en donnent une bonne idée. */
    val tier: Int get() = when {
        arm64 && ram >= 10_000_000_000 && (megahertz == 0 || megahertz >= 2900) -> 2
        arm64 && ram >= 5_500_000_000 && (megahertz == 0 || megahertz >= 2200) -> 1
        else -> 0
    }
    companion object {
        fun of(context: Context): Phone {
            val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
            val cores = Runtime.getRuntime().availableProcessors()
            val speed = (0 until cores).maxOfOrNull { i -> runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toInt() / 1000 }.getOrDefault(0) } ?: 0
            val free = runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(0L)
            return Phone(memory.totalMem, free, cores, speed, deviceSoc(), "arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS)
        }
    }
}

/** Résultat d’un essai réel d’un modèle sur ce téléphone. */
data class Trial(
    val at: Long,
    /** Réponses justes au petit examen, sur [asked]. */
    val good: Int = 0, val asked: Int = 0,
    /** Jetons écrits par seconde. */
    val speed: Double = 0.0,
    val accelerator: Accelerator? = null,
    /** Images reconnues : null si le modèle n’a pas été testé là-dessus. */
    val sees: Boolean? = null,
    /** Dictée : part des mots bien compris, et secondes de calcul. */
    val words: Double = 0.0, val seconds: Double = 0.0,
    val failed: Boolean = false,
)

enum class Need(val title: String) { CHAT("Discuter"), QUICK("Répondre vite"), VISION("Lire tes photos"), LISTEN("Écouter ta voix"), LONG("Longs documents") }

data class Advice(val model: AiModel, val need: Need, val score: Double,
    /** Jetons par seconde pour une discussion, secondes pour dix secondes de parole en dictée. */
    val pace: Double, val measured: Boolean, val reason: String, val trial: Trial? = null)

/**
 * Classe les modèles pour un téléphone. Aucune liste de noms à tenir à jour : tout vient des fiches publiques
 * (taille, paramètres, date, langues, usage) et des essais faits sur le téléphone. Un modèle publié demain est noté comme les autres.
 */
internal object Detector {
    fun rank(models: List<AiModel>, phone: Phone, trials: Map<String, Trial>, need: Need, installed: (AiModel) -> Boolean = { false }, now: Long = System.currentTimeMillis()): List<Advice> {
        val role = if (need == Need.LISTEN) ModelRole.TRANSCRIPTION else ModelRole.CONVERSATION
        val able = models.filter { it.role == role && fits(it, phone, installed(it)) && trials[it.id]?.failed != true && when (need) {
            Need.VISION -> !it.long && (it.vision || trials[it.id]?.sees == true) && trials[it.id]?.sees != false
            Need.LONG -> it.long
            Need.LISTEN -> !Regex("""[.\-]en\b""").containsMatchIn(it.fileName)
            else -> !it.long
        } }
        if (need == Need.LISTEN) return able.map { listen(it, phone, trials[it.id]) }.sortedByDescending { it.score }.distinctBy { family(it.model) }
        val pace = calibrate(models, phone, trials)
        val all = able.map { chat(it, need, pace, trials[it.id], now) }.sortedByDescending { it.score }.distinctBy { family(it.model) }
        if (need != Need.QUICK) return all
        // Rapide : nettement plus vif que le meilleur modèle, sans tomber sous un français correct.
        val best = rank(models, phone, trials, Need.CHAT, installed, now).firstOrNull() ?: return all
        return all.filter { it.pace >= best.pace * 1.6 && it.model.id != best.model.id }
    }

    /** Il faut la place du fichier, et assez de mémoire pour le modèle, la discussion et Android. */
    fun fits(model: AiModel, phone: Phone, installed: Boolean = false): Boolean =
        (if (model.long) model.recommendedRamBytes <= phone.ram * 19 / 20 else model.recommendedRamBytes <= phone.ram * 7 / 10) &&
            (installed || phone.free <= 0 || model.sizeBytes + 700_000_000L < phone.free) && (phone.arm64 || !model.long)

    /** Vitesse probable : la mémoire du téléphone limite l’écriture, donc deux fois plus lourd veut dire deux fois plus lent. */
    private fun calibrate(models: List<AiModel>, phone: Phone, trials: Map<String, Trial>): Double {
        val seen = models.mapNotNull { m -> trials[m.id]?.takeIf { it.speed > 0 && !it.failed && m.role == ModelRole.CONVERSATION }?.let { it.speed * gigabytes(m) } }.sorted()
        // Un seul très petit modèle ne dit pas tout : la mesure est tempérée par l’estimation de départ.
        val guess = when (phone.tier) { 2 -> 62.0; 1 -> 32.0; else -> 14.0 }
        return if (seen.isEmpty()) guess else (guess + seen[seen.size / 2] * 3) / 4
    }
    private fun gigabytes(model: AiModel) = (model.sizeBytes / 1e9 / active(model.name)).coerceAtLeast(.35)
    /** Un modèle « 30B-A3B » n’utilise qu’une partie de ses paramètres pour chaque mot. */
    private fun active(name: String): Double {
        val all = billions(name); val used = Regex("""(?i)(?<![a-z0-9])A(\d+(?:\.\d+)?)B""").find(name)?.groupValues?.get(1)?.toDoubleOrNull() ?: return 1.0
        return if (all > used && used > 0) all / used else 1.0
    }
    fun billions(name: String): Double {
        Regex("""(?i)(?<![a-z0-9.])E?(\d+(?:\.\d+)?)\s?B(?![a-z])""").find(name.replace('_', '-'))?.let { return it.groupValues[1].toDouble() }
        return Regex("""(?i)(?<![a-z0-9.])(\d+)\s?M(?![a-z])""").find(name.replace('_', '-'))?.let { it.groupValues[1].toDouble() / 1000 } ?: 0.0
    }

    private fun chat(model: AiModel, need: Need, calibration: Double, trial: Trial?, now: Long): Advice {
        val giga = model.sizeBytes / 1e9
        // Un fichier très compressé n’a plus toute l’intelligence annoncée par son nombre de paramètres.
        val brain = (model.billions.takeIf { it > 0 } ?: billions(model.name).takeIf { it > 0 } ?: (giga * 1.4)).coerceAtMost(giga * 2.1)
        val age = if (model.born > 0) (now - model.born) / 31_557_600_000.0 else 1.5
        val pace = trial?.speed?.takeIf { it > 0 } ?: (calibration / gigabytes(model))
        var score = 24 * ln(1 + brain) / ln(2.0)
        // Les petits modèles progressent vite : une année de recherche vaut presque un doublement de taille.
        score += 14 * (2.5 - age).coerceIn(0.0, 2.5)
        score += when { model.french == true -> 7.0; model.french == false -> -30.0; Regex("(?i)gemma|qwen|mistral|ministral|mixtral|llama|muse").containsMatchIn(model.name) -> 6.0; else -> -10.0 }
        score += (log10(1.0 + model.fans) - 3).coerceIn(0.0, 3.5) * 3
        score -= when { pace < 4 -> 45.0; pace < 7 -> 22.0; pace < 11 -> 8.0; pace < 15 -> 2.0; else -> 0.0 }
        if (need == Need.QUICK) score += 10 * (ln(pace / 15) / ln(2.0)).coerceIn(-2.0, 1.6)
        if (trial != null && trial.asked > 0) score += (trial.good.toDouble() / trial.asked - .7) * 90
        val measured = (trial?.speed ?: 0.0) > 0
        val reason = when {
            trial != null && trial.asked > 0 -> "Essayé sur ton téléphone : ${trial.good} bonne${if (trial.good > 1) "s" else ""} réponse${if (trial.good > 1) "s" else ""} sur ${trial.asked}."
            need == Need.LONG -> "Garde un livre entier en tête."
            need == Need.QUICK -> "Répond vite et ménage la batterie."
            need == Need.VISION -> "Le meilleur qui lit les images et tient dans ta mémoire."
            else -> (if (pace >= 11) "Le plus fort qui reste fluide ici" else "Le plus fort pour ta mémoire, mais un peu lent") + listOfNotNull(if (model.french == true) "français annoncé par l’auteur" else null, if (model.born > 0 && age < .5) "sorti récemment" else null, if (model.fans > 500_000) "très utilisé" else null)
                .joinToString("") { ", $it" } + "."
        }
        return Advice(model, need, score, pace, measured, reason, trial)
    }

    private fun listen(model: AiModel, phone: Phone, trial: Trial?): Advice {
        val name = (model.fileName + " " + model.name + " " + model.repoId).lowercase()
        val french = model.french == true || Regex("french|français|[-_.]fr[-_.]").containsMatchIn(name)
        val light = "turbo" in name || "distil" in name
        // Note de compréhension, puis coût de calcul par rapport à un grand modèle.
        val (skill, cost) = when {
            "large" in name -> (if ("v1" in name) 70.0 else if ("v2" in name) 76.0 else 82.0) + (if (french) 4 else 0) - (if (light && !french) 1 else 0) to if (light) 1.1 else 1.9
            "medium" in name -> 66.0 to 1.0
            "small" in name -> 54.0 + (if (french) 5 else 0) to .2
            "base" in name -> 32.0 + (if (french) 5 else 0) to .07
            "tiny" in name -> 14.0 + (if (french) 5 else 0) to .04
            // Un nom inconnu, publié plus tard : la taille du fichier sert de repère.
            else -> (model.sizeBytes / 1e9).coerceAtMost(1.5).let { 30 + it * 40 to it }
        }
        // Un fichier non compressé demande plus de mémoire à relire pour un gain à peine audible.
        val heavy = Regex("q[4-8]").containsMatchIn(name).let { if (it) 1.0 else 1.5 }
        val pace = trial?.seconds?.takeIf { it > 0 } ?: (cost * heavy * when (phone.tier) { 2 -> 4.0; 1 -> 11.0; else -> 26.0 })
        var score = skill - model.sizeBytes / 1e9 - when { pace > 15 -> 60.0; pace > 8 -> 36.0; pace > 5 -> 12.0; pace > 3 -> 3.0; else -> 0.0 }
        if (trial != null && trial.words > 0) score += (trial.words - .85) * 80
        val reason = when {
            trial != null && trial.words > 0 -> "Essayé ici : ${(trial.words * 100).toInt()} % des mots compris."
            french -> "Entraîné spécialement pour le français."
            pace <= 3 -> "Bonne écoute, texte presque immédiat."
            else -> "Très bonne écoute, un peu plus d’attente."
        }
        return Advice(model, Need.LISTEN, score, pace, (trial?.seconds ?: 0.0) > 0, reason, trial)
    }

    /** Une seule variante par modèle : la mieux notée. */
    private fun family(model: AiModel) = if (model.role == ModelRole.TRANSCRIPTION) model.name.lowercase().replace(Regex("""\s*(q\d.*|bin)$"""), "") else (model.repoId.ifBlank { model.id } + model.vision + model.long).lowercase()

    /** Meilleur modèle absent du téléphone, s’il dépasse vraiment ce qui est installé. */
    fun upgrade(ranked: List<Advice>, installed: (AiModel) -> Boolean): Advice? {
        val best = ranked.firstOrNull() ?: return null
        val own = ranked.filter { installed(it.model) }.maxOfOrNull { it.score }
        return best.takeIf { !installed(it.model) && (own == null || it.score > own + 6) }
    }
}
