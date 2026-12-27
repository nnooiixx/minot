package fr.minot.llama

/** Accès direct à llama.cpp. À n’appeler que depuis [LongService] : une erreur native arrête tout le processus. */
object LlamaNative {
    external fun nativeGuard(crash: String)
    external fun nativeInit(folder: String, gpu: Boolean): String
    external fun nativeOpen(file: String, scout: String, tokens: Int, gpu: Boolean, repack: Boolean, threads: Int): Long
    external fun nativeResize(handle: Long, file: String, scout: String, tokens: Int, gpu: Boolean, threads: Int): Boolean
    external fun nativeFork(handle: Long, tokens: Int, gpu: Boolean, threads: Int): Long
    external fun nativeClose(handle: Long)
    external fun nativeUsed(handle: Long): Int
    external fun nativeSize(handle: Long): Int
    external fun nativeTokens(handle: Long, text: ByteArray, special: Boolean): IntArray
    external fun nativeRead(handle: Long, tokens: IntArray, from: Int): Int
    external fun nativeImage(handle: Long, eyes: String, image: ByteArray, threads: Int): Int
    external fun nativeNext(handle: Long, greedy: Boolean): ByteArray?
    external fun nativeTune(handle: Long, threads: Int, guessing: Boolean)
    external fun nativeLuck(handle: Long): LongArray
    external fun nativeMark(handle: Long): Int
    external fun nativeForget(handle: Long, mark: Int)
    external fun nativeReturn(handle: Long, mark: Int, position: Int): Boolean
    external fun nativeMarkSize(handle: Long): Long
    external fun nativeClear(handle: Long)
}
