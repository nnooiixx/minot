package fr.minot.ai

enum class ModelRole {
    TRANSCRIPTION,
    CONVERSATION,
    /** Recherche par le sens. */
    MEANING,
    /** Module de vision d’un autre modèle, téléchargé avec lui. */
    EYES,
    /** Petit modèle qui devine la suite pour un autre, téléchargé avec lui. */
    BOOST,
}

data class AiModel(
    val id: String,
    val name: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val description: String,
    val role: ModelRole = ModelRole.TRANSCRIPTION,
    val format: String = "Fichier local",
    val source: String = "Hugging Face",
    val badge: String? = null,
    val repoId: String = "",
    val recommendedRamBytes: Long = 0L,
    val experimental: Boolean = false,
    /** Puce exigée par un paquet précompilé pour le NPU, par exemple « SM8750 ». */
    val soc: String? = null,
    val vision: Boolean = false,
    /** Licence à accepter sur Hugging Face avant le téléchargement. */
    val gated: Boolean = false,
    /** Milliards de paramètres utiles, 0 si inconnu. */
    val billions: Double = 0.0,
    /** Sortie du modèle d’origine, en millisecondes, 0 si inconnue. */
    val born: Long = 0L,
    /** Français annoncé par l’auteur, ou null s’il ne dit rien. */
    val french: Boolean? = null,
    /** Téléchargements du modèle d’origine. */
    val fans: Long = 0L,
)
