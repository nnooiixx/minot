package fr.minot.ui

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.MinotApplication
import fr.minot.actions.question
import fr.minot.ai.AiModel
import fr.minot.voice.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class Phase { Off, Preparing, Listening, Hearing, Thinking, Speaking, Muted }
data class CallState(val phase:Phase=Phase.Off, val heard:String="", val said:String="", val level:Float=0f, val error:String?=null, val notice:String?=null) {
    val on get()=phase!=Phase.Off
}

/** Conversation mains libres : écoute, transcription, réponse et lecture s’enchaînent sans toucher l’écran. */
class CallViewModel(application: Application) : AndroidViewModel(application) {
    private val app=application as MinotApplication
    private val speaker=Speaker(app)
    private val mutable=MutableStateFlow(CallState())
    val state=mutable.asStateFlow()
    private val listener=Listener()
    private var session:Job?=null
    private var task:Job?=null
    private var chat:ChatViewModel?=null
    @Volatile private var generating=false
    private var transcribing=false
    /** Ce que Minot vient de dire, pour reconnaître sa propre voix dans le micro. */
    private var recent=""
    private var cut=false
    /** Après un écho avéré, le micro reste fermé pendant que Minot parle, jusqu’à la fin de l’appel. */
    private var deaf=false
    private var suspects=0
    private var asked=0L
    private val stats get()=app.calls
    private var focus:AudioFocusRequest?=null

    fun mouth()=speaker.mouth()
    fun denied() { mutable.value=CallState(error="Autorise le micro dans les réglages Android pour parler avec Minot.") }
    fun dismiss() { mutable.update { it.copy(error=null) } }

    fun start(chatModel:ChatViewModel, dictation:AiModel) {
        if(session?.isActive==true) return
        chat=chatModel
        listener.reset()
        recent="";cut=false;deaf=false;suspects=0;asked=0L
        stats.reset()
        mutable.value=CallState(Phase.Preparing)
        session=viewModelScope.launch {
            try {
                val options=app.settings.options.value
                if(!speaker.open()) error("Aucune synthèse vocale n’est installée. Installe « Services vocaux de Google » puis réessaie.")
                if(!speaker.choose(options.voice,options.rate)) error("Aucune voix française hors ligne. Ajoute-la dans Réglages Android → Synthèse vocale.")
                hold(true)
                app.whisper.warm(dictation)
                chatModel.preload()
                launch { speak(chatModel) }
                launch { chatModel.state.map { it.ask }.distinctUntilChanged().collect { if(it?.oral==true) speaker.say("Je peux chercher sur Internet. Tu es d’accord ?") } }
                launch { chatModel.state.map { it.action }.distinctUntilChanged().collect { if(it?.oral==true) { recent=it.action.question(); speaker.say(recent) } } }
                launch { chatModel.state.map { it.error }.distinctUntilChanged().collect { if(it!=null) speaker.say(it) } }
                launch { speaker.speaking.collect { on ->
                    if(on && asked>0L) { stats.firstSound+=SystemClock.elapsedRealtime()-asked; asked=0L }
                    settle()
                } }
                phase(Phase.Listening)
                var frames=0
                Ear(app).frames(call=true).collect { frame ->
                    if(mutable.value.phase==Phase.Muted) return@collect
                    val answering=speaker.speaking.value
                    if(answering && (deaf || !app.settings.options.value.bargeIn)) { listener.reset(); return@collect }
                    val before=listener.talking
                    val sound=listener.push(frame,strict=answering)
                    if(++frames%3==0) mutable.update { it.copy(level=(frame.level*9f).coerceAtMost(1f)) }
                    if(!before && listener.talking) {
                        cut=answering
                        if(answering) stats.interruptions++
                        interrupt(); phase(Phase.Hearing)
                    }
                    if(sound!=null) answer(sound,dictation)
                }
            } catch(e:CancellationException) { throw e }
              catch(e:Exception) { mutable.value=CallState(error=e.message ?: "Conversation vocale impossible.") }
              finally { withContext(NonCancellable) { close() } }
        }
    }

    private suspend fun speak(chat:ChatViewModel) {
        var phrases=Phrases()
        var turn=0L
        chat.stream.collect { part ->
            if(!generating || part.turn!=chat.oralTurn) return@collect
            if(part.turn!=turn) { turn=part.turn; phrases=Phrases(); recent="" }
            val ready=if(part.text==null) phrases.finish() else phrases.add(part.text)
            ready.forEach { text -> mutable.update { it.copy(said=text) }; recent=(recent+" "+text).takeLast(600); speaker.say(text) }
            if(part.text==null) { generating=false; settle() }
        }
    }

