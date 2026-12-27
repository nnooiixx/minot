package fr.minot.llama

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Ce que Groak demande au moteur long. */
interface LlamaPort {
    val alive: Boolean
    /** Démarre un moteur neuf. Renvoie le nom du GPU, ou une chaîne vide. */
    fun start(gpu: Boolean): String
    /** Arrête le moteur et rend toute sa mémoire, y compris celle du GPU. */
    fun stop()
    /** [scout] : petit modèle qui devine la suite, ou vide. */
    fun open(file: String, scout: String, tokens: Int, gpu: Boolean, repack: Boolean, threads: Int): Long
    /** Agrandit le contexte en gardant la discussion. [file] non vide : les poids passent du GPU au processeur. */
    fun resize(handle: Long, file: String, scout: String, tokens: Int, gpu: Boolean, threads: Int)
    fun fork(handle: Long, tokens: Int, gpu: Boolean, threads: Int): Long
    fun close(handle: Long)
    fun used(handle: Long): Int
    fun size(handle: Long): Int
    fun tokens(handle: Long, text: ByteArray, special: Boolean): IntArray
    /** Lit au plus un lot. Renvoie le nombre de jetons lus. */
    fun read(handle: Long, tokens: IntArray, from: Int): Int
    /** Ajoute une image au contexte avec le module de vision [eyes]. Renvoie les jetons occupés. */
    fun image(handle: Long, eyes: String, image: ByteArray, threads: Int): Int
    fun next(handle: Long, greedy: Boolean): ByteArray?
    /** Nombre de cœurs, et écriture anticipée ou non. */
    fun tune(handle: Long, threads: Int, guessing: Boolean)
    /** Jetons devinés justes, jetons proposés, et 1 si le petit modèle est ouvert. */
    fun luck(handle: Long): LongArray
    fun mark(handle: Long): Int
    fun forget(handle: Long, mark: Int)
    fun back(handle: Long, mark: Int, position: Int): Boolean
    fun clear(handle: Long)
}

/** Le moteur a disparu. [crash] : ses derniers mots, ou null si Android l’a arrêté, presque toujours pour récupérer de la mémoire. */
class LongLost(val crash: String?, val hung: Boolean = false) : RuntimeException(if (hung) "bloqué" else crash?.lineSequence()?.firstOrNull() ?: "arrêté par Android")

/** Parle au moteur dans son processus. S’il plante, se bloque ou est arrêté, l’appel en cours lève [LongLost] et Groak continue. */
class RemoteLlama(private val context: Context) : LlamaPort {
    private inner class Link : ServiceConnection {
        val ready = CountDownLatch(1)
        @Volatile var api: ILong? = null
        @Volatile var pid = 0
        @Volatile var hung = false
        /** Secondes restantes pour l’appel en cours, 0 au repos. */
        @Volatile var left = 0
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) { api = ILong.Stub.asInterface(service); ready.countDown() }
        override fun onServiceDisconnected(name: ComponentName?) {}
        override fun onNullBinding(name: ComponentName?) { ready.countDown() }

