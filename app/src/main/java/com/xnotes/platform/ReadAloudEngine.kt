package com.xnotes.platform

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.xnotes.core.readaloud.SpeechEngine
import com.xnotes.core.readaloud.SpeechVoice
import java.util.Locale

/**
 * Android's text to speech as a [SpeechEngine]. Only voices that are installed and need no network
 * are used, so nothing a note says leaves the phone. Callbacks from the engine's own threads are
 * handed to the main thread; a [speak] made before the engine is up waits for it.
 */
class AndroidSpeechEngine(context: Context) : SpeechEngine {
    private val main = Handler(Looper.getMainLooper())
    override var listener: SpeechEngine.Listener? = null

    private var tts: TextToSpeech? = null
    private var up = false
    private var voiceName: String? = null
    private var pendingId = 0
    private var pendingText: String? = null
    private var pendingRate = 1f
    private var offline: List<Voice> = emptyList()

    init {
        tts = TextToSpeech(context.applicationContext) { status -> main.post { onInit(status) } }
    }

    private fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            listener?.onNoVoice()
            return
        }
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                val id = utteranceId?.toIntOrNull() ?: return
                main.post { listener?.onDone(id) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                val id = utteranceId?.toIntOrNull() ?: return
                main.post { listener?.onError(id) }
            }

            override fun onError(utteranceId: String?, errorCode: Int) = onError(utteranceId)
        })
        offline = installedOfflineVoices(engine)
        if (offline.isEmpty() || !pickVoice(engine)) {
            pendingText = null
            listener?.onNoVoice()
            return
        }
        up = true
        listener?.onReady(offline.map { SpeechVoice(it.name, label(it)) })
        pendingText?.let { speak(pendingId, it, pendingRate) }
        pendingText = null
    }

    override fun speak(id: Int, text: String, rate: Float) {
        val engine = tts
        if (engine == null) return
        if (!up) {
            pendingId = id
            pendingText = text
            pendingRate = rate
            return
        }
        // Engines can change their default after initialization. Never send a sentence to an unchecked voice.
        if (!hasOfflineVoice(engine)) {
            stop()
            up = false
            listener?.onNoVoice()
            return
        }
        engine.setSpeechRate(rate)
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id.toString())
        if (result != TextToSpeech.SUCCESS) main.post { listener?.onError(id) }
    }

    override fun stop() {
        pendingText = null
        runCatching { tts?.stop() }
    }

    override fun setVoice(name: String?) {
        voiceName = name
        val engine = tts ?: return
        if (up && !pickVoice(engine)) {
            stop()
            up = false
            listener?.onNoVoice()
        }
    }

    override fun release() {
        pendingText = null
        up = false
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }

    /** The chosen voice if it is still installed; else the engine's own default when it works offline; else one in the phone's language. */
    private fun pickVoice(engine: TextToSpeech): Boolean = runCatching {
        val chosen = voiceName?.let { name -> offline.firstOrNull { it.name == name } }
        val fallback = engine.defaultVoice?.takeIf { d -> offline.any { it.name == d.name } }
            ?: offline.firstOrNull { it.locale.language == Locale.getDefault().language }
            ?: offline.first()
        val voice = chosen ?: offline.firstOrNull { it.name == fallback.name } ?: fallback
        engine.setVoice(voice) == TextToSpeech.SUCCESS && hasOfflineVoice(engine)
    }.getOrDefault(false)

    private fun hasOfflineVoice(engine: TextToSpeech): Boolean = runCatching {
        val current = engine.voice ?: return@runCatching false
        !current.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in current.features &&
            offline.any { it.name == current.name }
    }.getOrDefault(false)

    private fun label(voice: Voice): String {
        val place = voice.locale.getDisplayName(Locale.getDefault()).ifBlank { voice.name }
        return place
    }

    companion object {
        /** Voices that are installed and speak without the network, the phone's language first. */
        fun installedOfflineVoices(engine: TextToSpeech): List<Voice> {
            val all = runCatching { engine.voices }.getOrNull().orEmpty()
            val mine = Locale.getDefault().language
            return all
                .filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
                .sortedWith(compareBy<Voice>({ it.locale.language != mine }, { it.locale.toString() }, { it.name }))
        }
    }
}