    private fun answer(sound:FloatArray, dictation:AiModel) {
        task?.cancel()
        transcribing=true
        phase(Phase.Thinking)
        task=viewModelScope.launch {
            val chat=chat ?: return@launch
            val began=SystemClock.elapsedRealtime()
            val words=try { app.whisper.transcribe(dictation,sound) }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) { mutable.update { it.copy(error=e.message) }; "" }
            transcribing=false
            if(cut) {
                cut=false
                val heard=echo(words,recent)
                if(heard) stats.echoes++
                // Un bruit isolé arrive. Deux coupures vides de suite sont sans doute un écho mal transcrit.
                suspects=if(words.isBlank()) suspects+1 else 0
                if(heard || suspects>=2) {
                    deaf=true
                    mutable.update { it.copy(notice="J’entends ma propre voix : je garde le micro fermé quand je parle. Touche-moi pour m’interrompre.") }
                    settle(); return@launch
                }
            }
            if(words.isNotBlank()) { stats.turns++; stats.transcribe+=SystemClock.elapsedRealtime()-began; asked=began }
            if(words.isBlank()) { settle(); return@launch }
            mutable.update { it.copy(heard=words,said="") }
            when(command(words)) {
                Command.HANG_UP -> { hangUp(); return@launch }
                Command.STOP -> { settle(); return@launch }
                null -> {}
            }
            chat.stopAndWait()
            generating=true
            if(chat.state.value.ask!=null) {
                val agree=consent(words)
                if(agree!=null) { chat.answerAsk(agree); settle(); return@launch }
                chat.dropAsk()
            }
            if(chat.state.value.action!=null) {
                val agree=consent(words)
                if(agree!=null) { chat.answerAction(agree); settle(); return@launch }
                chat.dropAction()
            }
            if(!chat.send(words,oral=true)) {
                generating=false
                speaker.say(chat.state.value.error ?: "Je ne peux pas répondre. Vérifie le modèle choisi.")
            }
            settle()
        }
    }

    private fun interrupt() {
        generating=false
        transcribing=false
        task?.cancel()
        speaker.stop()
        chat?.stop()
    }
    /** Interrompre d’un geste, sans attendre que la voix soit reconnue. */
    fun tap() {
        when(mutable.value.phase) {
            Phase.Speaking, Phase.Thinking -> { interrupt(); listener.reset(); phase(Phase.Listening) }
            Phase.Muted -> phase(Phase.Listening)
            else -> {}
        }
    }
    fun mute() {
        if(mutable.value.phase==Phase.Muted) phase(Phase.Listening) else if(mutable.value.on) { interrupt(); listener.reset(); phase(Phase.Muted) }
    }
    /** Déduit l’état affiché de ce qui se passe réellement. */
    private fun settle() {
        if(!mutable.value.on || mutable.value.phase==Phase.Muted) return
        val waiting=chat?.state?.value?.let { it.ask!=null || it.action!=null }==true
        phase(when {
            listener.talking -> Phase.Hearing
            speaker.speaking.value -> Phase.Speaking
            transcribing || (generating && !waiting) -> Phase.Thinking
            else -> Phase.Listening
        })
    }
    private fun phase(next:Phase) { mutable.update { if(it.on) it.copy(phase=next,level=if(next==Phase.Muted) 0f else it.level) else it } }

    fun hangUp() { interrupt(); chat?.dropAsk(); chat?.dropAction(); session?.cancel() }
    private fun close() {
        generating=false
        task?.cancel()
        speaker.close()
        hold(false)
        mutable.update { CallState(error=it.error) }
        session=null
    }

    // Réglages de la voix
    private val choices=MutableStateFlow<List<VoiceChoice>?>(null)
    val voices=choices.asStateFlow()
    fun loadVoices() { viewModelScope.launch { choices.value=if(speaker.open()) speaker.voices() else emptyList() } }
    fun preview(id:String?, rate:Float) {
        if(mutable.value.on) return
        viewModelScope.launch {
            if(!speaker.open()) return@launch
            speaker.stop()
            if(speaker.choose(id,rate)) speaker.say("Bonjour, c’est Minot. On parle de quoi aujourd’hui ?")
        }
    }
    fun closeVoices() { if(!mutable.value.on) speaker.close() }

    @Suppress("DEPRECATION")
    private fun hold(on:Boolean) {
        val audio=app.getSystemService(AudioManager::class.java) ?: return
        val lost=AudioManager.OnAudioFocusChangeListener { change ->
            // Un appel téléphonique ou une autre lecture prend le son : Minot se tait.
            if(change==AudioManager.AUDIOFOCUS_LOSS || change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                viewModelScope.launch { if(mutable.value.on && mutable.value.phase!=Phase.Muted) mute() }
        }
        if(Build.VERSION.SDK_INT<26) { if(on) audio.requestAudioFocus(lost,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT); return }
        focus?.let(audio::abandonAudioFocusRequest)
        focus=if(on) AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener(lost).build().also(audio::requestAudioFocus) else null
    }
    override fun onCleared() { speaker.close(); hold(false) }
}
