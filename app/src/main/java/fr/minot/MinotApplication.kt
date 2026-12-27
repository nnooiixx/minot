package fr.minot

import android.app.Application
import android.content.ComponentCallbacks2
import fr.minot.ai.*
import fr.minot.docs.FileReader
import fr.minot.docs.pdfPages
import fr.minot.memory.*
import fr.minot.voice.CallStats
import fr.minot.web.HttpPages
import fr.minot.web.WebReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Tout ce qui vit aussi longtemps que l’application. Les tests remplacent les parties matérielles. */
open class MinotApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { Settings(this) }
    val modelManager by lazy { ModelManager(this) }
    val care by lazy { DeviceCare(this) }
    val accelerators by lazy { AcceleratorStore(this) }
    open val engine: ChatEngine by lazy { LiteRtEngine(this, modelManager, accelerators, care) }
    val downloads by lazy { Downloads(this) }
    val backups by lazy { Backups(this) }
    val calls = CallStats()
    val whisper by lazy { WhisperEngine(modelManager, care) }
    internal open val keys: KeyWrapper get() = KeystoreWrapper()
    internal val vault by lazy { Vault(File(filesDir, "vault"), keys) }
    val history by lazy { History(vault, scope).also { it.load() } }
    val facts by lazy { FactStore(vault, scope).also { it.load() } }
    val secrets by lazy { Secrets(vault) }
    open val files by lazy { FileReader(this) }
    internal open val web by lazy {
        WebReader(HttpPages({ secrets.get(Secrets.BRAVE) }, { bytes ->
            val copy = File.createTempFile("web", ".pdf", cacheDir)
            try { copy.writeBytes(bytes); pdfPages(this, copy) } finally { copy.delete() }
        }))
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // En arrière-plan, Android réclame de la mémoire : mieux vaut décharger que se faire arrêter.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            whisper.release()
            scope.launch { engine.release() }
        }
    }
}
