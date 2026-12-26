package fr.minot.core

object MinotCore {
    init {
        System.loadLibrary("minot_core")
    }

    external fun nativeNormalize(value: String): String
    external fun nativeBuildTitle(transcript: String): String
    external fun nativeSearchScore(query: String, candidate: String): Double
    external fun nativeVersion(): String

    fun normalize(value: String): String = nativeNormalize(value)

    fun buildTitle(transcript: String): String = nativeBuildTitle(transcript)

    fun searchScore(query: String, candidate: String): Double = nativeSearchScore(query, candidate)

    fun version(): String = nativeVersion()
}
