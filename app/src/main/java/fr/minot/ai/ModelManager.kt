package fr.minot.ai

import android.content.Context
import java.io.File

data class AiModel(
    val id: String,
    val name: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val description: String,
)

class ModelManager(context: Context) {
    private val directory = File(context.filesDir, "models").apply { mkdirs() }

    val whisper = AiModel(
        id = "whisper-tiny",
        name = "Whisper Tiny",
        fileName = "ggml-tiny.bin",
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.bin",
        sizeBytes = 77_691_713L,
        sha256 = "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21",
        description = "Transcription multilingue locale, environ 74 Mio. Rapidement utilisable, précision limitée.",
    )

    val llm = AiModel(
        id = "qwen-06b",
        name = "Qwen3 0.6B",
        fileName = "Qwen3-0.6B.litertlm",
        url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
        sizeBytes = 613_722_264L,
        sha256 = "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108",
        description = "Petit modèle de conversation local, environ 585 Mio. CPU, sans compte ni API.",
    )

    val models = listOf(whisper, llm)

    fun file(model: AiModel): File = File(directory, model.fileName)

    fun isDownloaded(model: AiModel): Boolean {
        val file = file(model)
        return file.isFile && file.length() == model.sizeBytes
    }
}
