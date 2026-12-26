package fr.minot.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.MinotApplication
import fr.minot.ai.AiModel
import fr.minot.ai.WhisperNative
import fr.minot.audio.WavRecorder
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class Mic { Idle, Starting, Listening, Transcribing }
data class VoiceState(val mode: Mic = Mic.Idle, val seconds: Int=0,
                      val result:String?=null, val error:String?=null)

class VoiceViewModel(application: Application) : AndroidViewModel(application) {
    private val app=application as MinotApplication
    private val recorder=WavRecorder(app)
    private val mutable=MutableStateFlow(VoiceState())
    val state=mutable.asStateFlow()
    private var timer: Job?=null
    private var discard=false
    private val file=File(app.cacheDir,"dictation/input.wav")

    fun reset() { if (mutable.value.mode==Mic.Idle) mutable.value=VoiceState() }
    fun denied() { mutable.value=VoiceState(error="Autorise le micro dans les réglages Android pour dicter un message.") }
    fun start(model: AiModel) {
        if (mutable.value.mode!=Mic.Idle) return
        discard=false
        mutable.value=VoiceState(Mic.Starting)
        timer=viewModelScope.launch {
            var started=false
            try {
                withContext(Dispatchers.IO) {
                    recorder.start(file)
                    started=true
                }
                val start=SystemClock.elapsedRealtime()
                while(!discard) {
                    val seconds=((SystemClock.elapsedRealtime()-start)/1000).toInt()
                    if (seconds>=90 || mutable.value.mode==Mic.Transcribing) break
                    mutable.value=VoiceState(Mic.Listening,seconds)
                    delay(100)
                }
                if (!discard) mutable.value=VoiceState(Mic.Transcribing)
                withContext(NonCancellable + Dispatchers.IO) {
                    started=false
                    recorder.stop()
                }
                if(!discard) {
                    val words=withContext(Dispatchers.IO) {
                        val manager=app.modelManager
                        check(manager.hasValidChecksum(model)) { "Le fichier de dictée est incomplet." }
                        WhisperNative.transcribe(manager.file(model).path,file.path).trim()
                    }
                    mutable.value=VoiceState(result=words.takeIf { it.isNotBlank() },
                        error=if(words.isBlank()) "Aucune voix détectée." else null)
                }
            } catch (e:CancellationException) {
                throw e
            } catch (e:Exception) {
                mutable.value=VoiceState(error=e.message ?: "Dictée impossible.")
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    if(started) runCatching { recorder.stop() }
                    file.delete()
                }
                if(discard) mutable.value=VoiceState()
            }
        }
    }
    fun finish() { if(mutable.value.mode==Mic.Listening) mutable.value=VoiceState(Mic.Transcribing) }
    fun cancel() {
        if(mutable.value.mode==Mic.Idle) return
        discard=true
        timer?.cancel()
    }
}
