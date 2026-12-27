package fr.minot.llama

/** Accès direct à llama.cpp. Un seul fil à la fois : LlamaEngine s’en charge. */
object LlamaNative {
    external fun nativeInit(folder: String): String
    external fun nativeOpen(file: String, tokens: Int, gpu: Boolean, threads: Int): Long
    external fun nativeFork(handle: Long, tokens: Int, gpu: Boolean, threads: Int): Long
    external fun nativeClose(handle: Long)
    external fun nativeUsed(handle: Long): Int
    external fun nativeSize(handle: Long): Int
    external fun nativeTokens(handle: Long, text: ByteArray, special: Boolean): IntArray
    external fun nativeRead(handle: Long, tokens: IntArray, from: Int): Int
    external fun nativeNext(handle: Long, greedy: Boolean): ByteArray?
    external fun nativeMark(handle: Long): Int
    external fun nativeForget(handle: Long, mark: Int)
    external fun nativeReturn(handle: Long, mark: Int, position: Int): Boolean
    external fun nativeMarkSize(handle: Long): Long
    external fun nativeClear(handle: Long)
}
