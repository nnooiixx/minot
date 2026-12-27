package fr.minot.assistant

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import fr.minot.MinotApplication
import fr.minot.Quick
import fr.minot.quickIntent
import fr.minot.voice.Ear
import fr.minot.voice.Listener
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile

/** Seul Android peut se lier à ces services. Il les appelle quand Groak est l’assistant choisi dans ses réglages. */
class MinotAssistant : VoiceInteractionService()

class MinotSessions : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = Session(this)

    /** Ouvre la conversation vocale. Groak ne lit pas l’écran en cours et ne demande pas de capture. */
    private class Session(context: Context) : VoiceInteractionSession(context) {
        override fun onCreate() { super.onCreate(); if (Build.VERSION.SDK_INT >= 26) setUiEnabled(false) }
        override fun onShow(args: Bundle?, showFlags: Int) {
            super.onShow(args, showFlags)
            val open = quickIntent(context, Quick.VOICE)
            runCatching { if (Build.VERSION.SDK_INT >= 26) startAssistantActivity(open) else context.startActivity(open) }
            hide()
        }
    }
}

internal fun isAssistant(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java)?.let { if (it.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) return it.isRoleHeld(RoleManager.ROLE_ASSISTANT) }
    return Settings.Secure.getString(context.contentResolver, "assistant")?.let(ComponentName::unflattenFromString)?.packageName == context.packageName
}
/** Android réserve ce choix à ses propres réglages. */
internal fun openAssistantSettings(context: Context): Boolean = listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)
    .any { runCatching { context.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }

/**
 * Android exige un service de dictée avec un assistant. Celui-ci fonctionne vraiment, avec le modèle Whisper installé,
 * et reste local. Android vérifie que l’application qui l’appelle a le droit d’utiliser le micro.
 */
class MinotRecognition : RecognitionService() {
    private val scope = MainScope()
    private var job: Job? = null
    @Volatile private var finished = false

    override fun onStartListening(intent: Intent?, callback: Callback) {
        val app = application as MinotApplication
        val model = app.modelManager.whisper
        if (job?.isActive == true) { tell { callback.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY) }; return }
        if (!app.modelManager.isDownloaded(model)) { tell { callback.error(if (Build.VERSION.SDK_INT >= 31) SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE else SpeechRecognizer.ERROR_CLIENT) }; return }
        finished = false
        app.whisper.warm(model)
        job = scope.launch {
            try {
                val listener = Listener()
                callback.readyForSpeech(Bundle())
                var began = false
                val sound = withTimeoutOrNull(60_000) {
                    Ear(this@MinotRecognition).frames(call = false).onEach { frame ->
                        callback.rmsChanged((frame.level * 40f).coerceAtMost(10f))
                    }.takeWhile { !finished || listener.talking }.mapNotNull { frame ->
                        val done = listener.push(frame, strict = false)
                        if (!began && listener.talking) { began = true; callback.beginningOfSpeech() }
                        done ?: if (finished) listener.flush() else null
                    }.first()
                }
                callback.endOfSpeech()
                val words = sound?.let { app.whisper.transcribe(model, it) }.orEmpty()
                if (words.isBlank()) callback.error(SpeechRecognizer.ERROR_NO_MATCH)
                else callback.results(Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(words)) })
            } catch (stop: CancellationException) { throw stop }
              catch (_: NoSuchElementException) { tell { callback.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) } }
              catch (_: SecurityException) { tell { callback.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) } }
              catch (_: Exception) { tell { callback.error(SpeechRecognizer.ERROR_AUDIO) } }
              catch (_: LinkageError) { tell { callback.error(SpeechRecognizer.ERROR_CLIENT) } }
        }
    }
    /** L’application appelante a pu se fermer entre-temps. */
    private fun tell(what: () -> Unit) { runCatching(what) }
    override fun onStopListening(callback: Callback) { finished = true }
    override fun onCancel(callback: Callback) { job?.cancel() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
