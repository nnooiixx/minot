package fr.minot.ai

/** Fenêtre minimale, connue pour fonctionner sur tous les téléphones visés. */
internal const val SMALL_WINDOW = 4096
/** Les modèles à contexte dynamique, comme Gemma 4, annoncent 4 096 mais acceptent bien plus. LiteRT-LM plafonne à cette valeur. */
internal const val DYNAMIC_MOST = 32_000
/** 0 laisse Groak choisir selon la mémoire du téléphone. */
internal val windowChoices = listOf(0, 4096, 8192, 16_384, 32_768)
internal val longChoices = listOf(0, 16_384, 32_768, 65_536, 131_072)

/** Précision des calculs sur GPU. */
enum class Precision {
    /** Réglage par défaut, vérifié : les chiffres sont recopiés sans erreur. */
    HALF,
    /** Calcul sur 32 bits, vérifié. Consomme plus de mémoire. */
    FULL,
    /** Aucun réglage GPU ne recopie fidèlement les chiffres au-delà d’environ 2 000 jetons. */
    LOOSE,
}

/**
 * Mémoire occupée par la fenêtre, en Mo. Processeur : mesuré avec Gemma 4 E2B et E4B. GPU : relevé public,
 * https://github.com/google-ai-edge/LiteRT-LM/issues/4096
 */
internal fun windowMegabytes(tokens: Int, accelerator: Accelerator?, precision: Precision?): Int =
    tokens * (if (accelerator == Accelerator.GPU && precision != Precision.FULL) 76 else 150) / 1000

/** Taille de contexte à ouvrir. [cap] est la dernière taille acceptée après un échec, ou 0. */
internal fun windowFor(most: Int, choice: Int, ram: Long, cap: Int = 0): Int {
    val wanted = if (choice > 0) choice else when {
        ram >= 15_000_000_000 -> 32_768
        ram >= 10_500_000_000 -> 16_384
        ram >= 7_000_000_000 -> 8192
        else -> SMALL_WINDOW
    }
    return minOf(wanted, if (cap > 0) cap else wanted, most.coerceAtLeast(SMALL_WINDOW)).coerceAtLeast(SMALL_WINDOW)
}

internal val probeNumbers = listOf("740318", "295167", "861504")
/**
 * Certains GPU Adreno et Mali abîment les chiffres placés après les 2 048 premiers jetons.
 * https://github.com/google-ai-edge/LiteRT-LM/issues/4001 : on les fait recopier une fois avant de s’y fier.
 */
internal fun probePrompt(): String = buildString {
    append("Texte :\n")
    repeat(130) { append("Le port se réveille doucement et les pêcheurs préparent leurs filets avant de partir en mer. ") }
    append("\nLes codes sont ${probeNumbers[0]}, ${probeNumbers[1]} et ${probeNumbers[2]}.\n\nQuels sont les trois codes ? Écris seulement les trois nombres.")
}
/** Null si la réponse ne contient aucun nombre : le test ne prouve alors rien. */
internal fun copied(answer: String): Boolean? = if (answer.none { it.isDigit() }) null else answer.replace(Regex("(?<=[0-9])[ .\u00a0\u202f](?=[0-9]{3}(?![0-9]))"), "").let { text -> probeNumbers.all { it in text } }

/** Fenêtre des modèles GGUF. La mémoire libre décide ensuite de la façon de l’ouvrir, voir longRoutes. */
internal fun longWindowFor(choice: Int, ram: Long): Int =
    if (choice > 0) choice.coerceIn(8192, LONG_MOST) else when {
        ram >= 10_500_000_000 -> LONG_MOST
        ram >= 7_000_000_000 -> 65_536
        else -> 16_384
    }
/** Mémoire de la fenêtre sur processeur, mesurée avec Gemma 4 E4B et llama.cpp : 1 270 Mo pour 131 072 jetons. */
internal fun longMegabytes(tokens: Int): Int = tokens * 9 / 1000 + 100

/** Répartition de la fenêtre, en caractères sauf mention contraire. */
internal data class Rooms(
    /** Documents et bibliothèque. */
    val reading: Int,
    val web: Int,
    /** Rappels d’échanges plus anciens. */
    val echo: Int,
    val summary: Int,
    val facts: Int,
    /** Jetons accordés à l’écriture du résumé. */
    val summaryTokens: Int,
    /** Un document plus court que cela est donné en entier, une seule fois. */
    val whole: Int = reading,
)

/** [fast] : le modèle tourne sur GPU ou NPU et le téléphone n’est pas chaud. Sur processeur, lire coûte bien plus de temps. */
internal fun roomsFor(window: Int, fast: Boolean, exact: Boolean = true): Rooms {
    if (window <= SMALL_WINDOW) {
        val reading = ((window - 700) * 3 / 2).coerceIn(700, if (window > 2000) 5200 else 1200)
        return Rooms(reading, reading.coerceAtMost(3600), if (window > 2000) 1200 else 0, 1600, if (window > 2000) 1400 else 700, 220)
    }
    // GPU imprécis : des extraits courts restent dans la zone où les chiffres sont sûrs.
    val reading = if (exact && fast && window > 40_000) minOf(window * 2, 60_000) else minOf(window * 5 / 4, if (!exact) 5200 else if (fast) 36_000 else if (window > 40_000) 24_000 else 9000)
    return Rooms(reading, reading.coerceAtMost(if (fast && exact) 8800 else 3600), minOf(window / 3, if (fast && exact) 6000 else 2400),
        if (window >= 12_000) 4800 else 3200, 3000, if (window >= 12_000) 600 else 420, whole = if (exact && window > 40_000) maxOf(reading, minOf(window * 3 / 2, 150_000)) else reading)
}
