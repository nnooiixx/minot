package fr.minot.ai

object WhisperNative {
    init {
        System.loadLibrary("minot_whisper")
    }

    external fun nativeTranscribe(modelPath: String, audioPath: String, language: String): String

    fun transcribe(modelPath: String, audioPath: String, language: String = "auto"): String =
        nativeTranscribe(modelPath, audioPath, language)
}
