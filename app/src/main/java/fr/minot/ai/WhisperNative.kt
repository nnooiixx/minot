package fr.minot.ai

import java.io.File

object WhisperNative {
    private val library = lazy { System.loadLibrary("minot_whisper") }

    external fun nativeTranscribe(modelPath: String, audioPath: String, language: String): String

    fun transcribe(modelPath: String, audioPath: String, language: String = "auto"): String {
        val model = File(modelPath)
        val audio = File(audioPath)
        if (!model.isFile || model.length() == 0L) {
            throw IllegalStateException("Le modèle Whisper est introuvable. Téléchargez-le à nouveau.")
        }
        if (!audio.isFile || audio.length() <= 44L) {
            throw IllegalStateException("L’enregistrement audio est introuvable ou vide.")
        }
        return try {
            library.value
            nativeTranscribe(modelPath, audioPath, language.ifBlank { "auto" })
        } catch (error: LinkageError) {
            throw IllegalStateException(
                "Le moteur audio natif n’a pas pu être chargé. Réinstallez l’application puis réessayez.",
                error,
            )
        }
    }
}
