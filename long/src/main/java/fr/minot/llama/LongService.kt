package fr.minot.llama

import android.app.Service
import android.content.Intent
import android.os.IBinder
import java.io.ByteArrayOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Héberge llama.cpp hors de Groak. Un seul fil exécute tout, avec une pile assez grande pour le moteur. */
class LongService : Service() {
    private val runner = Executors.newSingleThreadExecutor { Thread(null, { android.os.Process.setThreadPriority(YIELDING); it.run() }, "Groak-long", 8L shl 20) }
    private val text = ByteArrayOutputStream()
    private var tokens = IntArray(0)

    /** Binder ne transmet que quelques types d’erreurs : tout devient IllegalStateException. */
    private fun <T> run(action: () -> T): T = try { runner.submit(Callable(action)).get() } catch (error: ExecutionException) {
        throw IllegalStateException(error.cause?.message?.take(300) ?: "Erreur du moteur long")
    }

    private val api = object : ILong.Stub() {
        override fun pid() = android.os.Process.myPid()
        override fun start(crash: String, gpu: Boolean) = run {
            // Les programmes du GPU sont compilés une seule fois, puis relus. Android vide ce dossier à chaque mise à jour.
            android.system.Os.setenv("GGML_OPENCL_KERNEL_CACHE_DIR", java.io.File(codeCacheDir, "gpu").absolutePath, true)
            System.loadLibrary("minot_llama")
            LlamaNative.nativeGuard(crash)
            LlamaNative.nativeInit(applicationInfo.nativeLibraryDir, gpu)
        }
        override fun open(file: String, scout: String, tokens: Int, gpu: Boolean, repack: Boolean, threads: Int) = run { LlamaNative.nativeOpen(file, scout, tokens, gpu, repack, threads) }
        override fun resize(handle: Long, file: String, scout: String, tokens: Int, gpu: Boolean, threads: Int) { run { LlamaNative.nativeResize(handle, file, scout, tokens, gpu, threads) } }
        override fun fork(handle: Long, tokens: Int, gpu: Boolean, threads: Int) = run { LlamaNative.nativeFork(handle, tokens, gpu, threads) }
        override fun close(handle: Long) = run { LlamaNative.nativeClose(handle) }
        override fun used(handle: Long) = run { LlamaNative.nativeUsed(handle) }
        override fun size(handle: Long) = run { LlamaNative.nativeSize(handle) }
        override fun text(part: ByteArray) = run { text.write(part) }
        override fun count(handle: Long, special: Boolean) = run { val all = text.toByteArray(); text.reset(); tokens = LlamaNative.nativeTokens(handle, all, special); tokens.size }
        override fun take(from: Int, count: Int) = run { tokens.copyOfRange(from, minOf(tokens.size, from + count)) }
        override fun read(handle: Long, tokens: IntArray) = run { LlamaNative.nativeRead(handle, tokens, 0) }
        override fun image(handle: Long, eyes: String, threads: Int) = run { val all = text.toByteArray(); text.reset(); LlamaNative.nativeImage(handle, eyes, all, threads) }
        override fun next(handle: Long, greedy: Boolean) = run { LlamaNative.nativeNext(handle, greedy) }
        override fun tune(handle: Long, threads: Int, guessing: Boolean) = run { LlamaNative.nativeTune(handle, threads, guessing) }
        override fun luck(handle: Long): LongArray = run { LlamaNative.nativeLuck(handle) }
        override fun mark(handle: Long) = run { LlamaNative.nativeMark(handle) }
        override fun forget(handle: Long, mark: Int) = run { LlamaNative.nativeForget(handle, mark) }
        override fun back(handle: Long, mark: Int, position: Int) = run { LlamaNative.nativeReturn(handle, mark, position) }
        override fun clear(handle: Long) = run { LlamaNative.nativeClear(handle) }
    }
    override fun onBind(intent: Intent?): IBinder = api

    /** Un peu moins prioritaire que l’affichage, sans être relégué sur les petits cœurs. Les fils de calcul en héritent. */
    private companion object { const val YIELDING = 4 }
}