        /** Compte des secondes vécues par Groak : si Android le met en pause, l’attente est suspendue aussi. */
        fun watch() = Thread({
            while (link === this) {
                Thread.sleep(1000)
                val now = left
                if (now > 1) left = now - 1 else if (now == 1) { hung = true; kill(); break }
            }
        }, "Groak-garde").apply { isDaemon = true }.start()
        fun kill() { if (pid > 0 && pid != Process.myPid()) Process.killProcess(pid) }
    }

    @Volatile private var link: Link? = null
    private val crash = File(context.noBackupFilesDir, "moteur-long.txt")
    override val alive get() = link?.api?.asBinder()?.isBinderAlive == true

    override fun start(gpu: Boolean): String {
        stop()
        crash.delete()
        repeat(3) { round ->
            val fresh = Link()
            val bound = context.bindService(Intent(context, LongService::class.java), fresh, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
            link = fresh
            if (bound && fresh.ready.await(20, TimeUnit.SECONDS)) try {
                fresh.pid = fresh.api?.pid() ?: 0
                fresh.watch()
                return call(120) { it.start(crash.absolutePath, gpu) }
            } catch (_: RemoteException) {
                // Lié à un processus déjà en train de s’éteindre : on recommence.
            } catch (error: LongLost) { if (error.crash != null || error.hung || round == 2) throw error }
            stop()
            Thread.sleep(300)
        }
        throw LongLost(null)
    }

    override fun stop() {
        val old = link ?: return
        link = null
        runCatching { context.unbindService(old) }
        old.kill()
        // La mémoire doit être rendue avant l’essai suivant.
        for (i in 0 until 40) { if (old.api?.asBinder()?.isBinderAlive != true) break; Thread.sleep(50) }
    }

    private fun <T> call(seconds: Int, action: (ILong) -> T): T {
        val now = link
        val api = now?.api ?: throw LongLost(null)
        now.left = seconds
        try { return action(api) } catch (_: RemoteException) {
            val words = runCatching { crash.readText().take(4000) }.getOrNull()?.takeIf { it.isNotBlank() }
            crash.delete(); stop()
            throw LongLost(words, now.hung)
        } catch (error: IllegalStateException) {
            // Après une erreur du moteur, son état n’est plus sûr : on repart d’un processus neuf.
            stop()
            throw LongLost("erreur : " + error.message.orEmpty())
        } finally { now.left = 0 }
    }

    override fun open(file: String, scout: String, tokens: Int, gpu: Boolean, repack: Boolean, threads: Int) = call(240) { it.open(file, scout, tokens, gpu, repack, threads) }
    override fun resize(handle: Long, file: String, scout: String, tokens: Int, gpu: Boolean, threads: Int) = call(180) { it.resize(handle, file, scout, tokens, gpu, threads) }
    override fun fork(handle: Long, tokens: Int, gpu: Boolean, threads: Int) = call(60) { it.fork(handle, tokens, gpu, threads) }
    override fun close(handle: Long) = call(60) { it.close(handle) }
    override fun used(handle: Long) = call(30) { it.used(handle) }
    override fun size(handle: Long) = call(30) { it.size(handle) }
    override fun tokens(handle: Long, text: ByteArray, special: Boolean): IntArray {
        for (from in text.indices step PART) call(30) { it.text(text.copyOfRange(from, minOf(text.size, from + PART))) }
        val all = IntArray(call(60) { it.count(handle, special) })
        for (from in all.indices step PART / 4) call(30) { it.take(from, PART / 4) }.copyInto(all, from)
        return all
    }
    override fun read(handle: Long, tokens: IntArray, from: Int) = call(180) { it.read(handle, tokens.copyOfRange(from, minOf(tokens.size, from + 512))) }
    override fun image(handle: Long, eyes: String, image: ByteArray, threads: Int): Int {
        for (from in image.indices step PART) call(30) { it.text(image.copyOfRange(from, minOf(image.size, from + PART))) }
        return call(240) { it.image(handle, eyes, threads) }
    }
    override fun next(handle: Long, greedy: Boolean): ByteArray? = call(90) { it.next(handle, greedy) }
    override fun tune(handle: Long, threads: Int, guessing: Boolean) = call(30) { it.tune(handle, threads, guessing) }
    override fun luck(handle: Long): LongArray = call(30) { it.luck(handle) }
    override fun mark(handle: Long) = call(60) { it.mark(handle) }
    override fun forget(handle: Long, mark: Int) = call(30) { it.forget(handle, mark) }
    override fun back(handle: Long, mark: Int, position: Int) = call(60) { it.back(handle, mark, position) }
    override fun clear(handle: Long) = call(60) { it.clear(handle) }

    private companion object { const val PART = 200_000 }
}
