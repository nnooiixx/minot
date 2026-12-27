package fr.minot.ai

import java.io.File

/** Bibliothèque choisie selon les instructions réellement annoncées par le processeur. */
internal fun whisperLibrary(cpuFeatures: Set<String>, arm64: Boolean): String = when {
    !arm64 -> "minot_whisper"
    cpuFeatures.containsAll(listOf("asimddp", "asimdhp", "i8mm", "bf16")) -> "minot_whisper_v86"
    cpuFeatures.containsAll(listOf("asimddp", "asimdhp")) -> "minot_whisper_v82"
    else -> "minot_whisper"
}

/** Intersection de tous les cœurs : un fil peut migrer d’un grand cœur vers un petit. */
internal fun cpuFeatures(cpuInfo: String): Set<String> = cpuInfo.lineSequence()
    .filter { it.startsWith("Features") }
    .map { it.substringAfter(':').trim().split(' ').filter(String::isNotBlank).toSet() }
    .reduceOrNull { all, core -> all intersect core }.orEmpty()

object WhisperNative {
    val libraryName: String by lazy {
        val arm = System.getProperty("os.arch").orEmpty().let { it == "aarch64" || it.startsWith("arm64") }
        whisperLibrary(cpuFeatures(runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")), arm)
    }
    private val library = lazy {
        try {
            System.loadLibrary(libraryName)
        } catch (error: UnsatisfiedLinkError) {
            if (libraryName == "minot_whisper") throw error
            System.loadLibrary("minot_whisper")
        }
    }

    external fun nativeOpen(modelPath: String): Long
    external fun nativeClose(handle: Long)
    external fun nativeAbort(value: Boolean)
    external fun nativeRun(handle: Long, samples: FloatArray, language: String, threads: Int, quick: Boolean): ByteArray

    fun open(model: File): Long {
        check(model.isFile && model.length() > 0L) { "Le modèle Whisper est introuvable. Télécharge-le à nouveau." }
        try {
            library.value
        } catch (error: LinkageError) {
            throw IllegalStateException("Le moteur audio natif n’a pas pu être chargé. Réinstalle Groak puis réessaie.", error)
        }
        return nativeOpen(model.path)
    }
}
