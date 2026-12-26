package fr.minot.ai

enum class ModelRole {
    TRANSCRIPTION,
    CONVERSATION,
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
)
