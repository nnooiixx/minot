package fr.minot

import android.app.Application
import android.content.ComponentCallbacks2
import fr.minot.ai.*
import fr.minot.actions.*
import fr.minot.docs.FileReader
import fr.minot.docs.Shelf
import fr.minot.docs.pdfPages
import fr.minot.memory.*
import fr.minot.search.*
import fr.minot.voice.CallStats
import fr.minot.web.HiddenBrowser
import fr.minot.web.HttpPages
import fr.minot.web.WebReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

/** Tout ce qui vit aussi longtemps que l’application. Les tests remplacent les parties matérielles. */
open class MinotApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { Settings(this) }
    val modelManager by lazy { ModelManager(this) }
    val care by lazy { DeviceCare(this) }
    val accelerators by lazy { AcceleratorStore(this).also { it.recover(starved()) } }
    open val engine: ChatEngine by lazy { settings.let { s ->
        Engines(LiteRtEngine(this, modelManager, accelerators, care) { s.options.value.window }, LlamaEngine(this, modelManager, accelerators, care, { s.options.value.window }), scope)
    } }
    private val guest by lazy { runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000').endsWith(":long") }.getOrDefault(false) }
    /** Vrai si Android a arrêté Groak la dernière fois faute de mémoire, ou si le moteur a planté. */
    private fun starved(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false
        val last = runCatching { getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(packageName, 0, 8).firstOrNull { it.processName == packageName } }.getOrNull()
        return last?.reason in setOf(android.app.ApplicationExitInfo.REASON_LOW_MEMORY, android.app.ApplicationExitInfo.REASON_CRASH_NATIVE, android.app.ApplicationExitInfo.REASON_SIGNALED)
    }
    val downloads by lazy { Downloads(this) }
    val backups by lazy { Backups(this) }
    val calls = CallStats()
    val whisper by lazy { WhisperEngine(modelManager, care) }
    val trials by lazy { TrialStore(this) }
    open val examiner by lazy { Examiner(this, engine, accelerators, { model, sound -> whisper.transcribe(model, sound) }) }
    internal open val keys: KeyWrapper get() = KeystoreWrapper()
    internal val vault by lazy { Vault(File(filesDir, "vault"), keys) }
    val history by lazy { History(vault, scope).also { it.load() } }
    val facts by lazy { FactStore(vault, scope).also { it.load() } }
    val secrets by lazy { Secrets(vault) }
    val shelf by lazy { Shelf(vault, scope) { files.read(it) }.also { it.load() } }
    open val embedder: Embedder by lazy { LiteRtEmbedder(this, modelManager) }
    val meaning by lazy { Meaning(vault, embedder) }
    val finder by lazy { Finder(meaning, history, shelf) { care.pace.background } }
    val reminders by lazy { Reminders(this, vault) }
    val performer by lazy { Performer(this, reminders) }
    val whereabouts by lazy { fr.minot.place.Whereabouts(this) }
    val phone by lazy { fr.minot.tools.Phone(this, vault, performer, whereabouts) }
    open val connectors by lazy { fr.minot.tools.Connectors(vault, scope) }
    private val upkeep = java.util.concurrent.atomic.AtomicBoolean()
    /** Tâches de fond, lancées une seule fois à l’ouverture de Groak. */
    fun wake() {
        if (!upkeep.compareAndSet(false, true)) return
        downloads.resume()
        scope.launch(Dispatchers.IO) { runCatching { downloads.boost() } }
        scope.launch(Dispatchers.IO) { runCatching { reminders.rearm() } }
        scope.launch(Dispatchers.IO) { runCatching { fr.minot.ai.CatalogWatch.plan(this@MinotApplication, settings.options.value.watch) } }
        scope.launch { finder.follow(downloads.state.map { it[MinotModelCatalog.meaning.id]?.done == true }.distinctUntilChanged()) }
    }
    open val files by lazy { FileReader(this) }
    internal open val web by lazy {
        WebReader(HttpPages({ secrets.get(Secrets.BRAVE) }, { bytes ->
            val copy = File.createTempFile("web", ".pdf", cacheDir)
            try { copy.writeBytes(bytes); pdfPages(this, copy) } finally { copy.delete() }
        }), HiddenBrowser(this)) { settings.options.value.finder == Finder.PHONE }
    }

    internal open val weather by lazy { HttpPages().let { http -> fr.minot.web.Weather { http.json(it) } } }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Le processus du moteur long partage cette classe mais ne possède rien de tout cela.
        if (guest) return
        // En arrière-plan, Android réclame de la mémoire : mieux vaut décharger que se faire arrêter.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            whisper.release()
            embedder.release()
            scope.launch { engine.trim() }
        }
    }
}
