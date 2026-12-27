package fr.minot.ai

/** Une demande longue, technique ou à plusieurs étapes profite d’un plus grand modèle. */
internal fun demanding(text: String): Boolean {
    if (text.length > 350 || text.count { it == '\n' } > 4 || "```" in text) return true
    return Regex("""(?i)(?<!\p{L})(?:explique|analyse|compare|démontre|résous|rédige|corrige|traduis|résume|planifie|programme|code|script|fonction|algorithme|équation|étape par étape|avantages et|en détail|pourquoi)(?!\p{L})""").containsMatchIn(text)
}

/**
 * Choisit parmi les modèles installés. Recharger un modèle prend plusieurs secondes : dans une discussion, Groak passe
 * à un plus grand modèle si la demande l’exige, mais ne redescend qu’au début d’une nouvelle discussion ou pour ménager le téléphone.
 */
internal fun pick(installed: List<AiModel>, selected: AiModel, loaded: String?, text: String, images: Boolean, documents: Boolean,
                  opening: Boolean, relaxed: Boolean, memory: Long, tried: Set<String> = emptySet()): AiModel {
    val chats = installed.filter { it.role == ModelRole.CONVERSATION }
    // Un modèle communautaire jamais essayé, 128k ou trop lourd n’est jamais choisi à ta place, sauf s’il est ton modèle préféré.
    val able = chats.filter { it.id == selected.id || ((!it.id.startsWith("hf-") || it.id in tried) && !it.long && it.recommendedRamBytes <= memory * 7 / 10) }.sortedBy { it.sizeBytes }
    if (able.isEmpty()) return selected
    val live = able.firstOrNull { it.id == loaded }
    if (images) able.filter { it.vision }.let { seeing ->
        if (seeing.isNotEmpty()) return live?.takeIf { it.vision } ?: selected.takeIf { it in seeing } ?: if (relaxed) seeing.last() else seeing.first()
    }
    val wanted = if (relaxed && (documents || demanding(text))) able.last() else {
        // Pour une question simple : ton modèle préféré s’il est léger, sinon le plus petit qui reste correct en français.
        selected.takeIf { it in able && it.sizeBytes <= LIGHT } ?: able.firstOrNull { it.sizeBytes >= DECENT } ?: able.first()
    }
    return if (live != null && !opening && relaxed && live.sizeBytes >= wanted.sizeBytes) live else wanted
}

private const val LIGHT = 1_300_000_000L
private const val DECENT = 500_000_000L
