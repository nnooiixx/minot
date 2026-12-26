package fr.minot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.MinotApplication
import fr.minot.ai.AiModel
import fr.minot.voice.Ear
import fr.minot.voice.FloatStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class Mic { Idle, Starting, Listening, Transcribing }
data class VoiceState(val mode: Mic = Mic.Idle, val seconds: Int=0, val level: Float=0f,
                      val result:String?=null, val error:String?=null)

/** Dictée d’un message. L’audio reste en mémoire vive et n’est jamais écrit sur le disque. */
class VoiceViewModel(application: Application) : AndroidViewModel(application) {
    private val app=application as MinotApplication
    private val mutable=MutableStateFlow(VoiceState())
    val state=mutable.asStateFlow()
    private var job: Job?=null
    @Volatile private var finished=false

    fun reset() { if (mutable.value.mode==Mic.Idle) mutable.value=VoiceState() }
    fun denied() { mutable.value=VoiceState(error="Autorise le micro dans les réglages Android pour dicter un message.") }
    fun start(model: AiModel) {
        if (mutable.value.mode!=Mic.Idle) return
        finished=false
        mutable.value=VoiceState(Mic.Starting)
        app.whisper.warm(model)
        job=viewModelScope.launch {
            try {
                val sound=FloatStore(90*Ear.RATE)
                Ear(app).frames(call=false).takeWhile { !finished && !sound.full }.collect { frame ->
                    sound.add(frame.samples)
                    mutable.value=VoiceState(Mic.Listening,sound.size/Ear.RATE,frame.level)
                }
                mutable.value=VoiceState(Mic.Transcribing)
                val samples=sound.toArray()
                val words=if(samples.size<Ear.RATE/3 || sound.peak<.006f) "" else app.whisper.transcribe(model,samples)
                mutable.value=VoiceState(result=words.ifBlank { null },error=if(words.isBlank()) "Aucune voix détectée." else null)
            } catch (e:CancellationException) {
                mutable.value=VoiceState()
                throw e
            } catch (e:Exception) {
                mutable.value=VoiceState(error=e.message ?: "Dictée impossible.")
            }
        }
    }
    fun finish() { if(mutable.value.mode==Mic.Listening) finished=true }
    fun cancel() { if(mutable.value.mode!=Mic.Idle) job?.cancel() }
}
