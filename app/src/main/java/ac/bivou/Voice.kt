package ac.bivou

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class Voice(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .build()
    private var ready = false
    private var waiting: String? = null
    private val speech: TextToSpeech = TextToSpeech(context) { status -> prepare(status) }

    fun say(text: String) {
        if (!ready) {
            waiting = text
            return
        }
        audio.requestAudioFocus(focus)
        speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
    }

    fun silence() {
        if (ready) speech.stop()
        audio.abandonAudioFocusRequest(focus)
    }

    fun close() {
        silence()
        speech.shutdown()
    }

    private fun prepare(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        speech.language = Locale.getDefault()
        speech.setAudioAttributes(attributes)
        speech.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit

                override fun onDone(id: String?) {
                    audio.abandonAudioFocusRequest(focus)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = onDone(id)
            },
        )
        ready = true
        waiting?.let(::say)
        waiting = null
    }
}
